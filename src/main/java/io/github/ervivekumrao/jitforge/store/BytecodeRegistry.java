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

import java.util.Map;
import java.util.Optional;

/**
 * Interface contract coordinating multi-tier dynamic class persistence and resolution across:
 * <b>ClassLoader &gt; Redis &gt; Filesystem &gt; Database</b>.
 *
 * @author Vivek Umrao
 */
public interface BytecodeRegistry extends BytecodeProvider {

    /**
     * Resolves bytecode for a class following the configured tier priority chain.
     *
     * @param className fully qualified class name
     * @return Optional containing the bytecode bytes, or empty if not found
     */
    Optional<byte[]> findBytecode(String className);

    /**
     * Persists bytecode to all active configured storage tiers.
     *
     * @param className fully qualified class name
     * @param bytecode  compiled class bytes
     */
    void save(String className, byte[] bytecode);

    /**
     * Returns the in-memory RAM bytecode repository map.
     */
    Map<String, byte[]> getInMemoryRepository();

    /**
     * Returns the active parent/delegating ClassLoader.
     */
    ClassLoader getClassLoader();

    /**
     * Updates the ClassLoader used for dependency resolution.
     */
    void setClassLoader(ClassLoader classLoader);

    /**
     * Clears all cached bytecodes across all active tiers (RAM, Redis, Filesystem, DB).
     */
    void clearAllTiers();

    /**
     * Returns the tier resolution order priority.
     */
    TierResolutionOrder getTierResolutionOrder();

    /**
     * Updates the tier resolution order priority.
     */
    void setTierResolutionOrder(TierResolutionOrder tierResolutionOrder);

    /**
     * Returns the configured Redis BytecodeStore, or null if disabled.
     */
    BytecodeStore getRedisStore();

    /**
     * Returns the configured Filesystem BytecodeStore, or null if disabled.
     */
    BytecodeStore getFileSystemStore();

    /**
     * Returns the configured Database BytecodeStore, or null if disabled.
     */
    BytecodeStore getDatabaseStore();

    /**
     * Returns the maximum entries retained in the L1 RAM tier.
     */
    int getMaxInMemoryEntries();

    /**
     * Indicates whether heap memory pressure-aware eviction is active.
     */
    boolean isMemoryAwareEvictionEnabled();

    /**
     * Returns the heap memory threshold percent triggering proactive eviction.
     */
    double getMemoryThresholdPercent();

    /**
     * Returns the number of entries evicted per memory pressure batch.
     */
    int getMemoryEvictionBatchSize();
}
