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

import javassist.bytecode.ClassFile;
import javassist.bytecode.ConstPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Set;

/**
 * Inspects compiled JVM {@code .class} bytecode constant pools and type hierarchies
 * using Javassist's {@link ClassFile} before classes are loaded or persisted.
 * <p>
 * This provides defense-in-depth beyond lexical/source checks against obfuscated
 * reflection, invokedynamic/MethodHandles, Janino/Groovy GDK execution gadgets,
 * or pre-compiled bytecode injection.
 *
 * @author Vivek Umrao
 */
public class BytecodeSecurityValidator {

    private static final Logger log = LoggerFactory.getLogger(BytecodeSecurityValidator.class);

    private static final Set<String> REFLECTIVE_CLASS_METHODS = Set.of(
            "getMethod", "getDeclaredMethod", "getMethods", "getDeclaredMethods",
            "getField", "getDeclaredField", "getFields", "getDeclaredFields",
            "getConstructor", "getDeclaredConstructor", "getConstructors", "getDeclaredConstructors",
            "newInstance"
    );

    private static final Set<String> GROOVY_EXECUTION_CLASSES = Set.of(
            "org.codehaus.groovy.runtime.ProcessGroovyMethods",
            "groovy.util.Eval",
            "groovy.lang.GroovyShell"
    );

    private final SecurityPolicy policy;

    public BytecodeSecurityValidator(SecurityPolicy policy) {
        this.policy = policy != null ? policy : SecurityPolicy.strict();
    }

    public SecurityPolicy getPolicy() {
        return policy;
    }

