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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.security.ExecutionIsolationMode;
import io.github.ervivekumrao.jitforge.security.SandboxedExecutor;
import io.github.ervivekumrao.jitforge.security.SubprocessExecutor;
import io.github.ervivekumrao.jitforge.service.util.HttpJsonResponder;
import io.github.ervivekumrao.jitforge.store.BytecodeRegistry;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * REST endpoint handler for dynamically resolving and executing methods
 * on compiled classes stored across the tiered storage hierarchy within a sandboxed
 * thread or isolated child JVM subprocess.
 *
 * @author Vivek Umrao
 */
public class ExecuteHandler implements HttpHandler {

    private static final Logger log = LoggerFactory.getLogger(ExecuteHandler.class);

    private final DynamicCompiler compiler;
    private final BytecodeRegistry registry;
    private final SandboxedExecutor sandboxedExecutor;
    private final ExecutionIsolationMode isolationMode;
    private final SubprocessExecutor subprocessExecutor;

    public ExecuteHandler(DynamicCompiler compiler, BytecodeRegistry registry) {
        this(compiler, registry, new SandboxedExecutor(Duration.ofSeconds(10)), ExecutionIsolationMode.THREAD, null);
    }

    public ExecuteHandler(DynamicCompiler compiler, BytecodeRegistry registry, SandboxedExecutor sandboxedExecutor) {
        this(compiler, registry, sandboxedExecutor, ExecutionIsolationMode.THREAD, null);
    }

    public ExecuteHandler(DynamicCompiler compiler,
                          BytecodeRegistry registry,
                          SandboxedExecutor sandboxedExecutor,
                          ExecutionIsolationMode isolationMode,
                          SubprocessExecutor subprocessExecutor) {
        this.compiler = compiler;
        this.registry = registry;
        this.sandboxedExecutor = sandboxedExecutor != null ? sandboxedExecutor : new SandboxedExecutor(Duration.ofSeconds(10));
        this.isolationMode = isolationMode != null ? isolationMode : ExecutionIsolationMode.THREAD;
        this.subprocessExecutor = subprocessExecutor != null ? subprocessExecutor : new SubprocessExecutor();
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            HttpJsonResponder.sendError(exchange, 405, "Method Not Allowed. Use POST.");
            return;
        }

        String body = HttpJsonResponder.readBody(exchange);
        if (body == null || body.isBlank()) {
            HttpJsonResponder.sendError(exchange, 400, "Missing request body");
            return;
        }

        String className = HttpJsonResponder.extractJsonStringField(body, "className");
        String methodName = HttpJsonResponder.extractJsonStringField(body, "methodName");
        List<String> argsList = HttpJsonResponder.extractJsonStringArrayField(body, "args");
        if (argsList.isEmpty()) {
            argsList = HttpJsonResponder.extractJsonStringArrayField(body, "arguments");
        }
        List<String> paramTypesList = HttpJsonResponder.extractJsonStringArrayField(body, "paramTypes");
        if (paramTypesList.isEmpty()) {
            paramTypesList = HttpJsonResponder.extractJsonStringArrayField(body, "parameterTypes");
        }

        if (className == null || className.isBlank()) {
            HttpJsonResponder.sendError(exchange, 400, "Missing 'className' field");
            return;
        }
        if (methodName == null || methodName.isBlank()) {
            HttpJsonResponder.sendError(exchange, 400, "Missing 'methodName' field");
            return;
        }
        if (!paramTypesList.isEmpty() && paramTypesList.size() != argsList.size()) {
            HttpJsonResponder.sendError(exchange, 400, "'paramTypes' length (" + paramTypesList.size()
                    + ") must match 'args' length (" + argsList.size() + ")");
            return;
        }

        // Security sandbox boundary: block host platform classes and unregistered classes
        if (isForbiddenExecutionClass(className)) {
            log.warn("Security violation: Attempted invocation of forbidden host class: {}", className);
            HttpJsonResponder.sendError(exchange, 403, "Forbidden: Execution of host platform class is blocked: " + className);
            return;
        }

        byte[] directBytecode = compiler.getCompiledBytecode(className);
        if (directBytecode == null && registry != null) {
            directBytecode = registry.findBytecode(className).orElse(null);
        }
        if (directBytecode == null) {
            HttpJsonResponder.sendError(exchange, 403, "Forbidden: Execution target class must be a registered dynamically compiled class: " + className);
            return;
        }

