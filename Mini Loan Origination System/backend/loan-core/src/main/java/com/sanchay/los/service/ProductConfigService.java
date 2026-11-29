package com.sanchay.los.service;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.dao.ProductConfigDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lending rules stored in product_config (one row per product per version). Every change creates a new
 * version, is validated (min <= max etc.), audited with a before/after diff, and invalidates the cache.
 * Submission reads the current version fresh (5-second cache) and snapshots it onto the application.
 */
public class ProductConfigService {
    private static final long CACHE_NANOS = 5_000_000_000L;
    private static final LocalDateTime SEED_EFFECTIVE_FROM = LocalDateTime.of(2000, 1, 1, 0, 0);

    private final TransactionManager tx;
    private final ProductConfigDao dao;
    private final BusinessClock clock;
    private final AuditService audit;
    private final Map<Product, Cached> cache = new EnumMap<>(Product.class);

    private record Cached(ProductRules rules, long loadedAt) {
    }

    /** Values an admin submits for a new version. */
    public record RulesInput(BigDecimal minAmount, BigDecimal maxAmount, Integer minTenureMonths, Integer maxTenureMonths,
                             BigDecimal minMonthlyIncome, BigDecimal annualInterestRate, BigDecimal maxFoirPercent,
                             Boolean coBorrowerAllowed, Integer minAgeYears, Integer maxAgeYears, String changeReason) {
    }

    public ProductConfigService(TransactionManager tx, ProductConfigDao dao, BusinessClock clock, AuditService audit) {
        this.tx = tx;
        this.dao = dao;
        this.clock = clock;
        this.audit = audit;
    }

    public synchronized ProductRules current(Product product) {
        Cached c = cache.get(product);
        if (c != null && System.nanoTime() - c.loadedAt() < CACHE_NANOS) {
            return c.rules();
        }
        ProductRules rules = tx.read(conn -> dao.findCurrent(conn, product, clock.now()))
                .orElseThrow(() -> new NotFoundException("No lending rules configured for " + product));
        cache.put(product, new Cached(rules, System.nanoTime()));
        return rules;
    }

    public synchronized void invalidate() {
        cache.clear();
    }

    public Map<Product, ProductRules> currentAll() {
        Map<Product, ProductRules> m = new EnumMap<>(Product.class);
        for (Product p : Product.values()) {
            m.put(p, current(p));
        }
        return m;
    }

    public List<ProductRules> history(Product product) {
        return tx.read(c -> dao.findHistory(c, product));
    }

    /** Seeds version 1 of each product from los.yml defaults when the table has no row for it. */
    public void seedDefaultsIfMissing(LosProperties props) {
        tx.run(t -> {
            for (Product p : Product.values()) {
                if (dao.lockAndGetMaxVersion(t.connection(), p) == 0) {
                    dao.insert(t.connection(), new ProductRules(p, 1,
                            props.getDecimal("los.products." + p.name() + ".min-amount"),
                            props.getDecimal("los.products." + p.name() + ".max-amount"),
                            Integer.parseInt(props.productDefault(p, "min-tenure-months")),
                            Integer.parseInt(props.productDefault(p, "max-tenure-months")),
                            props.getDecimal("los.products." + p.name() + ".min-monthly-income"),
                            props.getDecimal("los.products." + p.name() + ".annual-interest-rate"),
                            props.getDecimal("los.products." + p.name() + ".max-foir-percent"),
                            Boolean.parseBoolean(props.productDefault(p, "co-borrower-allowed")),
                            Integer.parseInt(props.productDefault(p, "min-age-years")),
                            Integer.parseInt(props.productDefault(p, "max-age-years")),
                            SEED_EFFECTIVE_FROM, "SYSTEM", clock.now(), "Initial defaults from los.yml"));
                }
            }
            return null;
        });
        invalidate();
    }

    /** Creates a new version of the product rules, effective immediately. */
    public ProductRules update(Product product, RulesInput in, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        validate(in);
        ProductRules saved = tx.inTransaction(t -> {
            int maxVersion = dao.lockAndGetMaxVersion(t.connection(), product);
            ProductRules before = dao.findCurrent(t.connection(), product, clock.now()).orElse(null);
            LocalDateTime now = clock.now();
            ProductRules next = new ProductRules(product, maxVersion + 1, scale2(in.minAmount()), scale2(in.maxAmount()),
                    in.minTenureMonths(), in.maxTenureMonths(), scale2(in.minMonthlyIncome()),
                    in.annualInterestRate().setScale(3, java.math.RoundingMode.UNNECESSARY),
                    in.maxFoirPercent().setScale(4, java.math.RoundingMode.UNNECESSARY), in.coBorrowerAllowed(),
                    in.minAgeYears(), in.maxAgeYears(), now, ctx.userCode(), now, in.changeReason().trim());
            dao.insert(t.connection(), next);
            audit.recordInTx(t.connection(), AuditService.CONFIG_CHANGE, ctx, "product_config/" + product,
                    "v" + maxVersion + " -> v" + next.versionNo() + " " + diff(before, next) + " | reason: " + next.changeReason(), true);
            return next;
        });
        invalidate();
        return saved;
    }