    /**
     * Validates a single compiled class bytecode payload against the active {@link SecurityPolicy}.
     */
    public void validate(String expectedClassName, byte[] bytecode) {
        if (!policy.isEnforceSandbox()) {
            return;
        }
        if (bytecode == null || bytecode.length == 0) {
            throw new SecurityViolationException("EMPTY_BYTECODE",
                    "Compiled bytecode cannot be null or empty for " + expectedClassName);
        }

        ClassFile classFile;
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytecode))) {
            classFile = new ClassFile(dis);
        } catch (IOException e) {
            throw new SecurityViolationException("INVALID_BYTECODE",
                    "Failed to parse compiled bytecode for " + expectedClassName + ": " + e.getMessage());
        }

        String actualName = normalizeClassName(classFile.getName());
        if (classFile.getSuperclass() != null) {
            checkClassReference(actualName, normalizeClassName(classFile.getSuperclass()));
        }
        String[] interfaces = classFile.getInterfaces();
        if (interfaces != null) {
            for (String iface : interfaces) {
                checkClassReference(actualName, normalizeClassName(iface));
            }
        }

        ConstPool cp = classFile.getConstPool();
        int size = cp.getSize();
        for (int i = 1; i < size; i++) {
            int tag = cp.getTag(i);
            switch (tag) {
                case ConstPool.CONST_Class -> {
                    String refClass = normalizeClassName(cp.getClassInfo(i));
                    if (refClass != null && !refClass.equals(actualName)) {
                        checkClassReference(actualName, refClass);
                    }
                }
                case ConstPool.CONST_Methodref -> {
                    String owner = normalizeClassName(cp.getMethodrefClassName(i));
                    String member = cp.getMethodrefName(i);
                    checkClassReference(actualName, owner);
                    checkMemberInvocation(actualName, owner, member);
                }
                case ConstPool.CONST_InterfaceMethodref -> {
                    String owner = normalizeClassName(cp.getInterfaceMethodrefClassName(i));
                    String member = cp.getInterfaceMethodrefName(i);
                    checkClassReference(actualName, owner);
                    checkMemberInvocation(actualName, owner, member);
                }
                case ConstPool.CONST_Fieldref -> {
                    String owner = normalizeClassName(cp.getFieldrefClassName(i));
                    String field = cp.getFieldrefName(i);
                    checkClassReference(actualName, owner);
                    checkMemberInvocation(actualName, owner, field);
                }
                default -> {
                    // Other constant pool tags (Utf8, String, InvokeDynamic, NameAndType, primitives)
                }
            }
        }
    }

    /**
     * Validates a map of compiled class bytecodes.
     */
    public void validateAll(Map<String, byte[]> bytecodes) {
        if (!policy.isEnforceSandbox() || bytecodes == null || bytecodes.isEmpty()) {
            return;
        }
        for (Map.Entry<String, byte[]> entry : bytecodes.entrySet()) {
            validate(entry.getKey(), entry.getValue());
        }
    }

    private void checkClassReference(String sourceClass, String referencedClass) {
        if (referencedClass == null || referencedClass.isEmpty()) {
            return;
        }

        for (String blocked : policy.getBlockedImports()) {
            if (matchesPackageOrClass(referencedClass, blocked)) {
                log.warn("Bytecode security violation in {}: restricted class reference {}", sourceClass, referencedClass);
                throw new SecurityViolationException("BYTECODE_BLOCKED_CLASS",
                        "Compiled bytecode references restricted class or package: " + referencedClass);
            }
        }

        if (GROOVY_EXECUTION_CLASSES.contains(referencedClass)) {
            log.warn("Bytecode security violation in {}: restricted Groovy execution class {}", sourceClass, referencedClass);
            throw new SecurityViolationException("BYTECODE_RESTRICTED_API",
                    "Compiled bytecode references restricted scripting runtime class: " + referencedClass);
        }

        Set<String> blockedPatterns = policy.getBlockedPatterns();
        if (blockedPatterns.contains("ProcessBuilder")
                && ("java.lang.ProcessBuilder".equals(referencedClass) || "java.lang.Process".equals(referencedClass))) {
            throwViolation(sourceClass, "ProcessBuilder / Process", referencedClass);
        }
        if (blockedPatterns.contains("ClassLoader")
                && ("java.lang.ClassLoader".equals(referencedClass)
                || "java.net.URLClassLoader".equals(referencedClass)
                || "java.security.SecureClassLoader".equals(referencedClass))) {
            throwViolation(sourceClass, "ClassLoader", referencedClass);
        }
        if (blockedPatterns.contains("Unsafe")
                && (referencedClass.endsWith(".Unsafe") || "sun.misc.Unsafe".equals(referencedClass)
                || "jdk.internal.misc.Unsafe".equals(referencedClass))) {
            throwViolation(sourceClass, "Unsafe", referencedClass);
        }
    }

    private void checkMemberInvocation(String sourceClass, String ownerClass, String memberName) {
        if (ownerClass == null || memberName == null) {
            return;
        }

        Set<String> blockedPatterns = policy.getBlockedPatterns();
        Set<String> blockedImports = policy.getBlockedImports();

        if (blockedPatterns.contains("Runtime.getRuntime")
                && "java.lang.Runtime".equals(ownerClass)
                && ("getRuntime".equals(memberName) || "exec".equals(memberName)
                || "load".equals(memberName) || "loadLibrary".equals(memberName)
                || "exit".equals(memberName) || "halt".equals(memberName))) {
            throwViolation(sourceClass, "Runtime." + memberName, ownerClass + "#" + memberName);
        }

        if ("java.lang.System".equals(ownerClass)) {
            if (blockedPatterns.contains("System.exit") && "exit".equals(memberName)) {
                throwViolation(sourceClass, "System.exit", ownerClass + "#exit");
            }
            if (blockedPatterns.contains("System.load") && "load".equals(memberName)) {
                throwViolation(sourceClass, "System.load", ownerClass + "#load");
            }
            if (blockedPatterns.contains("System.loadLibrary") && "loadLibrary".equals(memberName)) {
                throwViolation(sourceClass, "System.loadLibrary", ownerClass + "#loadLibrary");
            }
        }

        if ("java.lang.Class".equals(ownerClass)) {
            if (blockedPatterns.contains("Class.forName") && "forName".equals(memberName)) {
                throwViolation(sourceClass, "Class.forName", ownerClass + "#forName");
            }
            if (blockedPatterns.contains("ClassLoader") && "getClassLoader".equals(memberName)) {
                throwViolation(sourceClass, "Class.getClassLoader", ownerClass + "#getClassLoader");
            }
            if (blockedImports.contains("java.lang.reflect") && REFLECTIVE_CLASS_METHODS.contains(memberName)) {
                throwViolation(sourceClass, "java.lang.reflect via Class." + memberName, ownerClass + "#" + memberName);
            }
        }

        if (blockedPatterns.contains("MethodHandles")
                && ("java.lang.invoke.MethodHandles".equals(ownerClass)
                || "java.lang.invoke.MethodHandles$Lookup".equals(ownerClass))) {
            throwViolation(sourceClass, "MethodHandles." + memberName, ownerClass + "#" + memberName);
        }

        if ("java.lang.Thread".equals(ownerClass)
                && ("setUncaughtExceptionHandler".equals(memberName) || "setContextClassLoader".equals(memberName))
                && blockedPatterns.contains("ClassLoader")) {
            throwViolation(sourceClass, "Thread." + memberName, ownerClass + "#" + memberName);
        }

        // Support custom ClassName.methodName blocked patterns configured on SecurityPolicy
        String simpleOwner = ownerClass.contains(".")
                ? ownerClass.substring(ownerClass.lastIndexOf('.') + 1)
                : ownerClass;
        for (String pattern : blockedPatterns) {
            int dotIdx = pattern.lastIndexOf('.');
            if (dotIdx > 0 && dotIdx < pattern.length() - 1) {
                String patClass = pattern.substring(0, dotIdx);
                String patMethod = pattern.substring(dotIdx + 1);
                if ((patClass.equals(simpleOwner) || patClass.equals(ownerClass)) && patMethod.equals(memberName)) {
                    throwViolation(sourceClass, pattern, ownerClass + "#" + memberName);
                }
            }
        }
    }

    private static void throwViolation(String sourceClass, String ruleDetail, String symbol) {
        log.warn("Bytecode security violation in {} [{}]: {}", sourceClass, ruleDetail, symbol);
        throw new SecurityViolationException("BYTECODE_RESTRICTED_API",
                "Compiled bytecode invokes forbidden API (" + ruleDetail + "): " + symbol);
    }

    private static boolean matchesPackageOrClass(String className, String blocked) {
        return className.equals(blocked)
                || className.startsWith(blocked + ".")
                || className.startsWith(blocked + "$");
    }

    private static String normalizeClassName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        while (s.startsWith("[")) {
            s = s.substring(1);
        }
        if (s.startsWith("L") && s.endsWith(";") && s.length() > 2) {
            s = s.substring(1, s.length() - 1);
        }
        s = s.replace('/', '.');
        // Filter out single-letter primitive descriptors from array elements like [I, [B, etc.
        if (s.length() == 1 && "BCDFIJSZV".contains(s)) {
            return null;
        }
        return s;
    }
}
