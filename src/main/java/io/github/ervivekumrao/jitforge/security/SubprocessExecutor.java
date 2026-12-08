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

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Executes compiled bytecode in an isolated, ephemeral child JVM subprocess
 * with bounded heap ({@code -Xmx}), sanitized environment variables, and forced
 * termination on timeout.
 *
 * @author Vivek Umrao
 */
public class SubprocessExecutor {

    private static final Logger log = LoggerFactory.getLogger(SubprocessExecutor.class);

    public static final int DEFAULT_MAX_HEAP_MB = 128;
    private static final String RESULT_PREFIX = "__JITFORGE_RESULT__:";
    private static final String ERROR_PREFIX = "__JITFORGE_ERROR__:";

    private final Duration defaultTimeout;
    private final int maxHeapMb;

    public SubprocessExecutor() {
        this(SandboxedExecutor.DEFAULT_TIMEOUT, DEFAULT_MAX_HEAP_MB);
    }

    public SubprocessExecutor(Duration defaultTimeout) {
        this(defaultTimeout, DEFAULT_MAX_HEAP_MB);
    }

    public SubprocessExecutor(Duration defaultTimeout, int maxHeapMb) {
        this.defaultTimeout = defaultTimeout != null ? defaultTimeout : SandboxedExecutor.DEFAULT_TIMEOUT;
        this.maxHeapMb = maxHeapMb > 16 ? maxHeapMb : DEFAULT_MAX_HEAP_MB;
    }

    public Duration getDefaultTimeout() {
        return defaultTimeout;
    }

    public int getMaxHeapMb() {
        return maxHeapMb;
    }

    /**
     * Executes a method on a compiled class inside an isolated child JVM process.
     */
    public String execute(String className,
                          String methodName,
                          Class<?>[] parameterTypes,
                          List<String> stringArgs,
                          Map<String, byte[]> compiledBytecodes,
                          List<Path> extraClasspath) throws Exception {
        return execute(className, methodName, parameterTypes, stringArgs, compiledBytecodes, extraClasspath, defaultTimeout);
    }

