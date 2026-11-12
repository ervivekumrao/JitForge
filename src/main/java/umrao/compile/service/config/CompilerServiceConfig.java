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
package umrao.compile.service.config;

import umrao.compile.store.TierResolutionOrder;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 12-Factor App configuration model for CompilerHttpService.
 * Reads configurations dynamically from environment variables, system properties, or programmatic builder.
 *
 * @author Vivek Umrao
 */
public record CompilerServiceConfig(
        int port,
        Path storageDir,
        String redisHost,
        int redisPort,
        String redisPassword,
        String redisKeyPrefix,
        int redisDbIndex,
        long redisKeyTtlSeconds,
        int redisPoolMaxTotal,
        int redisPoolMaxIdle,
        int redisPoolMinIdle,
        int redisTimeoutMs,
        boolean redisSsl,
        String dbUrl,
        String dbUser,
        String dbPassword,
        boolean sandboxEnabled,
        TierResolutionOrder tierResolutionOrder,
        int maxInMemoryEntries,
        boolean memoryAwareEvictionEnabled,
        double memoryThresholdPercent,
        int memoryEvictionBatchSize,
        int compilationCacheCapacity,
        int executionTimeoutSeconds,
        int maxSourceLengthBytes
) {

    public static final int DEFAULT_PORT = 8080;
    public static final int DEFAULT_REDIS_PORT = 6379;
    public static final String DEFAULT_REDIS_KEY_PREFIX = "runtime:bytecode:";
    public static final int DEFAULT_REDIS_DB_INDEX = 0;
    public static final long DEFAULT_REDIS_KEY_TTL_SECONDS = 0;
    public static final int DEFAULT_REDIS_POOL_MAX_TOTAL = 64;
    public static final int DEFAULT_REDIS_POOL_MAX_IDLE = 16;
    public static final int DEFAULT_REDIS_POOL_MIN_IDLE = 4;
    public static final int DEFAULT_REDIS_TIMEOUT_MS = 2000;
    public static final boolean DEFAULT_REDIS_SSL = false;
    public static final int DEFAULT_MAX_IN_MEMORY_ENTRIES = 10_000;
    public static final boolean DEFAULT_MEMORY_AWARE_EVICTION_ENABLED = true;
    public static final double DEFAULT_MEMORY_THRESHOLD_PERCENT = 85.0;
    public static final int DEFAULT_MEMORY_EVICTION_BATCH_SIZE = 50;
    public static final int DEFAULT_COMPILATION_CACHE_CAPACITY = 1000;
    public static final int DEFAULT_EXECUTION_TIMEOUT_SECONDS = 10;
    public static final int DEFAULT_MAX_SOURCE_LENGTH_BYTES = 10 * 1024 * 1024;

    public CompilerServiceConfig(
            int port,
            Path storageDir,
            String redisHost,
            int redisPort,
            String redisPassword,
            String dbUrl,
            String dbUser,
            String dbPassword,
            boolean sandboxEnabled
    ) {
        this(port, storageDir, redisHost, redisPort, redisPassword, dbUrl, dbUser, dbPassword, sandboxEnabled, TierResolutionOrder.REDIS_FIRST);
    }

    public CompilerServiceConfig(
            int port,
            Path storageDir,
            String redisHost,
            int redisPort,
            String redisPassword,
            String dbUrl,
            String dbUser,
            String dbPassword,
            boolean sandboxEnabled,
            TierResolutionOrder tierResolutionOrder
    ) {
        this(port, storageDir, redisHost, redisPort, redisPassword, DEFAULT_REDIS_KEY_PREFIX,
                DEFAULT_REDIS_DB_INDEX, DEFAULT_REDIS_KEY_TTL_SECONDS,
                DEFAULT_REDIS_POOL_MAX_TOTAL, DEFAULT_REDIS_POOL_MAX_IDLE, DEFAULT_REDIS_POOL_MIN_IDLE,
                DEFAULT_REDIS_TIMEOUT_MS, DEFAULT_REDIS_SSL,
                dbUrl, dbUser, dbPassword, sandboxEnabled, tierResolutionOrder,
                DEFAULT_MAX_IN_MEMORY_ENTRIES, DEFAULT_MEMORY_AWARE_EVICTION_ENABLED,
                DEFAULT_MEMORY_THRESHOLD_PERCENT, DEFAULT_MEMORY_EVICTION_BATCH_SIZE,
                DEFAULT_COMPILATION_CACHE_CAPACITY, DEFAULT_EXECUTION_TIMEOUT_SECONDS,
                DEFAULT_MAX_SOURCE_LENGTH_BYTES);
    }

    public static Path resolveDefaultStorageDir() {
        File varData = new File("/var/data");
        if (varData.exists() && varData.canWrite()) {
            return Paths.get("/var/data/compiler/classes");
        }
        return Paths.get("build/compiler-storage");
    }

    public static CompilerServiceConfig fromEnvironment() {
        int port = getEnvInt("SERVER_PORT", DEFAULT_PORT);
        String storageDirStr = getEnvString("STORAGE_DIR", resolveDefaultStorageDir().toString());
        String redisHost = getEnvString("REDIS_HOST", null);
        int redisPort = getEnvInt("REDIS_PORT", DEFAULT_REDIS_PORT);
        String redisPassword = getEnvString("REDIS_PASSWORD", null);
        String redisKeyPrefix = getEnvString("REDIS_KEY_PREFIX", DEFAULT_REDIS_KEY_PREFIX);
        int redisDbIndex = getEnvInt("REDIS_DB_INDEX", DEFAULT_REDIS_DB_INDEX);
        long redisKeyTtlSeconds = getEnvLong("REDIS_KEY_TTL_SECONDS", DEFAULT_REDIS_KEY_TTL_SECONDS);
        int redisPoolMaxTotal = getEnvInt("REDIS_POOL_MAX_TOTAL", DEFAULT_REDIS_POOL_MAX_TOTAL);
        int redisPoolMaxIdle = getEnvInt("REDIS_POOL_MAX_IDLE", DEFAULT_REDIS_POOL_MAX_IDLE);
        int redisPoolMinIdle = getEnvInt("REDIS_POOL_MIN_IDLE", DEFAULT_REDIS_POOL_MIN_IDLE);
        int redisTimeoutMs = getEnvInt("REDIS_TIMEOUT_MS", DEFAULT_REDIS_TIMEOUT_MS);
        boolean redisSsl = getEnvBoolean("REDIS_SSL", DEFAULT_REDIS_SSL);

        String dbUrl = getEnvString("DB_URL", null);
        String dbUser = getEnvString("DB_USER", null);
        String dbPassword = getEnvString("DB_PASSWORD", null);
        boolean sandboxEnabled = getEnvBoolean("SECURITY_SANDBOX_ENABLED",
                getEnvBoolean("SANDBOX_ENABLED", true));
        String tierOrderStr = getEnvString("TIER_RESOLUTION_ORDER", getEnvString("TIER_ORDER", "REDIS_FIRST"));
        TierResolutionOrder tierResolutionOrder = TierResolutionOrder.fromString(tierOrderStr);

        int maxInMemoryEntries = getEnvInt("MAX_IN_MEMORY_ENTRIES",
                getEnvInt("IN_MEMORY_CAPACITY", DEFAULT_MAX_IN_MEMORY_ENTRIES));
        boolean memoryAwareEvictionEnabled = getEnvBoolean("MEMORY_AWARE_EVICTION_ENABLED", DEFAULT_MEMORY_AWARE_EVICTION_ENABLED);
        double memoryThresholdPercent = getEnvDouble("MEMORY_THRESHOLD_PERCENT", DEFAULT_MEMORY_THRESHOLD_PERCENT);
        int memoryEvictionBatchSize = getEnvInt("MEMORY_EVICTION_BATCH_SIZE", DEFAULT_MEMORY_EVICTION_BATCH_SIZE);
        int compilationCacheCapacity = getEnvInt("COMPILATION_CACHE_CAPACITY", DEFAULT_COMPILATION_CACHE_CAPACITY);
        int executionTimeoutSeconds = getEnvInt("EXECUTION_TIMEOUT_SECONDS", DEFAULT_EXECUTION_TIMEOUT_SECONDS);
        int maxSourceLengthBytes = getEnvInt("MAX_SOURCE_LENGTH_BYTES", DEFAULT_MAX_SOURCE_LENGTH_BYTES);

        return new CompilerServiceConfig(
                port,
                Paths.get(storageDirStr),
                redisHost,
                redisPort,
                redisPassword,
                redisKeyPrefix,
                redisDbIndex,
                redisKeyTtlSeconds,
                redisPoolMaxTotal,
                redisPoolMaxIdle,
                redisPoolMinIdle,
                redisTimeoutMs,
                redisSsl,
                dbUrl,
                dbUser,
                dbPassword,
                sandboxEnabled,
                tierResolutionOrder,
                maxInMemoryEntries,
                memoryAwareEvictionEnabled,
                memoryThresholdPercent,
                memoryEvictionBatchSize,
                compilationCacheCapacity,
                executionTimeoutSeconds,
                maxSourceLengthBytes
        );
    }

    public static Builder builder() {
        return new Builder();
    }

    private static String getEnvString(String key, String defaultValue) {
        String sysProp = System.getProperty(key.toLowerCase().replace('_', '.'));
        if (sysProp != null && !sysProp.isBlank()) return sysProp;
        sysProp = System.getProperty("jitforge." + key.toLowerCase().replace('_', '.'));
        if (sysProp != null && !sysProp.isBlank()) return sysProp;
        String env = System.getenv(key);
        return (env != null && !env.isBlank()) ? env : defaultValue;
    }

    private static int getEnvInt(String key, int defaultValue) {
        String val = getEnvString(key, null);
        if (val != null) {
            try {
                return Integer.parseInt(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static long getEnvLong(String key, long defaultValue) {
        String val = getEnvString(key, null);
        if (val != null) {
            try {
                return Long.parseLong(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static double getEnvDouble(String key, double defaultValue) {
        String val = getEnvString(key, null);
        if (val != null) {
            try {
                return Double.parseDouble(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static boolean getEnvBoolean(String key, boolean defaultValue) {
        String val = getEnvString(key, null);
        if (val != null) {
            return "true".equalsIgnoreCase(val.trim()) || "1".equals(val.trim()) || "yes".equalsIgnoreCase(val.trim());
        }
        return defaultValue;
    }

    @SuppressWarnings("unused")
    public static class Builder {
        private int port = DEFAULT_PORT;
        private Path storageDir = resolveDefaultStorageDir();
        private String redisHost;
        private int redisPort = DEFAULT_REDIS_PORT;
        private String redisPassword;
        private String redisKeyPrefix = DEFAULT_REDIS_KEY_PREFIX;
        private int redisDbIndex = DEFAULT_REDIS_DB_INDEX;
        private long redisKeyTtlSeconds = DEFAULT_REDIS_KEY_TTL_SECONDS;
        private int redisPoolMaxTotal = DEFAULT_REDIS_POOL_MAX_TOTAL;
        private int redisPoolMaxIdle = DEFAULT_REDIS_POOL_MAX_IDLE;
        private int redisPoolMinIdle = DEFAULT_REDIS_POOL_MIN_IDLE;
        private int redisTimeoutMs = DEFAULT_REDIS_TIMEOUT_MS;
        private boolean redisSsl = DEFAULT_REDIS_SSL;
        private String dbUrl;
        private String dbUser;
        private String dbPassword;
        private boolean sandboxEnabled = true;
        private TierResolutionOrder tierResolutionOrder = TierResolutionOrder.REDIS_FIRST;
        private int maxInMemoryEntries = DEFAULT_MAX_IN_MEMORY_ENTRIES;
        private boolean memoryAwareEvictionEnabled = DEFAULT_MEMORY_AWARE_EVICTION_ENABLED;
        private double memoryThresholdPercent = DEFAULT_MEMORY_THRESHOLD_PERCENT;
        private int memoryEvictionBatchSize = DEFAULT_MEMORY_EVICTION_BATCH_SIZE;
        private int compilationCacheCapacity = DEFAULT_COMPILATION_CACHE_CAPACITY;
        private int executionTimeoutSeconds = DEFAULT_EXECUTION_TIMEOUT_SECONDS;
        private int maxSourceLengthBytes = DEFAULT_MAX_SOURCE_LENGTH_BYTES;

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder storageDir(Path storageDir) {
            this.storageDir = storageDir;
            return this;
        }

        public Builder redis(String host, int port) {
            this.redisHost = host;
            this.redisPort = port;
            return this;
        }

        public Builder redisPassword(String password) {
            this.redisPassword = password;
            return this;
        }

        public Builder redisKeyPrefix(String keyPrefix) {
            this.redisKeyPrefix = keyPrefix;
            return this;
        }

        public Builder redisDbIndex(int dbIndex) {
            this.redisDbIndex = dbIndex;
            return this;
        }

        public Builder redisKeyTtlSeconds(long ttlSeconds) {
            this.redisKeyTtlSeconds = ttlSeconds;
            return this;
        }

        public Builder redisPool(int maxTotal, int maxIdle, int minIdle) {
            this.redisPoolMaxTotal = maxTotal;
            this.redisPoolMaxIdle = maxIdle;
            this.redisPoolMinIdle = minIdle;
            return this;
        }

        public Builder redisTimeoutMs(int timeoutMs) {
            this.redisTimeoutMs = timeoutMs;
            return this;
        }

        public Builder redisSsl(boolean ssl) {
            this.redisSsl = ssl;
            return this;
        }

        public Builder database(String url, String user, String password) {
            this.dbUrl = url;
            this.dbUser = user;
            this.dbPassword = password;
            return this;
        }

        public Builder sandboxEnabled(boolean enabled) {
            this.sandboxEnabled = enabled;
            return this;
        }

        public Builder tierResolutionOrder(TierResolutionOrder tierResolutionOrder) {
            this.tierResolutionOrder = tierResolutionOrder;
            return this;
        }

        public Builder maxInMemoryEntries(int maxInMemoryEntries) {
            this.maxInMemoryEntries = maxInMemoryEntries;
            return this;
        }

        public Builder memoryAwareEviction(boolean enabled, double thresholdPercent, int batchSize) {
            this.memoryAwareEvictionEnabled = enabled;
            this.memoryThresholdPercent = thresholdPercent;
            this.memoryEvictionBatchSize = batchSize;
            return this;
        }

        public Builder compilationCacheCapacity(int capacity) {
            this.compilationCacheCapacity = capacity;
            return this;
        }

        public Builder executionTimeoutSeconds(int timeoutSeconds) {
            this.executionTimeoutSeconds = timeoutSeconds;
            return this;
        }

        public Builder maxSourceLengthBytes(int maxBytes) {
            this.maxSourceLengthBytes = maxBytes;
            return this;
        }

        public CompilerServiceConfig build() {
            return new CompilerServiceConfig(
                    port, storageDir, redisHost, redisPort, redisPassword,
                    redisKeyPrefix, redisDbIndex, redisKeyTtlSeconds,
                    redisPoolMaxTotal, redisPoolMaxIdle, redisPoolMinIdle,
                    redisTimeoutMs, redisSsl,
                    dbUrl, dbUser, dbPassword, sandboxEnabled, tierResolutionOrder,
                    maxInMemoryEntries, memoryAwareEvictionEnabled,
                    memoryThresholdPercent, memoryEvictionBatchSize,
                    compilationCacheCapacity, executionTimeoutSeconds,
                    maxSourceLengthBytes
            );
        }
    }
}
