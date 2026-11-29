package com.sanchay.los.dao;

import com.sanchay.los.model.Customer;
import com.sanchay.los.model.KycStatus;
import com.sanchay.los.model.PageResult;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class CustomerDao {
    static final RowMapper<Customer> MAPPER = rs -> {
        Customer c = new Customer();
        c.setCustomerId(rs.getLong("customer_id"));
        c.setCustomerCode(rs.getString("customer_code"));
        c.setFullName(rs.getString("full_name"));
        c.setDateOfBirth(Jdbc.localDate(rs, "date_of_birth"));
        c.setMobile(rs.getString("mobile"));
        c.setEmail(rs.getString("email"));
        c.setAddressLine1(rs.getString("address_line1"));
        c.setAddressLine2(rs.getString("address_line2"));
        c.setCity(rs.getString("city"));
        c.setState(rs.getString("state"));
        c.setPinCode(rs.getString("pin_code"));
        c.setPan(rs.getString("pan"));
        c.setAadhaarLast4(rs.getString("aadhaar_last4"));
        c.setAadhaarEnc(rs.getBytes("aadhaar_enc"));
        c.setAadhaarHash(rs.getString("aadhaar_hash"));
        c.setKycStatus(KycStatus.valueOf(rs.getString("kyc_status")));
        c.setCreatedAt(Jdbc.localDateTime(rs, "created_at"));
        c.setCreatedBy(rs.getString("created_by"));
        c.setUpdatedAt(Jdbc.localDateTime(rs, "updated_at"));
        c.setUpdatedBy(rs.getString("updated_by"));
        c.setVersion(rs.getInt("version"));
        return c;
    };

    /** Customer list row with aggregate counts (one query, no N+1). */
    public record CustomerSummary(Customer customer, int activeApplications, int totalApplications,
                                  BigDecimal disbursedTotal) {
    }

    public long insert(Connection c, Customer cu) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO customer (customer_code, full_name, date_of_birth, mobile, email, address_line1, address_line2,
                                      city, state, pin_code, pan, aadhaar_last4, aadhaar_enc, aadhaar_hash, kyc_status,
                                      created_at, created_by, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
                """, cu.getCustomerCode(), cu.getFullName(), cu.getDateOfBirth(), cu.getMobile(), cu.getEmail(),
                cu.getAddressLine1(), cu.getAddressLine2(), cu.getCity(), cu.getState(), cu.getPinCode(), cu.getPan(),
                cu.getAadhaarLast4(), cu.getAadhaarEnc(), cu.getAadhaarHash(), cu.getKycStatus(),
                cu.getCreatedAt(), cu.getCreatedBy());
    }

    /** Optimistic update; returns 0 when the version no longer matches. */
    public int update(Connection c, Customer cu, int expectedVersion) throws SQLException {
        return Jdbc.update(c, """
                UPDATE customer SET full_name = ?, date_of_birth = ?, mobile = ?, email = ?, address_line1 = ?,
                                    address_line2 = ?, city = ?, state = ?, pin_code = ?, pan = ?, aadhaar_last4 = ?,
                                    aadhaar_enc = ?, aadhaar_hash = ?, kyc_status = ?, updated_at = ?, updated_by = ?,
                                    version = version + 1
                WHERE customer_id = ? AND version = ?
                """, cu.getFullName(), cu.getDateOfBirth(), cu.getMobile(), cu.getEmail(), cu.getAddressLine1(),
                cu.getAddressLine2(), cu.getCity(), cu.getState(), cu.getPinCode(), cu.getPan(), cu.getAadhaarLast4(),
                cu.getAadhaarEnc(), cu.getAadhaarHash(), cu.getKycStatus(), cu.getUpdatedAt(), cu.getUpdatedBy(),
                cu.getCustomerId(), expectedVersion);
    }

    public Optional<Customer> findById(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM customer WHERE customer_id = ?", MAPPER, id);
    }

    public Optional<Customer> findByCode(Connection c, String code) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM customer WHERE customer_code = ?", MAPPER, code);
    }

    public Optional<Customer> findByMobile(Connection c, String mobile) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM customer WHERE mobile = ?", MAPPER, mobile);
    }

    public Optional<Customer> findByPan(Connection c, String pan) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM customer WHERE pan = ?", MAPPER, pan);
    }

    public Optional<Customer> findByAadhaarHash(Connection c, String hash) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM customer WHERE aadhaar_hash = ?", MAPPER, hash);
    }

    /**
     * Search by customer code / id, partial case-insensitive name, or mobile. An empty query lists all.
     * The name column uses a case-insensitive collation (utf8mb4_0900_ai_ci), so LIKE is case-insensitive.
     */
    public PageResult<CustomerSummary> search(Connection c, String q, int page, int size) throws SQLException {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            String term = q.trim();
            where.append(" AND (cu.customer_code = ? OR cu.mobile LIKE ? OR cu.full_name LIKE ? OR CAST(cu.customer_id AS CHAR) = ?)");
            params.add(term.toUpperCase());
            params.add(escapeLike(term) + "%");
            params.add("%" + escapeLike(term) + "%");
            params.add(term);
        }
        long total = Jdbc.count(c, "SELECT COUNT(*) FROM customer cu" + where, params.toArray());
        List<Object> p = new ArrayList<>(params);
        p.add(size);
        p.add(page * size);
        List<CustomerSummary> rows = Jdbc.query(c, """
                SELECT cu.*,
                       (SELECT COUNT(*) FROM loan_application la
                         WHERE la.customer_id = cu.customer_id AND la.status IN ('DRAFT','UNDER_REVIEW','APPROVED')) AS active_apps,
                       (SELECT COUNT(*) FROM loan_application la WHERE la.customer_id = cu.customer_id) AS total_apps,
                       (SELECT COALESCE(SUM(d.amount), 0) FROM disbursement d
                          JOIN loan_application la ON la.application_id = d.application_id
                         WHERE la.customer_id = cu.customer_id) AS disbursed_total
                FROM customer cu""" + where + " ORDER BY cu.customer_id DESC LIMIT ? OFFSET ?",
                rs -> new CustomerSummary(MAPPER.map(rs), rs.getInt("active_apps"), rs.getInt("total_apps"),
                        rs.getBigDecimal("disbursed_total")), p.toArray());
        return new PageResult<>(rows, total, page, size);
    }

    public long count(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM customer");
    }

    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