    /**
     * Executes a method on a compiled class inside an isolated child JVM process with a custom timeout.
     */
    public String execute(String className,
                          String methodName,
                          Class<?>[] parameterTypes,
                          List<String> stringArgs,
                          Map<String, byte[]> compiledBytecodes,
                          List<Path> extraClasspath,
                          Duration timeout) throws Exception {
        Duration effectiveTimeout = timeout != null ? timeout : defaultTimeout;
        Path tempDir = Files.createTempDirectory("jitforge-subprocess-");
        Process process = null;
        try {
            if (compiledBytecodes != null) {
                for (Map.Entry<String, byte[]> entry : compiledBytecodes.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) {
                        continue;
                    }
                    Path classFile = tempDir.resolve(entry.getKey().replace('.', '/') + ".class");
                    Files.createDirectories(classFile.getParent());
                    Files.write(classFile, entry.getValue());
                }
            }

            String classpath = buildChildClasspath(tempDir, extraClasspath);
            String javaExecutable = resolveJavaExecutable();

            List<String> command = new ArrayList<>();
            command.add(javaExecutable);
            command.add("-Xmx" + maxHeapMb + "m");
            command.add("-XX:+ExitOnOutOfMemoryError");
            command.add("-Djava.awt.headless=true");
            command.add("-cp");
            command.add(classpath);
            command.add(SubprocessRunner.class.getName());
            command.add(className);
            command.add(methodName);

            ProcessBuilder pb = new ProcessBuilder(command);
            // Strip parent environment secrets (API_KEYS, DB_PASSWORD, REDIS_PASSWORD, etc.)
            pb.environment().clear();
            pb.redirectErrorStream(true);

            process = pb.start();

            // Write argument count and base64-encoded (type, value) pairs on stdin
            List<String> args = stringArgs != null ? stringArgs : Collections.emptyList();
            Class<?>[] types = parameterTypes != null ? parameterTypes : new Class<?>[0];
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8))) {
                writer.write(Integer.toString(types.length));
                writer.newLine();
                for (int i = 0; i < types.length; i++) {
                    String typeName = types[i].getName();
                    String argVal = i < args.size() && args.get(i) != null ? args.get(i) : "";
                    writer.write(Base64.getEncoder().encodeToString(typeName.getBytes(StandardCharsets.UTF_8)));
                    writer.write('\t');
                    writer.write(Base64.getEncoder().encodeToString(argVal.getBytes(StandardCharsets.UTF_8)));
                    writer.newLine();
                }
                writer.flush();
            }

            // Capture output asynchronously while enforcing timeout cleanly
            ByteArrayOutputStream outputBuffer = new ByteArrayOutputStream();
            Process startedProcess = process;
            Thread readerThread = Thread.ofVirtual().start(() -> {
                try {
                    startedProcess.getInputStream().transferTo(outputBuffer);
                } catch (IOException ignored) {
                }
            });

            boolean finished = process.waitFor(effectiveTimeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                readerThread.join(1000);
                log.warn("Subprocess execution timed out after {}ms for {}.{}", effectiveTimeout.toMillis(), className, methodName);
                throw new SecurityViolationException("EXECUTION_TIMEOUT",
                        "Subprocess execution timed out after " + effectiveTimeout.toMillis() + "ms. Terminated.");
            }

            readerThread.join(2000);
            String fullOutput = outputBuffer.toString(StandardCharsets.UTF_8);
            int exitCode = process.exitValue();

            String resultLine = null;
            String errorLine = null;
            for (String line : fullOutput.split("\\R")) {
                if (line.startsWith(RESULT_PREFIX)) {
                    resultLine = line.substring(RESULT_PREFIX.length());
                } else if (line.startsWith(ERROR_PREFIX)) {
                    errorLine = line.substring(ERROR_PREFIX.length());
                }
            }

            if (errorLine != null) {
                String errMsg = new String(Base64.getDecoder().decode(errorLine), StandardCharsets.UTF_8);
                throw new RuntimeException(errMsg);
            }

            if (exitCode != 0) {
                throw new RuntimeException("Subprocess exited with code " + exitCode + ": " + fullOutput.trim());
            }

            if (resultLine != null) {
                return new String(Base64.getDecoder().decode(resultLine), StandardCharsets.UTF_8);
            }

            return "null";
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            deleteRecursively(tempDir);
        }
    }

    private static String buildChildClasspath(Path tempDir, List<Path> extraClasspath) {
        List<String> entries = new ArrayList<>();
        entries.add(tempDir.toAbsolutePath().toString());
        try {
            var codeSource = SubprocessRunner.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                entries.add(new File(codeSource.getLocation().toURI()).getAbsolutePath());
            }
        } catch (Exception ignored) {
        }
        if (extraClasspath != null) {
            for (Path p : extraClasspath) {
                if (p != null) {
                    entries.add(p.toAbsolutePath().toString());
                }
            }
        }
        String parentCp = System.getProperty("java.class.path");
        if (parentCp != null && !parentCp.isBlank()) {
            entries.add(parentCp);
        }
        return String.join(File.pathSeparator, entries);
    }

    private static String resolveJavaExecutable() {
        String javaHome = System.getProperty("java.home");
        Path exe = Path.of(javaHome, "bin", isWindows() ? "java.exe" : "java");
        if (Files.exists(exe)) {
            return exe.toAbsolutePath().toString();
        }
        return "java";
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase().contains("win");
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    /**
     * Entry point executed inside the isolated child JVM subprocess.
     */
    public static final class SubprocessRunner {
        public static void main(String[] args) {
            if (args.length < 2) {
                emitError("Missing className or methodName arguments");
                System.exit(2);
                return;
            }
            String className = args[0];
            String methodName = args[1];

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                String countLine = reader.readLine();
                int paramCount = countLine != null ? Integer.parseInt(countLine.trim()) : 0;
                Class<?>[] paramTypes = new Class<?>[paramCount];
                Object[] parsedArgs = new Object[paramCount];

                for (int i = 0; i < paramCount; i++) {
                    String line = reader.readLine();
                    if (line == null) {
                        throw new IllegalArgumentException("Missing argument line " + i);
                    }
                    String[] parts = line.split("\t", 2);
                    String typeName = new String(Base64.getDecoder().decode(parts[0]), StandardCharsets.UTF_8);
                    String rawVal = parts.length > 1
                            ? new String(Base64.getDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                            : "";
                    Class<?> pt = resolveType(typeName);
                    paramTypes[i] = pt;
                    parsedArgs[i] = parseArg(pt, rawVal);
                }

                Class<?> targetClass = Class.forName(className);
                Method method;
                try {
                    method = targetClass.getDeclaredMethod(methodName, paramTypes);
                } catch (NoSuchMethodException e) {
                    method = targetClass.getMethod(methodName, paramTypes);
                }
                method.setAccessible(true);

                Object instance = null;
                if (!Modifier.isStatic(method.getModifiers())) {
                    var ctor = targetClass.getDeclaredConstructor();
                    ctor.setAccessible(true);
                    instance = ctor.newInstance();
                }

                Object result = method.invoke(instance, parsedArgs);
                String resultStr = result != null ? String.valueOf(result) : "null";
                String encoded = Base64.getEncoder().encodeToString(resultStr.getBytes(StandardCharsets.UTF_8));
                System.out.println();
                System.out.println(RESULT_PREFIX + encoded);
                System.out.flush();
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                emitError(cause.getClass().getSimpleName() + ": " + cause.getMessage());
                System.exit(1);
            }
        }

        private static void emitError(String message) {
            String msg = message != null ? message : "Subprocess execution error";
            String encoded = Base64.getEncoder().encodeToString(msg.getBytes(StandardCharsets.UTF_8));
            System.out.println();
            System.out.println(ERROR_PREFIX + encoded);
            System.out.flush();
        }

        private static Class<?> resolveType(String typeName) throws ClassNotFoundException {
            return switch (typeName) {
                case "int" -> int.class;
                case "long" -> long.class;
                case "double" -> double.class;
                case "float" -> float.class;
                case "boolean" -> boolean.class;
                case "short" -> short.class;
                case "byte" -> byte.class;
                case "char" -> char.class;
                default -> Class.forName(typeName);
            };
        }

        private static Object parseArg(Class<?> pt, String raw) {
            if (pt == String.class) {
                return raw;
            } else if (pt == int.class || pt == Integer.class) {
                return Integer.parseInt(raw);
            } else if (pt == long.class || pt == Long.class) {
                return Long.parseLong(raw);
            } else if (pt == double.class || pt == Double.class) {
                return Double.parseDouble(raw);
            } else if (pt == float.class || pt == Float.class) {
                return Float.parseFloat(raw);
            } else if (pt == boolean.class || pt == Boolean.class) {
                if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
                    throw new IllegalArgumentException("Invalid boolean argument: " + raw);
                }
                return Boolean.parseBoolean(raw);
            } else if (pt == short.class || pt == Short.class) {
                return Short.parseShort(raw);
            } else if (pt == byte.class || pt == Byte.class) {
                return Byte.parseByte(raw);
            } else if (pt == char.class || pt == Character.class) {
                if (raw.length() != 1) {
                    throw new IllegalArgumentException("Invalid char argument: " + raw);
                }
                return raw.charAt(0);
            }
            return raw;
        }
    }
}
