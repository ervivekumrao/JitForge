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
package io.github.ervivekumrao.jitforge.spring;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.ervivekumrao.jitforge.api.DynamicCompiler;
import io.github.ervivekumrao.jitforge.jit.JitCompilationBenchmark;
import io.github.ervivekumrao.jitforge.service.config.CompilerServiceConfig;
import io.github.ervivekumrao.jitforge.spring.JitForgeConfiguration;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Verifies application Main entrypoint CLI options, multi-engine demo execution,
 * and Spring Boot / Quarkus configuration factory.
 *
 * @author Vivek Umrao
 */
class MainAndSpringTest {

    private static void invokeMain(String... args) throws Exception {
        Class<?> mainClass = Class.forName("Main");
        java.lang.reflect.Method mainMethod = mainClass.getMethod("main", String[].class);
        mainMethod.invoke(null, (Object) args);
    }

    private static void invokeRunSuiteDemo(String... args) throws Exception {
        Class<?> mainClass = Class.forName("Main");
        java.lang.reflect.Method demoMethod = mainClass.getMethod("runSuiteDemo", String[].class);
        demoMethod.invoke(null, (Object) args);
    }

    @Test
    @DisplayName("Main: Should display help when passed -h or --help")
    void testMainHelpOption() throws Exception {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out));
            invokeMain("-h");
            assertThat(out.toString()).contains("Usage: java -jar jitforge.jar");

            out.reset();
            invokeMain("--help");
            assertThat(out.toString()).contains("Usage: java -jar jitforge.jar");
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    @DisplayName("Main: Should display version when passed -v or --version")
    void testMainVersionOption() throws Exception {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out));
            invokeMain("-v");
            assertThat(out.toString()).contains("JitForge version 1.0.0");

            out.reset();
            invokeMain("--version");
            assertThat(out.toString()).contains("JitForge version 1.0.0");
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    @DisplayName("Main: Should execute comprehensive multi-engine demo suite successfully")
    void testMainRunSuiteDemo() {
        assertThatCode(() -> invokeRunSuiteDemo()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Benchmark: JitCompilationBenchmark runs and compares all dynamic compilation engines")
    void testJitCompilationBenchmark() {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out));
            JitCompilationBenchmark.main(new String[0]);
            assertThat(out.toString())
                    .contains("RUNTIME COMPILATION & JIT COMPILER ECOSYSTEM BENCHMARK")
                    .contains("Janino")
                    .contains("Byte Buddy")
                    .contains("Javassist")
                    .contains("Groovy")
                    .contains("MVEL");
        } finally {
            System.setOut(originalOut);
        }
    }

    @Test
    @DisplayName("Spring: JitForgeConfiguration initializes DynamicCompiler and handles optional DataSource")
    void testSpringConfigurationFactory() {
        CompilerServiceConfig config = CompilerServiceConfig.builder()
                .port(9099)
                .sandboxEnabled(true)
                .redis("127.0.0.1", 6379)
                .redisPassword("test-pass")
                .redisKeyPrefix("spring:classes")
                .redisDbIndex(1)
                .database("jdbc:h2:mem:spring_test_db;DB_CLOSE_DELAY=-1", "sa", "")
                .build();

        JitForgeConfiguration springConfig = new JitForgeConfiguration(config);

        // 1. Without external DataSource (falls back to configured JDBC URL)
        DynamicCompiler compiler1 = springConfig.createCompiler(null);
        assertThat(compiler1).isNotNull();
        assertThat(compiler1.getTieredRegistry()).isNotNull();
        assertThat(compiler1.getSecurityValidator()).isNotNull();

        // 2. With provided external DataSource
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:custom_spring_ds;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        DynamicCompiler compiler2 = springConfig.createCompiler(ds);
        assertThat(compiler2).isNotNull();
        assertThat(compiler2.getTieredRegistry().getDatabaseStore()).isNotNull();

        // 3. Default no-arg constructor
        JitForgeConfiguration defaultSpringConfig = new JitForgeConfiguration();
        DynamicCompiler compiler3 = defaultSpringConfig.createCompiler(null);
        assertThat(compiler3).isNotNull();
    }
}
