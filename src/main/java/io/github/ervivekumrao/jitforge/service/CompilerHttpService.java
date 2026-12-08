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
package io.github.ervivekumrao.jitforge.service;

import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.security.SandboxedExecutor;
import io.github.ervivekumrao.jitforge.security.SecurityPolicy;
import io.github.ervivekumrao.jitforge.security.SubprocessExecutor;
import io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig;
import io.github.ervivekumrao.jitforge.service.handler.*;
import io.github.ervivekumrao.jitforge.store.BytecodeRegistry;
import io.github.ervivekumrao.jitforge.store.BytecodeStore;
import io.github.ervivekumrao.jitforge.store.DatabaseBytecodeStore;
import io.github.ervivekumrao.jitforge.store.FileSystemBytecodeStore;
import io.github.ervivekumrao.jitforge.store.RedisBytecodeStore;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Enterprise HTTP REST microservice orchestrating dynamic Java compilation,
 * reflection-free execution, bytecode distribution, and 4-tier storage (ClassLoader &gt; Redis &gt; Filesystem &gt; DB).
 * <p>
 * Adheres to SOLID design principles:
 * - Single Responsibility: routing and lifecycle management only.
 * - Dependency Inversion: depends on DynamicCompiler and BytecodeRegistry abstractions.
 * - 12-Factor App: configurable via CompilerServiceConfig.
 *
 * @author Vivek Umrao
 */
@SuppressWarnings("unused")
public class CompilerHttpService {

    private static final Logger log = LoggerFactory.getLogger(CompilerHttpService.class);

    private final int port;
    private final DynamicCompiler compiler;
    private final BytecodeRegistry registry;
    private final long startTimeMs;
    private final CompilerServiceConfig config;

    private final SandboxedExecutor sandboxedExecutor;
    private final boolean ownsSandboxedExecutor;
    private HttpServer server;
    private ExecutorService executor;

    public CompilerHttpService(int port, DynamicCompiler compiler, BytecodeRegistry registry) {
        this(CompilerServiceConfig.builder().port(port).build(), compiler, registry, new SandboxedExecutor(), true);
    }

    public CompilerHttpService(int port, DynamicCompiler compiler, BytecodeRegistry registry, SandboxedExecutor sandboxedExecutor) {
        this(CompilerServiceConfig.builder().port(port).build(), compiler, registry, sandboxedExecutor, false);
    }

    public CompilerHttpService(CompilerServiceConfig config, DynamicCompiler compiler, BytecodeRegistry registry, SandboxedExecutor sandboxedExecutor) {
        this(config, compiler, registry, sandboxedExecutor, false);
    }

    private CompilerHttpService(CompilerServiceConfig config, DynamicCompiler compiler, BytecodeRegistry registry,
                                SandboxedExecutor sandboxedExecutor, boolean ownsSandboxedExecutor) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.port = config.port();
        this.compiler = Objects.requireNonNull(compiler, "compiler must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.sandboxedExecutor = sandboxedExecutor != null ? sandboxedExecutor : new SandboxedExecutor();
        this.ownsSandboxedExecutor = ownsSandboxedExecutor || sandboxedExecutor == null;
        this.startTimeMs = System.currentTimeMillis();
    }

    public static CompilerHttpService fromEnvironment() {
        return fromConfig(CompilerServiceConfig.fromEnvironment());
    }

