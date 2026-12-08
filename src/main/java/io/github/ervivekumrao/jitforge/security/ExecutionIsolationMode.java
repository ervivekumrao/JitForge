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

import java.util.Locale;

/**
 * Defines the runtime execution isolation strategy for dynamically compiled code.
 *
 * @author Vivek Umrao
 */
public enum ExecutionIsolationMode {

    /**
     * Executes dynamic code inside an in-process bounded worker thread pool ({@link SandboxedExecutor})
     * with strict timeout enforcement. Lowest latency.
     */
    THREAD,

    /**
     * Executes dynamic code inside a dedicated, short-lived child JVM subprocess ({@link SubprocessExecutor})
     * with bounded heap ({@code -Xmx}), sanitized environment variables, and forced process termination on timeout.
     */
    PROCESS;

    public static ExecutionIsolationMode fromString(String value) {
        if (value == null || value.isBlank()) {
            return THREAD;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if ("SUBPROCESS".equals(normalized) || "ISOLATED".equals(normalized) || "PROCESS".equals(normalized)) {
            return PROCESS;
        }
        return THREAD;
    }
}
