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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.ervivekumrao.jitforge.jit.ByteBuddyRuntimeGenerator;
import io.github.ervivekumrao.jitforge.jit.GroovyJitCompiler;
import io.github.ervivekumrao.jitforge.jit.JaninoJitCompiler;
import io.github.ervivekumrao.jitforge.jit.JavassistRuntimeCompiler;
import io.github.ervivekumrao.jitforge.jit.JitEngineType;
import io.github.ervivekumrao.jitforge.jit.MvelJitEngine;
import io.github.ervivekumrao.jitforge.std.Message;

import java.io.Serializable;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JitFrameworksTest {

    public static class TestInterceptor implements Message {
        private final boolean[] called;

        public TestInterceptor(boolean[] called) {
            this.called = called;
        }

        @Override
        public void showMessage() {
            called[0] = true;
        }
    }

    @Test
    @DisplayName("Janino: Should compile Java source class and evaluate expressions in-memory")
    void testJaninoJitCompiler() {
        JaninoJitCompiler janino = new JaninoJitCompiler();
        String code = """
                package io.github.ervivekumrao.jitforge.generated;
                import io.github.ervivekumrao.jitforge.std.Message;
                /**
 * @author Vivek Umrao
 */
public class JaninoTest implements Message {
                    public void showMessage() {}
                }
                """;

        Message msg = janino.compileAndInstantiate("io.github.ervivekumrao.jitforge.generated.JaninoTest", code, Message.class);
        assertThat(msg).isNotNull();

        Object mathResult = janino.evaluateExpression(
                "a * b + 5",
                Integer.class,
                new String[]{"a", "b"},
                new Class<?>[]{int.class, int.class},
                new Object[]{10, 3}
        );
        assertThat(mathResult).isEqualTo(35);

        // Test bytecode generation
        Map<String, byte[]> bytecodes = janino.compileToBytecodes("io.github.ervivekumrao.jitforge.generated.JaninoTest", code);
        assertThat(bytecodes).containsKey("io.github.ervivekumrao.jitforge.generated.JaninoTest");
        assertThat(bytecodes.get("io.github.ervivekumrao.jitforge.generated.JaninoTest")).isNotEmpty();
    }

    @Test
    @DisplayName("Byte Buddy: Should dynamically synthesize class implementing Message interface")
    void testByteBuddySynthesis() {
        ByteBuddyRuntimeGenerator byteBuddy = new ByteBuddyRuntimeGenerator();
        final boolean[] called = {false};

        Message msg = byteBuddy.createProxy(Message.class, new TestInterceptor(called));

        assertThat(msg).isNotNull();
        msg.showMessage();
        assertThat(called[0]).isTrue();
    }

    @Test
    @DisplayName("Javassist: Should inject bytecode and instantiate implementation at runtime")
    void testJavassistCompiler() {
        JavassistRuntimeCompiler javassist = new JavassistRuntimeCompiler();
        Message msg = javassist.createImplementation(
                "io.github.ervivekumrao.jitforge.generated.JavassistTest",
                Message.class,
                "public void showMessage() {}"
        );

        assertThat(msg).isNotNull();
        msg.showMessage();
    }

    @Test
    @DisplayName("Groovy: Should compile static JIT script implementing Message interface and bytecodes")
    void testGroovyJitCompiler() {
        GroovyJitCompiler groovy = new GroovyJitCompiler();
        String script = """
                package io.github.ervivekumrao.jitforge.generated
                import io.github.ervivekumrao.jitforge.std.Message
                import groovy.transform.CompileStatic
                
                @CompileStatic
                class GroovyTest implements Message {
                    void showMessage() {}
                }
                """;

        Message msg = groovy.compileAndInstantiate(script, Message.class);
        assertThat(msg).isNotNull();
        msg.showMessage();

        // Test bytecode generation
        Map<String, byte[]> bytecodes = groovy.compileToBytecodes("io.github.ervivekumrao.jitforge.generated.GroovyTest", script);
        assertThat(bytecodes).containsKey("io.github.ervivekumrao.jitforge.generated.GroovyTest");
        assertThat(bytecodes.get("io.github.ervivekumrao.jitforge.generated.GroovyTest")).isNotEmpty();
    }

    @Test
    @DisplayName("MVEL: Should compile expression to bytecode and evaluate with context")
    void testMvelJitEngine() {
        MvelJitEngine mvel = new MvelJitEngine();
        Serializable compiled = mvel.compile("price * quantity * (1 - discount)");

        Map<String, Object> ctx = Map.of(
                "price", 100.0,
                "quantity", 3,
                "discount", 0.10
        );

        Object result = mvel.execute(compiled, ctx);
        assertThat(result).isEqualTo(270.0);

        Object directResult = mvel.eval("price * quantity", ctx);
        assertThat(directResult).isEqualTo(300.0);
    }

    @Test
    @DisplayName("Groovy: Should block unsafe AST constructs when SecurityPolicy.strict() is active")
    void testGroovyStrictSandbox() {
        GroovyJitCompiler sandboxedGroovy = new GroovyJitCompiler(io.github.ervivekumrao.jitforge.security.SecurityPolicy.strict());

        // Safe @CompileStatic script succeeds
        String safeScript = """
                package io.github.ervivekumrao.jitforge.generated
                import groovy.transform.CompileStatic
                @CompileStatic
                class SafeGroovyCalc {
                    int add(int a, int b) { return a + b }
                }
                """;
        assertThat(sandboxedGroovy.compileToBytecodes("io.github.ervivekumrao.jitforge.generated.SafeGroovyCalc", safeScript))
                .containsKey("io.github.ervivekumrao.jitforge.generated.SafeGroovyCalc");

        // Unsafe shell execute shortcut is rejected at AST phase
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        sandboxedGroovy.compileToBytecodes("BadGroovyExec", "class BadGroovyExec { def run() { 'whoami'.execute() } }"))
                .isInstanceOf(io.github.ervivekumrao.jitforge.security.SecurityViolationException.class);

        // Unsafe Eval / ProcessBuilder / System.exit rejected
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        sandboxedGroovy.compileToBytecodes("BadGroovyEval", "class BadGroovyEval { def run() { groovy.util.Eval.me('1+1') } }"))
                .isInstanceOf(io.github.ervivekumrao.jitforge.security.SecurityViolationException.class);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        sandboxedGroovy.compileToBytecodes("BadGroovySysExit", "class BadGroovySysExit { def run() { System.exit(0) } }"))
                .isInstanceOf(io.github.ervivekumrao.jitforge.security.SecurityViolationException.class);
    }

    @Test
    @DisplayName("JitEngineType: Should expose descriptive metadata for each supported runtime engine")
    void testJitEngineTypeMetadata() {
        for (JitEngineType type : JitEngineType.values()) {
            assertThat(type.getDisplayName()).isNotBlank();
            assertThat(type.getDescription()).isNotBlank();
        }
        assertThat(JitEngineType.valueOf("JANINO")).isEqualTo(JitEngineType.JANINO);
    }
}
