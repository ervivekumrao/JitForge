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
package io.github.ervivekumrao.jitforge.service.handler;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

import java.io.IOException;

/**
 * Endpoint reporting status of all 4 storage tiers:
 * ClassLoader (RAM) &gt; Redis (Cache) &gt; Filesystem (Volume) &gt; DB (External SQL Database).
 *
 * @author Vivek Umrao
 */
import io.github.ervivekumrao.jitforge.store.BytecodeRegistry;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

public class TiersStatusHandler implements HttpHandler {

    private final BytecodeRegistry registry;

    public TiersStatusHandler(BytecodeRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            HttpJsonResponder.sendError(exchange, 405, "Method Not Allowed. Use GET.");
            return;
        }

        int ramCount = registry != null ? registry.getInMemoryRepository().size() : 0;
        String redisType = registry != null && registry.getRedisStore() != null
                ? registry.getRedisStore().getStorageType() : "DISABLED";
        String fsType = registry != null && registry.getFileSystemStore() != null
                ? registry.getFileSystemStore().getStorageType() : "DISABLED";
        String dbType = registry != null && registry.getDatabaseStore() != null
                ? registry.getDatabaseStore().getStorageType() : "DISABLED";

        String json = String.format(
                "{\"tier1_classloader\":{\"status\":\"ACTIVE\",\"inMemoryCachedClasses\":%d}," +
                "\"tier2_redis\":{\"status\":\"ACTIVE\",\"type\":\"%s\"}," +
                "\"tier3_filesystem\":{\"status\":\"ACTIVE\",\"type\":\"%s\"}," +
                "\"tier4_database\":{\"status\":\"ACTIVE\",\"type\":\"%s\"}}",
                ramCount, redisType, fsType, dbType
        );
        HttpJsonResponder.sendJson(exchange, 200, json);
    }
}
