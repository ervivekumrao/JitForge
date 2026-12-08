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
package io.github.ervivekumrao.jitforge.jit;

import groovy.lang.GroovyClassLoader;
import io.github.ervivekumrao.jitforge.security.SecurityPolicy;
import io.github.ervivekumrao.jitforge.security.SecurityViolationException;
import org.codehaus.groovy.ast.ClassNode;
import org.codehaus.groovy.ast.expr.ClassExpression;
import org.codehaus.groovy.ast.expr.ConstantExpression;
import org.codehaus.groovy.ast.expr.ConstructorCallExpression;
import org.codehaus.groovy.ast.expr.Expression;
import org.codehaus.groovy.ast.expr.MethodCallExpression;
import org.codehaus.groovy.ast.expr.MethodPointerExpression;
import org.codehaus.groovy.control.CompilationUnit;
import org.codehaus.groovy.control.CompilerConfiguration;
import org.codehaus.groovy.control.Phases;
import org.codehaus.groovy.control.customizers.SecureASTCustomizer;
import org.codehaus.groovy.tools.GroovyClass;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Apache Groovy JIT Engine:
 * Compiles dynamic script source into native JVM bytecode on the fly.
 * Supports {@code @groovy.transform.CompileStatic} for static JIT performance and optional
 * {@link SecureASTCustomizer} sandboxing driven by {@link SecurityPolicy}.
 *
 * @author Vivek Umrao
 */
@SuppressWarnings("unused")
public class GroovyJitCompiler {

    private static final Set<String> RESTRICTED_SYSTEM_METHODS = Set.of("exit", "load", "loadLibrary");
    private static final Set<String> RESTRICTED_RUNTIME_METHODS = Set.of("getRuntime", "exec", "load", "loadLibrary", "exit", "halt");
    private static final Set<String> RESTRICTED_CLASS_METHODS = Set.of(
            "forName", "getClassLoader", "getMethod", "getDeclaredMethod",
            "getMethods", "getDeclaredMethods", "getField", "getDeclaredField",
            "getFields", "getDeclaredFields", "getConstructor", "getDeclaredConstructor",
            "getConstructors", "getDeclaredConstructors", "newInstance"
    );

    private final SecurityPolicy securityPolicy;
    private final CompilerConfiguration compilerConfiguration;
    private final GroovyClassLoader classLoader;

    public GroovyJitCompiler() {
        this(SecurityPolicy.permissive());
    }

    public GroovyJitCompiler(SecurityPolicy securityPolicy) {
        this.securityPolicy = securityPolicy != null ? securityPolicy : SecurityPolicy.permissive();
        this.compilerConfiguration = buildCompilerConfiguration(this.securityPolicy);
        this.classLoader = new GroovyClassLoader(GroovyJitCompiler.class.getClassLoader(), this.compilerConfiguration);
    }

    public SecurityPolicy getSecurityPolicy() {
        return securityPolicy;
    }

    /**
     * Compiles a dynamic Groovy script into bytecode and instantiates it without requiring an interface.
     */
    public Object compileAndInstantiate(String scriptCode) {
        try {
            Class<?> parsedClass = classLoader.parseClass(scriptCode);
            return parsedClass.getDeclaredConstructor().newInstance();
        } catch (SecurityViolationException sve) {
            throw sve;
        } catch (Exception e) {
            throw unwrapSecurityViolation(e, "Groovy JIT compilation failed: " + e.getMessage());
        }
    }

    /**
     * Compiles a Groovy script implementing targetInterface into static JVM bytecode and instantiates it.
     */
    @SuppressWarnings("unchecked")
    public <T> T compileAndInstantiate(String scriptCode, Class<T> targetInterface) {
        try {
            Class<?> parsedClass = classLoader.parseClass(scriptCode);
            if (targetInterface != null && !targetInterface.isAssignableFrom(parsedClass)) {
                throw new IllegalArgumentException("Groovy script does not implement " + targetInterface.getName());
            }
            return (T) parsedClass.getDeclaredConstructor().newInstance();
        } catch (SecurityViolationException sve) {
            throw sve;
        } catch (Exception e) {
            throw unwrapSecurityViolation(e, "Groovy JIT compilation failed: " + e.getMessage());
        }
    }