    public static CompilerHttpService fromConfig(CompilerServiceConfig config) {
        Objects.requireNonNull(config, "config must not be null");

        // 1. Filesystem Store (Tier 3) with graceful fallback
        BytecodeStore fileSystemStore;
        try {
            fileSystemStore = new FileSystemBytecodeStore(config.storageDir());
        } catch (Exception e) {
            log.warn("Failed initializing filesystem store at {} - falling back to build/compiler-storage: {}",
                    config.storageDir(), e.getMessage());
            fileSystemStore = new FileSystemBytecodeStore(Path.of("build/compiler-storage"));
        }

        // 2. Redis Store (Tier 2) with full connection pooling and customization
        BytecodeStore redisStore;
        if (config.redisHost() != null && !config.redisHost().isBlank()) {
            try {
                redisStore = RedisBytecodeStore.builder()
                        .host(config.redisHost())
                        .port(config.redisPort())
                        .password(config.redisPassword())
                        .keyPrefix(config.redisKeyPrefix())
                        .dbIndex(config.redisDbIndex())
                        .keyTtlSeconds(config.redisKeyTtlSeconds())
                        .pool(config.redisPoolMaxTotal(), config.redisPoolMaxIdle(), config.redisPoolMinIdle())
                        .timeoutMs(config.redisTimeoutMs())
                        .ssl(config.redisSsl())
                        .build();
                log.info("Initialized Redis cache at {}:{} (db: {}, prefix: {})",
                        config.redisHost(), config.redisPort(), config.redisDbIndex(), config.redisKeyPrefix());
            } catch (Exception e) {
                log.warn("Failed connecting to Redis at {}:{} - using in-memory fallback",
                        config.redisHost(), config.redisPort(), e);
                redisStore = RedisBytecodeStore.inMemory(config.redisKeyPrefix());
            }
        } else {
            redisStore = RedisBytecodeStore.inMemory(config.redisKeyPrefix());
        }

        // 3. Database Store (Tier 4)
        BytecodeStore dbStore;
        if (config.dbUrl() != null && !config.dbUrl().isBlank()) {
            try {
                dbStore = new DatabaseBytecodeStore(config.dbUrl(), config.dbUser(), config.dbPassword());
                log.info("Initialized SQL database store at {}", config.dbUrl());
            } catch (Exception e) {
                log.warn("Failed connecting to database at {} - using in-memory H2 fallback", config.dbUrl(), e);
                dbStore = DatabaseBytecodeStore.h2InMemory("service_bytecode_db");
            }
        } else {
            dbStore = DatabaseBytecodeStore.h2InMemory("service_bytecode_db");
        }

        SecurityPolicy effectivePolicy = config.sandboxEnabled() ? SecurityPolicy.strict() : SecurityPolicy.permissive();

        InMemoryCompiler.Builder compilerBuilder = InMemoryCompiler.builder()
                .withSecurityPolicy(effectivePolicy)
                .withRedisStore(redisStore)
                .withFileSystemStore(fileSystemStore)
                .withDatabaseStore(dbStore)
                .withTierResolutionOrder(config.tierResolutionOrder())
                .withMaxInMemoryEntries(config.maxInMemoryEntries())
                .withMemoryAwareEviction(config.memoryAwareEvictionEnabled(),
                        config.memoryThresholdPercent(), config.memoryEvictionBatchSize())
                .withCacheCapacity(config.compilationCacheCapacity());

        // Scan extra classpath directory for domain JARs and mounted dependencies
        if (config.extraClasspathDir() != null && Files.exists(config.extraClasspathDir())) {
            try {
                if (Files.isDirectory(config.extraClasspathDir())) {
                    try (var stream = Files.walk(config.extraClasspathDir())) {
                        stream.filter(Files::isRegularFile)
                              .filter(p -> p.toString().endsWith(".jar") || p.toString().endsWith(".zip"))
                              .forEach(jar -> {
                                  compilerBuilder.addClasspath(jar.toFile());
                                  log.info("Registered external classpath dependency: {}", jar);
                              });
                    }
                } else {
                    compilerBuilder.addClasspath(config.extraClasspathDir().toFile());
                    log.info("Registered external classpath file: {}", config.extraClasspathDir());
                }
            } catch (Exception e) {
                log.warn("Failed scanning extra classpath directory {}: {}", config.extraClasspathDir(), e.getMessage());
            }
        }

        DynamicCompiler dynamicCompiler = compilerBuilder.build();
        SandboxedExecutor sandboxedExecutor = new SandboxedExecutor(java.time.Duration.ofSeconds(config.executionTimeoutSeconds()));

        return new CompilerHttpService(config, dynamicCompiler, dynamicCompiler.getTieredRegistry(), sandboxedExecutor, true);
    }

