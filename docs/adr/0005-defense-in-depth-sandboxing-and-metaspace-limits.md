# ADR-0005: Defense-in-Depth Sandboxing, Unicode Normalization & Metaspace Bounds

## Status
**Accepted** (2026-11-12)

## Context
Executing dynamically compiled Java code introduces security and memory stability challenges:
1. **Lexical Evasion**: Attackers can attempt to bypass AST filters by encoding banned tokens with Unicode escapes (e.g. `\u0053ystem.exit` or `\u0052untime.getRuntime`), which Java's lexer decodes during compilation.
2. **Reflection Evasion**: Attackers can bypass direct class imports by using `Class.forName()`, dynamic `ClassLoader` instantiation, or `MethodHandles`.
3. **Infinite Loops & CPU Exhaustion**: Dynamic tasks might enter non-terminating loops.
4. **Metaspace & Heap Exhaustion (OOMKilled)**: Every loaded class allocates metadata in native JVM Metaspace. In containers with memory limits (e.g. 512MB cgroup limit), unbounded classloading will trigger Linux kernel OOM Killer (`exit code 137`).

## Decision
1. **Unicode Escape Normalization**:
   * Pre-process all source code through `CodeSecurityValidator.decodeUnicodeEscapes()` before any AST, pattern, or length checks are evaluated.
2. **Strict Reflection API Blocking**:
   * Add `Class.forName`, `ClassLoader`, `MethodHandles`, and `System.setSecurityManager` to `SecurityPolicy.strict()` blocked patterns.
3. **Execution Timeout Containment**:
   * Run dynamic invocations inside `SandboxedExecutor` wrapped in a monitored daemon thread with strict timeout boundaries (default 5–10s).
4. **Metaspace & Heap Sizing Safeguards**:
   * Enforce `MAX_IN_MEMORY_ENTRIES` (5,000 classes) in `TieredBytecodeRegistry` to bound raw bytecode heap usage (~25MB max).
   * Configure container JVM options with `-XX:+UseContainerSupport`, `-XX:MaxRAMPercentage=75.0`, and `-XX:+ExitOnOutOfMemoryError`.
   * Support explicit cache and class clearing via `compiler.clearCache()` and `compiler.clearCompiledClasses()`.

## Consequences
### Positive
* Closes lexical evasion channels (Unicode escapes and reflection obfuscation).
* Protects container environments from stealthy memory growth and DoS.

### Negative / Trade-offs
* Strict security mode disallows reflective frameworks inside untrusted dynamic code.
* Metaspace reclamation requires classloaders to be garbage collected.
