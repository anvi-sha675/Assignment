package com.sanchay.los.dao;

import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Versioned lending rules. The current version is the highest version_no already effective. */
public class ProductConfigDao {
    private static final RowMapper<ProductRules> MAPPER = rs -> new ProductRules(
            Product.valueOf(rs.getString("product")), rs.getInt("version_no"),
            rs.getBigDecimal("min_amount"), rs.getBigDecimal("max_amount"),
            rs.getInt("min_tenure_months"), rs.getInt("max_tenure_months"),
            rs.getBigDecimal("min_monthly_income"), rs.getBigDecimal("annual_interest_rate"),
            rs.getBigDecimal("max_foir_percent"), rs.getBoolean("co_borrower_allowed"),
            rs.getInt("min_age_years"), rs.getInt("max_age_years"),
            Jdbc.localDateTime(rs, "effective_from"), rs.getString("changed_by"),
            Jdbc.localDateTime(rs, "changed_at"), rs.getString("change_reason"));

    public Optional<ProductRules> findCurrent(Connection c, Product product, LocalDateTime asOf) throws SQLException {
        return Jdbc.queryOne(c, """
                SELECT * FROM product_config
                WHERE product = ? AND effective_from <= ?
                ORDER BY version_no DESC LIMIT 1
                """, MAPPER, product, asOf);
    }

    public List<ProductRules> findHistory(Connection c, Product product) throws SQLException {
        return Jdbc.query(c, "SELECT * FROM product_config WHERE product = ? ORDER BY version_no DESC", MAPPER, product);
    }

    public long countAll(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM product_config");
    }

    /** Locks the product rows so two admins cannot create the same version number. */
    public int lockAndGetMaxVersion(Connection c, Product product) throws SQLException {
        return Jdbc.queryOne(c, "SELECT COALESCE(MAX(version_no), 0) FROM product_config WHERE product = ? FOR UPDATE",
                rs -> rs.getInt(1), product).orElse(0);
    }

    public void insert(Connection c, ProductRules r) throws SQLException {
        Jdbc.update(c, """
                INSERT INTO product_config (product, version_no, min_amount, max_amount, min_tenure_months, max_tenure_months,
                                            min_monthly_income, annual_interest_rate, max_foir_percent, co_borrower_allowed,
                                            min_age_years, max_age_years, effective_from, changed_by, changed_at, change_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, r.product(), r.versionNo(), r.minAmount(), r.maxAmount(), r.minTenureMonths(), r.maxTenureMonths(),
                r.minMonthlyIncome(), r.annualInterestRate(), r.maxFoirPercent(), r.coBorrowerAllowed(),
                r.minAgeYears(), r.maxAgeYears(), r.effectiveFrom(), r.changedBy(), r.changedAt(), r.changeReason());
    }
}
