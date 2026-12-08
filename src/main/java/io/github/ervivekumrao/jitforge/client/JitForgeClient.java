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
package io.github.ervivekumrao.jitforge.client;

import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Enterprise client SDK for invoking remote JitForge runtime compilation &amp; execution microservices.
 * Built with standard {@link java.net.http.HttpClient} with zero external dependencies.
 * Supports synchronous, asynchronous, API key authentication, and custom timeout policies.
 *
 * @author Vivek Umrao
 */
public class JitForgeClient {

    private final String baseUrl;
    private final String apiKey;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    private JitForgeClient(String baseUrl, String apiKey, Duration requestTimeout, HttpClient httpClient) {
        String cleanUrl = baseUrl.trim();
        if (cleanUrl.endsWith("/")) {
            cleanUrl = cleanUrl.substring(0, cleanUrl.length() - 1);
        }
        this.baseUrl = cleanUrl;
        this.apiKey = apiKey;
        this.requestTimeout = requestTimeout != null ? requestTimeout : Duration.ofSeconds(10);
        this.httpClient = httpClient != null ? httpClient : HttpClient.newBuilder()
                .connectTimeout(this.requestTimeout)
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static JitForgeClient create(String baseUrl) {
        return builder().endpoint(baseUrl).build();
    }

    public record CompileResponse(
            boolean success,
            String compiler,
            String className,
            long compileTimeMs,
            boolean cached,
            String bytecodeBase64,
            byte[] bytecode
    ) {}

    public record ExecuteResponse(
            boolean success,
            String className,
            String methodName,
            String result,
            long executionTimeMs
    ) {}

    /**
     * Checks if remote JitForge daemon is responding to liveness probes.
     */
    public boolean isAlive() {
        try {
            HttpRequest request = newRequestBuilder("/api/live").GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Checks if remote JitForge daemon and its storage backends are ready to accept traffic.
     */
    public boolean isReady() {
        try {
            HttpRequest request = newRequestBuilder("/api/ready").GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Scrapes real-time Prometheus / OpenMetrics text from remote JitForge instance.
     */
    public String getMetrics() throws IOException, InterruptedException {
        HttpRequest request = newRequestBuilder("/api/metrics").GET().build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Failed retrieving metrics: HTTP " + response.statusCode() + " " + response.body());
        }
        return response.body();
    }

    /**
     * Compiles Java source code using the default JAVAC in-memory engine.
     */
    public CompileResponse compile(String sourceCode) throws IOException, InterruptedException {
        return compile(sourceCode, "JAVAC");
    }

    /**
     * Compiles source code using a specified compiler engine (JAVAC, JANINO, GROOVY).
     */
    public CompileResponse compile(String sourceCode, String engine) throws IOException, InterruptedException {
        String jsonPayload = String.format("{\"sourceCode\":\"%s\",\"compiler\":\"%s\"}",
                HttpJsonResponder.escapeJson(sourceCode), HttpJsonResponder.escapeJson(engine));

        HttpRequest request = newRequestBuilder("/api/compile")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Compilation failed: HTTP " + response.statusCode() + " -> " + response.body());
        }

        return parseCompileResponse(response.body());
    }

    /**
     * Asynchronously compiles Java source code.
     */
    public CompletableFuture<CompileResponse> compileAsync(String sourceCode, String engine) {
        String jsonPayload = String.format("{\"sourceCode\":\"%s\",\"compiler\":\"%s\"}",
                HttpJsonResponder.escapeJson(sourceCode), HttpJsonResponder.escapeJson(engine));

        HttpRequest request = newRequestBuilder("/api/compile")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(res -> {
                    if (res.statusCode() != 200) {
                        throw new RuntimeException("Compilation failed: HTTP " + res.statusCode() + " -> " + res.body());
                    }
                    return parseCompileResponse(res.body());
                });
    }

    /**
     * Dynamically executes a method on a compiled class on the remote JitForge cluster.
     */
    public ExecuteResponse execute(String className, String methodName, List<String> args) throws IOException, InterruptedException {
        StringBuilder argsJson = new StringBuilder("[");
        if (args != null) {
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) argsJson.append(",");
                argsJson.append("\"").append(HttpJsonResponder.escapeJson(args.get(i))).append("\"");
            }
        }
        argsJson.append("]");

        String jsonPayload = String.format("{\"className\":\"%s\",\"methodName\":\"%s\",\"args\":%s}",
                HttpJsonResponder.escapeJson(className),
                HttpJsonResponder.escapeJson(methodName),
                argsJson);

        HttpRequest request = newRequestBuilder("/api/execute")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Execution failed: HTTP " + response.statusCode() + " -> " + response.body());
        }

        return parseExecuteResponse(response.body());
    }

    /**
     * Retrieves compiled raw bytecode for a given class.
     */
    public byte[] getBytecode(String className) throws IOException, InterruptedException {
        HttpRequest request = newRequestBuilder("/api/bytecode?class=" + className)
                .header("Accept", "application/octet-stream")
                .GET()
                .build();

        HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("Bytecode retrieval failed: HTTP " + response.statusCode());
        }
        return response.body();
    }

    private HttpRequest.Builder newRequestBuilder(String path) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(requestTimeout);

        if (apiKey != null && !apiKey.isBlank()) {
            builder.header("X-API-Key", apiKey);
        }
        return builder;
    }

    private CompileResponse parseCompileResponse(String json) {
        String cn = HttpJsonResponder.extractJsonStringField(json, "className");
        String comp = HttpJsonResponder.extractJsonStringField(json, "compiler");
        String b64 = HttpJsonResponder.extractJsonStringField(json, "bytecode");
        byte[] bytes = (b64 != null && !b64.isBlank()) ? Base64.getDecoder().decode(b64) : new byte[0];
        boolean cached = json.contains("\"cached\":true");
        return new CompileResponse(true, comp != null ? comp : "JAVAC", cn, 0, cached, b64, bytes);
    }

    private ExecuteResponse parseExecuteResponse(String json) {
        String cn = HttpJsonResponder.extractJsonStringField(json, "className");
        String mn = HttpJsonResponder.extractJsonStringField(json, "methodName");
        String res = HttpJsonResponder.extractJsonStringField(json, "result");
        return new ExecuteResponse(true, cn, mn, res, 0);
    }

    public static class Builder {
        private String baseUrl = "http://localhost:8080";
        private String apiKey;
        private Duration timeout = Duration.ofSeconds(10);
        private HttpClient httpClient;

        public Builder endpoint(String endpoint) {
            this.baseUrl = endpoint;
            return this;
        }

        public Builder apiKey(String apiKey) {
            this.apiKey = apiKey;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public Builder httpClient(HttpClient httpClient) {
            this.httpClient = httpClient;
            return this;
        }

        public JitForgeClient build() {
            return new JitForgeClient(baseUrl, apiKey, timeout, httpClient);
        }
    }
}
