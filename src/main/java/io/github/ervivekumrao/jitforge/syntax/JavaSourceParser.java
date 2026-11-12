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
package io.github.ervivekumrao.jitforge.syntax;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Robust utility to parse and extract package and class information from Java source code.
 * Strips comments, strings, and text blocks before analysis.
 * Leaf utility with zero framework dependencies.
 *
 * @author Vivek Umrao
 */
public final class JavaSourceParser {

    private static final Pattern PACKAGE_PATTERN = Pattern.compile("\\bpackage\\s+([a-zA-Z0-9_.]+)\\s*;");
    private static final Pattern PUBLIC_TYPE_PATTERN = Pattern.compile(
            "\\bpublic\\s+(?:(?:final|abstract|sealed|non-sealed|static)\\s+|@[a-zA-Z0-9_.$]+(?:\\([^)]*\\))?\\s+)*(?<!@)\\b(class|interface|record|enum)\\s+([A-Za-z0-9_$]+)"
    );
    private static final Pattern ANY_TYPE_PATTERN = Pattern.compile(
            "(?:(?:public|protected|private|final|abstract|sealed|non-sealed|static)\\s+|@[a-zA-Z0-9_.$]+(?:\\([^)]*\\))?\\s+)*(?<!@)\\b(class|interface|record|enum)\\s+([A-Za-z0-9_$]+)"
    );

    private JavaSourceParser() {
    }

    /**
     * Extracts the fully qualified class name (package + simple name) from Java source code.
     *
     * @param sourceCode raw Java source string
     * @return fully qualified class name
     * @throws IllegalArgumentException if no valid class/interface/record/enum declaration is found
     */
    public static String parseFullClassName(String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            throw new IllegalArgumentException("Source code must not be null or blank.");
        }

        String cleaned = stripCommentsAndLiterals(sourceCode);
        String packageName = extractPackageName(cleaned);
        String simpleName = extractSimpleClassName(cleaned);

        return packageName.isEmpty() ? simpleName : packageName + "." + simpleName;
    }

    /**
     * Extracts package name from Java source code, or empty string if default package.
     *
     * @param sourceCode raw Java source string
     * @return package name, or empty string if default package
     */
    public static String parsePackageName(String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            return "";
        }
        return extractPackageName(stripCommentsAndLiterals(sourceCode));
    }

    /**
     * Extracts the simple class name (without package) from Java source code.
     *
     * @param sourceCode raw Java source string
     * @return simple class name
     */
    public static String parseSimpleClassName(String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            throw new IllegalArgumentException("Source code must not be null or blank.");
        }
        return extractSimpleClassName(stripCommentsAndLiterals(sourceCode));
    }

    /**
     * Extracts the package name from cleaned Java source code.
     *
     * @param cleanedSourceCode source code with comments/literals stripped
     * @return package name, or empty string if in default package
     */
    public static String extractPackageName(String cleanedSourceCode) {
        if (cleanedSourceCode == null) return "";
        Matcher matcher = PACKAGE_PATTERN.matcher(cleanedSourceCode);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return "";
    }

    /**
     * Extracts the primary simple class name from cleaned Java source code.
     * Prioritizes public type declarations; falls back to package-private declarations.
     *
     * @param cleanedSourceCode source code with comments/literals stripped
     * @return simple class name
     * @throws IllegalArgumentException if no type declaration is found
     */
    public static String extractSimpleClassName(String cleanedSourceCode) {
        if (cleanedSourceCode == null || cleanedSourceCode.isBlank()) {
            throw new IllegalArgumentException("Cleaned source code must not be null or blank.");
        }

        // 1. Look for public type declaration
        Matcher publicMatcher = PUBLIC_TYPE_PATTERN.matcher(cleanedSourceCode);
        if (publicMatcher.find()) {
            return publicMatcher.group(2).trim();
        }

        // 2. Look for package-private type declaration
        Matcher anyMatcher = ANY_TYPE_PATTERN.matcher(cleanedSourceCode);
        if (anyMatcher.find()) {
            return anyMatcher.group(2).trim();
        }

        throw new IllegalArgumentException("No class, interface, record, or enum declaration found in source code.");
    }

    /**
     * Strips block comments, line comments, character literals, string literals,
     * and multiline text blocks from Java source code using a single-pass state machine.
     * Preserves whitespace and newlines for line-number accuracy.
     *
     * @param source raw source code
     * @return source code with comments and literals replaced by whitespace
     */
    public static String stripCommentsAndLiterals(String source) {
        if (source == null) return "";
        StringBuilder sb = new StringBuilder(source.length());
        int len = source.length();
        int i = 0;

        while (i < len) {
            char c = source.charAt(i);

            // 1. Check for Text Block """
            if (i + 2 < len && c == '"' && source.charAt(i + 1) == '"' && source.charAt(i + 2) == '"') {
                sb.append("   ");
                i += 3;
                while (i < len) {
                    if (source.charAt(i) == '\\' && i + 1 < len) {
                        sb.append("  ");
                        i += 2;
                        continue;
                    }
                    if (i + 2 < len && source.charAt(i) == '"' && source.charAt(i + 1) == '"' && source.charAt(i + 2) == '"') {
                        sb.append("   ");
                        i += 3;
                        break;
                    }
                    sb.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                continue;
            }

            // 2. Check for String literal "..."
            if (c == '"') {
                sb.append(' ');
                i++;
                while (i < len) {
                    char sc = source.charAt(i);
                    if (sc == '\\' && i + 1 < len) {
                        sb.append("  ");
                        i += 2;
                        continue;
                    }
                    if (sc == '"') {
                        sb.append(' ');
                        i++;
                        break;
                    }
                    sb.append(sc == '\n' ? '\n' : ' ');
                    i++;
                }
                continue;
            }

            // 3. Check for Character literal '...'
            if (c == '\'') {
                sb.append(' ');
                i++;
                while (i < len) {
                    char cc = source.charAt(i);
                    if (cc == '\\' && i + 1 < len) {
                        sb.append("  ");
                        i += 2;
                        continue;
                    }
                    if (cc == '\'') {
                        sb.append(' ');
                        i++;
                        break;
                    }
                    sb.append(cc == '\n' ? '\n' : ' ');
                    i++;
                }
                continue;
            }

            // 4. Check for Block Comment /* ... */
            if (c == '/' && i + 1 < len && source.charAt(i + 1) == '*') {
                sb.append("  ");
                i += 2;
                while (i < len) {
                    if (source.charAt(i) == '*' && i + 1 < len && source.charAt(i + 1) == '/') {
                        sb.append("  ");
                        i += 2;
                        break;
                    }
                    sb.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                continue;
            }

            // 5. Check for Line Comment // ...
            if (c == '/' && i + 1 < len && source.charAt(i + 1) == '/') {
                sb.append("  ");
                i += 2;
                while (i < len && source.charAt(i) != '\n' && source.charAt(i) != '\r') {
                    sb.append(' ');
                    i++;
                }
                continue;
            }

            // Standard code character
            sb.append(c);
            i++;
        }

        return sb.toString();
    }
}
