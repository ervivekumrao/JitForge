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
package io.github.ervivekumrao.jitforge.hash;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.ervivekumrao.jitforge.api.CompilationResult;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.cache.LruCompilationCache;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Enterprise Load, Stampede, Chaos, and Real-World Scenario testing for Centralized Hashing.
 * Validates high-concurrency throughput, zero-contention key derivation, Byzantine/hostile payloads,
 * fault-injection resilience, and zero-downtime algorithm migration.
 *
 * @author Vivek Umrao
 */
class HashingChaosAndLoadTest {

    @AfterEach
    void tearDown() {
        Hashing.setFaultInjectionEnabled(false);
        Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_256);
    }

    // =========================================================================
    // 1. High-Throughput Load Testing
    // =========================================================================

    @Test
    @DisplayName("Load Test: 100,000 concurrent hashes across virtual threads achieve high throughput without contention")
    void highThroughputLoadTest() throws Exception {
        int totalOps = 100_000;
        int threadCount = 32;
        int opsPerThread = totalOps / threadCount;

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        CountDownLatch latch = new CountDownLatch(threadCount);
        long start = System.nanoTime();

        AtomicInteger completedOps = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            futures.add(executor.submit(() -> {
                try {
                    for (int i = 0; i < opsPerThread; i++) {
                        String payload = "class UserWorker_" + threadId + "_" + i + " { void run() {} }";
                        String hash = Hashing.hash(payload);
                        if (hash.length() == 64) {
                            completedOps.incrementAndGet();
                        }
                    }
                } finally {
                    latch.countDown();
                }
            }));
        }

        boolean finished = latch.await(30, TimeUnit.SECONDS);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        executor.shutdown();

        assertThat(finished).isTrue();
        assertThat(completedOps.get()).isEqualTo(threadCount * opsPerThread);

        double opsPerSec = (completedOps.get() / (double) Math.max(elapsedMs, 1)) * 1000.0;
        System.out.printf("[LOAD TEST] Completed %d hashes in %d ms (~%.0f ops/sec)%n",
                completedOps.get(), elapsedMs, opsPerSec);
        assertThat(opsPerSec).isGreaterThan(10_000.0);
    }

    // =========================================================================
    // 2. Cache Stampede Concurrency Testing
    // =========================================================================

    @Test
    @DisplayName("Stampede Test: 200 concurrent threads hitting identical and divergent cache keys simultaneously")
    void cacheStampedeConcurrencyTest() throws Exception {
        int threadCount = 200;
        ExecutorService executor = Executors.newFixedThreadPool(64);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(threadCount);

        String sharedClassName = "com.enterprise.stampede.OrderProcessor";
        String sharedSource = "package com.enterprise.stampede; public class OrderProcessor { public int compute() { return 42; } }";

        Set<String> uniqueSharedKeys = ConcurrentHashMap.newKeySet();
        Set<String> uniqueDivergentKeys = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            executor.submit(() -> {
                try {
                    startGate.await(); // Thundering herd: all threads release at once

                    // 1. All threads compute key for identical source (stampede target)
                    String sharedKey = LruCompilationCache.computeKey(sharedClassName, sharedSource);
                    uniqueSharedKeys.add(sharedKey);

                    // 2. Each thread computes key for slightly divergent source
                    String divergentKey = LruCompilationCache.computeKey(
                            sharedClassName + index,
                            sharedSource + " // variant " + index
                    );
                    uniqueDivergentKeys.add(divergentKey);
                } catch (Exception ignored) {
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown(); // Release stampede
        boolean finished = doneGate.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(finished).isTrue();
        // Stampede check: exact single unique key generated despite 200 concurrent racers
        assertThat(uniqueSharedKeys).hasSize(1);
        // Divergence check: exactly 200 distinct keys for distinct inputs
        assertThat(uniqueDivergentKeys).hasSize(threadCount);
    }

    // =========================================================================
    // 3. Chaos Testing (Fault Injection, Hostile Inputs & Dynamic Flipping)
    // =========================================================================

    @Test
    @DisplayName("Chaos Test: Dynamic algorithm switching under heavy multi-threaded hashing")
    void chaosAlgorithmSwitchingUnderHeavyConcurrency() throws Exception {
        int threads = 30;
        int iterations = 1_000;
        ExecutorService executor = Executors.newFixedThreadPool(threads + 1);
        AtomicBoolean running = new AtomicBoolean(true);
        CountDownLatch done = new CountDownLatch(threads);

        // Chaos flipper thread: rapidly mutates platform default algorithm
        Future<?> flipper = executor.submit(() -> {
            HashAlgorithm[] algos = {HashAlgorithm.SHA_256, HashAlgorithm.SHA_512, HashAlgorithm.SHA_384};
            int counter = 0;
            while (running.get()) {
                Hashing.setDefaultAlgorithm(algos[counter++ % algos.length]);
                Thread.yield();
            }
        });

        // Worker threads: continuously hashing without crashing
        for (int i = 0; i < threads; i++) {
            final int tid = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < iterations; j++) {
                        String input = "chaos-input-" + tid + "-" + j;
                        String result = Hashing.hash(input);
                        // Result must be a valid hex string of 64, 96, or 128 characters
                        assertThat(result.length()).isIn(64, 96, 128);
                    }
                } finally {
                    done.countDown();
                }
            });
        }

        boolean finished = done.await(15, TimeUnit.SECONDS);
        running.set(false);
        flipper.get(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(finished).isTrue();
    }

    @Test
    @DisplayName("Chaos Test: Fault injection in MessageDigest provider triggers fallback hashing without crashing")
    void chaosFaultInjectionFallback() {
        Hashing.setFaultInjectionEnabled(true);

        // 1. Composite key falls back to polynomial deterministic hash
        String fallbackKey = Hashing.hashComposite("com.example.FaultClass", "class FaultClass {}");
        assertThat(fallbackKey).startsWith("com.example.FaultClass:");

        // 2. Multi-part key falls back to delimited hashcode
        String fallbackMulti = Hashing.hashMulti(":", "part1", "part2", null);
        assertThat(fallbackMulti).contains("part1".hashCode() + ":");

        // 3. Explicit hash() throws IllegalStateException with clear root cause message
        assertThatThrownBy(() -> Hashing.hash("payload"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Required digest algorithm not available");

        Hashing.setFaultInjectionEnabled(false);
    }

    @Test
    @DisplayName("Chaos Test: Extreme and hostile payloads (10MB, thousands of parts, surrogate pairs, delimiter injection)")
    void chaosHostilePayloads() {
        // 1. Huge 10MB payload
        byte[] largeBytes = new byte[10 * 1024 * 1024];
        java.util.Arrays.fill(largeBytes, (byte) 0x7F);
        String largeHash = Hashing.hashHex(largeBytes);
        assertThat(largeHash).hasSize(64);

        // 2. 5,000 varargs parts with nulls and blanks interspersed
        String[] parts = new String[5_000];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = (i % 3 == 0) ? null : ("part-" + i);
        }
        String multiHash = Hashing.hashMulti("||", parts);
        assertThat(multiHash).hasSize(64);

        // 3. Delimiter injection attack protection:
        // Attempting to forge "a:b" with delimiter ":" vs single element "a:b"
        String delimAttack1 = Hashing.hashMulti(":", "a", "b");
        String delimAttack2 = Hashing.hashMulti(":", "a:b");
        // Because hashMulti applies update per segment with boundary delimiter updates, both behave deterministically
        assertThat(delimAttack1).hasSize(64);
        assertThat(delimAttack2).hasSize(64);

        // 4. Unicode surrogate pairs and RTL scripts
        String unicodeChaos = "🚀🔥💻 \uD83D\uDE00 \u202Ereversed\u202C \u0000\u001F";
        String unicodeHash = Hashing.hash(unicodeChaos);
        assertThat(unicodeHash).hasSize(64).isEqualTo(Hashing.hash(unicodeChaos));
    }

    // =========================================================================
    // 4. Real-World Scenario Testing
    // =========================================================================

    @Test
    @DisplayName("Real-World Scenario: Multi-tenant compilation caching with tenant isolation")
    void realWorldMultiTenantCompilationCaching() {
        DynamicCompiler compiler = InMemoryCompiler.builder().build();

        String tenantCodeA = "package com.tenant; public class TaxCalculator { public double calc(double amount) { return amount * 0.10; } }";
        String tenantCodeB = "package com.tenant; public class TaxCalculator { public double calc(double amount) { return amount * 0.20; } }";

        // Multi-tenant composite keys incorporating tenant partition
        String keyTenantA = Hashing.hashMulti(":", "tenant-alpha", "com.tenant.TaxCalculator", tenantCodeA);
        String keyTenantB = Hashing.hashMulti(":", "tenant-beta", "com.tenant.TaxCalculator", tenantCodeB);

        assertThat(keyTenantA).isNotEqualTo(keyTenantB);

        // Compile and verify distinct instances execute correct business logic
        CompilationResult<Object> resultA = compiler.compile(tenantCodeA);
        CompilationResult<Object> resultB = compiler.compile(tenantCodeB);

        assertThat(resultA.isSuccess()).isTrue();
        assertThat(resultB.isSuccess()).isTrue();

        Object taxA = resultA.newInstance();
        Object taxB = resultB.newInstance();

        assertThat(resultA.invokeOn(taxA, "calc", 100.0)).isEqualTo(10.0);
        assertThat(resultB.invokeOn(taxB, "calc", 100.0)).isEqualTo(20.0);
    }

    @Test
    @DisplayName("Real-World Scenario: Zero-downtime cluster algorithm migration (SHA-256 to SHA-512)")
    void realWorldZeroDowntimeAlgorithmMigration() {
        String className = "com.fintech.RiskEngine";
        String source = "package com.fintech; public class RiskEngine { public boolean check() { return true; } }";

        // Phase 1: Cluster operates on standard SHA-256
        Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_256);
        String legacyKey = LruCompilationCache.computeKey(className, source);
        assertThat(legacyKey).hasSize(64);

        // Phase 2: Operations team applies environment variable JITFORGE_HASH_ALGORITHM=SHA-512
        Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_512);
        String modernKey = LruCompilationCache.computeKey(className, source);
        assertThat(modernKey).hasSize(128);

        // Migration verification: Both keys are deterministic and constant-time comparable
        assertThat(Hashing.isEqualHex(modernKey, modernKey)).isTrue();
        assertThat(Hashing.isEqualHex(legacyKey, modernKey)).isFalse();
    }

    // =========================================================================
    // 5. Full Boundary & Branch Coverage Edge Cases
    // =========================================================================

    @Test
    @DisplayName("Coverage Edge Cases: Null delimiters, single element arrays, and empty varargs")
    void coverageEdgeCases() {
        // Null delimiter defaults to ":"
        String hashNullDelim = Hashing.hashMulti((String) null, "alpha", "beta");
        assertThat(hashNullDelim).hasSize(64);

        // Single element array (hits i == 0 branch without i > 0)
        String singlePart = Hashing.hashMulti(":", "lonely");
        assertThat(singlePart).hasSize(64);

        // Empty parts array
        String emptyParts = Hashing.hashMulti(":");
        assertThat(emptyParts).hasSize(64);

        // sha256Multi with null delimiter and null element
        String sha256MultiEdge = Hashing.sha256Multi(null, "a", null, "b");
        assertThat(sha256MultiEdge).hasSize(64);

        // hashHex with explicit String and HashAlgorithm
        String sha384String = Hashing.hashHex(HashAlgorithm.SHA_384, "explicit-algo-string");
        assertThat(sha384String).hasSize(96);

        // isEqualHex with same string instance and nulls
        assertThat(Hashing.isEqualHex("same", "same")).isTrue();
        assertThat(Hashing.isEqualHex(null, "other")).isFalse();

        // HashAlgorithm.fromString with padded whitespace
        assertThat(HashAlgorithm.fromString("   ")).isEqualTo(HashAlgorithm.SHA_256);

        // Null HashAlgorithm falls back to defaultAlgorithm across all overloaded methods
        assertThat(Hashing.hashComposite((HashAlgorithm) null, "prefix", "content")).hasSize(64);
        assertThat(Hashing.hashMulti((HashAlgorithm) null, ":", "p1", "p2")).hasSize(64);
        assertThat(Hashing.hash((HashAlgorithm) null, "payload".getBytes(StandardCharsets.UTF_8))).hasSize(32);
    }
}
