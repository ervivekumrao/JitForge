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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.ervivekumrao.jitforge.OnTheFlyCompiler;
import io.github.ervivekumrao.jitforge.api.CompilationResult;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.jit.JitCompilationBenchmark;
import io.github.ervivekumrao.jitforge.security.SecurityPolicy;
import io.github.ervivekumrao.jitforge.security.SecurityViolationException;
import io.github.ervivekumrao.jitforge.service.CompilerHttpService;
import io.github.ervivekumrao.jitforge.store.DatabaseBytecodeStore;
import io.github.ervivekumrao.jitforge.store.FileSystemBytecodeStore;
import io.github.ervivekumrao.jitforge.store.RedisBytecodeStore;

import java.nio.file.Path;

/**
 * Main application entrypoint for RuntimeCompile.
 * <p>
 * Retains explicit class and standard {@code public static void main(String[] args)} signature
 * to maintain strict compliance with Java 21 LTS without requiring preview flags.
 *
 * @author Vivek Umrao
 */
@SuppressWarnings({"ConvertCompactSourceFile", "RedundantModifiersUtilityClass"})
public class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    @SuppressWarnings("RedundantModifier")
    public static void main(String[] args) {
        boolean isServerMode = false;
        if (args != null) {
            for (String arg : args) {
                if ("--server".equalsIgnoreCase(arg) || "-s".equalsIgnoreCase(arg)) {
                    isServerMode = true;
                    break;
                } else if ("--help".equalsIgnoreCase(arg) || "-h".equalsIgnoreCase(arg)) {
                    printHelp();
                    return;
                } else if ("--version".equalsIgnoreCase(arg) || "-v".equalsIgnoreCase(arg)) {
                    System.out.println("JitForge version 1.0.0");
                    return;
                }
            }
        }
        if ("true".equalsIgnoreCase(System.getenv("COMPILER_SERVICE"))) {
            isServerMode = true;
        }

        if (isServerMode) {
            startServiceDaemon(args);
            return;
        }

        runSuiteDemo(args);
    }

    public static void printHelp() {
        System.out.println("JitForge - Enterprise In-Memory Java Runtime Compilation Microservice");
        System.out.println("Usage: java -jar jitforge.jar [OPTIONS]");
        System.out.println("  -s, --server          Run as daemon REST microservice");
        System.out.println("  -p, --port <port>     Set HTTP server port (default: 8080)");
        System.out.println("  -h, --help            Show this help message");
        System.out.println("  -v, --version         Display version");
    }

    private static void startServiceDaemon(String[] args) {
        System.out.println("================================================================================");
        System.out.println("        STARTING JITFORGE RUNTIME COMPILATION & TIERED STORAGE SERVICE         ");
        System.out.println("================================================================================");

        try {
            io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig config =
                    io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig.fromArgs(args);
            CompilerHttpService service = CompilerHttpService.fromConfig(config);
            service.start();

            System.out.printf("JitForge service is actively listening on HTTP port: %d%n", service.getPort());
            if (config.configFilePath() != null) {
                System.out.printf("Config file active: %s%n", config.configFilePath().toAbsolutePath());
            }
            System.out.printf("Security Auth: %s | Prometheus Metrics: %s%n",
                    config.authEnabled() ? "ENABLED" : "DISABLED",
                    config.metricsEnabled() ? "ENABLED" : "DISABLED");
            System.out.println("Endpoints available:");
            System.out.println("  - GET  /api/health   : Health & Uptime status");
            System.out.println("  - GET  /api/live     : Kubernetes Liveness Probe");
            System.out.println("  - GET  /api/ready    : Kubernetes Readiness Probe");
            System.out.println("  - GET  /api/metrics  : Prometheus / OpenMetrics scrape target");
            System.out.println("  - GET  /api/tiers    : Multi-tier storage hierarchy status");
            System.out.println("  - POST /api/compile  : Compile standalone Java code & persist across tiers");
            System.out.println("  - POST /api/execute  : Dynamically invoke compiled classes");
            System.out.println("  - GET  /api/bytecode : Retrieve compiled bytecode");
            System.out.println("  - GET  /api/classes  : Remote classloader URL endpoint");
            System.out.println("================================================================================");

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("Shutting down JitForge service...");
                service.stop();
            }));

            // Keep alive
            Thread.currentThread().join();
        } catch (Exception e) {
            log.error("Failed to start JitForge service: {}", e.getMessage(), e);
            System.exit(1);
        }
    }

    public static void runSuiteDemo(String[] args) {
        System.out.println("================================================================================");
        System.out.println("             JITFORGE ENTERPRISE RUNTIME COMPILATION & JIT SUITE               ");
        System.out.println("================================================================================");

        DynamicCompiler compiler = new InMemoryCompiler();

        // 1. Standalone Class Compilation: takes ONLY source code input
        System.out.println("\n--- [1] Standalone Class Compilation (Input: Only Source Code, Zero Interface Dependency) ---");
        String standaloneCalculatorCode = """
                package io.github.ervivekumrao.jitforge.demo;

                public class DynamicCalculator {
                    public int multiply(int a, int b) {
                        return a * b;
                    }

                    public String formatReport(String item, double price, int qty) {
                        return String.format("Invoice: %s x%d = $%.2f", item, qty, price * qty);
                    }
                }
                """;

        long startCold = System.nanoTime();
        CompilationResult<Object> calcResult = compiler.compile(standaloneCalculatorCode);
        long coldTimeMs = (System.nanoTime() - startCold) / 1_000_000;
        System.out.printf("Compiled '%s' in %d ms (Cached: %s)%n",
                calcResult.getCompiledClass().getName(), coldTimeMs, calcResult.isCached());

        Object multResult = calcResult.invoke("multiply", 12, 15);
        System.out.println(">> Invoked DynamicCalculator.multiply(12, 15) = " + multResult);

        Object report = calcResult.invoke("formatReport", "Enterprise License", 499.99, 3);
        System.out.println(">> Invoked DynamicCalculator.formatReport(...) = " + report);

        // 2. Cross-Class Dependency Resolution from Previously Compiled In-Memory Classes
        System.out.println("\n--- [2] Dependency Resolution: Picking Dependencies from Previously Compiled Classes ---");

        String orderModelCode = """
                package io.github.ervivekumrao.jitforge.demo.model;

                public class Order {
                    private final String orderId;
                    private final double amount;

                    public Order(String orderId, double amount) {
                        this.orderId = orderId;
                        this.amount = amount;
                    }

                    public String getOrderId() { return orderId; }
                    public double getAmount() { return amount; }
                }
                """;
        System.out.println("Compiling dependent model: io.github.ervivekumrao.jitforge.demo.model.Order (only source code provided)...");
        CompilationResult<Object> orderResult = compiler.compile(orderModelCode);
        System.out.println(">> Order class compiled successfully into memory.");

        String orderServiceCode = """
                package io.github.ervivekumrao.jitforge.demo.service;

                import io.github.ervivekumrao.jitforge.demo.model.Order;

                public class OrderService {
                    public String processOrder(Order order) {
                        double tax = order.getAmount() * 0.08;
                        return String.format("Processed Order [%s]: Total with 8%% tax = $%.2f",
                                order.getOrderId(), order.getAmount() + tax);
                    }
                }
                """;
        System.out.println("Compiling service: io.github.ervivekumrao.jitforge.demo.service.OrderService (depends on previously compiled Order)...");
        CompilationResult<Object> serviceResult = compiler.compile(orderServiceCode);
        System.out.println(">> OrderService compiled successfully by resolving Order from in-memory bytecode repository!");

        Object sampleOrder = orderResult.newInstance("ORD-98421", 250.0);
        Object serviceInstance = serviceResult.newInstance();
        Object processResult = serviceResult.invokeOn(serviceInstance, "processOrder", sampleOrder);
        System.out.println(">> Runtime Execution Result: " + processResult);

        // 3. Multi-Tiered Storage & Resolution Hierarchy: ClassLoader > Redis > Filesystem > DB
        System.out.println("\n--- [3] Tiered Bytecode Storage & Resolution: ClassLoader > Redis > Filesystem > DB ---");
        Path podStorageDir = Path.of("build/pod-classes");
        DynamicCompiler tieredCompiler = InMemoryCompiler.builder()
                .withRedisStore(RedisBytecodeStore.inMemory())
                .withFileSystemStore(new FileSystemBytecodeStore(podStorageDir))
                .withDatabaseStore(DatabaseBytecodeStore.h2InMemory("cluster_bytecode_db"))
                .build();

        String auditLogModel = """
                package io.github.ervivekumrao.jitforge.telemetry;
                public class AuditRecord {
                    private final String event;
                    public AuditRecord(String event) { this.event = event; }
                    public String getEvent() { return event; }
                }
                """;

        System.out.println("Compiling AuditRecord and persisting across Redis, Filesystem, and External DB...");
        tieredCompiler.compile(auditLogModel);
        System.out.println(">> Saved to Redis cache (fast access)");
        System.out.println(">> Saved to Filesystem volume (" + podStorageDir + ")");
        System.out.println(">> Saved to External SQL Database (cluster-wide Docker persistence)");

        // 4. Backwards-compatible legacy run
        System.out.println("\n--- [4] Backwards-Compatible OnTheFlyCompiler Run ---");
        new OnTheFlyCompiler().compile();

        // 5. Security Sandboxing Demonstration
        System.out.println("\n--- [5] Security Sandboxing & Threat Mitigation ---");
        DynamicCompiler secureCompiler = new InMemoryCompiler(SecurityPolicy.strict(), null, null);
        String maliciousPayload = """
                package io.github.ervivekumrao.jitforge.untrusted;

                public class MaliciousScript {
                    public void execute() {
                        try {
                            Runtime.getRuntime().exec("whoami");
                        } catch (Exception e) {}
                    }
                }
                """;

        try {
            System.out.println("Attempting to compile untrusted code with restricted system calls...");
            secureCompiler.compile(maliciousPayload);
            System.err.println("SECURITY FAILURE: Malicious code was permitted!");
        } catch (SecurityViolationException sve) {
            System.out.println("SECURITY SUCCESS: Malicious code was blocked as expected!");
            System.out.println("Blocked by policy rule: " + sve.getViolationRule() + " -> " + sve.getMessage());
        }

        // 6. Modern JIT & Runtime Compilation Multi-Framework Ecosystem Benchmark
        System.out.println("\n--- [6] Modern Runtime Compilation & JIT Frameworks Suite ---");
        JitCompilationBenchmark.main(args);

        System.out.println("\n================================================================================");
        System.out.println("           All Demonstrations & JIT Engines Verified Successfully               ");
        System.out.println("================================================================================");
    }
}