    /** Field-level differences between two versions, e.g. {"annualInterestRate": "12.000 -> 12.500"}. */
    public static Map<String, String> diff(ProductRules a, ProductRules b) {
        Map<String, String> d = new LinkedHashMap<>();
        if (a == null) {
            d.put("all", "initial version");
            return d;
        }
        put(d, "minAmount", a.minAmount(), b.minAmount());
        put(d, "maxAmount", a.maxAmount(), b.maxAmount());
        put(d, "minTenureMonths", a.minTenureMonths(), b.minTenureMonths());
        put(d, "maxTenureMonths", a.maxTenureMonths(), b.maxTenureMonths());
        put(d, "minMonthlyIncome", a.minMonthlyIncome(), b.minMonthlyIncome());
        put(d, "annualInterestRate", a.annualInterestRate(), b.annualInterestRate());
        put(d, "maxFoirPercent", a.maxFoirPercent(), b.maxFoirPercent());
        put(d, "coBorrowerAllowed", a.coBorrowerAllowed(), b.coBorrowerAllowed());
        put(d, "minAgeYears", a.minAgeYears(), b.minAgeYears());
        put(d, "maxAgeYears", a.maxAgeYears(), b.maxAgeYears());
        return d;
    }

    private static void put(Map<String, String> d, String name, Object before, Object after) {
        boolean same = before instanceof BigDecimal x && after instanceof BigDecimal y ? x.compareTo(y) == 0 : Objects.equals(before, after);
        if (!same) {
            d.put(name, before + " -> " + after);
        }
    }

    private static BigDecimal scale2(BigDecimal v) {
        return v.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    static void validate(RulesInput in) {
        Map<String, String> e = new LinkedHashMap<>();
        positiveMoney(e, "minAmount", in.minAmount());
        positiveMoney(e, "maxAmount", in.maxAmount());
        positiveMoney(e, "minMonthlyIncome", in.minMonthlyIncome());
        if (in.minAmount() != null && in.maxAmount() != null && in.minAmount().compareTo(in.maxAmount()) > 0) {
            e.put("maxAmount", "Maximum amount must be greater than or equal to the minimum amount");
        }
        if (in.minTenureMonths() == null || in.minTenureMonths() < 1 || in.minTenureMonths() > 600) {
            e.put("minTenureMonths", "Minimum tenure must be between 1 and 600 months");
        }
        if (in.maxTenureMonths() == null || in.maxTenureMonths() < 1 || in.maxTenureMonths() > 600) {
            e.put("maxTenureMonths", "Maximum tenure must be between 1 and 600 months");
        } else if (in.minTenureMonths() != null && in.minTenureMonths() > in.maxTenureMonths()) {
            e.put("maxTenureMonths", "Maximum tenure must be greater than or equal to the minimum tenure");
        }
        if (in.annualInterestRate() == null || in.annualInterestRate().signum() < 0
                || in.annualInterestRate().compareTo(BigDecimal.valueOf(60)) > 0 || in.annualInterestRate().scale() > 3) {
            e.put("annualInterestRate", "Interest rate must be between 0 and 60 with at most 3 decimals");
        }
        if (in.maxFoirPercent() == null || in.maxFoirPercent().signum() <= 0
                || in.maxFoirPercent().compareTo(BigDecimal.valueOf(100)) > 0 || in.maxFoirPercent().scale() > 4) {
            e.put("maxFoirPercent", "Maximum FOIR must be above 0 and at most 100 with at most 4 decimals");
        }
        if (in.coBorrowerAllowed() == null) {
            e.put("coBorrowerAllowed", "Specify whether a co-borrower is allowed");
        }
        if (in.minAgeYears() == null || in.minAgeYears() < 18) {
            e.put("minAgeYears", "Minimum age must be at least 18");
        }
        if (in.maxAgeYears() == null || in.maxAgeYears() > 100) {
            e.put("maxAgeYears", "Maximum age must be at most 100");
        } else if (in.minAgeYears() != null && in.minAgeYears() > in.maxAgeYears()) {
            e.put("maxAgeYears", "Maximum age must be greater than or equal to the minimum age");
        }
        if (in.changeReason() == null || in.changeReason().trim().length() < 10) {
            e.put("changeReason", "Give a reason for the change (at least 10 characters)");
        }
        if (!e.isEmpty()) {
            throw new ValidationException("The product rules are not valid", e);
        }
    }

    private static void positiveMoney(Map<String, String> e, String field, BigDecimal v) {
        if (v == null || v.signum() <= 0) {
            e.put(field, "Must be greater than zero");
        } else if (v.scale() > 2) {
            e.put(field, "At most 2 decimal places");
        } else if (v.compareTo(new BigDecimal("9999999999999.99")) > 0) {
            e.put(field, "Amount is too large");
        }
    }

    /** All products, newest version first, for the admin screen. */
    public Map<Product, List<ProductRules>> historyAll() {
        Map<Product, List<ProductRules>> m = new EnumMap<>(Product.class);
        for (Product p : Product.values()) {
            m.put(p, new ArrayList<>(history(p)));
        }
        return m;
    }
}
