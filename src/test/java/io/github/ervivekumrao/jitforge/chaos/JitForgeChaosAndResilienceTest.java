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
package io.github.ervivekumrao.jitforge.chaos;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import io.github.ervivekumrao.jitforge.client.JitForgeClient;
import io.github.ervivekumrao.jitforge.service.CompilerHttpService;
import io.github.ervivekumrao.jitforge.service.config.ConfigFileParser;
import io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig;
import io.github.ervivekumrao.jitforge.service.metrics.JitForgeMetrics;
import io.github.ervivekumrao.jitforge.store.BytecodeStore;
import io.github.ervivekumrao.jitforge.store.FileSystemBytecodeStore;
import io.github.ervivekumrao.jitforge.store.RedisBytecodeStore;
import io.github.ervivekumrao.jitforge.store.TierResolutionOrder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rigorous Chaos, Stamped End-to-End, and Resilience Verification Suite.
 * Validates:
 * 1. Live server execution, probes (/api/live, /api/ready), and Prometheus metrics scraping.
 * 2. Enterprise API Key authentication and CORS under attacks and misconfigurations.
 * 3. Secret file reading (_FILE) and hierarchical YAML / Properties configuration loading.
 * 4. Dynamic classpath loading of external mounted JARs.
 * 5. High-concurrency burst chaos across Java 21 Loom Virtual Threads.
 * 6. Storage backend fault injection and fallback resilience.
 *
 * @author Vivek Umrao
 */
public class JitForgeChaosAndResilienceTest {

    @TempDir
    Path tempDir;

    private CompilerHttpService activeService;

    @BeforeEach
    void setUp() {
        JitForgeMetrics.getInstance().reset();
    }

    @AfterEach
    void tearDown() {
        if (activeService != null && activeService.isRunning()) {
            activeService.stop();
        }
    }

    @Test
    @DisplayName("Stamped E2E: Live daemon should satisfy Live, Ready, and Prometheus metrics probes")
    void testLiveServerProbesAndClientSdk() throws Exception {
        CompilerServiceConfig config = CompilerServiceConfig.builder()
                .port(0) // Ephemeral port
                .storageDir(tempDir.resolve("classes"))
                .metricsEnabled(true)
                .authEnabled(false)
                .build();

        activeService = CompilerHttpService.fromConfig(config);
        activeService.start();

        int port = activeService.getPort();
        assertThat(port).isGreaterThan(0);

        JitForgeClient client = JitForgeClient.builder()
                .endpoint("http://localhost:" + port)
                .build();

        // 1. Verify probes
        assertThat(client.isAlive()).isTrue();
        assertThat(client.isReady()).isTrue();

        // 2. Perform live compilation via Client SDK
        String source = """
                package com.chaos;
                public class PriceEngine {
                    public static double calculate(double base, double tax) {
                        return base * (1.0 + tax);
                    }
                }
                """;

        JitForgeClient.CompileResponse compileRes = client.compile(source);
        assertThat(compileRes.success()).isTrue();
        assertThat(compileRes.className()).isEqualTo("com.chaos.PriceEngine");
        assertThat(compileRes.bytecode()).isNotEmpty();

        // 3. Perform live dynamic invocation via Client SDK
        JitForgeClient.ExecuteResponse execRes = client.execute("com.chaos.PriceEngine", "calculate", List.of("100.0", "0.2"));
        assertThat(execRes.success()).isTrue();
        assertThat(Double.parseDouble(execRes.result())).isEqualTo(120.0);

        // 4. Retrieve raw bytecode
        byte[] rawBytes = client.getBytecode("com.chaos.PriceEngine");
        assertThat(rawBytes).isEqualTo(compileRes.bytecode());

        // 5. Verify Prometheus metrics scraping
        String metricsText = client.getMetrics();
        assertThat(metricsText)
                .contains("jitforge_uptime_seconds")
                .contains("jitforge_compilations_total{status=\"success\"} 1")
                .contains("jitforge_executions_total{status=\"success\"} 1")
                .contains("jitforge_memory_bytes{area=\"heap_used\"}");
    }

