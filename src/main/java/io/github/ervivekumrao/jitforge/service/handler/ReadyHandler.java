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
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

import java.io.IOException;

/**
 * Kubernetes Readiness Probe handler (/api/ready).
 * Verifies that the internal compiler and active storage backends (Redis, Filesystem, DB)
 * are functional before directing client traffic to this pod.
 *
 * @author Vivek Umrao
 */
import io.github.ervivekumrao.jitforge.store.BytecodeRegistry;
import io.github.ervivekumrao.jitforge.store.TieredBytecodeRegistry;

public class ReadyHandler implements HttpHandler {

    private final DynamicCompiler compiler;
    private final BytecodeRegistry registry;
    private final long startTimeMs;

    public ReadyHandler(DynamicCompiler compiler, BytecodeRegistry registry, long startTimeMs) {
        this.compiler = compiler;
        this.registry = registry;
        this.startTimeMs = startTimeMs;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod()) && !"HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
            HttpJsonResponder.sendError(exchange, 405, "Method Not Allowed. Use GET or HEAD.");
            return;
        }

        try {
            if (compiler == null || registry == null) {
                HttpJsonResponder.sendError(exchange, 503, "{\"status\":\"NOT_READY\",\"error\":\"Compiler or Registry not initialized\"}");
                return;
            }

            // Verify filesystem storage accessibility
            String fsStatus = "UP";
            if (registry.getFileSystemStore() != null) {
                try {
                    registry.getFileSystemStore().contains("__probe_check__");
                } catch (Exception e) {
                    fsStatus = "DOWN: " + e.getMessage();
                }
            }

            // Verify Redis connectivity
            String redisStatus = "UP";
            if (registry.getRedisStore() != null) {
                try {
                    registry.getRedisStore().contains("__probe_check__");
                } catch (Exception e) {
                    redisStatus = "DOWN: " + e.getMessage();
                }
            }

            // Verify Database connectivity
            String dbStatus = "UP";
            if (registry.getDatabaseStore() != null) {
                try {
                    registry.getDatabaseStore().contains("__probe_check__");
                } catch (Exception e) {
                    dbStatus = "DOWN: " + e.getMessage();
                }
            }

            boolean isReady = !fsStatus.startsWith("DOWN") && !redisStatus.startsWith("DOWN") && !dbStatus.startsWith("DOWN");
            int statusCode = isReady ? 200 : 503;
            long uptime = System.currentTimeMillis() - startTimeMs;

            String json = String.format(
                    "{\"status\":\"%s\",\"uptimeMs\":%d,\"checks\":{\"memory\":\"UP\",\"filesystem\":\"%s\",\"redis\":\"%s\",\"database\":\"%s\"}}",
                    isReady ? "READY" : "NOT_READY", uptime, fsStatus, redisStatus, dbStatus
            );

            HttpJsonResponder.sendJson(exchange, statusCode, json);
        } catch (Exception e) {
            HttpJsonResponder.sendError(exchange, 503, "{\"status\":\"NOT_READY\",\"error\":\"" + e.getMessage() + "\"}");
        }
    }
}
