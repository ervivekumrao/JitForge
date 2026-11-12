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

/**
 * Configurable resolution priority for the multi-tier bytecode storage hierarchy.
 *
 * @author Vivek Umrao
 */
public enum TierResolutionOrder {
    /**
     * Default cloud-native multi-node priority:
     * ClassLoader (RAM) &gt; Redis (Cluster Cache) &gt; Filesystem (Pod Local) &gt; Database (SQL)
     */
    REDIS_FIRST,

    /**
     * Local storage prioritized over network cache (ideal for fast local NVMe SSDs or single-node deployments):
     * ClassLoader (RAM) &gt; Filesystem (Local NVMe/SSD) &gt; Redis (Cluster Cache) &gt; Database (SQL)
     */
    FILESYSTEM_FIRST;

    public static TierResolutionOrder fromString(String val) {
        if (val == null || val.isBlank()) {
            return REDIS_FIRST;
        }
        String normalized = val.trim().toUpperCase().replace('-', '_');
        if (normalized.equals("LOCAL_FIRST") || normalized.equals("FILESYSTEM_FIRST") || normalized.equals("FS_FIRST")) {
            return FILESYSTEM_FIRST;
        }
        return REDIS_FIRST;
    }
}
