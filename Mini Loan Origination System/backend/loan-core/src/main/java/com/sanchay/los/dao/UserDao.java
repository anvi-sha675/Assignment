package com.sanchay.los.dao;

import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.Role;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** app_user + app_user_role. */
public class UserDao {

    private record UserRow(long id, String code, String name, String hash, String branch, boolean active, boolean mustChange,
                           int failed, LocalDateTime lockedUntil, LocalDateTime lastLogin, int version) {
    }

    private static final RowMapper<UserRow> ROW = rs -> new UserRow(rs.getLong("user_id"), rs.getString("user_code"),
            rs.getString("full_name"), rs.getString("password_hash"), rs.getString("branch_code"), rs.getBoolean("active"),
            rs.getBoolean("must_change_password"), rs.getInt("failed_attempts"), Jdbc.localDateTime(rs, "locked_until"),
            Jdbc.localDateTime(rs, "last_login_at"), rs.getInt("version"));

    public Optional<AppUser> findByCode(Connection c, String userCode) throws SQLException {
        Optional<UserRow> row = Jdbc.queryOne(c, "SELECT * FROM app_user WHERE user_code = ?", ROW, userCode);
        if (row.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toUser(row.get(), rolesOf(c, row.get().id())));
    }

    public List<AppUser> findAll(Connection c) throws SQLException {
        List<UserRow> rows = Jdbc.query(c, "SELECT * FROM app_user ORDER BY user_code", ROW);
        Map<Long, Set<Role>> roles = new LinkedHashMap<>();
        for (var r : Jdbc.query(c, "SELECT user_id, role FROM app_user_role",
                rs -> Map.entry(rs.getLong(1), Role.valueOf(rs.getString(2))))) {
            roles.computeIfAbsent(r.getKey(), k -> EnumSet.noneOf(Role.class)).add(r.getValue());
        }
        List<AppUser> out = new ArrayList<>();
        for (UserRow r : rows) {
            out.add(toUser(r, roles.getOrDefault(r.id(), Set.of())));
        }
        return out;
    }

    public long count(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM app_user");
    }

    public long insert(Connection c, String code, String name, String hash, String branch, boolean mustChange,
                       LocalDateTime at, String createdBy) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO app_user (user_code, full_name, password_hash, branch_code, active, must_change_password,
                                      failed_attempts, created_at, created_by, password_changed_at)
                VALUES (?, ?, ?, ?, TRUE, ?, 0, ?, ?, ?)
                """, code, name, hash, branch, mustChange, at, createdBy, at);
    }

    public void replaceRoles(Connection c, long userId, Set<Role> roles) throws SQLException {
        Jdbc.update(c, "DELETE FROM app_user_role WHERE user_id = ?", userId);
        for (Role r : roles) {
            Jdbc.update(c, "INSERT INTO app_user_role (user_id, role) VALUES (?, ?)", userId, r);
        }
    }

    public int updateProfile(Connection c, long userId, String name, String branch, boolean active, int expectedVersion)
            throws SQLException {
        return Jdbc.update(c, """
                UPDATE app_user SET full_name = ?, branch_code = ?, active = ?, version = version + 1
                WHERE user_id = ? AND version = ?
                """, name, branch, active, userId, expectedVersion);
    }

    /**
     * Counts one failed sign-in atomically (safe against parallel guessing) and locks the account when the
     * count reaches {@code maxFailed}. An expired lock starts a fresh count. MySQL evaluates single-table
     * UPDATE assignments left to right, so {@code locked_until} sees the incremented count.
     *
     * @return the failed-attempt count after this failure
     */
    public int recordFailedLogin(Connection c, long userId, LocalDateTime now, int maxFailed, LocalDateTime lockUntil)
            throws SQLException {
        Jdbc.update(c, """
                UPDATE app_user
                SET failed_attempts = IF(locked_until IS NOT NULL AND locked_until <= ?, 1, failed_attempts + 1),
                    locked_until    = IF(failed_attempts >= ?, ?, NULL)
                WHERE user_id = ?
                """, now, maxFailed, lockUntil, userId);
        return Jdbc.queryOne(c, "SELECT failed_attempts FROM app_user WHERE user_id = ?", rs -> rs.getInt(1), userId)
                .orElse(0);
    }

    /**
     * Records a successful sign-in, unless the account was locked or disabled in the meantime (a parallel
     * request may have locked it after this one read the row). The row lock makes check and update atomic.
     *
     * @return true if the sign-in was recorded
     */
    public boolean recordSuccessfulLogin(Connection c, long userId, LocalDateTime at) throws SQLException {
        boolean allowed = Jdbc.queryOne(c, "SELECT active, locked_until FROM app_user WHERE user_id = ? FOR UPDATE",
                rs -> {
                    LocalDateTime locked = Jdbc.localDateTime(rs, "locked_until");
                    return rs.getBoolean("active") && (locked == null || !locked.isAfter(at));
                }, userId).orElse(false);
        if (!allowed) {
            return false;
        }
        Jdbc.update(c, "UPDATE app_user SET failed_attempts = 0, locked_until = NULL, last_login_at = ? WHERE user_id = ?",
                at, userId);
        return true;
    }

    public void updatePassword(Connection c, long userId, String hash, boolean mustChange, LocalDateTime at) throws SQLException {
        Jdbc.update(c, """
                UPDATE app_user SET password_hash = ?, must_change_password = ?, password_changed_at = ?,
                                    failed_attempts = 0, locked_until = NULL, version = version + 1
                WHERE user_id = ?
                """, hash, mustChange, at, userId);
    }

    private Set<Role> rolesOf(Connection c, long userId) throws SQLException {
        EnumSet<Role> set = EnumSet.noneOf(Role.class);
        set.addAll(Jdbc.query(c, "SELECT role FROM app_user_role WHERE user_id = ?", rs -> Role.valueOf(rs.getString(1)), userId));
        return set;
    }

    private static AppUser toUser(UserRow r, Set<Role> roles) {
        return new AppUser(r.id(), r.code(), r.name(), r.hash(), r.branch(), r.active(), r.mustChange(), r.failed(),
                r.lockedUntil(), r.lastLogin(), roles, r.version());
    }
}
