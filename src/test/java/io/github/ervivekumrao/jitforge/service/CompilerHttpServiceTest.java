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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;
import io.github.ervivekumrao.jitforge.store.BytecodeStore;
import io.github.ervivekumrao.jitforge.store.DatabaseBytecodeStore;
import io.github.ervivekumrao.jitforge.store.FileSystemBytecodeStore;
import io.github.ervivekumrao.jitforge.store.RedisBytecodeStore;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class CompilerHttpServiceTest {

    private CompilerHttpService service;
    private HttpClient client;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        Path tempDir = Files.createTempDirectory("compiler-service-test-");
        BytecodeStore redisStore = RedisBytecodeStore.inMemory();
        BytecodeStore fsStore = new FileSystemBytecodeStore(tempDir);
        BytecodeStore dbStore = DatabaseBytecodeStore.h2InMemory("test_service_db");

        DynamicCompiler compiler = InMemoryCompiler.builder()
                .withRedisStore(redisStore)
                .withFileSystemStore(fsStore)
                .withDatabaseStore(dbStore)
                .build();

        // 0 lets the OS pick an available ephemeral port
        service = new CompilerHttpService(0, compiler, compiler.getTieredRegistry());
        service.start();
        port = service.getPort();
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.stop();
        }
    }

    @Test
    @DisplayName("GET /api/health returns HTTP 200 with UP status")
    void shouldReturnHealthStatus() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/health"))
                .GET()
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @DisplayName("GET /api/tiers returns status of all 4 storage tiers")
    void shouldReturnTierStatus() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/tiers"))
                .GET()
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("tier1_classloader", "tier2_redis", "tier3_filesystem", "tier4_database");
    }

    @Test
    @DisplayName("POST /api/compile compiles standalone Java code and executes via POST /api/execute")
    void shouldCompileAndExecuteDynamicClass() throws Exception {
        String source = """
                package com.test.service;

                /**
 * @author Vivek Umrao
 */
public class MathWorker {
                    public int calculateSum(int a, int b) {
                        return a + b;
                    }

                    public String formatGreeting(String name) {
                        return "Welcome, " + name + "!";
                    }
                }
                """;

        // 1. Compile via raw text
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(source))
                .build();

        HttpResponse<String> compileResp = client.send(compileReq, HttpResponse.BodyHandlers.ofString());
        assertThat(compileResp.statusCode()).isEqualTo(200);
        assertThat(compileResp.body()).contains("\"success\":true", "com.test.service.MathWorker");

        // 2. Execute method calculateSum(25, 75)
        String execPayload = """
                {
                    "className": "com.test.service.MathWorker",
                    "methodName": "calculateSum",
                    "args": ["25", "75"]
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(200);
        assertThat(execResp.body()).contains("\"result\":\"100\"");

        // 3. Execute method formatGreeting("Antigravity")
        String greetPayload = """
                {
                    "className": "com.test.service.MathWorker",
                    "methodName": "formatGreeting",
                    "args": ["Antigravity"]
                }
                """;
        HttpRequest greetReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(greetPayload))
                .build();

        HttpResponse<String> greetResp = client.send(greetReq, HttpResponse.BodyHandlers.ofString());
        assertThat(greetResp.statusCode()).isEqualTo(200);
        assertThat(greetResp.body()).contains("\"result\":\"Welcome, Antigravity!\"");
    }

    @Test
    @DisplayName("POST /api/compile accepts JSON with sourceCode field and handles compile errors")
    void shouldHandleJsonCompilationAndErrors() throws Exception {
        // Successful JSON compile
        String jsonPayload = "{\"sourceCode\": \"package com.test.json; public class JsonTest { public String msg() { return \\\"ok\\\"; } }\"}";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"className\":\"com.test.json.JsonTest\"");

        // Error JSON compile
        String errPayload = "{\"sourceCode\": \"package com.test.bad; public class Broken { int a = ; }\"}";
        HttpRequest errReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(errPayload))
                .build();

        HttpResponse<String> errResp = client.send(errReq, HttpResponse.BodyHandlers.ofString());
        assertThat(errResp.statusCode()).isEqualTo(422);
        assertThat(errResp.body()).contains("\"success\":false", "diagnostics");
    }

    @Test
    @DisplayName("POST /api/compile with compiler=JANINO compiles fast and executes via /api/execute")
    void shouldCompileWithJaninoAndExecute() throws Exception {
        String payload = """
                {
                    "compiler": "JANINO",
                    "sourceCode": "package com.test.janino; public class JaninoCalculator { public int multiply(int a, int b) { return a * b; } }"
                }
                """;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"success\":true", "\"compiler\":\"JANINO\"", "com.test.janino.JaninoCalculator");

        // Execute via /api/execute
        String execPayload = """
                {
                    "className": "com.test.janino.JaninoCalculator",
                    "methodName": "multiply",
                    "args": ["6", "7"]
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(200);
        assertThat(execResp.body()).contains("\"result\":\"42\"");
    }

    @Test
    @DisplayName("POST /api/compile with compiler=GROOVY compiles and executes via /api/execute")
    void shouldCompileWithGroovyAndExecute() throws Exception {
        String payload = """
                {
                    "compiler": "GROOVY",
                    "sourceCode": "package com.test.groovy; class GroovyGreeter { String greet(String name) { return 'Hello ' + name } }"
                }
                """;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"success\":true", "\"compiler\":\"GROOVY\"", "com.test.groovy.GroovyGreeter");

        // Execute via /api/execute
        String execPayload = """
                {
                    "className": "com.test.groovy.GroovyGreeter",
                    "methodName": "greet",
                    "args": ["World"]
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(200);
        assertThat(execResp.body()).contains("\"result\":\"Hello World\"");
    }

    @Test
    @DisplayName("POST /api/compile with query param ?compiler=janino compiles using Janino")
    void shouldCompileViaQueryParam() throws Exception {
        String code = "package com.test.query; public class QueryParamClass { public int getVal() { return 99; } }";

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile?compiler=janino"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(code))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"success\":true", "\"compiler\":\"JANINO\"", "com.test.query.QueryParamClass");
    }

    @Test
    @DisplayName("POST /api/compile with header X-Compiler-Engine: GROOVY compiles using Groovy")
    void shouldCompileViaHeader() throws Exception {
        String code = "package com.test.hdr; class HeaderClass { int answer() { 42 } }";

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("X-Compiler-Engine", "GROOVY")
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(code))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);
        assertThat(resp.body()).contains("\"success\":true", "\"compiler\":\"GROOVY\"", "com.test.hdr.HeaderClass");
    }

    @Test
    @DisplayName("POST /api/compile with unsupported compiler returns 400 Bad Request")
    void shouldReturnBadRequestForUnsupportedCompiler() throws Exception {
        String payload = """
                {
                    "compiler": "UNSUPPORTED_ENGINE",
                    "sourceCode": "package com.test; public class Test {}"
                }
                """;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(400);
        assertThat(resp.body()).contains("\"success\":false", "Unsupported compiler");
    }

    @Test
    @DisplayName("Client can load compiled class into custom ClassLoader from POST /api/compile Base64 response")
    void shouldAllowClientToLoadClassFromBase64Response() throws Exception {
        String code = "package com.client.remote; public class ClientMath { public int add(int a, int b) { return a + b; } }";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sourceCode\":\"" + code + "\"}"))
                .build();

        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(resp.statusCode()).isEqualTo(200);

        String b64 = HttpJsonResponder.extractJsonStringField(resp.body(), "bytecode");
        assertThat(b64).isNotBlank();

        byte[] bytecode = Base64.getDecoder().decode(b64);
        class ClientClassLoader extends ClassLoader {
            public ClientClassLoader(ClassLoader parent) { super(parent); }
            public Class<?> define(String name, byte[] bytes) {
                return defineClass(name, bytes, 0, bytes.length);
            }
        }
        ClientClassLoader clientLoader = new ClientClassLoader(getClass().getClassLoader());
        Class<?> clazz = clientLoader.define("com.client.remote.ClientMath", bytecode);
        Object inst = clazz.getDeclaredConstructor().newInstance();
        Object sum = clazz.getMethod("add", int.class, int.class).invoke(inst, 20, 30);
        assertThat(sum).isEqualTo(50);
    }

    @Test
    @DisplayName("Client can load class binary from GET /api/bytecode/{className}")
    void shouldAllowClientToFetchRawBytecodeAndLoad() throws Exception {
        // 1. Compile
        String code = "package com.client.raw; public class RawClass { public String info() { return \"Loaded Bytecode\"; } }";
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(code))
                .build();
        client.send(compileReq, HttpResponse.BodyHandlers.ofString());

        // 2. Fetch binary bytecode
        HttpRequest getReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/bytecode/com.client.raw.RawClass"))
                .GET()
                .build();
        HttpResponse<byte[]> getResp = client.send(getReq, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(getResp.statusCode()).isEqualTo(200);
        assertThat(getResp.headers().firstValue("Content-Type")).contains("application/java-vm-type");
        byte[] bytes = getResp.body();
        assertThat(bytes).isNotEmpty();

        // 3. Client loads and invokes
        class ClientByteLoader extends ClassLoader {
            public ClientByteLoader(ClassLoader parent) { super(parent); }
            public Class<?> define(String name, byte[] b) {
                return defineClass(name, b, 0, b.length);
            }
        }
        ClientByteLoader loader = new ClientByteLoader(getClass().getClassLoader());
        Class<?> loadedClass = loader.define("com.client.raw.RawClass", bytes);
        Object obj = loadedClass.getDeclaredConstructor().newInstance();
        Object info = loadedClass.getMethod("info").invoke(obj);
        assertThat(info).isEqualTo("Loaded Bytecode");
    }

    @Test
    @DisplayName("Client can load class directly using standard Java URLClassLoader from /api/classes/")
    void shouldAllowClientUrlClassLoaderLoading() throws Exception {
        // 1. Compile
        String code = "package com.client.url; public class RemoteUrlClass { public int score() { return 100; } }";
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(code))
                .build();
        client.send(compileReq, HttpResponse.BodyHandlers.ofString());

        // 2. Standard Java URLClassLoader
        URL serviceClassesUrl = URI.create("http://localhost:" + port + "/api/classes/").toURL();
        try (URLClassLoader urlLoader = new URLClassLoader(new URL[]{serviceClassesUrl}, getClass().getClassLoader())) {
            Class<?> remoteClass = urlLoader.loadClass("com.client.url.RemoteUrlClass");
            assertThat(remoteClass).isNotNull();
            Object instance = remoteClass.getDeclaredConstructor().newInstance();
            Object score = remoteClass.getMethod("score").invoke(instance);
            assertThat(score).isEqualTo(100);
        }
    }

    @Test
    @DisplayName("CompilerServiceConfig: Builder and environment model holds enterprise knobs")
    void shouldHoldEnterpriseConfigurations() {
        var config = io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig.builder()
                .port(9090)
                .maxInMemoryEntries(50000)
                .memoryAwareEviction(true, 80.0, 100)
                .compilationCacheCapacity(2000)
                .executionTimeoutSeconds(15)
                .redis("redis.internal", 6380)
                .redisPassword("secret")
                .redisKeyPrefix("custom:app:")
                .redisDbIndex(2)
                .redisKeyTtlSeconds(7200)
                .redisPool(128, 32, 8)
                .redisTimeoutMs(3000)
                .redisSsl(true)
                .tierResolutionOrder(io.github.ervivekumrao.jitforge.store.TierResolutionOrder.FILESYSTEM_FIRST)
                .build();

        assertThat(config.port()).isEqualTo(9090);
        assertThat(config.maxInMemoryEntries()).isEqualTo(50000);
        assertThat(config.memoryAwareEvictionEnabled()).isTrue();
        assertThat(config.memoryThresholdPercent()).isEqualTo(80.0);
        assertThat(config.memoryEvictionBatchSize()).isEqualTo(100);
        assertThat(config.compilationCacheCapacity()).isEqualTo(2000);
        assertThat(config.executionTimeoutSeconds()).isEqualTo(15);
        assertThat(config.redisHost()).isEqualTo("redis.internal");
        assertThat(config.redisPort()).isEqualTo(6380);
        assertThat(config.redisPassword()).isEqualTo("secret");
        assertThat(config.redisKeyPrefix()).isEqualTo("custom:app:");
        assertThat(config.redisDbIndex()).isEqualTo(2);
        assertThat(config.redisKeyTtlSeconds()).isEqualTo(7200);
        assertThat(config.redisPoolMaxTotal()).isEqualTo(128);
        assertThat(config.redisPoolMaxIdle()).isEqualTo(32);
        assertThat(config.redisPoolMinIdle()).isEqualTo(8);
        assertThat(config.redisTimeoutMs()).isEqualTo(3000);
        assertThat(config.redisSsl()).isTrue();
        assertThat(config.tierResolutionOrder()).isEqualTo(io.github.ervivekumrao.jitforge.store.TierResolutionOrder.FILESYSTEM_FIRST);
    }

    @Test
    @DisplayName("POST /api/execute returns executionTimeMs in JSON response")
    void shouldReturnExecutionTimeInExecuteResponse() throws Exception {
        String source = "package com.test.timing; public class FastWorker { public int run() { return 42; } }";
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(source))
                .build();
        client.send(compileReq, HttpResponse.BodyHandlers.ofString());

        String execPayload = """
                {
                    "className": "com.test.timing.FastWorker",
                    "methodName": "run",
                    "args": []
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(200);
        assertThat(execResp.body()).contains("\"executionTimeMs\":");
        assertThat(execResp.body()).contains("\"result\":\"42\"");
    }

    @Test
    @DisplayName("POST /api/execute rejects execution of host platform classes like java.lang.System with 403 Forbidden")
    void shouldRejectExecutionOfHostJvmClassesWithForbiddenStatus() throws Exception {
        String execPayload = """
                {
                    "className": "java.lang.System",
                    "methodName": "gc",
                    "args": []
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(403);
        assertThat(execResp.body()).contains("Forbidden");
    }

    @Test
    @DisplayName("POST /api/execute rejects execution of unregistered classes with 403 Forbidden")
    void shouldRejectExecutionOfUnregisteredClassesWithForbiddenStatus() throws Exception {
        String execPayload = """
                {
                    "className": "com.unregistered.MaliciousTask",
                    "methodName": "run",
                    "args": []
                }
                """;
        HttpRequest execReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(execPayload))
                .build();

        HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
        assertThat(execResp.statusCode()).isEqualTo(403);
        assertThat(execResp.body()).contains("Forbidden");
    }

    @Test
    @DisplayName("POST /api/execute resolves overloaded methods deterministically by specificity")
    void shouldResolveOverloadedMethodsDeterministically() throws Exception {
        String source = """
                package com.test.overload;

                public class OverloadService {
                    public String describe(String value) {
                        return "str:" + value;
                    }
                    public String describe(int value) {
                        return "int:" + (value * 2);
                    }
                    public String describe(boolean value) {
                        return "bool:" + !value;
                    }
                }
                """;
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sourceCode\":" + quoteJson(source) + "}"))
                .build();
        assertThat(client.send(compileReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        // Numeric string should resolve to int overload, not String
        HttpRequest intReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"className\":\"com.test.overload.OverloadService\",\"methodName\":\"describe\",\"args\":[\"21\"]}"))
                .build();
        HttpResponse<String> intResp = client.send(intReq, HttpResponse.BodyHandlers.ofString());
        assertThat(intResp.statusCode()).isEqualTo(200);
        assertThat(intResp.body()).contains("\"result\":\"int:42\"");

        // Boolean string should resolve to boolean overload, not String
        HttpRequest boolReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"className\":\"com.test.overload.OverloadService\",\"methodName\":\"describe\",\"args\":[\"true\"]}"))
                .build();
        HttpResponse<String> boolResp = client.send(boolReq, HttpResponse.BodyHandlers.ofString());
        assertThat(boolResp.statusCode()).isEqualTo(200);
        assertThat(boolResp.body()).contains("\"result\":\"bool:false\"");

        // Non-numeric/non-boolean string falls back cleanly to String overload
        HttpRequest strReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"className\":\"com.test.overload.OverloadService\",\"methodName\":\"describe\",\"args\":[\"hello\"]}"))
                .build();
        HttpResponse<String> strResp = client.send(strReq, HttpResponse.BodyHandlers.ofString());
        assertThat(strResp.statusCode()).isEqualTo(200);
        assertThat(strResp.body()).contains("\"result\":\"str:hello\"");
    }

    @Test
    @DisplayName("SecurityFilter enforces constant-time API key auth and multi-origin CORS allowlist")
    void shouldEnforceConstantTimeAuthAndCorsAllowlist() throws Exception {
        io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig securedConfig =
                io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig.builder()
                        .port(0)
                        .authEnabled(true)
                        .apiKeys(java.util.Set.of("secret-alpha", "secret-beta"))
                        .corsAllowedOrigins("https://console.jitforge.dev, https://app.jitforge.dev")
                        .build();
        CompilerHttpService secured = CompilerHttpService.fromConfig(securedConfig);
        secured.start();
        try {
            int securedPort = secured.getPort();

            // Missing API key -> 401
            HttpRequest unauthReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + securedPort + "/api/tiers"))
                    .header("Origin", "https://app.jitforge.dev")
                    .GET()
                    .build();
            HttpResponse<String> unauthResp = client.send(unauthReq, HttpResponse.BodyHandlers.ofString());
            assertThat(unauthResp.statusCode()).isEqualTo(401);
            assertThat(unauthResp.headers().firstValue("Access-Control-Allow-Origin"))
                    .contains("https://app.jitforge.dev");
            assertThat(unauthResp.headers().allValues("Vary")).contains("Origin");

            // Disallowed Origin -> no Access-Control-Allow-Origin echoed
            HttpRequest badOriginReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + securedPort + "/api/tiers"))
                    .header("Authorization", "Bearer secret-beta")
                    .header("Origin", "https://evil.example.com")
                    .GET()
                    .build();
            HttpResponse<String> okResp = client.send(badOriginReq, HttpResponse.BodyHandlers.ofString());
            assertThat(okResp.statusCode()).isEqualTo(200);
            assertThat(okResp.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        } finally {
            secured.stop();
        }
    }

    @Test
    @DisplayName("ExecuteHandler supports explicit paramTypes disambiguation and rejects mismatched paramTypes length")
    void shouldSupportExplicitParamTypesDisambiguation() throws Exception {
        String source = """
                package com.test.paramtypes;
                public class Converter {
                    public static String format(int v) { return "int:" + v; }
                    public static String format(double v) { return "double:" + v; }
                    public static String format(String v) { return "string:" + v; }
                }
                """;
        HttpRequest compileReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sourceCode\":" + quoteJson(source) + "}"))
                .build();
        assertThat(client.send(compileReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        // Request "21" explicitly as String overload via paramTypes
        HttpRequest strReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"className\":\"com.test.paramtypes.Converter\",\"methodName\":\"format\",\"args\":[\"21\"],\"paramTypes\":[\"java.lang.String\"]}"))
                .build();
        HttpResponse<String> strResp = client.send(strReq, HttpResponse.BodyHandlers.ofString());
        assertThat(strResp.statusCode()).isEqualTo(200);
        assertThat(strResp.body()).contains("\"result\":\"string:21\"");

        // Request "21" explicitly as double overload via paramTypes
        HttpRequest dblReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"className\":\"com.test.paramtypes.Converter\",\"methodName\":\"format\",\"args\":[\"21\"],\"paramTypes\":[\"double\"]}"))
                .build();
        HttpResponse<String> dblResp = client.send(dblReq, HttpResponse.BodyHandlers.ofString());
        assertThat(dblResp.statusCode()).isEqualTo(200);
        assertThat(dblResp.body()).contains("\"result\":\"double:21.0\"");

        // Mismatched paramTypes length -> 400
        HttpRequest badLenReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/execute"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"className\":\"com.test.paramtypes.Converter\",\"methodName\":\"format\",\"args\":[\"21\"],\"paramTypes\":[\"int\",\"int\"]}"))
                .build();
        HttpResponse<String> badLenResp = client.send(badLenReq, HttpResponse.BodyHandlers.ofString());
        assertThat(badLenResp.statusCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("CompilerHttpService supports ExecutionIsolationMode.PROCESS via config")
    void shouldExecuteInsideIsolatedSubprocessWhenConfigured() throws Exception {
        io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig procConfig =
                io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig.builder()
                        .port(0)
                        .executionIsolation(io.github.ervivekumrao.jitforge.security.ExecutionIsolationMode.PROCESS)
                        .subprocessMaxHeapMb(64)
                        .executionTimeoutSeconds(10)
                        .build();
        CompilerHttpService procService = CompilerHttpService.fromConfig(procConfig);
        procService.start();
        try {
            int procPort = procService.getPort();
            String source = """
                    package com.test.proc;
                    public class SubprocessMath {
                        public static int multiply(int a, int b) {
                            return a * b;
                        }
                    }
                    """;
            HttpRequest compileReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + procPort + "/api/compile"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"sourceCode\":" + quoteJson(source) + "}"))
                    .build();
            assertThat(client.send(compileReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

            HttpRequest execReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + procPort + "/api/execute"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"className\":\"com.test.proc.SubprocessMath\",\"methodName\":\"multiply\",\"args\":[\"7\",\"6\"],\"paramTypes\":[\"int\",\"int\"]}"))
                    .build();
            HttpResponse<String> execResp = client.send(execReq, HttpResponse.BodyHandlers.ofString());
            assertThat(execResp.statusCode()).isEqualTo(200);
            assertThat(execResp.body()).contains("\"result\":\"42\"");
        } finally {
            procService.stop();
        }
    }

    private static String quoteJson(String s) {
        return "\"" + HttpJsonResponder.escapeJson(s) + "\"";
    }
}
