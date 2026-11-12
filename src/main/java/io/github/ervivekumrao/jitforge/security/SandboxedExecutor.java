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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Executes dynamic code within an isolated worker thread with strict timeout enforcement
 * to prevent DoS from infinite loops or CPU exhaustion.
 *
 * @author Vivek Umrao
 */
public class SandboxedExecutor {

    private static final Logger log = LoggerFactory.getLogger(SandboxedExecutor.class);

    private final ExecutorService executorService;
    private final Duration defaultTimeout;

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    public static final int DEFAULT_CORE_POOL_SIZE = Math.max(4, Runtime.getRuntime().availableProcessors());
    public static final int DEFAULT_MAX_POOL_SIZE = Math.max(16, Runtime.getRuntime().availableProcessors() * 4);
    public static final int DEFAULT_QUEUE_CAPACITY = 2000;

    public SandboxedExecutor() {
        this(resolveDefaultTimeout());
    }

    private static Duration resolveDefaultTimeout() {
        String sysProp = System.getProperty("jitforge.execution.timeout.seconds");
        if (sysProp != null && !sysProp.isBlank()) {
            try {
                return Duration.ofSeconds(Long.parseLong(sysProp.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        String env = System.getenv("EXECUTION_TIMEOUT_SECONDS");
        if (env != null && !env.isBlank()) {
            try {
                return Duration.ofSeconds(Long.parseLong(env.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return DEFAULT_TIMEOUT;
    }

    public SandboxedExecutor(Duration defaultTimeout) {
        this(defaultTimeout, createDefaultExecutor());
    }

    public SandboxedExecutor(Duration defaultTimeout, ExecutorService executorService) {
        this.defaultTimeout = defaultTimeout != null ? defaultTimeout : DEFAULT_TIMEOUT;
        this.executorService = executorService != null ? executorService : createDefaultExecutor();
    }

    private static ExecutorService createDefaultExecutor() {
        int core = resolveIntProp("jitforge.executor.core.pool.size", DEFAULT_CORE_POOL_SIZE);
        int max = resolveIntProp("jitforge.executor.max.pool.size", DEFAULT_MAX_POOL_SIZE);
        int queueCap = resolveIntProp("jitforge.executor.queue.capacity", DEFAULT_QUEUE_CAPACITY);

        return new java.util.concurrent.ThreadPoolExecutor(
                core,
                max,
                60L,
                TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(queueCap),
                r -> {
                    Thread t = new Thread(r, "sandboxed-dynamic-runner");
                    t.setDaemon(true);
                    return t;
                },
                new java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        );
    }

    private static int resolveIntProp(String key, int defaultValue) {
        String prop = System.getProperty(key);
        if (prop != null && !prop.isBlank()) {
            try {
                return Integer.parseInt(prop.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    /**
     * Executes a callable with the default timeout.
     */
    public <V> V execute(Callable<V> task) throws Exception {
        return execute(task, defaultTimeout);
    }

    /**
     * Executes a callable with a custom timeout.
     */
    public <V> V execute(Callable<V> task, Duration timeout) throws Exception {
        Future<V> future;
        try {
            future = executorService.submit(task);
        } catch (java.util.concurrent.RejectedExecutionException re) {
            log.warn("Dynamic execution rejected: worker queue is saturated");
            throw new SecurityViolationException("QUEUE_FULL", "Dynamic execution queue is saturated. Task rejected.");
        }
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("Task execution timed out after {}ms and was interrupted", timeout.toMillis());
            throw new SecurityViolationException("EXECUTION_TIMEOUT",
                    "Dynamic execution timed out after " + timeout.toMillis() + "ms. Interrupted.");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException("Execution failed", cause);
        }
    }

    /**
     * Executes a runnable task with timeout.
     */
    public void execute(Runnable task, Duration timeout) throws Exception {
        execute(() -> {
            task.run();
            return null;
        }, timeout);
    }

    public void shutdown() {
        executorService.shutdownNow();
    }
}
