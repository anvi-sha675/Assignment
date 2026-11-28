package com.sanchay.los.service;

import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.SequenceDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.KycStatus;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.utility.KycCrypto;
import com.sanchay.los.utility.PiiMasker;
import com.sanchay.los.utility.Verhoeff;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

// aadhaar is encrypted and never logged
public class CustomerService {
    public static final Pattern MOBILE = Pattern.compile("^[6-9][0-9]{9}$");
    public static final Pattern PAN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    public static final Pattern PIN = Pattern.compile("^[1-9][0-9]{5}$");
    private static final Pattern NAME = Pattern.compile("^[\\p{L}][\\p{L} .'-]{1,119}$");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PLACE = Pattern.compile("^[\\p{L}][\\p{L} .'-]{1,59}$");

    // dummy valid value, only used when an update keeps the stored aadhaar
    private static final String PLACEHOLDER_AADHAAR = "234567890124".substring(0, 11) + Verhoeff.checkDigit("23456789012");

    private final TransactionManager tx;
    private final CustomerDao customers;
    private final LoanApplicationDao applications;
    private final SequenceDao sequences;
    private final KycCrypto crypto;
    private final BusinessClock clock;
    private final AuditService audit;

    public record KycReveal(String pan, String aadhaar) {
    }

    public CustomerService(TransactionManager tx, CustomerDao customers, LoanApplicationDao applications,
                           SequenceDao sequences, KycCrypto crypto, BusinessClock clock, AuditService audit) {
        this.tx = tx;
        this.customers = customers;
        this.applications = applications;
        this.sequences = sequences;
        this.crypto = crypto;
        this.clock = clock;
        this.audit = audit;
    }

    public Customer create(CustomerInput in, RequestContext ctx) {
        Access.requireAny(ctx, Role.LOAN_OFFICER);
        Normalized n = validate(in, clock.today());
        try {
            return tx.inTransaction(t -> {
                Connection c = t.connection();
                assertUnique(c, n, null, true);
                Customer cu = new Customer();
                apply(cu, n);
                cu.setCustomerCode(String.format("C-%06d", sequences.next(c, "CUSTOMER")));
                cu.setCreatedAt(clock.now());
                cu.setCreatedBy(ctx.userCode());
                cu.setCustomerId(customers.insert(c, cu));
                return cu;
            });
        } catch (RuntimeException e) {
            throw mapDuplicate(e, n);
        }
    }

    // blank pan/aadhaar means keep the current value
    public Customer update(long customerId, CustomerInput in, int expectedVersion, RequestContext ctx) {
        Access.requireAny(ctx, Role.LOAN_OFFICER);
        Customer existing = get(customerId);
        boolean keepPan = in.pan() == null || in.pan().isBlank();
        boolean keepAadhaar = in.aadhaar() == null || in.aadhaar().isBlank();
        Normalized n = validate(new CustomerInput(in.fullName(), in.dateOfBirth(), in.mobile(), in.email(), in.addressLine1(),
                in.addressLine2(), in.city(), in.state(), in.pinCode(), keepPan ? existing.getPan() : in.pan(),
                keepAadhaar ? PLACEHOLDER_AADHAAR : in.aadhaar()), clock.today());
        try {
            return tx.inTransaction(t -> {
                Connection c = t.connection();
                Customer cu = customers.findById(c, customerId)
                        .orElseThrow(() -> new NotFoundException("Customer " + customerId + " not found"));
                assertUnique(c, n, cu.getCustomerId(), !keepAadhaar);
                byte[] enc = cu.getAadhaarEnc();
                String last4 = cu.getAadhaarLast4();
                String hash = cu.getAadhaarHash();
                apply(cu, n);
                if (keepAadhaar) {
                    cu.setAadhaarEnc(enc);
                    cu.setAadhaarLast4(last4);
                    cu.setAadhaarHash(hash);
                }
                cu.setUpdatedAt(clock.now());
                cu.setUpdatedBy(ctx.userCode());
                if (customers.update(c, cu, expectedVersion) == 0) {
                    throw new ConcurrencyException("Customer " + cu.getCustomerCode()
                            + " was changed by someone else. Reload and try again.");
                }
                cu.setVersion(expectedVersion + 1);
                return cu;
            });
        } catch (RuntimeException e) {
            throw mapDuplicate(e, n);
        }
    }

    public Customer get(long customerId) {
        return tx.read(c -> customers.findById(c, customerId))
                .orElseThrow(() -> new NotFoundException("Customer " + customerId + " not found"));
    }

    public Customer getByCode(String code) {
        return tx.read(c -> customers.findByCode(c, code.trim().toUpperCase(Locale.ROOT)))
                .orElseThrow(() -> new NotFoundException("Customer " + code + " not found"));
    }

    public PageResult<CustomerDao.CustomerSummary> search(String q, int page, int size) {
        return tx.read(c -> customers.search(c, q, Math.max(0, page), clampSize(size)));
    }

