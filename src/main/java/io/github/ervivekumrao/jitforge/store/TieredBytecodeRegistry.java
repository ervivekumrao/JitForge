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
import io.github.ervivekumrao.jitforge.store.BytecodeProvider;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Orchestrates multi-tier dynamic class persistence and resolution following the priority chain:
 * <b>ClassLoader &gt; Redis (In-Memory Cache) &gt; Filesystem (Pod Local) &gt; DB (External SQL Database)</b>.
 * <p>
 * Automatically warms upper tiers when a dependent class is retrieved from a lower tier.
 *
 * @author Vivek Umrao
 */
public class TieredBytecodeRegistry implements BytecodeRegistry {

    private static final Logger log = LoggerFactory.getLogger(TieredBytecodeRegistry.class);
    public static final int DEFAULT_MAX_IN_MEMORY_ENTRIES = 10_000;
    public static final boolean DEFAULT_MEMORY_AWARE_EVICTION_ENABLED = true;
    public static final double DEFAULT_MEMORY_THRESHOLD_PERCENT = 85.0;
    public static final int DEFAULT_MEMORY_EVICTION_BATCH_SIZE = 50;

    private final LinkedHashMap<String, byte[]> inMemoryRepository = new LinkedHashMap<>(16, 0.75f, true);
    private final java.util.concurrent.locks.ReentrantLock ramLock = new java.util.concurrent.locks.ReentrantLock();
    private volatile ClassLoader classLoader;
    private final BytecodeStore redisStore;
    private final BytecodeStore fileSystemStore;
    private final BytecodeStore databaseStore;
    private volatile TierResolutionOrder tierResolutionOrder;
    private final int maxInMemoryEntries;
    private final boolean memoryAwareEvictionEnabled;
    private final double memoryThresholdPercent;
    private final int memoryEvictionBatchSize;

    public TieredBytecodeRegistry(ClassLoader classLoader,
                                  BytecodeStore redisStore,
                                  BytecodeStore fileSystemStore,
                                  BytecodeStore databaseStore) {
        this(classLoader, redisStore, fileSystemStore, databaseStore, TierResolutionOrder.REDIS_FIRST);
    }

    public TieredBytecodeRegistry(ClassLoader classLoader,
                                  BytecodeStore redisStore,
                                  BytecodeStore fileSystemStore,
                                  BytecodeStore databaseStore,
                                  TierResolutionOrder tierResolutionOrder) {
        this(classLoader, redisStore, fileSystemStore, databaseStore, tierResolutionOrder,
                DEFAULT_MAX_IN_MEMORY_ENTRIES, DEFAULT_MEMORY_AWARE_EVICTION_ENABLED,
                DEFAULT_MEMORY_THRESHOLD_PERCENT, DEFAULT_MEMORY_EVICTION_BATCH_SIZE);
    }

    public TieredBytecodeRegistry(ClassLoader classLoader,
                                  BytecodeStore redisStore,
                                  BytecodeStore fileSystemStore,
                                  BytecodeStore databaseStore,
                                  TierResolutionOrder tierResolutionOrder,
                                  int maxInMemoryEntries,
                                  boolean memoryAwareEvictionEnabled,
                                  double memoryThresholdPercent,
                                  int memoryEvictionBatchSize) {
        this.classLoader = classLoader != null ? classLoader : ClassLoader.getSystemClassLoader();
        this.redisStore = redisStore;
        this.fileSystemStore = fileSystemStore;
        this.databaseStore = databaseStore;
        this.tierResolutionOrder = tierResolutionOrder != null ? tierResolutionOrder : TierResolutionOrder.REDIS_FIRST;
        this.maxInMemoryEntries = maxInMemoryEntries > 0 ? maxInMemoryEntries : DEFAULT_MAX_IN_MEMORY_ENTRIES;
        this.memoryAwareEvictionEnabled = memoryAwareEvictionEnabled;
        this.memoryThresholdPercent = (memoryThresholdPercent > 0.0 && memoryThresholdPercent <= 100.0)
                ? memoryThresholdPercent
                : DEFAULT_MEMORY_THRESHOLD_PERCENT;
        this.memoryEvictionBatchSize = memoryEvictionBatchSize > 0 ? memoryEvictionBatchSize : DEFAULT_MEMORY_EVICTION_BATCH_SIZE;
    }

