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
package io.github.ervivekumrao.jitforge.engine;

/**
 * Backwards-compatibility wrapper for {@link io.github.ervivekumrao.jitforge.syntax.JavaSourceParser}.
 *
 * @deprecated Prefer using {@link io.github.ervivekumrao.jitforge.syntax.JavaSourceParser} to eliminate circular dependencies.
 * @author Vivek Umrao
 */
@Deprecated
public final class JavaSourceParser {

    private JavaSourceParser() {
    }

    public static String parseFullClassName(String sourceCode) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.parseFullClassName(sourceCode);
    }

    public static String parsePackageName(String sourceCode) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.parsePackageName(sourceCode);
    }

    public static String parseSimpleClassName(String sourceCode) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.parseSimpleClassName(sourceCode);
    }

    public static String extractPackageName(String cleanedSourceCode) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.extractPackageName(cleanedSourceCode);
    }

    public static String extractSimpleClassName(String cleanedSourceCode) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.extractSimpleClassName(cleanedSourceCode);
    }

    public static String stripCommentsAndLiterals(String source) {
        return io.github.ervivekumrao.jitforge.syntax.JavaSourceParser.stripCommentsAndLiterals(source);
    }
}
