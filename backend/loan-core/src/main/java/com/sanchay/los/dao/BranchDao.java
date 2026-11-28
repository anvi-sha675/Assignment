package com.sanchay.los.dao;

import com.sanchay.los.model.Branch;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class BranchDao {
    private static final RowMapper<Branch> MAPPER = rs -> new Branch(rs.getString("branch_code"),
            rs.getString("branch_name"), rs.getString("city"), rs.getString("state"), rs.getBoolean("active"));

    public List<Branch> findAll(Connection c) throws SQLException {
        return Jdbc.query(c, "SELECT branch_code, branch_name, city, state, active FROM branch ORDER BY branch_code", MAPPER);
    }

    public Optional<Branch> find(Connection c, String code) throws SQLException {
        return Jdbc.queryOne(c, "SELECT branch_code, branch_name, city, state, active FROM branch WHERE branch_code = ?",
                MAPPER, code);
    }
}
