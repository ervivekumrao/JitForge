# Contributing to JitForge

Thank you for your interest in contributing to **JitForge**!

## Prerequisites

- **Java 21 LTS** (Eclipse Temurin / OpenJDK 21+ JDK; a JRE is insufficient because `javax.tools.ToolProvider.getSystemJavaCompiler()` is required)
- **Gradle Wrapper** (`./gradlew` / `gradlew.bat`, Gradle 9.8.0)
- **Node.js 20+** (for `clients/node` SDK tests)
- **Python 3.10+** (for `clients/python` SDK tests)
- **Podman** (default) or **Docker** (for container builds and E2E verification)

## Architectural & Code Standards

1. **Centralized Hashing Policy (ADR-0007)**
   - Direct imports or calls to `java.security.MessageDigest` / `MessageDigest.getInstance(...)` outside `src/main/java/io/github/ervivekumrao/jitforge/hash/` are **strictly prohibited**.
   - Always use `io.github.ervivekumrao.jitforge.hash.Hashing` (including `Hashing.isEqual(...)` for constant-time digest/secret comparisons).
   - Verified automatically by `./gradlew verifyCentralizedHashing` and `RawHashingCheckTest`.

2. **Javadoc & Compiler Hygiene**
   - Avoid unescaped `&`, `<`, or `>` in Javadoc comments (`./gradlew javadoc` must pass with zero errors).
   - Compile cleanly under `-Xlint:unchecked,removal`.

3. **Security First**
   - Any new compilation or execution entry point must respect `SecurityPolicy`, `CodeSecurityValidator`, `BytecodeSecurityValidator`, and `SandboxedExecutor` / `SubprocessExecutor`.

## Local Development & Verification

### Java Build, Unit Tests, Javadoc & Coverage
```bash
./gradlew check installDist distTar distZip --no-daemon
```
This runs:
- `verifyCentralizedHashing`
- JUnit 5 test suite
- `javadoc` generation
- `jacocoTestCoverageVerification` (minimum 65% instruction coverage)

### Node.js SDK Tests
```bash
cd clients/node
npm test
```

### Python SDK Tests
```bash
cd clients/python
python3 -m unittest discover -s tests -v
```

### Container Build & Smoke Test (Podman / WSL Default)
```bash
podman build -f deploy/containers/Dockerfile -t localhost/jitforge:dev .
podman run --rm -d -p 18080:8080 --name jitforge-smoke localhost/jitforge:dev
curl -fsS http://localhost:18080/api/health
podman rm -f jitforge-smoke
```

## Pull Request Checklist

- [ ] Code adheres to ADR-0007 (`./gradlew verifyCentralizedHashing` passes)
- [ ] `./gradlew check` passes cleanly (tests, Javadoc, JaCoCo)
- [ ] New APIs/configs are documented in `docs/openapi.yaml` and client SDKs if applicable
- [ ] SDK unit tests (`node` and `python`) pass
- [ ] Line endings for shell scripts and `gradlew` remain LF (`eol=lf` via `.gitattributes`)