    public List<LoanApplication> applicationsOf(long customerId) {
        return tx.read(c -> applications.findByCustomer(c, customerId));
    }

    // only credit officer / auditor, always audited
    public KycReveal revealKyc(long customerId, RequestContext ctx) {
        Access.requireAny(ctx, Role.CREDIT_OFFICER, Role.AUDITOR);
        Customer cu = get(customerId);
        String aadhaar = cu.getAadhaarEnc() == null ? null : crypto.decrypt(cu.getAadhaarEnc());
        audit.record(AuditService.KYC_REVEAL, ctx, "customer/" + cu.getCustomerCode(), "Full KYC viewed", true);
        return new KycReveal(cu.getPan(), aadhaar == null ? null : aadhaar.replaceAll("(\\d{4})(?=\\d)", "$1 "));
    }

    static int clampSize(int size) {
        return size <= 0 ? 20 : Math.min(size, 200);
    }

    // validation

    private record Normalized(String fullName, LocalDate dob, String mobile, String email, String line1, String line2,
                              String city, String state, String pin, String pan, String aadhaar) {
    }

    // field -> error message using the same rules as create/update, so the console can check one field at a time
    public static Map<String, String> fieldErrors(CustomerInput in, LocalDate businessDate) {
        try {
            validate(in, businessDate);
            return Map.of();
        } catch (ValidationException e) {
            return e.fieldErrors();
        }
    }

    static Normalized validate(CustomerInput in, LocalDate businessDate) {
        Map<String, String> e = new LinkedHashMap<>();
        String name = squash(in.fullName());
        if (name == null || !NAME.matcher(name).matches()) {
            e.put("fullName", "Enter the full name (2 to 120 letters; spaces, dot, apostrophe and hyphen allowed)");
        }
        LocalDate dob = in.dateOfBirth();
        if (dob == null) {
            e.put("dateOfBirth", "Date of birth is required");
        } else if (!dob.isBefore(businessDate)) {
            e.put("dateOfBirth", "Date of birth must be before the business date (" + businessDate + "); future dates and today are not allowed");
        } else if (dob.isBefore(businessDate.minusYears(120))) {
            e.put("dateOfBirth", "Date of birth is more than 120 years ago");
        }
        String mobile = in.mobile() == null ? null : in.mobile().trim();
        if (mobile == null || !MOBILE.matcher(mobile).matches()) {
            e.put("mobile", "Mobile must be exactly 10 digits and start with 6, 7, 8 or 9");
        }
        String email = blankToNull(in.email());
        if (email != null && (email.length() > 160 || !EMAIL.matcher(email).matches())) {
            e.put("email", "Enter a valid email address or leave it empty");
        }
        String line1 = squash(in.addressLine1());
        if (line1 == null || line1.length() < 3 || line1.length() > 150) {
            e.put("addressLine1", "Address line 1 is required (3 to 150 characters)");
        }
        String line2 = squash(in.addressLine2());
        if (line2 != null && line2.length() > 150) {
            e.put("addressLine2", "Address line 2 can be at most 150 characters");
        }
        String city = squash(in.city());
        if (city == null || !PLACE.matcher(city).matches()) {
            e.put("city", "City is required (letters only)");
        }
        String state = squash(in.state());
        if (state == null || !PLACE.matcher(state).matches()) {
            e.put("state", "State is required (letters only)");
        }
        String pin = in.pinCode() == null ? null : in.pinCode().trim();
        if (pin == null || !PIN.matcher(pin).matches()) {
            e.put("pinCode", "PIN code must be 6 digits and cannot start with 0");
        }
        String pan = in.pan() == null ? null : in.pan().trim().toUpperCase(Locale.ROOT);
        if (pan == null || !PAN.matcher(pan).matches()) {
            e.put("pan", "PAN must look like ABCDE1234F (5 letters, 4 digits, 1 letter)");
        }
        String aadhaar = in.aadhaar() == null ? null : in.aadhaar().replaceAll("[\\s-]", "");
        if (aadhaar == null || !aadhaar.matches("^[0-9]{12}$")) {
            e.put("aadhaar", "Aadhaar must be exactly 12 digits");
        } else if (!Verhoeff.isValidAadhaar(aadhaar)) {
            e.put("aadhaar", "This is not a valid Aadhaar number (it cannot start with 0 or 1, and the check digit must match)");
        }
        if (!e.isEmpty()) {
            throw new ValidationException("Please correct the highlighted customer details", e);
        }
        return new Normalized(name, dob, mobile, email, line1, line2, city, state, pin, pan, aadhaar);
    }

    private void apply(Customer cu, Normalized n) {
        cu.setFullName(n.fullName());
        cu.setDateOfBirth(n.dob());
        cu.setMobile(n.mobile());
        cu.setEmail(n.email());
        cu.setAddressLine1(n.line1());
        cu.setAddressLine2(n.line2());
        cu.setCity(n.city());
        cu.setState(n.state());
        cu.setPinCode(n.pin());
        cu.setPan(n.pan());
        cu.setAadhaarLast4(n.aadhaar().substring(8));
        cu.setAadhaarEnc(crypto.encrypt(n.aadhaar()));
        cu.setAadhaarHash(crypto.fingerprint(n.aadhaar()));
        cu.setKycStatus(n.pan() != null && n.aadhaar() != null ? KycStatus.VERIFIED : KycStatus.PENDING);
    }

