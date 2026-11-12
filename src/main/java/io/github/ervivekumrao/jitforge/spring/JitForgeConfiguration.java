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
package io.github.ervivekumrao.jitforge.spring;

import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.security.SecurityPolicy;
import io.github.ervivekumrao.jitforge.service.CompilerHttpService;
import io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig;
import io.github.ervivekumrao.jitforge.store.BytecodeStore;
import io.github.ervivekumrao.jitforge.store.DatabaseBytecodeStore;
import io.github.ervivekumrao.jitforge.store.FileSystemBytecodeStore;
import io.github.ervivekumrao.jitforge.store.RedisBytecodeStore;
import io.github.ervivekumrao.jitforge.store.TierResolutionOrder;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Enterprise Spring Integration Factory for JitForge.
 * Enables zero-boilerplate embedding of {@link DynamicCompiler} and {@link TieredBytecodeRegistry}
 * in Spring Boot, Micronaut, and Quarkus applications.
 *
 * @author Vivek Umrao
 */
public class JitForgeConfiguration {

    private final CompilerServiceConfig config;

    public JitForgeConfiguration() {
        this(CompilerServiceConfig.fromEnvironment());
    }

    public JitForgeConfiguration(CompilerServiceConfig config) {
        this.config = config != null ? config : CompilerServiceConfig.fromEnvironment();
    }

    /**
     * Instantiates a fully configured DynamicCompiler using application configuration.
     */
    public DynamicCompiler createCompiler(DataSource optionalDataSource) {
        BytecodeStore fsStore = new FileSystemBytecodeStore(config.storageDir());

        BytecodeStore redisStore;
        if (config.redisHost() != null && !config.redisHost().isBlank()) {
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
        } else {
            redisStore = RedisBytecodeStore.inMemory(config.redisKeyPrefix());
        }

        BytecodeStore dbStore;
        if (optionalDataSource != null) {
            dbStore = new DatabaseBytecodeStore(optionalDataSource);
        } else if (config.dbUrl() != null && !config.dbUrl().isBlank()) {
            dbStore = new DatabaseBytecodeStore(config.dbUrl(), config.dbUser(), config.dbPassword());
        } else {
            dbStore = DatabaseBytecodeStore.h2InMemory("spring_jitforge_db");
        }

        SecurityPolicy policy = config.sandboxEnabled() ? SecurityPolicy.strict() : SecurityPolicy.permissive();

        return InMemoryCompiler.builder()
                .withSecurityPolicy(policy)
                .withFileSystemStore(fsStore)
                .withRedisStore(redisStore)
                .withDatabaseStore(dbStore)
                .withTierResolutionOrder(config.tierResolutionOrder())
                .withMaxInMemoryEntries(config.maxInMemoryEntries())
                .withMemoryAwareEviction(config.memoryAwareEvictionEnabled(),
                        config.memoryThresholdPercent(), config.memoryEvictionBatchSize())
                .withCacheCapacity(config.compilationCacheCapacity())
                .build();
    }

    /**
     * Starts an embedded JitForge HTTP server daemon alongside the hosting application.
     */
    public CompilerHttpService startEmbeddedServer(DynamicCompiler compiler) throws Exception {
        CompilerHttpService service = new CompilerHttpService(config, compiler, compiler.getTieredRegistry(), null);
        service.start();
        return service;
    }
}