    private final java.util.concurrent.locks.ReentrantLock lifecycleLock = new java.util.concurrent.locks.ReentrantLock();

    /**
     * Starts the HTTP server and registers endpoints.
     */
    public void start() throws IOException {
        lifecycleLock.lock();
        try {
            if (server != null) {
                return;
            }

            executor = Executors.newVirtualThreadPerTaskExecutor();
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.setExecutor(executor);

            SecurityFilter securityFilter = new SecurityFilter(
                    config.authEnabled(),
                    config.apiKeys(),
                    config.corsAllowedOrigins()
            );

            // Register standard probes (Health, Live, Ready)
            registerContext("/api/health", new HealthHandler(startTimeMs), securityFilter);
            registerContext("/health", new HealthHandler(startTimeMs), securityFilter);
            registerContext("/api/live", new LiveHandler(startTimeMs), securityFilter);
            registerContext("/live", new LiveHandler(startTimeMs), securityFilter);
            registerContext("/api/ready", new ReadyHandler(compiler, registry, startTimeMs), securityFilter);
            registerContext("/ready", new ReadyHandler(compiler, registry, startTimeMs), securityFilter);

            // Register Prometheus Metrics endpoint
            if (config.metricsEnabled()) {
                registerContext("/api/metrics", new MetricsHandler(registry, startTimeMs), securityFilter);
                registerContext("/metrics", new MetricsHandler(registry, startTimeMs), securityFilter);
            }

            // Register Core Business REST API endpoints
            registerContext("/api/tiers", new TiersStatusHandler(registry), securityFilter);
            registerContext("/api/compile", new CompileHandler(compiler), securityFilter);
            SubprocessExecutor subprocessExecutor = new SubprocessExecutor(
                    java.time.Duration.ofSeconds(config.executionTimeoutSeconds()),
                    config.subprocessMaxHeapMb()
            );
            registerContext("/api/execute", new ExecuteHandler(
                    compiler, registry, sandboxedExecutor, config.executionIsolation(), subprocessExecutor
            ), securityFilter);
            registerContext("/api/bytecode", new BytecodeHandler(compiler, registry), securityFilter);
            registerContext("/api/classes", new BytecodeHandler(compiler, registry), securityFilter);

            server.start();
            log.info("JitForge HTTP service started on port {} (auth: {}, metrics: {})",
                    server.getAddress().getPort(), config.authEnabled(), config.metricsEnabled());
        } finally {
            lifecycleLock.unlock();
        }
    }

    private void registerContext(String path, HttpHandler handler, SecurityFilter filter) {
        HttpContext context = server.createContext(path, handler);
        if (filter != null) {
            context.getFilters().add(filter);
        }
    }

    /**
     * Gracefully stops the HTTP server and shuts down executor threads.
     */
    public void stop() {
        lifecycleLock.lock();
        try {
            if (server != null) {
                server.stop(1);
                server = null;
            }
            if (executor != null) {
                executor.shutdown();
                executor = null;
            }
            if (ownsSandboxedExecutor && sandboxedExecutor != null) {
                sandboxedExecutor.shutdown();
            }
            if (registry != null && registry.getRedisStore() instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                }
            }
            log.info("JitForge HTTP service stopped.");
        } finally {
            lifecycleLock.unlock();
        }
    }

    public boolean isRunning() {
        lifecycleLock.lock();
        try {
            return server != null;
        } finally {
            lifecycleLock.unlock();
        }
    }

    public int getPort() {
        if (server != null) {
            return server.getAddress().getPort();
        }
        return port;
    }

    public DynamicCompiler getCompiler() {
        return compiler;
    }

    public BytecodeRegistry getRegistry() {
        return registry;
    }

    public CompilerServiceConfig getConfig() {
        return config;
    }
}
