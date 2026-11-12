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
package io.github.ervivekumrao.jitforge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.ervivekumrao.jitforge.api.CompilationDiagnostic;
import io.github.ervivekumrao.jitforge.api.CompilationException;
import io.github.ervivekumrao.jitforge.api.CompilationResult;
import io.github.ervivekumrao.jitforge.engine.InMemoryCompiler;
import io.github.ervivekumrao.jitforge.security.SecurityPolicy;
import io.github.ervivekumrao.jitforge.std.Log;
import io.github.ervivekumrao.jitforge.std.Message;
import io.github.ervivekumrao.jitforge.std.Print;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * High-level dynamic compiler maintaining backwards-compatible API with the original demo,
 * backed by the enterprise in-memory dynamic compilation engine and SLF4J logging.
 *
 * @author Vivek Umrao
 */
public class OnTheFlyCompiler extends Log {

    private static final Logger log = LoggerFactory.getLogger(OnTheFlyCompiler.class);
    private final InMemoryCompiler inMemoryCompiler;

    public OnTheFlyCompiler() {
        this.inMemoryCompiler = new InMemoryCompiler(SecurityPolicy.strict(), null, null);
    }

    public OnTheFlyCompiler(InMemoryCompiler inMemoryCompiler) {
        this.inMemoryCompiler = inMemoryCompiler;
    }

    /**
     * Compiles and executes the MessageImpl class dynamically in-memory.
     */
    public void compile() {
        String javaCode = getJavaCodeFromFile().toString();

        log.info("Beginning dynamic in-memory compilation of io.github.ervivekumrao.jitforge.generated.MessageImpl...");

        try {
            CompilationResult<Message> result = inMemoryCompiler.compile(
                    "io.github.ervivekumrao.jitforge.generated.MessageImpl",
                    javaCode,
                    Message.class
            );

            log.info("MessageImpl class compilation Success (Time: {}ms).", result.getCompilationTimeMs());

            Print print = new Print();
            print.printMessage();
            printLog();

            // Instantiate dynamic class instance
            Message msg = result.newInstance();

            // Run overridden showMessage method
            msg.showMessage();

        } catch (CompilationException exp) {
            log.error("Compilation failed with errors:");
            for (CompilationDiagnostic diagnostic : exp.getDiagnostics()) {
                log.error("  -> {}", diagnostic);
            }
        } catch (Exception exp) {
            log.error("Execution Error: {}", exp.getMessage(), exp);
        }
    }

    /**
     * Resolves Java code from classpath resources or standard source locations.
     */
    public static StringBuilder getJavaCodeFromFile() {
        // 1. Try classpath resource
        try (InputStream is = OnTheFlyCompiler.class.getResourceAsStream("/JavaCode.txt")) {
            if (is != null) {
                return new StringBuilder(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            log.warn("Failed to read /JavaCode.txt from classpath: {}", e.getMessage());
        }

        // 2. Try file system paths
        String[] candidatePaths = {
                "src/main/resources/JavaCode.txt",
                "src/JavaCode.txt",
                "JavaCode.txt"
        };

        for (String candidate : candidatePaths) {
            File f = new File(candidate);
            if (f.exists() && f.isFile()) {
                try {
                    return new StringBuilder(Files.readString(Path.of(candidate)));
                } catch (IOException e) {
                    log.warn("Failed reading candidate file {}: {}", candidate, e.getMessage());
                }
            }
        }

        // 3. Fallback to default in-memory template
        return getJavaCode();
    }

    /**
     * Fallback template code generator.
     */
    public static StringBuilder getJavaCode() {
        StringBuilder builder = new StringBuilder();
        builder.append("package io.github.ervivekumrao.jitforge.generated;\n\n");
        builder.append("import io.github.ervivekumrao.jitforge.std.Message;\n\n");
        builder.append("public class MessageImpl implements Message {\n");
        builder.append("    public void showMessage() {\n");
        builder.append("        System.out.println(\"Message from MessageImpl class that is runtime generated, compiled and class loaded.\");\n");
        builder.append("    }\n");
        builder.append("}\n");
        return builder;
    }
}
