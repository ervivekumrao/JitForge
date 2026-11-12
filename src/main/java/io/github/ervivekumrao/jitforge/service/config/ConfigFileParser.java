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
package io.github.ervivekumrao.jitforge.service.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Resilient, zero-dependency configuration parser supporting:
 * - Java Properties (.properties)
 * - YAML (.yaml, .yml)
 * - Environment files (.env)
 *
 * Flattens hierarchical structures into dot-notation and uppercase POSIX keys.
 *
 * @author Vivek Umrao
 */
public class ConfigFileParser {

    private static final Logger log = LoggerFactory.getLogger(ConfigFileParser.class);

    /**
     * Parses configuration from a file on disk. Returns an empty map if file doesn't exist or is empty.
     */
    public static Map<String, String> parseFile(Path filePath) {
        if (filePath == null || !Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            return Collections.emptyMap();
        }

        try (InputStream in = Files.newInputStream(filePath)) {
            String fileName = filePath.getFileName().toString().toLowerCase(Locale.ROOT);
            if (fileName.endsWith(".yaml") || fileName.endsWith(".yml")) {
                return parseYaml(in);
            } else if (fileName.endsWith(".properties")) {
                return parseProperties(in);
            } else {
                // Try properties first, fall back to simple line parsing
                return parseProperties(in);
            }
        } catch (Exception e) {
            log.warn("Failed parsing configuration file at {}: {}", filePath, e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * Parses a standard Java Properties stream.
     */
    public static Map<String, String> parseProperties(InputStream in) throws IOException {
        Properties properties = new Properties();
        properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));

        Map<String, String> result = new HashMap<>();
        for (String key : properties.stringPropertyNames()) {
            String val = properties.getProperty(key);
            if (val != null) {
                storeWithVariants(result, key.trim(), val.trim());
            }
        }
        return result;
    }

    /**
     * Parses simple and nested YAML into a flat dot-separated map.
     */
    public static Map<String, String> parseYaml(InputStream in) throws IOException {
        Map<String, String> result = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            List<String> keyStack = new ArrayList<>();
            List<Integer> indentStack = new ArrayList<>();

            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("---")) {
                    continue;
                }

                // Calculate leading indent
                int indent = 0;
                while (indent < line.length() && (line.charAt(indent) == ' ' || line.charAt(indent) == '\t')) {
                    indent += (line.charAt(indent) == '\t') ? 2 : 1;
                }

                // Adjust stack based on indentation
                while (!indentStack.isEmpty() && indent <= indentStack.get(indentStack.size() - 1)) {
                    indentStack.remove(indentStack.size() - 1);
                    keyStack.remove(keyStack.size() - 1);
                }

                int colonIdx = trimmed.indexOf(':');
                if (colonIdx < 0) {
                    continue;
                }

                String key = trimmed.substring(0, colonIdx).trim();
                String rawValue = trimmed.substring(colonIdx + 1).trim();

                // Strip inline comments if not inside quotes
                if (rawValue.contains("#") && !rawValue.startsWith("\"") && !rawValue.startsWith("'")) {
                    int hashIdx = rawValue.indexOf('#');
                    rawValue = rawValue.substring(0, hashIdx).trim();
                }

                if (rawValue.isEmpty()) {
                    // Parent node
                    keyStack.add(key);
                    indentStack.add(indent);
                } else {
                    // Value node
                    String finalKey;
                    if (keyStack.isEmpty()) {
                        finalKey = key;
                    } else {
                        finalKey = String.join(".", keyStack) + "." + key;
                    }

                    // Strip quotes
                    if ((rawValue.startsWith("\"") && rawValue.endsWith("\"")) ||
                        (rawValue.startsWith("'") && rawValue.endsWith("'"))) {
                        if (rawValue.length() >= 2) {
                            rawValue = rawValue.substring(1, rawValue.length() - 1);
                        }
                    }

                    storeWithVariants(result, finalKey, rawValue);
                }
            }
        }
        return result;
    }

    private static void storeWithVariants(Map<String, String> map, String key, String value) {
        map.put(key, value);
        // Also normalize: server.port -> SERVER_PORT, server-port, etc.
        String envKey = key.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
        map.put(envKey, value);

        String dotKey = key.toLowerCase(Locale.ROOT).replace('_', '.').replace('-', '.');
        map.put(dotKey, value);
    }
}
