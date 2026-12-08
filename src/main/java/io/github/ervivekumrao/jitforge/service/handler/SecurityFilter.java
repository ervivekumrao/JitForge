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
import io.github.ervivekumrao.jitforge.hash.HashAlgorithm;
import io.github.ervivekumrao.jitforge.hash.Hashing;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Enterprise security filter providing constant-time API Key authentication and CORS header injection.
 * Unauthenticated requests to non-probe endpoints receive HTTP 401 Unauthorized.
 *
 * @author Vivek Umrao
 */
public class SecurityFilter extends Filter {

    private final boolean authEnabled;
    private final List<byte[]> apiKeyDigests;
    private final boolean allowAllOrigins;
    private final Set<String> allowedOrigins;

    public SecurityFilter(boolean authEnabled, Set<String> apiKeys, String corsAllowedOrigins) {
        this.authEnabled = authEnabled;
        if (apiKeys != null && !apiKeys.isEmpty()) {
            List<byte[]> digests = new ArrayList<>(apiKeys.size());
            for (String key : apiKeys) {
                if (key != null && !key.isBlank()) {
                    digests.add(Hashing.hash(HashAlgorithm.SHA_256, key.getBytes(StandardCharsets.UTF_8)));
                }
            }
            this.apiKeyDigests = Collections.unmodifiableList(digests);
        } else {
            this.apiKeyDigests = Collections.emptyList();
        }

        String rawCors = (corsAllowedOrigins != null && !corsAllowedOrigins.isBlank())
                ? corsAllowedOrigins.trim()
                : "*";
        if ("*".equals(rawCors)) {
            this.allowAllOrigins = true;
            this.allowedOrigins = Collections.emptySet();
        } else {
            Set<String> origins = new LinkedHashSet<>();
            for (String part : rawCors.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    origins.add(trimmed);
                }
            }
            this.allowAllOrigins = origins.contains("*");
            this.allowedOrigins = Collections.unmodifiableSet(origins);
        }
    }

    @Override
    public void doFilter(HttpExchange exchange, Chain chain) throws IOException {
        // 1. Inject CORS headers (supporting wildcard, single fixed origin, or comma-separated origin allowlist)
        if (allowAllOrigins) {
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        } else {
            String requestOrigin = exchange.getRequestHeaders().getFirst("Origin");
            if (requestOrigin != null && !requestOrigin.isBlank()) {
                if (allowedOrigins.contains(requestOrigin.trim())) {
                    exchange.getResponseHeaders().set("Access-Control-Allow-Origin", requestOrigin.trim());
                }
            } else if (allowedOrigins.size() == 1) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", allowedOrigins.iterator().next());
            }
            exchange.getResponseHeaders().add("Vary", "Origin");
        }
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-API-Key, Accept, X-Jit-Engine");

        // Handle preflight CORS request
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        // 2. Validate API Key if authentication is enabled using constant-time digest comparison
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

                if (!isAuthorizedApiKey(apiKey)) {
                    HttpJsonResponder.sendError(exchange, 401, "Unauthorized: Invalid or missing API key");
                    return;
                }
            }
        }

        chain.doFilter(exchange);
    }

    private boolean isAuthorizedApiKey(String candidateKey) {
        if (candidateKey == null || candidateKey.isBlank() || apiKeyDigests.isEmpty()) {
            return false;
        }
        byte[] candidateDigest = Hashing.hash(HashAlgorithm.SHA_256, candidateKey.getBytes(StandardCharsets.UTF_8));
        boolean matched = false;
        for (byte[] validDigest : apiKeyDigests) {
            matched |= Hashing.isEqual(candidateDigest, validDigest);
        }
        return matched;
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