    /**
     * Compiles a Groovy script into a loaded Class object.
     */
    public Class<?> compile(String scriptCode) {
        try {
            return classLoader.parseClass(scriptCode);
        } catch (SecurityViolationException sve) {
            throw sve;
        } catch (Exception e) {
            throw unwrapSecurityViolation(e, "Groovy JIT compilation failed: " + e.getMessage());
        }
    }

    /**
     * Compiles a Groovy script into raw JVM bytecodes in RAM without writing to disk.
     */
    public Map<String, byte[]> compileToBytecodes(String className, String scriptCode) {
        try {
            CompilerConfiguration unitConfig = buildCompilerConfiguration(this.securityPolicy);
            CompilationUnit cu = new CompilationUnit(unitConfig, null, classLoader);
            cu.addSource(className != null ? className : "Script", scriptCode);
            cu.compile(Phases.CLASS_GENERATION);

            Map<String, byte[]> bytecodes = new HashMap<>();
            for (GroovyClass gc : cu.getClasses()) {
                bytecodes.put(gc.getName(), gc.getBytes());
            }
            return bytecodes;
        } catch (SecurityViolationException sve) {
            throw sve;
        } catch (Exception e) {
            throw unwrapSecurityViolation(e, "Groovy JIT compilation failed: " + e.getMessage());
        }
    }

    private static RuntimeException unwrapSecurityViolation(Exception e, String fallbackMessage) {
        Throwable cur = e;
        while (cur != null) {
            if (cur instanceof SecurityViolationException sve) {
                return sve;
            }
            if (cur instanceof SecurityException se) {
                return new SecurityViolationException("GROOVY_AST_SANDBOX", se.getMessage());
            }
            cur = cur.getCause();
        }
        String msg = e.getMessage();
        if (msg != null && (msg.contains("Expression [") || msg.contains("is not allowed")
                || msg.contains("Indirect import checks prevents")
                || msg.contains("Importing ["))) {
            return new SecurityViolationException("GROOVY_AST_SANDBOX", msg);
        }
        return new RuntimeException(fallbackMessage, e);
    }

    private static CompilerConfiguration buildCompilerConfiguration(SecurityPolicy policy) {
        CompilerConfiguration config = new CompilerConfiguration();
        if (policy == null || !policy.isEnforceSandbox()) {
            return config;
        }

        SecureASTCustomizer customizer = new SecureASTCustomizer();
        customizer.setIndirectImportCheckEnabled(true);

        Set<String> disallowedImports = new LinkedHashSet<>();
        Set<String> disallowedStarImports = new LinkedHashSet<>();

        for (String blocked : policy.getBlockedImports()) {
            if (looksLikeClassName(blocked)) {
                disallowedImports.add(blocked);
            } else {
                disallowedStarImports.add(blocked + ".*");
            }
        }

        // Always disallow dangerous Groovy and JVM runtime escape hatches under strict/sandboxed policies
        disallowedImports.add("java.lang.ProcessBuilder");
        disallowedImports.add("java.lang.Process");
        disallowedImports.add("java.lang.Runtime");
        disallowedImports.add("java.lang.ClassLoader");
        disallowedImports.add("java.net.URLClassLoader");
        disallowedImports.add("java.security.SecureClassLoader");
        disallowedImports.add("java.lang.invoke.MethodHandles");
        disallowedImports.add("groovy.util.Eval");
        disallowedImports.add("groovy.lang.GroovyShell");
        disallowedImports.add("org.codehaus.groovy.runtime.ProcessGroovyMethods");

        customizer.setDisallowedImports(new ArrayList<>(disallowedImports));
        customizer.setDisallowedStarImports(new ArrayList<>(disallowedStarImports));
        customizer.setDisallowedStaticStarImports(new ArrayList<>(disallowedStarImports));
        customizer.setDisallowedStaticImports(List.of(
                "java.lang.System.exit",
                "java.lang.System.load",
                "java.lang.System.loadLibrary",
                "java.lang.Class.forName"
        ));
        customizer.setDisallowedReceivers(List.of(
                "java.lang.Runtime",
                "java.lang.ProcessBuilder",
                "java.lang.ClassLoader",
                "java.lang.invoke.MethodHandles",
                "groovy.util.Eval",
                "groovy.lang.GroovyShell",
                "org.codehaus.groovy.runtime.ProcessGroovyMethods"
        ));

        customizer.addExpressionCheckers(expr -> isExpressionPermitted(expr, policy));

        config.addCompilationCustomizers(customizer);
        return config;
    }