        try {
            Class<?> clazz;
            try {
                clazz = compiler.loadClass(className);
            } catch (ClassNotFoundException cnfe) {
                Optional<byte[]> bytecode = registry != null ? registry.findBytecode(className) : Optional.empty();
                if (bytecode.isPresent()) {
                    compiler.registerCompiledClass(className, bytecode.get());
                    clazz = compiler.loadClass(className);
                } else {
                    HttpJsonResponder.sendError(exchange, 404, "Class not found: " + className);
                    return;
                }
            }

            ResolvedMethod resolved = resolveBestOverload(clazz, methodName, argsList, paramTypesList);
            if (resolved == null) {
                HttpJsonResponder.sendError(exchange, 404, String.format(
                        "Method '%s' with %d arguments%s not found on class '%s'",
                        methodName,
                        argsList.size(),
                        paramTypesList.isEmpty() ? "" : " and paramTypes " + paramTypesList,
                        className
                ));
                return;
            }
            Method targetMethod = resolved.method();
            Object[] invocationArgs = resolved.args();

            long execStart = System.currentTimeMillis();
            String resultStr;

            if (isolationMode == ExecutionIsolationMode.PROCESS) {
                Map<String, byte[]> allBytecodes = new HashMap<>(compiler.getCompiledBytecodes());
                allBytecodes.putIfAbsent(className, directBytecode);
                resultStr = subprocessExecutor.execute(
                        className,
                        methodName,
                        targetMethod.getParameterTypes(),
                        argsList,
                        allBytecodes,
                        compiler.getCompilationPaths()
                );
            } else {
                Object targetInstance = null;
                if (!Modifier.isStatic(targetMethod.getModifiers())) {
                    try {
                        var ctor = clazz.getDeclaredConstructor();
                        ctor.setAccessible(true);
                        targetInstance = ctor.newInstance();
                    } catch (NoSuchMethodException e) {
                        var constructors = clazz.getDeclaredConstructors();
                        if (constructors.length > 0) {
                            constructors[0].setAccessible(true);
                            Object[] defaultParams = new Object[constructors[0].getParameterCount()];
                            targetInstance = constructors[0].newInstance(defaultParams);
                        } else {
                            throw new IllegalStateException("No constructor found on " + className);
                        }
                    }
                }

                final Object instance = targetInstance;
                final Method method = targetMethod;
                final Object[] methodArgs = invocationArgs;

                // Execute safely inside SandboxedExecutor with timeout protection
                Object output = sandboxedExecutor.execute(() -> {
                    method.setAccessible(true);
                    return method.invoke(instance, methodArgs);
                });
                resultStr = output != null ? String.valueOf(output) : "null";
            }

            long execDuration = System.currentTimeMillis() - execStart;
            io.github.ervivekumrao.jitforge.service.metrics.JitForgeMetrics.getInstance().recordExecution(true, execDuration * 1_000_000);

            String json = String.format(
                    "{\"success\":true,\"className\":\"%s\",\"methodName\":\"%s\",\"result\":\"%s\",\"executionTimeMs\":%d}",
                    HttpJsonResponder.escapeJson(className),
                    HttpJsonResponder.escapeJson(methodName),
                    HttpJsonResponder.escapeJson(resultStr),
                    execDuration
            );
            HttpJsonResponder.sendJson(exchange, 200, json);
        } catch (InvocationTargetException ite) {
            io.github.ervivekumrao.jitforge.service.metrics.JitForgeMetrics.getInstance().recordExecution(false, 0);
            Throwable cause = ite.getCause() != null ? ite.getCause() : ite;
            log.error("Target method invocation failed: {}", cause.getMessage(), cause);
            HttpJsonResponder.sendError(exchange, 500, "Invocation error: " + cause.getMessage());
        } catch (Exception e) {
            io.github.ervivekumrao.jitforge.service.metrics.JitForgeMetrics.getInstance().recordExecution(false, 0);
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.error("Execution error: {}", cause.getMessage(), cause);
            HttpJsonResponder.sendError(exchange, 500, "Execution error: " + cause.getMessage());
        }
    }

    private record ResolvedMethod(Method method, Object[] args, int score) {}

    private static ResolvedMethod resolveBestOverload(Class<?> clazz,
                                                      String methodName,
                                                      List<String> argsList,
                                                      List<String> paramTypesList) {
        Set<Method> candidates = new LinkedHashSet<>();
        Collections.addAll(candidates, clazz.getMethods());
        Collections.addAll(candidates, clazz.getDeclaredMethods());

        boolean explicitTypes = paramTypesList != null && !paramTypesList.isEmpty();
        ResolvedMethod best = null;
        for (Method m : candidates) {
            if (!m.getName().equals(methodName)) {
                continue;
            }
            Class<?>[] paramTypes = m.getParameterTypes();
            if (paramTypes.length != argsList.size()) {
                continue;
            }
            if (explicitTypes && !matchesExplicitParameterTypes(paramTypes, paramTypesList)) {
                continue;
            }
            try {
                Object[] parsed = parseArgs(paramTypes, argsList);
                int score = scoreCandidate(m, paramTypes);
                if (best == null || score > best.score()
                        || (score == best.score() && m.toGenericString().compareTo(best.method().toGenericString()) < 0)) {
                    best = new ResolvedMethod(m, parsed, score);
                }
            } catch (Exception ignored) {
            }
        }
        return best;
    }

    private static boolean matchesExplicitParameterTypes(Class<?>[] actual, List<String> requested) {
        if (actual.length != requested.size()) {
            return false;
        }
        for (int i = 0; i < actual.length; i++) {
            String req = requested.get(i);
            if (req == null || req.isBlank()) {
                return false;
            }
            String trimmed = req.trim();
            Class<?> pt = actual[i];
            if (!trimmed.equals(pt.getName())
                    && !trimmed.equals(pt.getCanonicalName())
                    && !trimmed.equals(pt.getSimpleName())) {
                return false;
            }
        }
        return true;
    }

    private static int scoreCandidate(Method method, Class<?>[] paramTypes) {
        int score = Modifier.isPublic(method.getModifiers()) ? 1 : 0;
        for (Class<?> pt : paramTypes) {
            if (pt == boolean.class || pt == Boolean.class) {
                score += 14;
            } else if (pt == byte.class || pt == Byte.class
                    || pt == short.class || pt == Short.class
                    || pt == int.class || pt == Integer.class
                    || pt == long.class || pt == Long.class) {
                score += 12;
            } else if (pt == float.class || pt == Float.class
                    || pt == double.class || pt == Double.class) {
                score += 10;
            } else if (pt == char.class || pt == Character.class) {
                score += 9;
            } else if (pt == String.class) {
                score += 5;
            } else {
                score += 1;
            }
        }
        return score;
    }

    private static Object[] parseArgs(Class<?>[] paramTypes, List<String> strArgs) {
        Object[] args = new Object[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            Class<?> pt = paramTypes[i];
            String raw = strArgs.get(i);
            if (pt == String.class) {
                args[i] = raw;
            } else if (pt == int.class || pt == Integer.class) {
                args[i] = Integer.parseInt(raw);
            } else if (pt == long.class || pt == Long.class) {
                args[i] = Long.parseLong(raw);
            } else if (pt == double.class || pt == Double.class) {
                args[i] = Double.parseDouble(raw);
            } else if (pt == float.class || pt == Float.class) {
                args[i] = Float.parseFloat(raw);
            } else if (pt == boolean.class || pt == Boolean.class) {
                if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
                    throw new IllegalArgumentException("Invalid boolean argument: " + raw);
                }
                args[i] = Boolean.parseBoolean(raw);
            } else if (pt == short.class || pt == Short.class) {
                args[i] = Short.parseShort(raw);
            } else if (pt == byte.class || pt == Byte.class) {
                args[i] = Byte.parseByte(raw);
            } else if (pt == char.class || pt == Character.class) {
                if (raw == null || raw.length() != 1) {
                    throw new IllegalArgumentException("Invalid char argument: " + raw);
                }
                args[i] = raw.charAt(0);
            } else {
                args[i] = raw;
            }
        }
        return args;
    }

    public static boolean isForbiddenExecutionClass(String className) {
        if (className == null || className.isBlank()) {
            return true;
        }
        String normalized = className.trim();
        return normalized.startsWith("java.")
                || normalized.startsWith("javax.")
                || normalized.startsWith("jdk.")
                || normalized.startsWith("sun.")
                || normalized.startsWith("com.sun.")
                || normalized.startsWith("org.ietf.");
    }
}