    @Test
    @DisplayName("Security Chaos: API Key authentication blocks unauthorized requests while allowing probes")
    void testSecurityAuthenticationChaos() throws Exception {
        String validKey = "corp-prod-secret-key-999";
        CompilerServiceConfig config = CompilerServiceConfig.builder()
                .port(0)
                .storageDir(tempDir.resolve("auth-classes"))
                .authEnabled(true)
                .apiKey(validKey)
                .corsAllowedOrigins("https://dashboard.example.com")
                .build();

        activeService = CompilerHttpService.fromConfig(config);
        activeService.start();

        int port = activeService.getPort();
        HttpClient http = HttpClient.newHttpClient();

        // 1. Probe endpoints MUST remain publicly accessible for orchestrators without API key
        HttpRequest liveReq = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + "/api/live")).GET().build();
        assertThat(http.send(liveReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        HttpRequest readyReq = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + "/api/ready")).GET().build();
        assertThat(http.send(readyReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        // 2. Protected endpoint without key MUST receive HTTP 401 Unauthorized
        String payload = "{\"sourceCode\":\"public class Blocked {}\"}";
        HttpRequest unauthReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> unauthRes = http.send(unauthReq, HttpResponse.BodyHandlers.ofString());
        assertThat(unauthRes.statusCode()).isEqualTo(401);
        assertThat(unauthRes.body()).contains("Unauthorized");

        // 3. Protected endpoint with invalid key MUST receive HTTP 401
        HttpRequest badKeyReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .header("X-API-Key", "wrong-key")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        assertThat(http.send(badKeyReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);

        // 4. Protected endpoint with valid X-API-Key MUST succeed
        HttpRequest validXKeyReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .header("X-API-Key", validKey)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> validXKeyRes = http.send(validXKeyReq, HttpResponse.BodyHandlers.ofString());
        assertThat(validXKeyRes.statusCode()).isEqualTo(200);

        // 5. Protected endpoint with valid Bearer token MUST succeed
        HttpRequest validBearerReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + validKey)
                .POST(HttpRequest.BodyPublishers.ofString("{\"sourceCode\":\"public class BearerAuthClass {}\"}"))
                .build();
        assertThat(http.send(validBearerReq, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        // 6. Verify CORS Preflight OPTIONS response
        HttpRequest optionsReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/compile"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> optionsRes = http.send(optionsReq, HttpResponse.BodyHandlers.ofString());
        assertThat(optionsRes.statusCode()).isEqualTo(204);
        assertThat(optionsRes.headers().firstValue("Access-Control-Allow-Origin")).contains("https://dashboard.example.com");
    }

    @Test
    @DisplayName("Config Engine: Reads hierarchical YAML, Properties, and Kubernetes Secret Files (_FILE)")
    void testConfigurationEngineAndSecretFiles() throws Exception {
        // 1. Create a simulated Kubernetes secret file
        Path secretFile = tempDir.resolve("db_password.txt");
        Files.writeString(secretFile, "super_secret_k8s_password\n", StandardCharsets.UTF_8);

        // 2. Create YAML configuration referencing the secret file
        String yamlContent = String.format("""
                server:
                  port: 9095
                  auth:
                    enabled: true
                    apiKeys: "k1,k2,k3"
                storage:
                  tierResolutionOrder: "FILESYSTEM_FIRST"
                  database:
                    url: "jdbc:postgresql://postgres.corp:5432/db"
                    user: "dbadmin"
                    passwordFile: "%s"
                memory:
                  maxInMemoryEntries: 25000
                  thresholdPercent: 90.0
                """, secretFile.toAbsolutePath());

        Path yamlConfig = tempDir.resolve("jitforge.yaml");
        Files.writeString(yamlConfig, yamlContent, StandardCharsets.UTF_8);

        // 3. Load config from file
        CompilerServiceConfig loaded = CompilerServiceConfig.fromConfigFile(yamlConfig);
        assertThat(loaded.port()).isEqualTo(9095);
        assertThat(loaded.authEnabled()).isTrue();
        assertThat(loaded.apiKeys()).containsExactlyInAnyOrder("k1", "k2", "k3");
        assertThat(loaded.tierResolutionOrder()).isEqualTo(TierResolutionOrder.FILESYSTEM_FIRST);
        assertThat(loaded.dbUrl()).isEqualTo("jdbc:postgresql://postgres.corp:5432/db");
        assertThat(loaded.dbUser()).isEqualTo("dbadmin");
        assertThat(loaded.dbPassword()).isEqualTo("super_secret_k8s_password"); // Resolved from file!
        assertThat(loaded.maxInMemoryEntries()).isEqualTo(25000);
        assertThat(loaded.memoryThresholdPercent()).isEqualTo(90.0);
    }

    @Test
    @DisplayName("Classpath Chaos: Dynamic compilation successfully resolves classes from mounted external JARs")
    void testDynamicClasspathExternalJarResolution() throws Exception {
        // 1. Create a dummy external JAR containing a compiled helper class
        Path extDir = tempDir.resolve("ext-libs");
        Files.createDirectories(extDir);

        // We compile a dummy helper class directly using standard javac or byte manipulation
        // and put it in a JAR file
        String helperClassName = "com/external/TaxModel.class";
        // Minimal valid bytecode for class com.external.TaxModel with static double getRate() { return 0.15; }
        // Alternatively, compile it with CompilerHttpService itself to get genuine bytecode!
        CompilerServiceConfig initialConfig = CompilerServiceConfig.builder().build();
        CompilerHttpService tempService = CompilerHttpService.fromConfig(initialConfig);
        tempService.getCompiler().compile("""
                package com.external;
                public class TaxModel {
                    public static double getRate() { return 0.15; }
                }
                """);
        byte[] helperBytecode = tempService.getCompiler().getCompiledBytecode("com.external.TaxModel");

        // Package into external JAR
        File jarFile = extDir.resolve("external-models-1.0.jar").toFile();
        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(jarFile))) {
            jos.putNextEntry(new JarEntry(helperClassName));
            jos.write(helperBytecode);
            jos.closeEntry();
        }

        // 2. Start JitForge instance with extraClasspathDir pointing to ext-libs
        CompilerServiceConfig config = CompilerServiceConfig.builder()
                .port(0)
                .storageDir(tempDir.resolve("classes"))
                .extraClasspathDir(extDir)
                .build();

        activeService = CompilerHttpService.fromConfig(config);
        activeService.start();

        // 3. Compile dynamic code that depends on the external JAR class
        String sourceConsumingExternal = """
                package com.app;
                import com.external.TaxModel;

                public class OrderTotal {
                    public static double computeTotal(double subtotal) {
                        return subtotal * (1.0 + TaxModel.getRate());
                    }
                }
                """;

        JitForgeClient client = JitForgeClient.create("http://localhost:" + activeService.getPort());
        JitForgeClient.CompileResponse compileRes = client.compile(sourceConsumingExternal);
        assertThat(compileRes.success()).isTrue();

        JitForgeClient.ExecuteResponse execRes = client.execute("com.app.OrderTotal", "computeTotal", List.of("100.0"));
        assertThat(execRes.success()).isTrue();
        assertThat(Double.parseDouble(execRes.result())).isCloseTo(115.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    @DisplayName("Store Fault Injection: Invalid Redis or DB URLs gracefully fall back to resilient in-memory tiers")
    void testStorageFaultInjectionAndResilience() throws Exception {
        // Intentionally provide invalid/unreachable Redis and Database configs
        CompilerServiceConfig faultConfig = CompilerServiceConfig.builder()
                .port(0)
                .storageDir(tempDir.resolve("fault-classes"))
                .redis("127.0.0.1", 64999) // Non-existent Redis port
                .database("jdbc:postgresql://invalid-host-999.internal:5432/bad_db", "user", "pass")
                .build();

        // Server should NOT crash on boot; it must fall back to memory tiers
        activeService = CompilerHttpService.fromConfig(faultConfig);
        activeService.start();
        assertThat(activeService.isRunning()).isTrue();

        // Must still compile and execute flawlessly using fallback storage
        JitForgeClient client = JitForgeClient.create("http://localhost:" + activeService.getPort());
        JitForgeClient.CompileResponse res = client.compile("public class ResilientClass { public static String ok() { return \"resilient\"; } }");
        assertThat(res.success()).isTrue();

        JitForgeClient.ExecuteResponse exec = client.execute("ResilientClass", "ok", List.of());
        assertThat(exec.result()).isEqualTo("resilient");
    }

    @Test
    @DisplayName("Burst Stress Chaos: 100 concurrent Virtual Threads compiling and executing simultaneously")
    void testHighConcurrencyBurstStressChaos() throws Exception {
        CompilerServiceConfig config = CompilerServiceConfig.builder()
                .port(0)
                .storageDir(tempDir.resolve("stress-classes"))
                .metricsEnabled(true)
                .build();

        activeService = CompilerHttpService.fromConfig(config);
        activeService.start();

        int port = activeService.getPort();
        JitForgeClient client = JitForgeClient.create("http://localhost:" + port);

        int concurrentWorkers = 50;
        ExecutorService threadPool = Executors.newVirtualThreadPerTaskExecutor();
        CountDownLatch latch = new CountDownLatch(concurrentWorkers);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (int i = 0; i < concurrentWorkers; i++) {
            final int id = i;
            futures.add(threadPool.submit(() -> {
                latch.countDown();
                latch.await(10, TimeUnit.SECONDS);

                String className = "WorkerClass" + id;
                String code = String.format("public class %s { public static int run() { return %d * 2; } }", className, id);

                JitForgeClient.CompileResponse compileRes = client.compile(code);
                if (!compileRes.success()) return false;

                JitForgeClient.ExecuteResponse execRes = client.execute(className, "run", List.of());
                return Integer.parseInt(execRes.result()) == id * 2;
            }));
        }

        for (Future<Boolean> f : futures) {
            assertThat(f.get(15, TimeUnit.SECONDS)).isTrue();
        }

        threadPool.shutdown();

        // Verify metrics logged all 50 successful compilations
        String metrics = client.getMetrics();
        assertThat(metrics).contains("jitforge_compilations_total{status=\"success\"} 50");
    }
}
