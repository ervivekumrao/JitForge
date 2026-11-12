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
package io.github.ervivekumrao.jitforge.hash;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architectural fitness test enforcing the project rule:
 * All hashing in JitForge must route through {@link io.github.ervivekumrao.jitforge.hash.Hashing}.
 * Direct raw usage of {@link java.security.MessageDigest} outside the hash package is prohibited.
 */
class RawHashingCheckTest {

    @Test
    @DisplayName("Fitness rule: No source file outside io.github.ervivekumrao.jitforge.hash may use raw MessageDigest")
    void noRawHashingOutsideCentralizedPackage() throws IOException {
        Path srcMain = Path.of("src/main/java");
        if (!Files.exists(srcMain)) {
            return;
        }

        List<String> violations = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(srcMain)) {
            paths.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().replace('\\', '/').contains("io/github/ervivekumrao/jitforge/hash/"))
                    .forEach(file -> {
                        try {
                            List<String> lines = Files.readAllLines(file);
                            for (int i = 0; i < lines.size(); i++) {
                                String line = lines.get(i);
                                // Skip comments
                                String trimmed = line.trim();
                                if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                                    continue;
                                }
                                if (line.contains("MessageDigest.getInstance") || line.contains("import java.security.MessageDigest")) {
                                    violations.add(String.format("%s:%d -> %s", file, i + 1, trimmed));
                                }
                            }
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    });
        }

        assertThat(violations)
                .as("Prohibited raw hashing calls detected! Use centralized 'io.github.ervivekumrao.jitforge.hash.Hashing' instead:\n"
                        + String.join("\n", violations))
                .isEmpty();
    }
}