    private static boolean isExpressionPermitted(Expression expr, SecurityPolicy policy) {
        if (expr instanceof ConstructorCallExpression ctor) {
            return !isForbiddenType(ctor.getType().getName(), policy);
        } else if (expr instanceof ClassExpression clsExpr) {
            return !isForbiddenType(clsExpr.getType().getName(), policy);
        } else if (expr instanceof MethodPointerExpression mpe) {
            return !isForbiddenMethodHandleTarget(mpe.getExpression(), mpe.getMethodName(), policy);
        } else if (expr instanceof MethodCallExpression call) {
            String methodName = call.getMethodAsString();
            // Block Groovy GDK String.execute() / List.execute() shell execution shortcuts
            if ("execute".equals(methodName) && policy.getBlockedPatterns().contains("ProcessBuilder")) {
                return false;
            }
            ClassNode receiverType = call.getObjectExpression().getType();
            String receiverName = receiverType != null ? receiverType.getName() : "";
            if (isForbiddenType(receiverName, policy)) {
                return false;
            }
            if (isReceiverType(call.getObjectExpression(), "java.lang.System")) {
                if (methodName == null || RESTRICTED_SYSTEM_METHODS.contains(methodName)) {
                    return false;
                }
            }
            if (isReceiverType(call.getObjectExpression(), "java.lang.Runtime")) {
                if (methodName == null || RESTRICTED_RUNTIME_METHODS.contains(methodName)) {
                    return false;
                }
            }
            if (isReceiverType(call.getObjectExpression(), "java.lang.Class")
                    && (methodName == null || RESTRICTED_CLASS_METHODS.contains(methodName))) {
                return false;
            }
            if ("Eval".equals(receiverName) || "groovy.util.Eval".equals(receiverName)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isForbiddenMethodHandleTarget(Expression target, Expression methodExpr, SecurityPolicy policy) {
        String receiverName = target != null && target.getType() != null ? target.getType().getName() : "";
        String methodName = methodExpr instanceof ConstantExpression ce ? String.valueOf(ce.getValue()) : null;
        if (isForbiddenType(receiverName, policy)) {
            return true;
        }
        if ("java.lang.System".equals(receiverName) && (methodName == null || RESTRICTED_SYSTEM_METHODS.contains(methodName))) {
            return true;
        }
        if ("java.lang.Runtime".equals(receiverName)) {
            return true;
        }
        return "java.lang.Class".equals(receiverName) && (methodName == null || RESTRICTED_CLASS_METHODS.contains(methodName));
    }

    private static boolean isReceiverType(Expression receiver, String fqcn) {
        if (receiver == null) {
            return false;
        }
        if (receiver instanceof ClassExpression ce) {
            return fqcn.equals(ce.getType().getName());
        }
        ClassNode type = receiver.getType();
        return type != null && fqcn.equals(type.getName());
    }

    private static boolean isForbiddenType(String typeName, SecurityPolicy policy) {
        if (typeName == null || typeName.isBlank()) {
            return false;
        }
        for (String blocked : policy.getBlockedImports()) {
            if (typeName.equals(blocked) || typeName.startsWith(blocked + ".") || typeName.startsWith(blocked + "$")) {
                return true;
            }
        }
        return "java.lang.ProcessBuilder".equals(typeName)
                || "java.lang.Process".equals(typeName)
                || "java.lang.Runtime".equals(typeName)
                || "java.lang.ClassLoader".equals(typeName)
                || "java.net.URLClassLoader".equals(typeName)
                || "java.lang.invoke.MethodHandles".equals(typeName)
                || "groovy.util.Eval".equals(typeName)
                || "groovy.lang.GroovyShell".equals(typeName)
                || "org.codehaus.groovy.runtime.ProcessGroovyMethods".equals(typeName);
    }

    private static boolean looksLikeClassName(String blocked) {
        int lastDot = blocked.lastIndexOf('.');
        if (lastDot < 0 || lastDot == blocked.length() - 1) {
            return false;
        }
        return Character.isUpperCase(blocked.charAt(lastDot + 1));
    }
}
