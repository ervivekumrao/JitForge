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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persists and resolves compiled class bytecodes in an in-memory distributed cache (Redis)
 * for sub-millisecond cluster-wide sharing across pods with non-blocking SCAN support.
 *
 * @author Vivek Umrao
 */
public class RedisBytecodeStore implements BytecodeStore, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RedisBytecodeStore.class);
    private static final String DEFAULT_PREFIX = "runtime:bytecode:";

    private final JedisPool jedisPool;
    private final String keyPrefix;
    private final int dbIndex;
    private final long keyTtlSeconds;
    private final boolean inMemoryMode;
    private final Map<String, byte[]> mockCache;

    public RedisBytecodeStore(JedisPool jedisPool) {
        this(jedisPool, DEFAULT_PREFIX, 0, 0);
    }

    public RedisBytecodeStore(JedisPool jedisPool, String keyPrefix) {
        this(jedisPool, keyPrefix, 0, 0);
    }

    public RedisBytecodeStore(JedisPool jedisPool, String keyPrefix, int dbIndex, long keyTtlSeconds) {
        this.jedisPool = jedisPool;
        this.keyPrefix = keyPrefix != null ? keyPrefix : DEFAULT_PREFIX;
        this.dbIndex = Math.max(0, dbIndex);
        this.keyTtlSeconds = Math.max(0, keyTtlSeconds);
        this.inMemoryMode = false;
        this.mockCache = null;
    }

    public RedisBytecodeStore(String host, int port) {
        this(host, port, null, DEFAULT_PREFIX);
    }

    public RedisBytecodeStore(String host, int port, String password, String keyPrefix) {
        this(host, port, password, keyPrefix, 0, 0, 64, 16, 4, 2000, false);
    }

    public RedisBytecodeStore(String host, int port, String password, String keyPrefix,
                              int dbIndex, long keyTtlSeconds,
                              int maxTotal, int maxIdle, int minIdle, int timeoutMs, boolean ssl) {
        JedisPoolConfig config = new JedisPoolConfig();
        config.setMaxTotal(Math.max(4, maxTotal));
        config.setMaxIdle(Math.max(2, maxIdle));
        config.setMinIdle(Math.max(1, minIdle));
        int effectiveTimeout = timeoutMs > 0 ? timeoutMs : 2000;
        int effectiveDb = Math.max(0, dbIndex);

        if (password != null && !password.isBlank()) {
            this.jedisPool = new JedisPool(config, host, port, effectiveTimeout, password, effectiveDb, ssl);
        } else {
            this.jedisPool = new JedisPool(config, host, port, effectiveTimeout, null, effectiveDb, ssl);
        }
        this.keyPrefix = keyPrefix != null ? keyPrefix : DEFAULT_PREFIX;
        this.dbIndex = effectiveDb;
        this.keyTtlSeconds = Math.max(0, keyTtlSeconds);
        this.inMemoryMode = false;
        this.mockCache = null;
    }

    private RedisBytecodeStore(Map<String, byte[]> mockCache, String keyPrefix, int dbIndex, long keyTtlSeconds) {
        this.jedisPool = null;
        this.keyPrefix = keyPrefix != null ? keyPrefix : DEFAULT_PREFIX;
        this.dbIndex = dbIndex;
        this.keyTtlSeconds = keyTtlSeconds;
        this.inMemoryMode = true;
        this.mockCache = mockCache;
    }

    /**
     * Creates an in-memory simulated Redis cache store for testing or offline environments.
     */
    public static RedisBytecodeStore inMemory() {
        return new RedisBytecodeStore(new ConcurrentHashMap<>(), DEFAULT_PREFIX, 0, 0);
    }

    public static RedisBytecodeStore inMemory(String keyPrefix) {
        return new RedisBytecodeStore(new ConcurrentHashMap<>(), keyPrefix, 0, 0);
    }

    public int getDbIndex() {
        return dbIndex;
    }

    public long getKeyTtlSeconds() {
        return keyTtlSeconds;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    @Override
    public String getStorageType() {
        return "REDIS";
    }

    @Override
    public void save(String className, byte[] bytecode) {
        if (className == null || bytecode == null) {
            return;
        }

        if (inMemoryMode) {
            mockCache.put(className, bytecode);
            return;
        }

        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            byte[] classKey = (keyPrefix + "class:" + className).getBytes(StandardCharsets.UTF_8);
            if (keyTtlSeconds > 0) {
                jedis.setex(classKey, keyTtlSeconds, bytecode);
            } else {
                jedis.set(classKey, bytecode);
            }

            // Index class under package set
            String pkg = className.contains(".") ? className.substring(0, className.lastIndexOf('.')) : "";
            byte[] pkgKey = (keyPrefix + "pkg:" + pkg).getBytes(StandardCharsets.UTF_8);
            jedis.sadd(pkgKey, className.getBytes(StandardCharsets.UTF_8));
            if (keyTtlSeconds > 0) {
                jedis.expire(pkgKey, keyTtlSeconds);
            }

            log.debug("Saved bytecode for {} to Redis (key={})", className, new String(classKey, StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Failed saving bytecode to Redis for class {}", className, e);
            throw new RuntimeException("Redis error while saving " + className, e);
        }
    }

    @Override
    public Optional<byte[]> load(String className) {
        if (className == null) {
            return Optional.empty();
        }

        if (inMemoryMode) {
            return Optional.ofNullable(mockCache.get(className));
        }

        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            byte[] classKey = (keyPrefix + "class:" + className).getBytes(StandardCharsets.UTF_8);
            byte[] bytes = jedis.get(classKey);
            return Optional.ofNullable(bytes);
        } catch (Exception e) {
            log.warn("Failed retrieving bytecode from Redis for {}: {}", className, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean contains(String className) {
        if (className == null) {
            return false;
        }
        if (inMemoryMode) {
            return mockCache.containsKey(className);
        }
        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            byte[] classKey = (keyPrefix + "class:" + className).getBytes(StandardCharsets.UTF_8);
            return jedis.exists(classKey);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Map<String, byte[]> loadPackage(String packageName, boolean recurse) {
        if (inMemoryMode) {
            Map<String, byte[]> result = new HashMap<>();
            for (Map.Entry<String, byte[]> entry : mockCache.entrySet()) {
                String cn = entry.getKey();
                String pkg = cn.contains(".") ? cn.substring(0, cn.lastIndexOf('.')) : "";
                if (pkg.equals(packageName) || (recurse && (packageName.isEmpty() || pkg.startsWith(packageName + ".")))) {
                    result.put(cn, entry.getValue());
                }
            }
            return result;
        }

        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            Map<String, byte[]> result = new HashMap<>();
            Set<String> packageKeys = new HashSet<>();

            if (recurse) {
                String matchPattern = keyPrefix + "pkg:" + (packageName.isEmpty() ? "*" : packageName + "*");
                ScanParams scanParams = new ScanParams().match(matchPattern).count(100);
                String cursor = ScanParams.SCAN_POINTER_START;
                do {
                    ScanResult<String> scanResult = jedis.scan(cursor, scanParams);
                    packageKeys.addAll(scanResult.getResult());
                    cursor = scanResult.getCursor();
                } while (!cursor.equals(ScanParams.SCAN_POINTER_START));
            } else {
                packageKeys.add(keyPrefix + "pkg:" + packageName);
            }

            for (String pkgKeyStr : packageKeys) {
                byte[] pkgKey = pkgKeyStr.getBytes(StandardCharsets.UTF_8);
                Set<byte[]> members = jedis.smembers(pkgKey);
                if (members != null) {
                    for (byte[] m : members) {
                        String className = new String(m, StandardCharsets.UTF_8);
                        byte[] bytes = jedis.get((keyPrefix + "class:" + className).getBytes(StandardCharsets.UTF_8));
                        if (bytes != null) {
                            result.put(className, bytes);
                        }
                    }
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("Failed listing package {} from Redis: {}", packageName, e.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public void clear() {
        if (inMemoryMode) {
            mockCache.clear();
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            ScanParams scanParams = new ScanParams().match(keyPrefix + "*").count(100);
            String cursor = ScanParams.SCAN_POINTER_START;
            List<String> keysToDelete = new ArrayList<>();
            do {
                ScanResult<String> scanResult = jedis.scan(cursor, scanParams);
                keysToDelete.addAll(scanResult.getResult());
                if (keysToDelete.size() >= 100) {
                    jedis.del(keysToDelete.toArray(new String[0]));
                    keysToDelete.clear();
                }
                cursor = scanResult.getCursor();
            } while (!cursor.equals(ScanParams.SCAN_POINTER_START));

            if (!keysToDelete.isEmpty()) {
                jedis.del(keysToDelete.toArray(new String[0]));
            }
        } catch (Exception e) {
            log.warn("Failed clearing Redis cache: {}", e.getMessage());
        }
    }

    @Override
    public int size() {
        if (inMemoryMode) {
            return mockCache.size();
        }
        try (Jedis jedis = jedisPool.getResource()) {
            if (dbIndex > 0) {
                jedis.select(dbIndex);
            }
            int count = 0;
            ScanParams scanParams = new ScanParams().match(keyPrefix + "class:*").count(100);
            String cursor = ScanParams.SCAN_POINTER_START;
            do {
                ScanResult<String> scanResult = jedis.scan(cursor, scanParams);
                count += scanResult.getResult().size();
                cursor = scanResult.getCursor();
            } while (!cursor.equals(ScanParams.SCAN_POINTER_START));
            return count;
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void close() {
        if (jedisPool != null && !jedisPool.isClosed()) {
            jedisPool.close();
            log.info("Closed Redis connection pool.");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String host = "localhost";
        private int port = 6379;
        private String password;
        private String keyPrefix = DEFAULT_PREFIX;
        private int dbIndex = 0;
        private long keyTtlSeconds = 0;
        private int maxTotal = 64;
        private int maxIdle = 16;
        private int minIdle = 4;
        private int timeoutMs = 2000;
        private boolean ssl = false;
        private JedisPool jedisPool;
        private boolean inMemory = false;

        public Builder host(String host) {
            this.host = host;
            return this;
        }

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder password(String password) {
            this.password = password;
            return this;
        }

        public Builder keyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
            return this;
        }

        public Builder dbIndex(int dbIndex) {
            this.dbIndex = dbIndex;
            return this;
        }

        public Builder keyTtlSeconds(long keyTtlSeconds) {
            this.keyTtlSeconds = keyTtlSeconds;
            return this;
        }

        public Builder pool(int maxTotal, int maxIdle, int minIdle) {
            this.maxTotal = maxTotal;
            this.maxIdle = maxIdle;
            this.minIdle = minIdle;
            return this;
        }

        public Builder maxTotal(int maxTotal) {
            this.maxTotal = maxTotal;
            return this;
        }

        public Builder maxIdle(int maxIdle) {
            this.maxIdle = maxIdle;
            return this;
        }

        public Builder minIdle(int minIdle) {
            this.minIdle = minIdle;
            return this;
        }

        public Builder timeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
            return this;
        }

        public Builder ssl(boolean ssl) {
            this.ssl = ssl;
            return this;
        }

        public Builder withJedisPool(JedisPool jedisPool) {
            this.jedisPool = jedisPool;
            return this;
        }

        public Builder inMemory(boolean inMemory) {
            this.inMemory = inMemory;
            return this;
        }

        public RedisBytecodeStore build() {
            if (inMemory) {
                return new RedisBytecodeStore(new ConcurrentHashMap<>(), keyPrefix, dbIndex, keyTtlSeconds);
            }
            if (jedisPool != null) {
                return new RedisBytecodeStore(jedisPool, keyPrefix, dbIndex, keyTtlSeconds);
            }
            return new RedisBytecodeStore(host, port, password, keyPrefix, dbIndex, keyTtlSeconds,
                    maxTotal, maxIdle, minIdle, timeoutMs, ssl);
        }
    }
}
