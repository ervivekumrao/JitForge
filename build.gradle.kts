plugins {
    java
    application
    `maven-publish`
    jacoco
}

group = "io.github.ervivekumrao"
version = "1.0.0"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
    withJavadocJar()
}

application {
    mainClass.set("Main")
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            pom {
                name.set("JitForge")
                description.set("Enterprise In-Memory Java Runtime Compilation, JIT Execution & Tiered Bytecode Microservice")
                url.set("https://github.com/ervivekumrao/JitForge")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("http://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("vivek")
                        name.set("Vivek Umrao")
                    }
                }
                scm {
                    connection.set("scm:git:git://github.com/ervivekumrao/JitForge.git")
                    developerConnection.set("scm:git:ssh://github.com:ervivekumrao/JitForge.git")
                    url.set("https://github.com/ervivekumrao/JitForge")
                }
            }
        }
    }
}

dependencies {
    implementation(libs.bytebuddy.core)
    implementation(libs.bytebuddy.agent)
    implementation(libs.janino)
    implementation(libs.janino.compiler)
    implementation(libs.javassist)
    implementation(libs.groovy.core)
    implementation(libs.groovy.jsr223)
    implementation(libs.mvel)

    implementation(libs.jedis)
    implementation(libs.h2)
    implementation(libs.postgresql)

    implementation(libs.slf4j.api)
    runtimeOnly(libs.logback.classic)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.jupiter.params)
    testImplementation(libs.assertj.core)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.junit.jupiter)
    testImplementation(libs.awaitility)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:unchecked", "-Xlint:removal"))
}

val verifyCentralizedHashing = tasks.register("verifyCentralizedHashing") {
    group = "verification"
    description = "Enforces that all hashing in JitForge uses the centralized io.github.ervivekumrao.jitforge.hash.Hashing utility."
    inputs.dir("src/main/java")
    doLast {
        val srcDir = file("src/main/java")
        val violations = mutableListOf<String>()
        if (srcDir.exists()) {
            srcDir.walkTopDown().filter { it.isFile && it.extension == "java" }.forEach { file ->
                val relativePath = file.relativeTo(projectDir).invariantSeparatorsPath
                if (!relativePath.contains("io/github/ervivekumrao/jitforge/hash/")) {
                    file.readLines().forEachIndexed { index, line ->
                        val trimmed = line.trim()
                        if (!trimmed.startsWith("//") && !trimmed.startsWith("*") && !trimmed.startsWith("/*")) {
                            if (line.contains("MessageDigest.getInstance") || line.contains("import java.security.MessageDigest")) {
                                violations.add("$relativePath:${index + 1} -> $trimmed")
                            }
                        }
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            val errorMsg = buildString {
                appendLine("================================================================================")
                appendLine("JITFORGE ARCHITECTURAL VIOLATION: PROHIBITED RAW HASHING DETECTED!")
                appendLine("================================================================================")
                appendLine("Direct use of java.security.MessageDigest or raw hashing is strictly prohibited.")
                appendLine("All hashing must use the centralized utility: io.github.ervivekumrao.jitforge.hash.Hashing")
                appendLine()
                appendLine("Found ${violations.size} violation(s):")
                violations.forEach { appendLine("  - $it") }
                appendLine("================================================================================")
            }
            throw GradleException(errorMsg)
        }
    }
}

tasks.named<Test>("test") {
    dependsOn(verifyCentralizedHashing)
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        csv.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.jacocoTestReport)
    violationRules {
        rule {
            limit {
                counter = "INSTRUCTION"
                value = "COVEREDRATIO"
                minimum = "0.65".toBigDecimal()
            }
        }
    }
}

tasks.named("check") {
    dependsOn(verifyCentralizedHashing, tasks.javadoc, tasks.jacocoTestCoverageVerification)
}

