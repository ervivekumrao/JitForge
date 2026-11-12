# ADR-0007: Centralized Hashing Utility & Build Pipeline Enforcement

## Status
**Accepted** (2026-11-12)

## Context
1. **Proliferation of Raw Cryptographic & Hashing Logic**:
   Across distributed compilation engines, bytecode caches, deduplication layers, and security tokens, hashing is a critical primitive. Previously, raw `java.security.MessageDigest.getInstance("SHA-256")` was directly instantiated in cache keys, leading to:
   * Repeated `NoSuchAlgorithmException` boilerplate handling.
   * Risk of insecure digest usage (e.g., MD5 or SHA-1).
   * Fragility against timing attacks if `Arrays.equals()` or `String.equals()` is used for digest comparison.
   * Inconsistent hex string encodings and delimiter collision vulnerabilities in composite multi-part keys.
2. **Architectural Governance & Regression Prevention**:
   Developers adding new features may inadvertently copy-paste raw `MessageDigest` or bespoke hashing code into controllers, stores, or engine components. A strict automated governance mechanism is required to block raw hashing at build time.

## Decision
1. **Centralized Hashing Architecture (`io.github.ervivekumrao.jitforge.hash`)**:
   * Create leaf package `io.github.ervivekumrao.jitforge.hash` with zero dependencies on other JitForge application packages.
   * Provide `HashAlgorithm` enum standardizing strong cryptographic hashing algorithms (`SHA-256`, `SHA-512`, `SHA3-256`, `SHA3-512`).
   * Provide `Hashing` utility class offering:
     * `Hashing.sha256(String | byte[])`: Standard single-value hex digest.
     * `Hashing.sha512(String | byte[])`: High-security 512-bit hex digest.
     * `Hashing.sha256Composite(String prefix, String content)`: Delimited composite key computation preventing delimiter collision attacks.
     * `Hashing.sha256Multi(String delimiter, String... parts)`: Varargs composite key computation with explicit delimiter escaping.
     * `Hashing.isEqual(byte[], byte[])` and `Hashing.isEqualHex(String, String)`: Constant-time comparison using `MessageDigest.isEqual` to prevent side-channel timing attacks.
2. **Algorithm-Agnostic Hashing API & Zero-Caller Migration**:
   * To prevent coupling application call sites to a specific hash bit-length (e.g. SHA-256), `Hashing` provides algorithm-agnostic semantic methods:
     * `Hashing.hash(String | byte[])`: Hashes using the active default algorithm.
     * `Hashing.hashComposite(String prefix, String content)`: Delimiter-safe composite hash using the active default algorithm.
     * `Hashing.hashMulti(String delimiter, String... parts)`: Delimited multi-part hash using the active default algorithm.
   * **Seamless Algorithm Upgrades (e.g., to SHA-512)**:
     * Configurable via environment variable `JITFORGE_HASH_ALGORITHM=SHA-512` or JVM property `-Djitforge.hash.algorithm=SHA-512`.
     * Programmatically configurable via `Hashing.setDefaultAlgorithm(HashAlgorithm.SHA_512)`.
     * When upgrading algorithm, **zero caller files require modification**. All caching layers (`LruCompilationCache`), JIT compilers, and HTTP handlers dynamically inherit the upgraded digest size.
3. **Centralized Replacement Across Project**:
   * Migrated all compilation cache key generation in `LruCompilationCache` and JIT engine handlers (`CompileHandler`, `InMemoryCompiler`) to `Hashing.hashComposite(...)`.
4. **Automated Build & Pipeline Enforcement (`verifyCentralizedHashing`)**:
   * Implement custom Gradle task `verifyCentralizedHashing` in `build.gradle.kts`.
   * Enforce task dependency on `test` and `check`, so every `./gradlew build`, `./gradlew test`, and `./gradlew check` invocation scans all Java sources under `src/main/java/` outside `io/github/ervivekumrao/jitforge/hash/`.
   * Fail the build with a descriptive architectural violation message if `java.security.MessageDigest` or raw hashing usage is detected:
     ```
     BUILD VIOLATION: ARCHITECTURAL FITNESS RULE BREACHED
     Direct use of java.security.MessageDigest or raw hashing is strictly prohibited.
     All hashing must use the centralized utility: io.github.ervivekumrao.jitforge.hash.Hashing
     ```
   * Enforce via automated JUnit architecture fitness test `RawHashingCheckTest.java`.

## Consequences
### Positive
* **Cryptographic Best Practices Enforced**: Constant-time verification, robust UTF-8 handling, and delimiter injection protection are guaranteed everywhere.
* **Zero Overhead**: `Hashing` utility has no reflection overhead and relies directly on JVM native hardware-accelerated SHA intrinsics.
* **Instant Failure on Violation**: Any engineer or AI agent attempting to introduce raw `MessageDigest` outside `io.github.ervivekumrao.jitforge.hash` immediately causes a compile/test failure.
* **Maintainability & Portability**: Future cryptographic migrations (e.g., Post-Quantum or SHA-3 default) can be performed entirely within `io.github.ervivekumrao.jitforge.hash.Hashing` without touching any business logic.
