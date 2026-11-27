package com.sanchay.los.dao;

import com.sanchay.los.model.exception.DataAccessException;
import com.sanchay.los.model.exception.LosException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

// manual transactions: commit on success, rollback on error
// hooks run after commit/rollback (used for file moves)
public final class TransactionManager {
    private static final Logger log = LoggerFactory.getLogger(TransactionManager.class);

    private final DataSource dataSource;

    public TransactionManager(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public DataSource dataSource() {
        return dataSource;
    }

    @FunctionalInterface
    public interface TxWork<T> {
        T execute(Tx tx) throws Exception;
    }

    @FunctionalInterface
    public interface ReadWork<T> {
        T execute(Connection connection) throws Exception;
    }

    public static final class Tx {
        private final Connection connection;
        private final List<Runnable> afterCommit = new ArrayList<>();
        private final List<Runnable> afterRollback = new ArrayList<>();

        Tx(Connection connection) {
            this.connection = connection;
        }

        public Connection connection() {
            return connection;
        }

        public void afterCommit(Runnable r) {
            afterCommit.add(r);
        }

        public void afterRollback(Runnable r) {
            afterRollback.add(r);
        }
    }

    public <T> T inTransaction(TxWork<T> work) {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            Tx tx = new Tx(c);
            T result;
            try {
                result = work.execute(tx);
                c.commit();
            } catch (Throwable e) {
                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                runHooks(tx.afterRollback);
                throw translate(e);
            } finally {
                c.setAutoCommit(true);
            }
            runHooks(tx.afterCommit);
            return result;
        } catch (SQLException e) {
            throw new DataAccessException("Database connection failure: " + e.getMessage(), e);
        }
    }

    public void run(TxWork<?> work) {
        inTransaction(work);
    }

    // read only, auto commit
    public <T> T read(ReadWork<T> work) {
        try (Connection c = dataSource.getConnection()) {
            return work.execute(c);
        } catch (Throwable e) {
            throw translate(e);
        }
    }

    private static void runHooks(List<Runnable> hooks) {
        for (Runnable r : hooks) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.error("Transaction hook failed", e);
            }
        }
    }

    private static RuntimeException translate(Throwable e) {
        if (e instanceof LosException le) {
            return le;
        }
        if (e instanceof SQLException se) {
            return new DataAccessException("Database error: " + se.getMessage(), se);
        }
        if (e instanceof RuntimeException re) {
            return re;
        }
        if (e instanceof Error err) {
            throw err;
        }
        return new DataAccessException("Unexpected failure: " + e.getMessage(), e);
    }
}