    // friendly duplicate checks, db unique keys are the fallback
    private void assertUnique(Connection c, Normalized n, Long selfId, boolean checkAadhaar) throws SQLException {
        Optional<Customer> byMobile = customers.findByMobile(c, n.mobile());
        if (byMobile.isPresent() && byMobile.get().getCustomerId() != (selfId == null ? -1L : selfId)) {
            throw duplicateMobile(c, byMobile.get());
        }
        Optional<Customer> byPan = customers.findByPan(c, n.pan());
        if (byPan.isPresent() && byPan.get().getCustomerId() != (selfId == null ? -1L : selfId)) {
            Customer o = byPan.get();
            throw new DuplicateResourceException("DUPLICATE_PAN", "PAN " + PiiMasker.pan(n.pan())
                    + " already belongs to customer " + o.getCustomerCode() + " (" + o.getFullName() + ")",
                    Map.of("field", "pan", "customerId", o.getCustomerId(), "customerCode", o.getCustomerCode(),
                            "customerName", o.getFullName()));
        }
        Optional<Customer> byAadhaar = checkAadhaar ? customers.findByAadhaarHash(c, crypto.fingerprint(n.aadhaar())) : Optional.empty();
        if (byAadhaar.isPresent() && byAadhaar.get().getCustomerId() != (selfId == null ? -1L : selfId)) {
            Customer o = byAadhaar.get();
            throw new DuplicateResourceException("DUPLICATE_AADHAAR", "Aadhaar "
                    + PiiMasker.aadhaarFromLast4(n.aadhaar().substring(8)) + " already belongs to customer "
                    + o.getCustomerCode() + " (" + o.getFullName() + ")",
                    Map.of("field", "aadhaar", "customerId", o.getCustomerId(), "customerCode", o.getCustomerCode(),
                            "customerName", o.getFullName()));
        }
    }

    private DuplicateResourceException duplicateMobile(Connection c, Customer owner) throws SQLException {
        List<LoanApplication> active = applications.findActiveByCustomer(c, owner.getCustomerId());
        StringBuilder msg = new StringBuilder("Mobile ").append(PiiMasker.mobile(owner.getMobile()))
                .append(" already belongs to customer ").append(owner.getCustomerCode())
                .append(" (").append(owner.getFullName()).append(")");
        List<Map<String, Object>> apps = new ArrayList<>();
        if (active.isEmpty()) {
            msg.append(", who has no active application. Use the existing customer record instead.");
        } else {
            msg.append(", who has an active ");
            for (int i = 0; i < active.size(); i++) {
                LoanApplication a = active.get(i);
                if (i > 0) {
                    msg.append(" and an active ");
                }
                msg.append(a.getProduct()).append(" application ").append(a.getApplicationNumber())
                        .append(" (").append(a.getStatus().label()).append(")");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("applicationId", a.getApplicationId());
                m.put("applicationNumber", a.getApplicationNumber());
                m.put("product", a.getProduct().name());
                m.put("status", a.getStatus().name());
                apps.add(m);
            }
            msg.append('.');
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", "mobile");
        details.put("customerId", owner.getCustomerId());
        details.put("customerCode", owner.getCustomerCode());
        details.put("customerName", owner.getFullName());
        details.put("maskedMobile", PiiMasker.mobile(owner.getMobile()));
        details.put("activeApplications", apps);
        return new DuplicateResourceException("DUPLICATE_MOBILE", msg.toString(), details);
    }

    // concurrent insert hit a unique key
    private RuntimeException mapDuplicate(RuntimeException e, Normalized n) {
        if (e instanceof DuplicateResourceException || !Jdbc.isDuplicateKey(e)) {
            return e;
        }
        String key = Jdbc.violatedKey(e);
        return switch (key) {
            case "uk_customer_mobile" -> tx.read(c -> customers.findByMobile(c, n.mobile()).map(o -> {
                try {
                    return (RuntimeException) duplicateMobile(c, o);
                } catch (SQLException ex) {
                    return new DuplicateResourceException("DUPLICATE_MOBILE", "Mobile already registered");
                }
            }).orElse(new DuplicateResourceException("DUPLICATE_MOBILE", "Mobile already registered")));
            case "uk_customer_pan" -> new DuplicateResourceException("DUPLICATE_PAN", "PAN already registered to another customer");
            case "uk_customer_aadhaar" -> new DuplicateResourceException("DUPLICATE_AADHAAR", "Aadhaar already registered to another customer");
            default -> new DuplicateResourceException("DUPLICATE", "A unique value already exists (" + key + ")");
        };
    }

    private static String squash(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