    public TierResolutionOrder getTierResolutionOrder() {
        return tierResolutionOrder;
    }

    public void setTierResolutionOrder(TierResolutionOrder tierResolutionOrder) {
        this.tierResolutionOrder = tierResolutionOrder != null ? tierResolutionOrder : TierResolutionOrder.REDIS_FIRST;
    }

    public int getMaxInMemoryEntries() {
        return maxInMemoryEntries;
    }

    public boolean isMemoryAwareEvictionEnabled() {
        return memoryAwareEvictionEnabled;
    }

    public double getMemoryThresholdPercent() {
        return memoryThresholdPercent;
    }

    public int getMemoryEvictionBatchSize() {
        return memoryEvictionBatchSize;
    }

    public static Builder builder() {
        return new Builder();
    }

    private void checkAndEvictMemoryPressure() {
        if (!memoryAwareEvictionEnabled) {
            return;
        }
        try {
            Runtime runtime = Runtime.getRuntime();
            long maxMemory = runtime.maxMemory();
            long totalMemory = runtime.totalMemory();
            long freeMemory = runtime.freeMemory();
            long usedMemory = totalMemory - freeMemory;
            double usedPercent = ((double) usedMemory / (double) maxMemory) * 100.0;

            if (usedPercent >= memoryThresholdPercent) {
                log.warn("Heap memory pressure detected: used {:.1f}% >= threshold {:.1f}%. Triggering proactive L1 bytecode eviction of {} entries.",
                        usedPercent, memoryThresholdPercent, memoryEvictionBatchSize);
                int evicted = 0;
                ramLock.lock();
                try {
                    var it = inMemoryRepository.keySet().iterator();
                    while (it.hasNext() && evicted < memoryEvictionBatchSize) {
                        it.next();
                        it.remove();
                        evicted++;
                    }
                } finally {
                    ramLock.unlock();
                }
            }
        } catch (Exception e) {
            log.debug("Memory check encountered error: {}", e.getMessage());
        }
    }

