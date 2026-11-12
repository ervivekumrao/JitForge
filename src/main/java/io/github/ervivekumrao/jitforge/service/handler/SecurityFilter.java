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

import com.sun.net.httpserver.Filter;
import com.sun.net.httpserver.HttpExchange;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Enterprise security filter providing API Key authentication and CORS header injection.
 * Unauthenticated requests to non-probe endpoints receive HTTP 401 Unauthorized.
 *
 * @author Vivek Umrao
 */
public class SecurityFilter extends Filter {

    private final boolean authEnabled;
    private final Set<String> apiKeys;
    private final String corsAllowedOrigins;

    public SecurityFilter(boolean authEnabled, Set<String> apiKeys, String corsAllowedOrigins) {
        this.authEnabled = authEnabled;
        this.apiKeys = apiKeys != null ? new HashSet<>(apiKeys) : Collections.emptySet();
        this.corsAllowedOrigins = (corsAllowedOrigins != null && !corsAllowedOrigins.isBlank()) ? corsAllowedOrigins : "*";
    }

    @Override
    public void doFilter(HttpExchange exchange, Chain chain) throws IOException {
        // 1. Inject CORS headers
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", corsAllowedOrigins);
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-API-Key, Accept, X-Jit-Engine");

        // Handle preflight CORS request
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        // 2. Validate API Key if authentication is enabled
        if (authEnabled) {
            String path = exchange.getRequestURI().getPath();
            if (!isExemptPath(path)) {
                String apiKey = exchange.getRequestHeaders().getFirst("X-API-Key");
                if (apiKey == null || apiKey.isBlank()) {
                    String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
                    if (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
                        apiKey = authHeader.substring(7).trim();
                    }
                }

                if (apiKey == null || !apiKeys.contains(apiKey)) {
                    HttpJsonResponder.sendError(exchange, 401, "{\"error\":\"Unauthorized: Invalid or missing API key\",\"status\":401}");
                    return;
                }
            }
        }

        chain.doFilter(exchange);
    }

    private boolean isExemptPath(String path) {
        if (path == null) return false;
        return path.equals("/api/health") ||
               path.equals("/api/live") ||
               path.equals("/api/ready") ||
               path.equals("/api/metrics") ||
               path.equals("/health") ||
               path.equals("/live") ||
               path.equals("/ready") ||
               path.equals("/metrics");
    }

    @Override
    public String description() {
        return "JitForge API Key Authentication and CORS Filter";
    }
}
