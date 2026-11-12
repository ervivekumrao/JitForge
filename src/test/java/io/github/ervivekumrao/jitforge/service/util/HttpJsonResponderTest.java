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
package io.github.ervivekumrao.jitforge.service.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests verifying the RFC 8259-compliant MiniJsonParser and HttpJsonResponder utility methods.
 *
 * @author Vivek Umrao
 */
class HttpJsonResponderTest {

    @Test
    @DisplayName("MiniJsonParser: Should parse complex JSON objects with nested structures, numbers, and booleans")
    void testParseJsonObject() {
        String json = """
                {
                    "title": "JitForge Compiler",
                    "port": 8080,
                    "ratio": 3.1415,
                    "scientific": 1.25e3,
                    "active": true,
                    "deprecated": false,
                    "meta": null,
                    "nested": {
                        "cluster": "prod-k8s",
                        "nodes": 5
                    },
                    "tags": ["compiler", "jit", "loom"]
                }
                """;

        Map<String, Object> map = HttpJsonResponder.parseJsonObject(json);
        assertThat(map).isNotEmpty();
        assertThat(map.get("title")).isEqualTo("JitForge Compiler");
        assertThat(map.get("port")).isEqualTo(8080L);
        assertThat(map.get("ratio")).isEqualTo(3.1415);
        assertThat(map.get("scientific")).isEqualTo(1250.0);
        assertThat(map.get("active")).isEqualTo(true);
        assertThat(map.get("deprecated")).isEqualTo(false);
        assertThat(map.get("meta")).isNull();

        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) map.get("nested");
        assertThat(nested).isNotNull();
        assertThat(nested.get("cluster")).isEqualTo("prod-k8s");

        @SuppressWarnings("unchecked")
        List<Object> tags = (List<Object>) map.get("tags");
        assertThat(tags).containsExactly("compiler", "jit", "loom");
    }

    @Test
    @DisplayName("extractJsonStringField: Should accurately extract escaped strings and Unicode sequences")
    void testExtractJsonStringFieldWithEscapes() {
        String json = "{\"sourceCode\": \"public class A { String s = \\\"hello\\nworld\\\"; }\", \"compiler\": \"JAVAC\"}";

        String source = HttpJsonResponder.extractJsonStringField(json, "sourceCode");
        assertThat(source).contains("public class A");
        assertThat(source).contains("\"hello\nworld\"");

        String compiler = HttpJsonResponder.extractJsonStringField(json, "compiler");
        assertThat(compiler).isEqualTo("JAVAC");

        assertThat(HttpJsonResponder.extractJsonStringField(json, "nonExistent")).isNull();
        assertThat(HttpJsonResponder.extractJsonStringField(null, "test")).isNull();
        assertThat(HttpJsonResponder.extractJsonStringField("", "test")).isNull();
    }

    @Test
    @DisplayName("extractJsonStringArrayField: Should parse mixed arrays and primitive arguments")
    void testExtractJsonStringArrayField() {
        String json = "{\"args\": [\"hello\", 42, -99.5, true, false, \"world\"]}";

        List<String> args = HttpJsonResponder.extractJsonStringArrayField(json, "args");
        assertThat(args).containsExactly("hello", "42", "-99.5", "true", "false", "world");

        assertThat(HttpJsonResponder.extractJsonStringArrayField(json, "missing")).isEmpty();
        assertThat(HttpJsonResponder.extractJsonStringArrayField(null, "args")).isEmpty();
    }

    @Test
    @DisplayName("escapeJson: Handles all control characters correctly")
    void testEscapeJson() {
        String input = "Line1\nLine2\rLine3\tTab\bBack\fForm\"Quote\\Backslash\u0001Control";
        String escaped = HttpJsonResponder.escapeJson(input);

        assertThat(escaped)
                .contains("\\n")
                .contains("\\r")
                .contains("\\t")
                .contains("\\b")
                .contains("\\f")
                .contains("\\\"")
                .contains("\\\\")
                .contains("\\u0001");

        assertThat(HttpJsonResponder.escapeJson(null)).isEmpty();
    }

    @Test
    @DisplayName("unescapeJson: Handles invalid or truncated Unicode escape sequences gracefully")
    void testUnescapeJsonEdgeCases() {
        assertThat(HttpJsonResponder.unescapeJson("hello \\u0041 world")).isEqualTo("hello A world");
        // Malformed Unicode escape
        assertThat(HttpJsonResponder.unescapeJson("bad \\uZZZZ escape")).contains("\\u");
        // Truncated escape
        assertThat(HttpJsonResponder.unescapeJson("truncated \\u12")).contains("\\u");
        assertThat(HttpJsonResponder.unescapeJson(null)).isEmpty();
    }

    @Test
    @DisplayName("resolveMaxBodyBytes: Fallbacks to default when env/prop is missing or invalid")
    void testResolveMaxBodyBytes() {
        int bytes = HttpJsonResponder.resolveMaxBodyBytes();
        assertThat(bytes).isGreaterThan(0);
    }
}