    private void putIntoInMemoryRepository(String className, byte[] bytecode) {
        if (className == null || bytecode == null) {
            return;
        }
        checkAndEvictMemoryPressure();
        ramLock.lock();
        try {
            if (inMemoryRepository.size() >= maxInMemoryEntries && !inMemoryRepository.containsKey(className)) {
                var it = inMemoryRepository.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            inMemoryRepository.put(className, bytecode);
        } finally {
            ramLock.unlock();
        }
    }

    /**
     * Persists bytecode to all configured active storage tiers.
     */
    public void save(String className, byte[] bytecode) {
        if (className == null || bytecode == null) {
            return;
        }

        // 1. Always retain in RAM repository with size boundary protection & memory-aware eviction
        putIntoInMemoryRepository(className, bytecode);

        // 2. Persist to Redis (fast distributed in-memory cache)
        if (redisStore != null) {
            try {
                redisStore.save(className, bytecode);
            } catch (Exception e) {
                log.warn("Failed saving class {} to Redis tier: {}", className, e.getMessage());
            }
        }

        // 3. Persist to Filesystem (compiler pod local storage / volume)
        if (fileSystemStore != null) {
            try {
                fileSystemStore.save(className, bytecode);
            } catch (Exception e) {
                log.warn("Failed saving class {} to Filesystem tier: {}", className, e.getMessage());
            }
        }

        // 4. Persist to External Database (cluster-wide permanent storage)
        if (databaseStore != null) {
            try {
                databaseStore.save(className, bytecode);
            } catch (Exception e) {
                log.warn("Failed saving class {} to Database tier: {}", className, e.getMessage());
            }
        }
    }

    /**
     * Resolves bytecode for a class following the strict priority chain:
     * <b>ClassLoader &gt; Redis &gt; Filesystem &gt; DB</b>.
     * Automatically warms higher tiers on cache hit.
     */
    public Optional<byte[]> findBytecode(String className) {
        if (className == null || className.isBlank()
                || className.startsWith("java.")
                || className.startsWith("javax.")
                || className.startsWith("jdk.")
                || className.startsWith("sun.")) {
            return Optional.empty();
        }

        // Tier 1: Check in-memory RAM repository & ClassLoader
        byte[] ramBytes;
        ramLock.lock();
        try {
            ramBytes = inMemoryRepository.get(className);
        } finally {
            ramLock.unlock();
        }
        if (ramBytes != null) {
            return Optional.of(ramBytes);
        }

        if (classLoader instanceof BytecodeProvider bpLoader) {
            byte[] memBytes = bpLoader.getBytecode(className);
            if (memBytes != null) {
                putIntoInMemoryRepository(className, memBytes);
                return Optional.of(memBytes);
            }
        }

        if (classLoader != null) {
            String resourcePath = className.replace('.', '/') + ".class";
            try (InputStream is = classLoader.getResourceAsStream(resourcePath)) {
                if (is != null) {
                    byte[] clBytes = is.readAllBytes();
                    putIntoInMemoryRepository(className, clBytes);
                    return Optional.of(clBytes);
                }
            } catch (IOException ignored) {
            }
        }

        if (tierResolutionOrder == TierResolutionOrder.FILESYSTEM_FIRST) {
            // Check Filesystem first (Local NVMe/SSD Priority)
            Optional<byte[]> fsResult = resolveFromFilesystem(className);
            if (fsResult.isPresent()) {
                return fsResult;
            }
            // Fallback to Redis
            Optional<byte[]> redisResult = resolveFromRedis(className);
            if (redisResult.isPresent()) {
                return redisResult;
            }
        } else {
            // Default: Check Redis first (Cloud Cluster Cache Priority)
            Optional<byte[]> redisResult = resolveFromRedis(className);
            if (redisResult.isPresent()) {
                return redisResult;
            }
            // Fallback to Filesystem
            Optional<byte[]> fsResult = resolveFromFilesystem(className);
            if (fsResult.isPresent()) {
                return fsResult;
            }
        }

        // Final Tier: Check External Database
        return resolveFromDatabase(className);
    }

    private Optional<byte[]> resolveFromRedis(String className) {
        if (redisStore != null) {
            Optional<byte[]> redisResult = redisStore.load(className);
            if (redisResult.isPresent()) {
                byte[] bytes = redisResult.get();
                putIntoInMemoryRepository(className, bytes);
                // Warm Tier 3 (Filesystem) if local-first order
                if (tierResolutionOrder == TierResolutionOrder.FILESYSTEM_FIRST && fileSystemStore != null) {
                    try {
                        fileSystemStore.save(className, bytes);
                    } catch (Exception ignored) {
                    }
                }
                log.debug("Resolved {} from Tier [Redis]", className);
                return Optional.of(bytes);
            }
        }
        return Optional.empty();
    }

    private Optional<byte[]> resolveFromFilesystem(String className) {
        if (fileSystemStore != null) {
            Optional<byte[]> fsResult = fileSystemStore.load(className);
            if (fsResult.isPresent()) {
                byte[] bytes = fsResult.get();
                putIntoInMemoryRepository(className, bytes);
                // Warm Redis
                if (redisStore != null) {
                    try {
                        redisStore.save(className, bytes);
                    } catch (Exception ignored) {
                    }
                }
                log.debug("Resolved {} from Tier [Filesystem], warmed Redis", className);
                return Optional.of(bytes);
            }
        }
        return Optional.empty();
    }

    private Optional<byte[]> resolveFromDatabase(String className) {
        if (databaseStore != null) {
            Optional<byte[]> dbResult = databaseStore.load(className);
            if (dbResult.isPresent()) {
                byte[] bytes = dbResult.get();
                putIntoInMemoryRepository(className, bytes);
                // Warm Redis & Filesystem
                if (redisStore != null) {
                    try {
                        redisStore.save(className, bytes);
                    } catch (Exception ignored) {
                    }
                }
                if (fileSystemStore != null) {
                    try {
                        fileSystemStore.save(className, bytes);
                    } catch (Exception ignored) {
                    }
                }
                log.debug("Resolved {} from Tier [Database], warmed Redis and Filesystem", className);
                return Optional.of(bytes);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves all classes in a package combining across all tiers
     * where higher priority tiers override lower priority tiers.
     */
    public Map<String, byte[]> findClassesInPackage(String packageName, boolean recurse) {
        Map<String, byte[]> combined = new HashMap<>();

        // 1. Lower priority: DB
        if (databaseStore != null) {
            combined.putAll(databaseStore.loadPackage(packageName, recurse));
        }

        // 2. Medium-low priority: Filesystem (overrides DB)
        if (fileSystemStore != null) {
            combined.putAll(fileSystemStore.loadPackage(packageName, recurse));
        }

        // 3. Medium-high priority: Redis (overrides Filesystem)
        if (redisStore != null) {
            combined.putAll(redisStore.loadPackage(packageName, recurse));
        }

        // 4. Highest priority: ClassLoader & RAM (overrides Redis)
        addClassLoaderPackageClasses(packageName, recurse, combined);

        ramLock.lock();
        try {
            for (Map.Entry<String, byte[]> entry : inMemoryRepository.entrySet()) {
                String cn = entry.getKey();
                if (matchesPackage(cn, packageName, recurse)) {
                    combined.put(cn, entry.getValue());
                }
            }
        } finally {
            ramLock.unlock();
        }

        return combined;
    }

    private void addClassLoaderPackageClasses(String packageName, boolean recurse, Map<String, byte[]> target) {
        if (classLoader instanceof BytecodeProvider bp) {
            for (Map.Entry<String, byte[]> entry : bp.getAllBytecodes().entrySet()) {
                String cn = entry.getKey();
                if (matchesPackage(cn, packageName, recurse)) {
                    target.put(cn, entry.getValue());
                }
            }
        }

        if (classLoader == null) {
            return;
        }

        String packagePath = packageName.replace('.', '/');
        try {
            Enumeration<URL> urls = classLoader.getResources(packagePath);
            while (urls != null && urls.hasMoreElements()) {
                URL url = urls.nextElement();
                String protocol = url.getProtocol();
                if ("file".equalsIgnoreCase(protocol)) {
                    try {
                        File dir = new File(url.toURI());
                        if (dir.isDirectory()) {
                            scanDirectory(dir, packageName, recurse, target);
                        }
                    } catch (Exception ignored) {
                    }
                } else if ("jar".equalsIgnoreCase(protocol)) {
                    scanJarUrl(url, packageName, recurse, target);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private void scanDirectory(File dir, String currentPkg, boolean recurse, Map<String, byte[]> target) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory() && recurse) {
                String subPkg = currentPkg.isEmpty() ? file.getName() : currentPkg + "." + file.getName();
                scanDirectory(file, subPkg, recurse, target);
            } else if (file.isFile() && file.getName().endsWith(".class")) {
                String simpleName = file.getName().substring(0, file.getName().length() - 6);
                String fullClassName = currentPkg.isEmpty() ? simpleName : currentPkg + "." + simpleName;
                if (!target.containsKey(fullClassName)) {
                    try {
                        target.put(fullClassName, Files.readAllBytes(file.toPath()));
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    private void scanJarUrl(URL url, String packageName, boolean recurse, Map<String, byte[]> target) {
        try {
            URLConnection conn = url.openConnection();
            if (conn instanceof JarURLConnection jarConn) {
                JarFile jarFile = jarConn.getJarFile();
                String prefix = packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/";
                Enumeration<JarEntry> entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!entry.isDirectory() && name.startsWith(prefix) && name.endsWith(".class")) {
                        String rel = name.substring(prefix.length());
                        if (!recurse && rel.contains("/")) {
                            continue;
                        }
                        String className = name.substring(0, name.length() - 6).replace('/', '.');
                        if (!target.containsKey(className)) {
                            try (InputStream is = jarFile.getInputStream(entry)) {
                                target.put(className, is.readAllBytes());
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean matchesPackage(String fullClassName, String packageName, boolean recurse) {
        int lastDot = fullClassName.lastIndexOf('.');
        String pkg = lastDot > 0 ? fullClassName.substring(0, lastDot) : "";
        if (packageName.isEmpty()) {
            return recurse || pkg.isEmpty();
        }
        if (recurse) {
            return pkg.equals(packageName) || pkg.startsWith(packageName + ".");
        }
        return pkg.equals(packageName);
    }

    public Map<String, byte[]> getInMemoryRepository() {
        return new LockedMapView(inMemoryRepository, ramLock);
    }

    @Override
    public Map<String, byte[]> getAllBytecodes() {
        return getInMemoryRepository();
    }

    @Override
    public byte[] getBytecode(String className) {
        return findBytecode(className).orElse(null);
    }

    public ClassLoader getClassLoader() {
        return classLoader;
    }

    public void setClassLoader(ClassLoader classLoader) {
        this.classLoader = classLoader != null ? classLoader : ClassLoader.getSystemClassLoader();
    }

    public BytecodeStore getRedisStore() {
        return redisStore;
    }

    public BytecodeStore getFileSystemStore() {
        return fileSystemStore;
    }

    public BytecodeStore getDatabaseStore() {
        return databaseStore;
    }

    public void clearAllTiers() {
        ramLock.lock();
        try {
            inMemoryRepository.clear();
        } finally {
            ramLock.unlock();
        }
        if (redisStore != null) redisStore.clear();
        if (fileSystemStore != null) fileSystemStore.clear();
        if (databaseStore != null) databaseStore.clear();
    }

    /**
     * Thread-safe, non-carrier-pinning view of in-memory repository backed by ReentrantLock.
     */
    private static final class LockedMapView implements Map<String, byte[]> {
        private final LinkedHashMap<String, byte[]> delegate;
        private final java.util.concurrent.locks.ReentrantLock lock;

        private LockedMapView(LinkedHashMap<String, byte[]> delegate, java.util.concurrent.locks.ReentrantLock lock) {
            this.delegate = delegate;
            this.lock = lock;
        }

        @Override public int size() { lock.lock(); try { return delegate.size(); } finally { lock.unlock(); } }
        @Override public boolean isEmpty() { lock.lock(); try { return delegate.isEmpty(); } finally { lock.unlock(); } }
        @Override public boolean containsKey(Object key) { lock.lock(); try { return delegate.containsKey(key); } finally { lock.unlock(); } }
        @Override public boolean containsValue(Object value) { lock.lock(); try { return delegate.containsValue(value); } finally { lock.unlock(); } }
        @Override public byte[] get(Object key) { lock.lock(); try { return delegate.get(key); } finally { lock.unlock(); } }
        @Override public byte[] put(String key, byte[] value) { lock.lock(); try { return delegate.put(key, value); } finally { lock.unlock(); } }
        @Override public byte[] remove(Object key) { lock.lock(); try { return delegate.remove(key); } finally { lock.unlock(); } }
        @Override public void putAll(Map<? extends String, ? extends byte[]> m) { lock.lock(); try { delegate.putAll(m); } finally { lock.unlock(); } }
        @Override public void clear() { lock.lock(); try { delegate.clear(); } finally { lock.unlock(); } }
        @Override public java.util.Set<String> keySet() { lock.lock(); try { return new java.util.LinkedHashSet<>(delegate.keySet()); } finally { lock.unlock(); } }
        @Override public java.util.Collection<byte[]> values() { lock.lock(); try { return new java.util.ArrayList<>(delegate.values()); } finally { lock.unlock(); } }
        @Override public java.util.Set<Entry<String, byte[]>> entrySet() { lock.lock(); try { return new java.util.LinkedHashSet<>(delegate.entrySet()); } finally { lock.unlock(); } }
        @Override public boolean equals(Object o) { lock.lock(); try { return delegate.equals(o); } finally { lock.unlock(); } }
        @Override public int hashCode() { lock.lock(); try { return delegate.hashCode(); } finally { lock.unlock(); } }
        @Override public String toString() { lock.lock(); try { return delegate.toString(); } finally { lock.unlock(); } }
    }

    public static class Builder {
        private ClassLoader classLoader;
        private BytecodeStore redisStore;
        private BytecodeStore fileSystemStore;
        private BytecodeStore databaseStore;
        private TierResolutionOrder tierResolutionOrder = TierResolutionOrder.REDIS_FIRST;
        private int maxInMemoryEntries = DEFAULT_MAX_IN_MEMORY_ENTRIES;
        private boolean memoryAwareEvictionEnabled = DEFAULT_MEMORY_AWARE_EVICTION_ENABLED;
        private double memoryThresholdPercent = DEFAULT_MEMORY_THRESHOLD_PERCENT;
        private int memoryEvictionBatchSize = DEFAULT_MEMORY_EVICTION_BATCH_SIZE;

        @SuppressWarnings("unused")
        public Builder withClassLoader(ClassLoader classLoader) {
            this.classLoader = classLoader;
            return this;
        }

        public Builder withRedisStore(BytecodeStore redisStore) {
            this.redisStore = redisStore;
            return this;
        }

        public Builder withFileSystemStore(BytecodeStore fileSystemStore) {
            this.fileSystemStore = fileSystemStore;
            return this;
        }

        public Builder withDatabaseStore(BytecodeStore databaseStore) {
            this.databaseStore = databaseStore;
            return this;
        }

        public Builder withTierResolutionOrder(TierResolutionOrder tierResolutionOrder) {
            this.tierResolutionOrder = tierResolutionOrder;
            return this;
        }

        public Builder withMaxInMemoryEntries(int maxInMemoryEntries) {
            this.maxInMemoryEntries = maxInMemoryEntries;
            return this;
        }

        public Builder withMemoryAwareEviction(boolean enabled, double thresholdPercent, int batchSize) {
            this.memoryAwareEvictionEnabled = enabled;
            this.memoryThresholdPercent = thresholdPercent;
            this.memoryEvictionBatchSize = batchSize;
            return this;
        }

        public Builder withMemoryAwareEvictionEnabled(boolean enabled) {
            this.memoryAwareEvictionEnabled = enabled;
            return this;
        }

        public Builder withMemoryThresholdPercent(double thresholdPercent) {
            this.memoryThresholdPercent = thresholdPercent;
            return this;
        }

        public Builder withMemoryEvictionBatchSize(int batchSize) {
            this.memoryEvictionBatchSize = batchSize;
            return this;
        }

        public TieredBytecodeRegistry build() {
            return new TieredBytecodeRegistry(
                    classLoader, redisStore, fileSystemStore, databaseStore,
                    tierResolutionOrder, maxInMemoryEntries, memoryAwareEvictionEnabled,
                    memoryThresholdPercent, memoryEvictionBatchSize
            );
        }
    }
}
