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
package io.github.ervivekumrao.jitforge.service.metrics;

import io.github.ervivekumrao.jitforge.store.BytecodeRegistry;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe Prometheus and OpenMetrics exporter for JitForge microservice.
 * Tracks compilation statistics, execution latency, storage tier sizes, and JVM heap.
 *
 * @author Vivek Umrao
 */
public class JitForgeMetrics {

    private static final JitForgeMetrics INSTANCE = new JitForgeMetrics();

    private final AtomicLong compilationsTotal = new AtomicLong(0);
    private final AtomicLong compilationsSuccess = new AtomicLong(0);
    private final AtomicLong compilationsFailed = new AtomicLong(0);
    private final AtomicLong compilationDurationNanosTotal = new AtomicLong(0);

    private final AtomicLong executionsTotal = new AtomicLong(0);
    private final AtomicLong executionsSuccess = new AtomicLong(0);
    private final AtomicLong executionsFailed = new AtomicLong(0);
    private final AtomicLong executionDurationNanosTotal = new AtomicLong(0);

    private final AtomicLong cacheHits = new AtomicLong(0);
    private final AtomicLong cacheMisses = new AtomicLong(0);

    public static JitForgeMetrics getInstance() {
        return INSTANCE;
    }

    public void recordCompilation(boolean success, long durationNanos) {
        compilationsTotal.incrementAndGet();
        if (success) {
            compilationsSuccess.incrementAndGet();
        } else {
            compilationsFailed.incrementAndGet();
        }
        compilationDurationNanosTotal.addAndGet(Math.max(0, durationNanos));
    }

    public void recordExecution(boolean success, long durationNanos) {
        executionsTotal.incrementAndGet();
        if (success) {
            executionsSuccess.incrementAndGet();
        } else {
            executionsFailed.incrementAndGet();
        }
        executionDurationNanosTotal.addAndGet(Math.max(0, durationNanos));
    }

    public void recordCacheHit() {
        cacheHits.incrementAndGet();
    }

    public void recordCacheMiss() {
        cacheMisses.incrementAndGet();
    }

    public long getCompilationsTotal() {
        return compilationsTotal.get();
    }

    public long getCompilationsSuccess() {
        return compilationsSuccess.get();
    }

    public long getCompilationsFailed() {
        return compilationsFailed.get();
    }

    public long getExecutionsTotal() {
        return executionsTotal.get();
    }

    public long getExecutionsSuccess() {
        return executionsSuccess.get();
    }

    public long getExecutionsFailed() {
        return executionsFailed.get();
    }

    public long getCacheHits() {
        return cacheHits.get();
    }

    public long getCacheMisses() {
        return cacheMisses.get();
    }

    public void reset() {
        compilationsTotal.set(0);
        compilationsSuccess.set(0);
        compilationsFailed.set(0);
        compilationDurationNanosTotal.set(0);
        executionsTotal.set(0);
        executionsSuccess.set(0);
        executionsFailed.set(0);
        executionDurationNanosTotal.set(0);
        cacheHits.set(0);
        cacheMisses.set(0);
    }

    /**
     * Formats metrics in standard Prometheus / OpenMetrics text representation.
     */
    public String toPrometheusText(TieredBytecodeRegistry registry, long serviceStartTimeMs) {
        return toPrometheusText((BytecodeRegistry) registry, serviceStartTimeMs);
    }

    /**
     * Formats metrics in standard Prometheus / OpenMetrics text representation using BytecodeRegistry interface.
     */
    public String toPrometheusText(BytecodeRegistry registry, long serviceStartTimeMs) {
        StringBuilder sb = new StringBuilder(1024);

        long uptimeSeconds = (System.currentTimeMillis() - serviceStartTimeMs) / 1000;
        sb.append("# HELP jitforge_uptime_seconds JitForge service uptime in seconds\n")
          .append("# TYPE jitforge_uptime_seconds gauge\n")
          .append("jitforge_uptime_seconds ").append(uptimeSeconds).append("\n\n");

        sb.append("# HELP jitforge_compilations_total Total dynamic compilation attempts\n")
          .append("# TYPE jitforge_compilations_total counter\n")
          .append("jitforge_compilations_total{status=\"success\"} ").append(compilationsSuccess.get()).append("\n")
          .append("jitforge_compilations_total{status=\"failed\"} ").append(compilationsFailed.get()).append("\n")
          .append("jitforge_compilations_total{status=\"total\"} ").append(compilationsTotal.get()).append("\n\n");

        double avgCompileSec = compilationsTotal.get() > 0
                ? (compilationDurationNanosTotal.get() / 1_000_000_000.0) / compilationsTotal.get()
                : 0.0;
        sb.append("# HELP jitforge_compilation_duration_seconds_total Total duration of compilations in seconds\n")
          .append("# TYPE jitforge_compilation_duration_seconds_total counter\n")
          .append("jitforge_compilation_duration_seconds_total ").append(compilationDurationNanosTotal.get() / 1_000_000_000.0).append("\n\n");

        sb.append("# HELP jitforge_executions_total Total dynamic class execution attempts\n")
          .append("# TYPE jitforge_executions_total counter\n")
          .append("jitforge_executions_total{status=\"success\"} ").append(executionsSuccess.get()).append("\n")
          .append("jitforge_executions_total{status=\"failed\"} ").append(executionsFailed.get()).append("\n")
          .append("jitforge_executions_total{status=\"total\"} ").append(executionsTotal.get()).append("\n\n");

        sb.append("# HELP jitforge_cache_requests_total Compilation cache hit and miss count\n")
          .append("# TYPE jitforge_cache_requests_total counter\n")
          .append("jitforge_cache_requests_total{result=\"hit\"} ").append(cacheHits.get()).append("\n")
          .append("jitforge_cache_requests_total{result=\"miss\"} ").append(cacheMisses.get()).append("\n\n");

        if (registry != null) {
            int l1 = registry.getInMemoryRepository() != null ? registry.getInMemoryRepository().size() : 0;
            int l2 = registry.getRedisStore() != null ? registry.getRedisStore().size() : 0;
            int l3 = registry.getFileSystemStore() != null ? registry.getFileSystemStore().size() : 0;
            int l4 = registry.getDatabaseStore() != null ? registry.getDatabaseStore().size() : 0;

            sb.append("# HELP jitforge_storage_entries Number of bytecode entries across tiers\n")
              .append("# TYPE jitforge_storage_entries gauge\n")
              .append("jitforge_storage_entries{tier=\"l1_memory\"} ").append(l1).append("\n")
              .append("jitforge_storage_entries{tier=\"l2_redis\"} ").append(l2).append("\n")
              .append("jitforge_storage_entries{tier=\"l3_filesystem\"} ").append(l3).append("\n")
              .append("jitforge_storage_entries{tier=\"l4_database\"} ").append(l4).append("\n\n");
        }

        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
        MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();

        sb.append("# HELP jitforge_memory_bytes JVM memory usage in bytes\n")
          .append("# TYPE jitforge_memory_bytes gauge\n")
          .append("jitforge_memory_bytes{area=\"heap_used\"} ").append(heapUsage.getUsed()).append("\n")
          .append("jitforge_memory_bytes{area=\"heap_max\"} ").append(heapUsage.getMax()).append("\n")
          .append("jitforge_memory_bytes{area=\"heap_committed\"} ").append(heapUsage.getCommitted()).append("\n")
          .append("jitforge_memory_bytes{area=\"non_heap_used\"} ").append(nonHeapUsage.getUsed()).append("\n\n");

        return sb.toString();
    }
}
