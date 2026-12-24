/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.server.persistence;

import cn.crowdos.server.config.CrowdOSOpsProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Manages JDBC connections and storage directory metadata for CrowdOS runtime persistence.
 *
 * <p>For embedded H2 file databases ({@code !postgresDialect}), runtime queries use
 * {@code jdbc:h2:file:<base>;AUTO_SERVER=FALSE} (without {@code DB_CLOSE_DELAY} or
 * {@code WRITE_DELAY=0}) so file locks release immediately on Windows and normal runtime writes
 * run without synchronous per-statement disk flushes, while {@link #openSchemaConnection()}
 * appends {@code ;WRITE_DELAY=0} exclusively during schema initialization and migrations so
 * multi-version legacy {@code .mv.db} upgrades never lose metadata chunks.</p>
 *
 * <p>For PostgreSQL deployments (and in-memory/server {@code MODE=PostgreSQL} test targets),
 * connections are served through a {@link HikariDataSource} pool named {@code crowdos-pg-pool}
 * sized from optional {@link CrowdOSOpsProperties} and shut down cleanly on {@link #close()}.
 * File-backed H2 emulation URLs ({@code jdbc:h2:file:}) bypass long-lived pooling to prevent
 * Windows {@code @TempDir} file-lock retention in tests that do not explicitly close stores.</p>
 */
public class JdbcConnectionManager implements AutoCloseable {

    public static final String DATABASE_BASE_NAME = "crowdos-h2";
    public static final String MEDIA_DIR_NAME = "media";
    public static final String DEFAULT_POOL_NAME = "crowdos-pg-pool";
    public static final int DEFAULT_POOL_MAX_SIZE = 10;
    public static final int DEFAULT_POOL_MIN_IDLE = 2;
    public static final long DEFAULT_POOL_CONNECTION_TIMEOUT_MS = 10_000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(JdbcConnectionManager.class);
    private static final String H2_DRIVER_CLASS = "org.h2.Driver";
    private static final String POSTGRES_DRIVER_CLASS = "org.postgresql.Driver";
    private static final String DEFAULT_H2_USER = "sa";
    private static final String DEFAULT_H2_PASSWORD = "";

    private final Path storageDir;
    private final Path mediaDir;
    private final Path databaseFile;
    private final String jdbcUrl;
    private final String schemaJdbcUrl;
    private final String dbUsername;
    private final String dbPassword;
    private final boolean postgresDialect;
    private final HikariDataSource hikariDataSource;
    private final String poolName;
    private volatile boolean closed;

    public JdbcConnectionManager(Path storageDir) {
        if (storageDir == null) {
            throw new IllegalArgumentException("storageDir must not be null for H2RuntimeDatabase");
        }
        loadDriver(H2_DRIVER_CLASS);
        this.storageDir = storageDir.toAbsolutePath().normalize();
        this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME).normalize();
        this.databaseFile = this.storageDir.resolve(DATABASE_BASE_NAME + ".mv.db");
        String normalizedBase = this.storageDir.resolve(DATABASE_BASE_NAME)
                .toString()
                .replace('\\', '/');
        this.jdbcUrl = "jdbc:h2:file:" + normalizedBase + ";AUTO_SERVER=FALSE";
        // WRITE_DELAY=0 is used exclusively during schema initialization/migration so legacy
        // Schema v2-v4 .mv.db upgrades flush metadata durably while normal runtime writes stay fast.
        this.schemaJdbcUrl = this.jdbcUrl + ";WRITE_DELAY=0";
        this.dbUsername = DEFAULT_H2_USER;
        this.dbPassword = DEFAULT_H2_PASSWORD;
        this.postgresDialect = false;
        this.hikariDataSource = null;
        this.poolName = null;
    }

    public JdbcConnectionManager(
            Path storageDir,
            String jdbcUrl,
            String username,
            String password,
            boolean postgresDialect,
            CrowdOSOpsProperties opsProperties) {
        if (storageDir == null) {
            throw new IllegalArgumentException("storageDir must not be null for runtime media directory");
        }
        if (jdbcUrl == null || jdbcUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("jdbcUrl must not be null or blank");
        }
        String trimmedUrl = jdbcUrl.trim();
        this.postgresDialect = postgresDialect
                || trimmedUrl.toLowerCase(Locale.ROOT).startsWith("jdbc:postgresql:");
        String driverClass = resolveDriverClass(this.postgresDialect, trimmedUrl);
        loadDriver(driverClass);

        this.storageDir = storageDir.toAbsolutePath().normalize();
        this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME).normalize();
        this.databaseFile = this.postgresDialect
                ? this.storageDir
                : this.storageDir.resolve(DATABASE_BASE_NAME + ".mv.db");
        this.jdbcUrl = trimmedUrl;
        boolean h2FileUrl = isH2FileUrl(trimmedUrl);
        if (h2FileUrl && !trimmedUrl.toUpperCase(Locale.ROOT).contains("WRITE_DELAY=")) {
            this.schemaJdbcUrl = trimmedUrl + ";WRITE_DELAY=0";
        } else {
            this.schemaJdbcUrl = trimmedUrl;
        }
        this.dbUsername = username == null ? "" : username;
        this.dbPassword = password == null ? "" : password;

        if (this.postgresDialect && !h2FileUrl) {
            ensureStorageDirectory();
            this.hikariDataSource = createHikariPool(driverClass, opsProperties);
            this.poolName = DEFAULT_POOL_NAME;
        } else {
            this.hikariDataSource = null;
            this.poolName = null;
        }
    }

    private HikariDataSource createHikariPool(String driverClass, CrowdOSOpsProperties opsProperties) {
        int maxPoolSize = opsProperties != null
                ? Math.max(1, opsProperties.getDbPoolMaxSize())
                : DEFAULT_POOL_MAX_SIZE;
        int configuredMinIdle = opsProperties != null
                ? Math.max(0, opsProperties.getDbPoolMinIdle())
                : DEFAULT_POOL_MIN_IDLE;
        int minIdle = Math.min(maxPoolSize, configuredMinIdle);
        long connectionTimeoutMs = opsProperties != null
                ? Math.max(250L, opsProperties.getDbPoolConnectionTimeoutMs())
                : DEFAULT_POOL_CONNECTION_TIMEOUT_MS;

        HikariConfig config = new HikariConfig();
        config.setPoolName(DEFAULT_POOL_NAME);
        config.setJdbcUrl(this.jdbcUrl);
        config.setUsername(this.dbUsername);
        config.setPassword(this.dbPassword);
        config.setDriverClassName(driverClass);
        config.setMaximumPoolSize(maxPoolSize);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(connectionTimeoutMs);
        config.setAutoCommit(true);
        return new HikariDataSource(config);
    }

    /**
     * Opens a connection for normal runtime DML/DQL operations.
     */
    public Connection openConnection() throws SQLException {
        if (hikariDataSource != null) {
            return hikariDataSource.getConnection();
        }
        ensureStorageDirectory();
        return DriverManager.getConnection(jdbcUrl, dbUsername, dbPassword);
    }

    /**
     * Opens a connection for schema initialization and migration DDL. For embedded H2 file URLs,
     * uses {@link #getSchemaJdbcUrl()} with {@code WRITE_DELAY=0} to guarantee durable MVStore
     * catalog flushes during upgrades.
     */
    public Connection openSchemaConnection() throws SQLException {
        if (hikariDataSource != null) {
            return hikariDataSource.getConnection();
        }
        ensureStorageDirectory();
        return DriverManager.getConnection(schemaJdbcUrl, dbUsername, dbPassword);
    }

    public void ensureStorageDirectory() {
        if (!Files.exists(storageDir)) {
            try {
                Files.createDirectories(storageDir);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Failed to create H2 storage directory " + storageDir + ": " + ex.getMessage(), ex
                );
            }
        }
    }

    public boolean isPostgresDialect() {
        return postgresDialect;
    }

    public String getDialectName() {
        return postgresDialect ? "POSTGRES" : "H2";
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public Path getMediaDir() {
        return mediaDir;
    }

    public Path getDatabaseFile() {
        return databaseFile;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    public String getSchemaJdbcUrl() {
        return schemaJdbcUrl;
    }

    public boolean isPooled() {
        return hikariDataSource != null;
    }

    public String getPoolName() {
        return poolName;
    }

    public boolean isClosed() {
        return closed || (hikariDataSource != null && hikariDataSource.isClosed());
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (hikariDataSource != null && !hikariDataSource.isClosed()) {
            try {
                hikariDataSource.close();
            } catch (RuntimeException ex) {
                LOGGER.warn("Error closing HikariCP pool {}: {}", poolName, ex.getMessage());
            }
        }
    }

    private static boolean isH2FileUrl(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).startsWith("jdbc:h2:file:");
    }

    private static String resolveDriverClass(boolean postgres, String jdbcUrl) {
        boolean usePg = postgres
                && (jdbcUrl == null || jdbcUrl.toLowerCase(Locale.ROOT).startsWith("jdbc:postgresql:"));
        return usePg ? POSTGRES_DRIVER_CLASS : H2_DRIVER_CLASS;
    }

    private static void loadDriver(String driverClass) {
        try {
            Class.forName(driverClass);
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("JDBC driver (" + driverClass + ") not found", ex);
        }
    }
}
