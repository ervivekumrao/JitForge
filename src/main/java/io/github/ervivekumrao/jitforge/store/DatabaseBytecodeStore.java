/*
 * JitForge - Enterprise Runtime Bytecode & JIT Compilation Engine
 *
 * Copyright (c) 2024-2026 Vivek Umrao
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.ervivekumrao.jitforge.store;

import org.h2.jdbcx.JdbcDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Persists and resolves compiled class bytecodes in an external SQL database
 * (e.g. PostgreSQL, MySQL, MariaDB, Oracle, H2) with concurrency-safe upserts.
 *
 * @author Vivek Umrao
 */
@SuppressWarnings({"SqlNoDataSourceInspection", "SqlDialectInspection"})
public class DatabaseBytecodeStore implements BytecodeStore, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBytecodeStore.class);
    private static final String TABLE_NAME = "compiled_classes";
    public static final int DEFAULT_MAX_POOL_SIZE = 20;

    private final DataSource dataSource;

    public DatabaseBytecodeStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        initSchema();
    }

    public DatabaseBytecodeStore(String jdbcUrl, String user, String password) {
        this(jdbcUrl, user, password, DEFAULT_MAX_POOL_SIZE);
    }

    public DatabaseBytecodeStore(String jdbcUrl, String user, String password, int maxPoolSize) {
        this.dataSource = createDataSource(jdbcUrl, user, password, maxPoolSize);
        initSchema();
    }

    private static DataSource createDataSource(String jdbcUrl, String user, String password, int maxPoolSize) {
        if (jdbcUrl == null) {
            throw new IllegalArgumentException("jdbcUrl must not be null");
        }
        int poolSize = maxPoolSize > 0 ? maxPoolSize : DEFAULT_MAX_POOL_SIZE;
        if (jdbcUrl.startsWith("jdbc:h2:")) {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL(jdbcUrl);
            if (user != null) ds.setUser(user);
            if (password != null) ds.setPassword(password);
            return ds;
        } else if (jdbcUrl.startsWith("jdbc:postgresql:")) {
            org.postgresql.ds.PGSimpleDataSource ds = new org.postgresql.ds.PGSimpleDataSource();
            ds.setUrl(jdbcUrl);
            if (user != null) ds.setUser(user);
            if (password != null) ds.setPassword(password);
            return new BoundedConnectionPoolDataSource(ds, poolSize);
        } else {
            return new BoundedConnectionPoolDataSource(new GenericDriverManagerDataSource(jdbcUrl, user, password), poolSize);
        }
    }

    /**
     * Creates an in-memory SQL database store using H2 for local testing and lightweight usage.
     */
    public static DatabaseBytecodeStore h2InMemory(String dbName) {
        String url = "jdbc:h2:mem:" + (dbName != null ? dbName : "bytecode_db") + ";DB_CLOSE_DELAY=-1";
        return new DatabaseBytecodeStore(url, "sa", "");
    }

    private void initSchema() {
        try (Connection conn = dataSource.getConnection()) {
            String dbProduct = conn.getMetaData().getDatabaseProductName().toLowerCase();
            String binaryType = dbProduct.contains("postgres") ? "BYTEA" : "BLOB";
            String sql = "CREATE TABLE IF NOT EXISTS compiled_classes (" +
                    "class_name VARCHAR(255) PRIMARY KEY, " +
                    "package_name VARCHAR(255) NOT NULL, " +
                    "bytecode " + binaryType + " NOT NULL, " +
                    "updated_at TIMESTAMP NOT NULL" +
                    ")";
            try (Statement stmt = conn.createStatement()) {
                stmt.execute(sql);
                log.info("Database bytecode table '{}' initialized on dialect [{}]", TABLE_NAME, dbProduct);
            }
        } catch (SQLException e) {
            log.error("Failed to initialize database schema for bytecode store", e);
            throw new RuntimeException("Database initialization failure", e);
        }
    }

    @Override
    public String getStorageType() {
        return "DATABASE";
    }

    @Override
    public void save(String className, byte[] bytecode) {
        if (className == null || bytecode == null) {
            return;
        }

        String packageName = className.contains(".") ? className.substring(0, className.lastIndexOf('.')) : "";
        Timestamp now = Timestamp.from(Instant.now());

        String updateSql = "UPDATE compiled_classes SET package_name = ?, bytecode = ?, updated_at = ? WHERE class_name = ?";
        String insertSql = "INSERT INTO compiled_classes (class_name, package_name, bytecode, updated_at) VALUES (?, ?, ?, ?)";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updatedRows;
                try (PreparedStatement updateStmt = conn.prepareStatement(updateSql)) {
                    updateStmt.setString(1, packageName);
                    updateStmt.setBytes(2, bytecode);
                    updateStmt.setTimestamp(3, now);
                    updateStmt.setString(4, className);
                    updatedRows = updateStmt.executeUpdate();
                }

                if (updatedRows == 0) {
                    try (PreparedStatement insertStmt = conn.prepareStatement(insertSql)) {
                        insertStmt.setString(1, className);
                        insertStmt.setString(2, packageName);
                        insertStmt.setBytes(3, bytecode);
                        insertStmt.setTimestamp(4, now);
                        insertStmt.executeUpdate();
                    } catch (SQLException dupEx) {
                        // Concurrency race: another thread inserted between update and insert
                        try (PreparedStatement updateRetry = conn.prepareStatement(updateSql)) {
                            updateRetry.setString(1, packageName);
                            updateRetry.setBytes(2, bytecode);
                            updateRetry.setTimestamp(3, now);
                            updateRetry.setString(4, className);
                            updateRetry.executeUpdate();
                        }
                    }
                }
                conn.commit();
                log.debug("Saved bytecode for class {} into external database", className);
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            log.error("Failed saving bytecode to database for class {}", className, e);
            throw new RuntimeException("Database error saving " + className, e);
        }
    }

    @Override
    public Optional<byte[]> load(String className) {
        if (className == null) {
            return Optional.empty();
        }

        String sql = "SELECT bytecode FROM compiled_classes WHERE class_name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, className);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    byte[] bytes = rs.getBytes("bytecode");
                    if (bytes != null) {
                        return Optional.of(bytes);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed retrieving bytecode from database for {}: {}", className, e.getMessage());
        }

        return Optional.empty();
    }

    @Override
    public boolean contains(String className) {
        if (className == null) {
            return false;
        }

        String sql = "SELECT 1 FROM compiled_classes WHERE class_name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, className);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    @Override
    public Map<String, byte[]> loadPackage(String packageName, boolean recurse) {
        String sql;
        String param;
        String escaped = (packageName != null ? packageName : "")
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");

        if (recurse) {
            sql = "SELECT class_name, bytecode FROM compiled_classes WHERE package_name = ? OR package_name LIKE ? ESCAPE '!'";
            param = packageName == null || packageName.isEmpty() ? "%" : escaped + ".%";
        } else {
            sql = "SELECT class_name, bytecode FROM compiled_classes WHERE package_name = ?";
            param = packageName != null ? packageName : "";
        }

        Map<String, byte[]> result = new HashMap<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, packageName != null ? packageName : "");
            if (recurse) {
                stmt.setString(2, param);
            }
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String className = rs.getString("class_name");
                    byte[] bytes = rs.getBytes("bytecode");
                    if (bytes != null) {
                        result.put(className, bytes);
                    }
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Failed retrieving package {} from database: {}", packageName, e.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public void clear() {
        String sql = "DELETE FROM compiled_classes";
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        } catch (SQLException e) {
            log.warn("Failed clearing database bytecode table: {}", e.getMessage());
        }
    }

    @Override
    public int size() {
        String sql = "SELECT COUNT(*) FROM compiled_classes";
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getInt(1);
            }
        } catch (Exception e) {
            log.warn("Failed querying database bytecode table size: {}", e.getMessage());
        }
        return 0;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    @Override
    public void close() {
        if (dataSource instanceof AutoCloseable ac) {
            try {
                ac.close();
            } catch (Exception e) {
                log.warn("Error closing database dataSource: {}", e.getMessage());
            }
        }
    }

    public static class BoundedConnectionPoolDataSource implements DataSource, AutoCloseable {
        private final DataSource delegate;
        private final int maxPoolSize;
        private final java.util.concurrent.BlockingQueue<Connection> pool;
        private final java.util.concurrent.atomic.AtomicInteger activeCount = new java.util.concurrent.atomic.AtomicInteger(0);
        private volatile boolean closed = false;

        public BoundedConnectionPoolDataSource(DataSource delegate, int maxPoolSize) {
            this.delegate = Objects.requireNonNull(delegate, "delegate DataSource must not be null");
            this.maxPoolSize = Math.max(1, maxPoolSize);
            this.pool = new java.util.concurrent.ArrayBlockingQueue<>(this.maxPoolSize);
        }

        public int getMaxPoolSize() {
            return maxPoolSize;
        }

        public int getActiveCount() {
            return activeCount.get();
        }

        public int getIdleCount() {
            return pool.size();
        }

        @Override
        public Connection getConnection() throws SQLException {
            if (closed) {
                throw new SQLException("Connection pool is closed.");
            }
            Connection conn = pool.poll();
            if (conn != null) {
                try {
                    if (!conn.isClosed() && conn.isValid(2)) {
                        return wrap(conn);
                    }
                } catch (SQLException ignored) {
                }
                activeCount.decrementAndGet();
            }

            if (activeCount.incrementAndGet() <= maxPoolSize) {
                try {
                    Connection raw = delegate.getConnection();
                    return wrap(raw);
                } catch (SQLException e) {
                    activeCount.decrementAndGet();
                    throw e;
                }
            } else {
                activeCount.decrementAndGet();
                try {
                    Connection borrowed = pool.poll(15, java.util.concurrent.TimeUnit.SECONDS);
                    if (borrowed != null && !borrowed.isClosed() && borrowed.isValid(2)) {
                        return wrap(borrowed);
                    }
                    throw new SQLException("Connection pool exhausted (max " + maxPoolSize + " connections).");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("Interrupted waiting for available database connection", e);
                }
            }
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return getConnection();
        }

        private Connection wrap(Connection raw) {
            return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        String mName = method.getName();
                        if ("close".equals(mName)) {
                            if (!closed && !raw.isClosed()) {
                                try {
                                    if (raw.isValid(2) && pool.offer(raw)) {
                                        return null;
                                    }
                                } catch (SQLException ignored) {
                                }
                            }
                            activeCount.decrementAndGet();
                            raw.close();
                            return null;
                        } else if ("isClosed".equals(mName)) {
                            return raw.isClosed();
                        }
                        return method.invoke(raw, args);
                    }
            );
        }

        @Override
        public void close() {
            closed = true;
            Connection c;
            while ((c = pool.poll()) != null) {
                try {
                    c.close();
                } catch (SQLException ignored) {
                }
            }
        }

        @Override public PrintWriter getLogWriter() throws SQLException { return delegate.getLogWriter(); }
        @Override public void setLogWriter(PrintWriter out) throws SQLException { delegate.setLogWriter(out); }
        @Override public void setLoginTimeout(int seconds) throws SQLException { delegate.setLoginTimeout(seconds); }
        @Override public int getLoginTimeout() throws SQLException { return delegate.getLoginTimeout(); }
        @Override public java.util.logging.Logger getParentLogger() throws SQLFeatureNotSupportedException { return delegate.getParentLogger(); }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException { return delegate.unwrap(iface); }
        @Override public boolean isWrapperFor(Class<?> iface) throws SQLException { return delegate.isWrapperFor(iface); }
    }

    public static class GenericDriverManagerDataSource implements DataSource {
        private final String url;
        private final String user;
        private final String password;

        public GenericDriverManagerDataSource(String url, String user, String password) {
            this.url = url;
            this.user = user;
            this.password = password;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return DriverManager.getConnection(url, user, password);
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return DriverManager.getConnection(url, username, password);
        }

        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter out) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public java.util.logging.Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException();
        }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException { throw new SQLException("Not a wrapper"); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
