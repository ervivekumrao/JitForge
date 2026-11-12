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
package umrao.compile.cache;

import umrao.compile.api.CompilationResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Thread-safe LRU in-memory cache for dynamic compilation results.
 *
 * @author Vivek Umrao
 */
public class LruCompilationCache implements CompilationCache {

    private final int capacity;
    private final Map<String, CompilationResult<?>> cacheMap;

    public static final int DEFAULT_CAPACITY = 1000;

    public LruCompilationCache() {
        this(resolveDefaultCapacity());
    }

    private static int resolveDefaultCapacity() {
        String sysProp = System.getProperty("jitforge.compilation.cache.capacity");
        if (sysProp != null && !sysProp.isBlank()) {
            try {
                return Integer.parseInt(sysProp.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        String env = System.getenv("COMPILATION_CACHE_CAPACITY");
        if (env != null && !env.isBlank()) {
            try {
                return Integer.parseInt(env.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return DEFAULT_CAPACITY;
    }

    public LruCompilationCache(int capacity) {
        this.capacity = capacity;
        this.cacheMap = new LinkedHashMap<>(capacity, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CompilationResult<?>> eldest) {
                return size() > LruCompilationCache.this.capacity;
            }
        };
    }

    public static String computeKey(String className, String sourceCode) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(className.getBytes(StandardCharsets.UTF_8));
            md.update((byte) ':');
            md.update(sourceCode.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            return className + ":" + sourceCode.hashCode();
        }
    }

    private final java.util.concurrent.locks.ReentrantLock lock = new java.util.concurrent.locks.ReentrantLock();

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<CompilationResult<T>> get(String key, Class<T> expectedType) {
        lock.lock();
        try {
            CompilationResult<?> result = cacheMap.get(key);
            if (result != null && result.getCompiledClass() != null && expectedType.isAssignableFrom(result.getCompiledClass())) {
                // Return cached wrapper with cached flag = true
                return Optional.of(new CompilationResult<>(
                        result.isSuccess(),
                        (Class<? extends T>) result.getCompiledClass(),
                        result.getDiagnostics(),
                        0,
                        true
                ));
            }
            return Optional.empty();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public <T> void put(String key, CompilationResult<T> result) {
        if (result != null && result.isSuccess()) {
            lock.lock();
            try {
                cacheMap.put(key, result);
            } finally {
                lock.unlock();
            }
        }
    }

    @Override
    public void invalidateAll() {
        lock.lock();
        try {
            cacheMap.clear();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int size() {
        lock.lock();
        try {
            return cacheMap.size();
        } finally {
            lock.unlock();
        }
    }
}
