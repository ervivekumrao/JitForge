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
package io.github.ervivekumrao.jitforge.service.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.ervivekumrao.jitforge.security.ExecutionIsolationMode;
import io.github.ervivekumrao.jitforge.store.TierResolutionOrder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Enterprise 12-Factor App &amp; Cloud-Native configuration model for CompilerHttpService.
 * Reads configurations dynamically across hierarchical sources:
 * CLI arguments &gt; System properties &gt; Environment variables &gt; Secret Files &gt; Config file (YAML/Properties) &gt; Defaults.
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
        int maxSourceLengthBytes,
        Path extraClasspathDir,
        boolean authEnabled,
        Set<String> apiKeys,
        String corsAllowedOrigins,
        boolean metricsEnabled,
        Path configFilePath,
        ExecutionIsolationMode executionIsolation,
        int subprocessMaxHeapMb
) {

    private static final Logger log = LoggerFactory.getLogger(CompilerServiceConfig.class);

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
    public static final String DEFAULT_CORS_ALLOWED_ORIGINS = "*";
    public static final ExecutionIsolationMode DEFAULT_EXECUTION_ISOLATION = ExecutionIsolationMode.THREAD;
    public static final int DEFAULT_SUBPROCESS_MAX_HEAP_MB = 128;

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

    public CompilerServiceConfig(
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
        this(port, storageDir, redisHost, redisPort, redisPassword, redisKeyPrefix, redisDbIndex,
                redisKeyTtlSeconds, redisPoolMaxTotal, redisPoolMaxIdle, redisPoolMinIdle,
                redisTimeoutMs, redisSsl, dbUrl, dbUser, dbPassword, sandboxEnabled,
                tierResolutionOrder, maxInMemoryEntries, memoryAwareEvictionEnabled,
                memoryThresholdPercent, memoryEvictionBatchSize, compilationCacheCapacity,
                executionTimeoutSeconds, maxSourceLengthBytes, null, false,
                Collections.emptySet(), DEFAULT_CORS_ALLOWED_ORIGINS, true, null,
                DEFAULT_EXECUTION_ISOLATION, DEFAULT_SUBPROCESS_MAX_HEAP_MB);
    }

    public CompilerServiceConfig(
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
            int maxSourceLengthBytes,
            Path extraClasspathDir,
            boolean authEnabled,
            Set<String> apiKeys,
            String corsAllowedOrigins,
            boolean metricsEnabled,
            Path configFilePath
    ) {
        this(port, storageDir, redisHost, redisPort, redisPassword, redisKeyPrefix, redisDbIndex,
                redisKeyTtlSeconds, redisPoolMaxTotal, redisPoolMaxIdle, redisPoolMinIdle,
                redisTimeoutMs, redisSsl, dbUrl, dbUser, dbPassword, sandboxEnabled,
                tierResolutionOrder, maxInMemoryEntries, memoryAwareEvictionEnabled,
                memoryThresholdPercent, memoryEvictionBatchSize, compilationCacheCapacity,
                executionTimeoutSeconds, maxSourceLengthBytes, extraClasspathDir, authEnabled,
                apiKeys, corsAllowedOrigins, metricsEnabled, configFilePath,
                DEFAULT_EXECUTION_ISOLATION, DEFAULT_SUBPROCESS_MAX_HEAP_MB);
    }

    public static Path resolveDefaultStorageDir() {
        File varData = new File("/var/data");
        if (varData.exists() && varData.canWrite()) {
            return Paths.get("/var/data/compiler/classes");
        }
        return Paths.get("build/compiler-storage");
    }

    public static CompilerServiceConfig fromEnvironment() {
        return load(null, Collections.emptyMap());
    }

    public static CompilerServiceConfig fromConfigFile(Path path) {
        return load(path, Collections.emptyMap());
    }

    public static CompilerServiceConfig fromArgs(String[] args) {
        Path explicitConfigFile = null;
        Map<String, String> cliOverrides = new HashMap<>();

        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (("--config".equalsIgnoreCase(arg) || "-c".equalsIgnoreCase(arg)) && i + 1 < args.length) {
                    explicitConfigFile = Paths.get(args[++i]);
                } else if (("--port".equalsIgnoreCase(arg) || "-p".equalsIgnoreCase(arg)) && i + 1 < args.length) {
                    cliOverrides.put("SERVER_PORT", args[++i]);
                } else if ("--extra-classpath".equalsIgnoreCase(arg) && i + 1 < args.length) {
                    cliOverrides.put("EXTRA_CLASSPATH_DIR", args[++i]);
                }
            }
        }

        return load(explicitConfigFile, cliOverrides);
    }

    public static CompilerServiceConfig load(Path explicitConfigFile, Map<String, String> cliOverrides) {
        Path resolvedConfigFile = explicitConfigFile != null ? explicitConfigFile : discoverConfigFile();
        Map<String, String> fileProps = Collections.emptyMap();
        if (resolvedConfigFile != null && Files.exists(resolvedConfigFile)) {
            fileProps = ConfigFileParser.parseFile(resolvedConfigFile);
            log.info("Loaded JitForge configuration from {}", resolvedConfigFile.toAbsolutePath());
        }

        Map<String, String> overrides = cliOverrides != null ? cliOverrides : Collections.emptyMap();

        int port = getPropInt("SERVER_PORT", fileProps, overrides, DEFAULT_PORT);
        String storageDirStr = getPropString("STORAGE_DIR", fileProps, overrides, resolveDefaultStorageDir().toString());

        String redisHost = getPropString("REDIS_HOST", fileProps, overrides, null);
        int redisPort = getPropInt("REDIS_PORT", fileProps, overrides, DEFAULT_REDIS_PORT);
        String redisPassword = getSecret("REDIS_PASSWORD", fileProps, overrides, null);
        String redisKeyPrefix = getPropString("REDIS_KEY_PREFIX", fileProps, overrides, DEFAULT_REDIS_KEY_PREFIX);
        int redisDbIndex = getPropInt("REDIS_DB_INDEX", fileProps, overrides, DEFAULT_REDIS_DB_INDEX);
        long redisKeyTtlSeconds = getPropLong("REDIS_KEY_TTL_SECONDS", fileProps, overrides, DEFAULT_REDIS_KEY_TTL_SECONDS);
        int redisPoolMaxTotal = getPropInt("REDIS_POOL_MAX_TOTAL", fileProps, overrides, DEFAULT_REDIS_POOL_MAX_TOTAL);
        int redisPoolMaxIdle = getPropInt("REDIS_POOL_MAX_IDLE", fileProps, overrides, DEFAULT_REDIS_POOL_MAX_IDLE);
        int redisPoolMinIdle = getPropInt("REDIS_POOL_MIN_IDLE", fileProps, overrides, DEFAULT_REDIS_POOL_MIN_IDLE);
        int redisTimeoutMs = getPropInt("REDIS_TIMEOUT_MS", fileProps, overrides, DEFAULT_REDIS_TIMEOUT_MS);
        boolean redisSsl = getPropBoolean("REDIS_SSL", fileProps, overrides, DEFAULT_REDIS_SSL);

        String dbUrl = getPropString("DB_URL", fileProps, overrides,
                getPropString("DATABASE_URL", fileProps, overrides, null));
        String dbUser = getPropString("DB_USER", fileProps, overrides,
                getPropString("DATABASE_USER", fileProps, overrides, null));
        String dbPassword = getSecret("DB_PASSWORD", fileProps, overrides,
                getSecret("DATABASE_PASSWORD", fileProps, overrides, null));

        boolean sandboxEnabled = getPropBoolean("SECURITY_SANDBOX_ENABLED", fileProps, overrides,
                getPropBoolean("SANDBOX_ENABLED", fileProps, overrides, true));
        String tierOrderStr = getPropString("TIER_RESOLUTION_ORDER", fileProps, overrides,
                getPropString("TIER_ORDER", fileProps, overrides, "REDIS_FIRST"));
        TierResolutionOrder tierResolutionOrder = TierResolutionOrder.fromString(tierOrderStr);

        int maxInMemoryEntries = getPropInt("MAX_IN_MEMORY_ENTRIES", fileProps, overrides,
                getPropInt("IN_MEMORY_CAPACITY", fileProps, overrides, DEFAULT_MAX_IN_MEMORY_ENTRIES));
        boolean memoryAwareEvictionEnabled = getPropBoolean("MEMORY_AWARE_EVICTION_ENABLED", fileProps, overrides, DEFAULT_MEMORY_AWARE_EVICTION_ENABLED);
        double memoryThresholdPercent = getPropDouble("MEMORY_THRESHOLD_PERCENT", fileProps, overrides, DEFAULT_MEMORY_THRESHOLD_PERCENT);
        int memoryEvictionBatchSize = getPropInt("MEMORY_EVICTION_BATCH_SIZE", fileProps, overrides, DEFAULT_MEMORY_EVICTION_BATCH_SIZE);
        int compilationCacheCapacity = getPropInt("COMPILATION_CACHE_CAPACITY", fileProps, overrides, DEFAULT_COMPILATION_CACHE_CAPACITY);
        int executionTimeoutSeconds = getPropInt("EXECUTION_TIMEOUT_SECONDS", fileProps, overrides, DEFAULT_EXECUTION_TIMEOUT_SECONDS);
        int maxSourceLengthBytes = getPropInt("MAX_SOURCE_LENGTH_BYTES", fileProps, overrides, DEFAULT_MAX_SOURCE_LENGTH_BYTES);

        String extraCp = getPropString("EXTRA_CLASSPATH_DIR", fileProps, overrides,
                getPropString("CLASSPATH_DIR", fileProps, overrides, null));
        Path extraClasspathDir = (extraCp != null && !extraCp.isBlank()) ? Paths.get(extraCp) : null;

        boolean authEnabled = getPropBoolean("AUTH_ENABLED", fileProps, overrides, false);
        String rawApiKeys = getSecret("API_KEYS", fileProps, overrides, "");
        Set<String> apiKeys = new HashSet<>();
        if (rawApiKeys != null && !rawApiKeys.isBlank()) {
            for (String k : rawApiKeys.split(",")) {
                if (!k.trim().isEmpty()) {
                    apiKeys.add(k.trim());
                }
            }
        }

        String corsAllowedOrigins = getPropString("CORS_ALLOWED_ORIGINS", fileProps, overrides, DEFAULT_CORS_ALLOWED_ORIGINS);
        boolean metricsEnabled = getPropBoolean("METRICS_ENABLED", fileProps, overrides, true);
        ExecutionIsolationMode executionIsolation = ExecutionIsolationMode.fromString(
                getPropString("EXECUTION_ISOLATION", fileProps, overrides, DEFAULT_EXECUTION_ISOLATION.name())
        );
        int subprocessMaxHeapMb = getPropInt("SUBPROCESS_MAX_HEAP_MB", fileProps, overrides, DEFAULT_SUBPROCESS_MAX_HEAP_MB);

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
                maxSourceLengthBytes,
                extraClasspathDir,
                authEnabled,
                Collections.unmodifiableSet(apiKeys),
                corsAllowedOrigins,
                metricsEnabled,
                resolvedConfigFile,
                executionIsolation,
                subprocessMaxHeapMb
        );
    }

    private static Path discoverConfigFile() {
        String customPath = System.getProperty("jitforge.config");
        if (customPath == null || customPath.isBlank()) {
            customPath = System.getenv("JITFORGE_CONFIG");
        }
        if (customPath == null || customPath.isBlank()) {
            customPath = System.getenv("CONFIG_FILE");
        }
        if (customPath != null && !customPath.isBlank()) {
            Path p = Paths.get(customPath);
            if (Files.exists(p)) return p;
        }

        List<Path> standardCandidates = List.of(
                Paths.get("jitforge.yaml"),
                Paths.get("jitforge.yml"),
                Paths.get("jitforge.properties"),
                Paths.get("deploy/jitforge.yaml"),
                Paths.get("/etc/jitforge/jitforge.yaml"),
                Paths.get("/etc/jitforge/jitforge.properties")
        );

        for (Path candidate : standardCandidates) {
            if (Files.exists(candidate) && Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static String getPropString(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, String defaultValue) {
        if (cliOverrides != null && cliOverrides.containsKey(key)) {
            return cliOverrides.get(key);
        }

        String sysProp = System.getProperty(key.toLowerCase(Locale.ROOT).replace('_', '.'));
        if (sysProp != null && !sysProp.isBlank()) return sysProp;
        sysProp = System.getProperty("jitforge." + key.toLowerCase(Locale.ROOT).replace('_', '.'));
        if (sysProp != null && !sysProp.isBlank()) return sysProp;

        String env = System.getenv(key);
        if (env != null && !env.isBlank()) return env;

        if (fileProps != null) {
            String val = fileProps.get(key);
            if (val != null && !val.isBlank()) return val;
            String dotKey = key.toLowerCase(Locale.ROOT).replace('_', '.');
            val = fileProps.get(dotKey);
            if (val != null && !val.isBlank()) return val;
            String flatKey = key.toLowerCase(Locale.ROOT).replace("_", "").replace(".", "");
            val = fileProps.get(flatKey);
            if (val != null && !val.isBlank()) return val;

            // Check normalized and suffix matches (e.g. memory.thresholdPercent, server.auth.apiKeys)
            for (Map.Entry<String, String> entry : fileProps.entrySet()) {
                String entryKey = entry.getKey().toLowerCase(Locale.ROOT);
                String normalizedEntryKey = entryKey.replace(".", "").replace("_", "").replace("-", "");
                if (entryKey.equals(dotKey) || entryKey.endsWith("." + dotKey)
                        || normalizedEntryKey.equals(flatKey) || normalizedEntryKey.endsWith(flatKey)) {
                    if (entry.getValue() != null && !entry.getValue().isBlank()) {
                        return entry.getValue();
                    }
                }
            }
        }

        return defaultValue;
    }

    private static String getSecret(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, String defaultValue) {
        String fileKey = key + "_FILE";
        String secretFilePath = getPropString(fileKey, fileProps, cliOverrides, null);
        if (secretFilePath == null && fileProps != null) {
            String lowerKey = key.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : fileProps.entrySet()) {
                String entryKey = entry.getKey().toLowerCase(Locale.ROOT);
                if (entryKey.endsWith("file") || entryKey.endsWith("path")) {
                    if ((lowerKey.contains("db") || lowerKey.contains("database")) && (entryKey.contains("db") || entryKey.contains("database"))) {
                        secretFilePath = entry.getValue();
                        break;
                    } else if (lowerKey.contains("redis") && entryKey.contains("redis")) {
                        secretFilePath = entry.getValue();
                        break;
                    } else if (lowerKey.contains("key") && (entryKey.contains("key") || entryKey.contains("auth"))) {
                        secretFilePath = entry.getValue();
                        break;
                    }
                }
            }
        }

        if (secretFilePath != null && !secretFilePath.isBlank()) {
            Path path = Paths.get(secretFilePath.trim());
            if (Files.exists(path) && Files.isRegularFile(path)) {
                try {
                    String content = Files.readString(path, StandardCharsets.UTF_8).trim();
                    if (!content.isEmpty()) {
                        return content;
                    }
                } catch (IOException e) {
                    log.warn("Failed reading secret file for {} at {}: {}", key, secretFilePath, e.getMessage());
                }
            }
        }

        return getPropString(key, fileProps, cliOverrides, defaultValue);
    }

    private static int getPropInt(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, int defaultValue) {
        String val = getPropString(key, fileProps, cliOverrides, null);
        if (val != null) {
            try {
                return Integer.parseInt(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static long getPropLong(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, long defaultValue) {
        String val = getPropString(key, fileProps, cliOverrides, null);
        if (val != null) {
            try {
                return Long.parseLong(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static double getPropDouble(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, double defaultValue) {
        String val = getPropString(key, fileProps, cliOverrides, null);
        if (val != null) {
            try {
                return Double.parseDouble(val.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static boolean getPropBoolean(String key, Map<String, String> fileProps, Map<String, String> cliOverrides, boolean defaultValue) {
        String val = getPropString(key, fileProps, cliOverrides, null);
        if (val != null) {
            String trimmed = val.trim().toLowerCase(Locale.ROOT);
            return "true".equals(trimmed) || "1".equals(trimmed) || "yes".equals(trimmed) || "on".equals(trimmed);
        }
        return defaultValue;
    }

    public static Builder builder() {
        return new Builder();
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
        private Path extraClasspathDir;
        private boolean authEnabled = false;
        private final Set<String> apiKeys = new HashSet<>();
        private String corsAllowedOrigins = DEFAULT_CORS_ALLOWED_ORIGINS;
        private boolean metricsEnabled = true;
        private Path configFilePath;
        private ExecutionIsolationMode executionIsolation = DEFAULT_EXECUTION_ISOLATION;
        private int subprocessMaxHeapMb = DEFAULT_SUBPROCESS_MAX_HEAP_MB;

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

        public Builder extraClasspathDir(Path extraClasspathDir) {
            this.extraClasspathDir = extraClasspathDir;
            return this;
        }

        public Builder authEnabled(boolean authEnabled) {
            this.authEnabled = authEnabled;
            return this;
        }

        public Builder apiKey(String apiKey) {
            if (apiKey != null && !apiKey.isBlank()) {
                this.apiKeys.add(apiKey.trim());
            }
            return this;
        }

        public Builder apiKeys(Collection<String> keys) {
            if (keys != null) {
                for (String k : keys) {
                    apiKey(k);
                }
            }
            return this;
        }

        public Builder corsAllowedOrigins(String corsAllowedOrigins) {
            this.corsAllowedOrigins = corsAllowedOrigins;
            return this;
        }

        public Builder metricsEnabled(boolean metricsEnabled) {
            this.metricsEnabled = metricsEnabled;
            return this;
        }

        public Builder configFilePath(Path configFilePath) {
            this.configFilePath = configFilePath;
            return this;
        }

        public Builder executionIsolation(ExecutionIsolationMode executionIsolation) {
            this.executionIsolation = executionIsolation != null ? executionIsolation : DEFAULT_EXECUTION_ISOLATION;
            return this;
        }

        public Builder subprocessMaxHeapMb(int subprocessMaxHeapMb) {
            this.subprocessMaxHeapMb = subprocessMaxHeapMb;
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
                    maxSourceLengthBytes,
                    extraClasspathDir,
                    authEnabled,
                    Collections.unmodifiableSet(apiKeys),
                    corsAllowedOrigins,
                    metricsEnabled,
                    configFilePath,
                    executionIsolation,
                    subprocessMaxHeapMb
            );
        }
    }
}
