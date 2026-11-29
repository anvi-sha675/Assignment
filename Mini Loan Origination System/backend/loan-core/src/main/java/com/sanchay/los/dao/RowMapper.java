package com.sanchay.los.dao;

import java.sql.ResultSet;
import java.sql.SQLException;

/** Maps the current ResultSet row to an object (our own interface, no Spring JdbcTemplate). */
@FunctionalInterface
public interface RowMapper<T> {
    T map(ResultSet rs) throws SQLException;
}
