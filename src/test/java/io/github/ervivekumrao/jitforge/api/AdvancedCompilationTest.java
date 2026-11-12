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
package io.github.ervivekumrao.jitforge.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.ervivekumrao.jitforge.api.CompilationResult;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.std.Message;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class AdvancedCompilationTest {

    private final DynamicCompiler compiler = new InMemoryCompiler();

    @Test
    @DisplayName("Should compile and instantiate a Java Record implementing Message")
    void testRecordCompilation() {
        String code = """
                package io.github.ervivekumrao.jitforge.generated;
                import io.github.ervivekumrao.jitforge.std.Message;
                
                /**
 * @author Vivek Umrao
 */
public record RecordMessage(String text) implements Message {
                    public RecordMessage() {
                        this("Default Record Message");
                    }
                    @Override
                    public void showMessage() {
                        System.out.println(text);
                    }
                }
                """;

        CompilationResult<Message> result = compiler.compile("io.github.ervivekumrao.jitforge.generated.RecordMessage", code, Message.class);
        assertThat(result.isSuccess()).isTrue();

        Message msg = result.newInstance();
        assertThat(msg).isNotNull();
        assertThat(result.getCompiledClass().isRecord()).isTrue();
    }

    @Test
    @DisplayName("Should compile dynamic class implementing generic java.util.function.Function")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void testGenericFunctionCompilation() {
        String code = """
                package io.github.ervivekumrao.jitforge.generated;
                import java.util.function.Function;
                
                public class StringReverser implements Function<String, String> {
                    @Override
                    public String apply(String input) {
                        return new StringBuilder(input).reverse().toString();
                    }
                }
                """;

        Class<Function> functionType = Function.class;
        CompilationResult<Function> result = compiler.compile("io.github.ervivekumrao.jitforge.generated.StringReverser", code, functionType);
        Function<String, String> reverser = (Function<String, String>) result.newInstance();

        assertThat(reverser.apply("Hello Modern Java")).isEqualTo("avaJ nredoM olleH");
    }

    @Test
    @DisplayName("Should compile class containing static nested classes and lambda expressions")
    void testInnerClassesAndLambdas() throws Exception {
        String code = """
                package io.github.ervivekumrao.jitforge.generated;
                import java.util.List;
                import java.util.stream.Collectors;
                
                public class LambdaProcessor {
                    public static class Helper {
                        public static int square(int n) { return n * n; }
                    }

                    public List<Integer> processSquares(List<Integer> numbers) {
                        return numbers.stream()
                                      .map(Helper::square)
                                      .collect(Collectors.toList());
                    }
                }
                """;

        Class<?> clazz = compiler.compile("io.github.ervivekumrao.jitforge.generated.LambdaProcessor", code).getCompiledClass();
        Object instance = clazz.getDeclaredConstructor().newInstance();

        @SuppressWarnings("unchecked")
        List<Integer> result = (List<Integer>) clazz
                .getMethod("processSquares", List.class)
                .invoke(instance, List.of(1, 2, 3, 4, 5));

        assertThat(result).containsExactly(1, 4, 9, 16, 25);
    }
}
