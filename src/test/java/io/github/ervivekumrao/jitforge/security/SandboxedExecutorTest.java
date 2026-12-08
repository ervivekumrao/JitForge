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
package io.github.ervivekumrao.jitforge.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests verifying the SandboxedExecutor timeout bounds, queue saturation defenses,
 * and isolated thread management.
 *
 * @author Vivek Umrao
 */
class SandboxedExecutorTest {

    @Test
    @DisplayName("Should execute task successfully within timeout limit")
    void testSuccessfulExecution() throws Exception {
        SandboxedExecutor executor = new SandboxedExecutor(Duration.ofSeconds(2));
        String result = executor.execute(() -> "success");
        assertThat(result).isEqualTo("success");
    }

    @Test
    @DisplayName("Should execute runnable task within timeout limit")
    void testRunnableExecution() throws Exception {
        SandboxedExecutor executor = new SandboxedExecutor(Duration.ofSeconds(2));
        AtomicBoolean ran = new AtomicBoolean(false);
        executor.execute(() -> ran.set(true), Duration.ofSeconds(1));
        assertThat(ran.get()).isTrue();
    }

    @Test
    @DisplayName("Should throw SecurityViolationException when execution times out")
    void testExecutionTimeout() {
        SandboxedExecutor executor = new SandboxedExecutor(Duration.ofMillis(100));

        assertThatThrownBy(() -> executor.execute(() -> {
            Thread.sleep(1000);
            return "too-late";
        }))
                .isInstanceOf(SecurityViolationException.class)
                .satisfies(e -> {
                    SecurityViolationException sve = (SecurityViolationException) e;
                    assertThat(sve.getViolationRule()).isEqualTo("EXECUTION_TIMEOUT");
                });
    }

    @Test
    @DisplayName("Should throw SecurityViolationException with QUEUE_FULL when thread pool queue is saturated")
    void testQueueSaturationRejection() {
        // Pool with 1 thread, 1 capacity queue
        ThreadPoolExecutor tightPool = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1),
                new ThreadPoolExecutor.AbortPolicy()
        );
        SandboxedExecutor executor = new SandboxedExecutor(Duration.ofSeconds(5), tightPool);

        CountDownLatch blocker = new CountDownLatch(1);

        try {
            // Task 1: occupies the single thread
            tightPool.submit(() -> {
                blocker.await();
                return null;
            });

            // Task 2: fills the 1-slot queue
            tightPool.submit(() -> {
                blocker.await();
                return null;
            });

            // Task 3: must be rejected with QUEUE_FULL rather than executing on caller thread!
            assertThatThrownBy(() -> executor.execute(() -> "rejected"))
                    .isInstanceOf(SecurityViolationException.class)
                    .satisfies(e -> {
                        SecurityViolationException sve = (SecurityViolationException) e;
                        assertThat(sve.getViolationRule()).isEqualTo("QUEUE_FULL");
                    });
        } finally {
            blocker.countDown();
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("Should propagate underlying task exceptions accurately")
    void testTaskExceptionPropagation() {
        SandboxedExecutor executor = new SandboxedExecutor(Duration.ofSeconds(2));

        assertThatThrownBy(() -> executor.execute(() -> {
            throw new IllegalArgumentException("invalid argument in dynamic code");
        }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("invalid argument in dynamic code");
    }

    @Test
    @DisplayName("SubprocessExecutor should isolate environment, execute dynamic bytecode, and enforce timeout")
    void testSubprocessExecutorIsolationAndTimeout() throws Exception {
        io.github.ervivekumrao.jitforge.engine.InMemoryCompiler compiler =
                new io.github.ervivekumrao.jitforge.engine.InMemoryCompiler(SecurityPolicy.strict(), null, null);
        String code = """
                package io.github.ervivekumrao.jitforge.generated;
                public class ChildTask {
                    public String greet(String name) {
                        System.out.println("noiseline");
                        return "hello-" + name + "-hasJavaHome:" + (System.getenv("JAVA_HOME") != null) + "-envCount:" + System.getenv().size();
                    }
                    public void spinForever() {
                        while (true) {
                            Thread.onSpinWait();
                        }
                    }
                }
                """;
        var compiled = compiler.compile("io.github.ervivekumrao.jitforge.generated.ChildTask", code, Object.class);
        byte[] bytes = compiler.getCompiledBytecode(compiled.getCompiledClass().getName());

        SubprocessExecutor subprocessExecutor = new SubprocessExecutor(Duration.ofSeconds(10), 64);
        String output = subprocessExecutor.execute(
                "io.github.ervivekumrao.jitforge.generated.ChildTask",
                "greet",
                new Class<?>[]{String.class},
                java.util.List.of("jitforge"),
                java.util.Map.of("io.github.ervivekumrao.jitforge.generated.ChildTask", bytes),
                java.util.Collections.emptyList()
        );
        assertThat(output).startsWith("hello-jitforge-hasJavaHome:false-envCount:");

        // Enforce forced subprocess kill on timeout
        assertThatThrownBy(() -> subprocessExecutor.execute(
                "io.github.ervivekumrao.jitforge.generated.ChildTask",
                "spinForever",
                new Class<?>[0],
                java.util.Collections.emptyList(),
                java.util.Map.of("io.github.ervivekumrao.jitforge.generated.ChildTask", bytes),
                java.util.Collections.emptyList(),
                Duration.ofMillis(300)
        ))
                .isInstanceOf(SecurityViolationException.class)
                .satisfies(e -> assertThat(((SecurityViolationException) e).getViolationRule())
                        .isEqualTo("EXECUTION_TIMEOUT"));
    }
}
