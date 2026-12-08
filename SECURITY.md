# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in **JitForge**, please report it responsibly rather than opening a public issue:

1. Use **GitHub Security Advisories** ("Report a vulnerability" under the repository's **Security** tab), or contact the maintainers directly via the contact information listed in the repository profile.
2. Include reproduction steps, affected component/version, and potential impact.
3. We aim to acknowledge reports within 48 hours and provide a remediation timeline once verified.

## Security Model & Sandbox Boundaries

JitForge compiles and executes dynamic JVM code. When deploying with untrusted or multi-tenant payloads, operators should understand the layered defenses and recommended deployment controls:

### 1. Authentication & Transport
- **API Key Authentication (`AUTH_ENABLED=true`)**: Validates `X-API-Key` and `Authorization: Bearer <token>` headers using constant-time SHA-256 digest comparisons via `Hashing.isEqual(...)` (preventing timing side-channel attacks).
- **CORS Allowlist (`CORS_ALLOWED_ORIGINS`)**: Restrict cross-origin browser access to an explicit comma-separated origin list in production rather than `*`.
- **TLS Termination**: Terminate HTTPS/TLS at your ingress controller, API gateway, or reverse proxy in front of JitForge.

### 2. Static, AST, and Bytecode Validation (`SECURITY_SANDBOX_ENABLED=true`)
- **Java Lexical / Source Validation (`CodeSecurityValidator`)**: Decodes Unicode escape sequences, checks payload size limits, strips comments/string literals, and rejects blocked imports, FQCN references, and dangerous API patterns (`Runtime.getRuntime`, `ProcessBuilder`, `System.exit`, `System.load`, `Unsafe`, `Class.forName`, `ClassLoader`, `MethodHandles`, `java.lang.reflect`, `java.net`, `java.nio.file`, `java.io.File`).
- **Groovy AST Sandboxing (`GroovyJitCompiler`)**: Applies `SecureASTCustomizer` with indirect import checks, receiver blacklists, and expression checkers to block GDK `.execute()`, `Eval`, `GroovyShell`, method-pointer escapes (`System.&exit`), and unsafe constructors before bytecode emission.
- **Post-Compilation Bytecode Verification (`BytecodeSecurityValidator`)**: Inspects the generated `.class` `ConstPool` and inheritance metadata via Javassist `ClassFile` before any class is stored in tiered registries or loaded into a `ClassLoader`.
- **Execution Class Allowlist (`ExecuteHandler`)**: Restricts `/api/execute` strictly to dynamically compiled classes registered in JitForge, blocking direct invocation of `java.*`, `javax.*`, `jdk.*`, `sun.*`, `com.sun.*`, and `org.ietf.*`.

### 3. Runtime Execution Isolation (`EXECUTION_ISOLATION`)
- **`THREAD` (Default)**: Executes compiled code on a bounded `SandboxedExecutor` thread pool with queue-saturation rejection (`QUEUE_FULL`) and strict timeout interruption (`EXECUTION_TIMEOUT`). Best for low-latency trusted/semi-trusted workloads.
- **`PROCESS`**: Spawns an ephemeral, heap-bounded (`-Xmx`, configured by `SUBPROCESS_MAX_HEAP_MB`) child JVM per invocation with a cleared environment (preventing access to parent `API_KEYS`, `DB_PASSWORD`, and `REDIS_PASSWORD`) and forced OS process termination (`destroyForcibly`) on timeout. Recommended when strong heap/process fault isolation is required for untrusted user code.

### 4. Container & Kubernetes Hardening
- Container images run as non-root UID `10001` (`jitforge`) with dropped Linux capabilities (`capabilities.drop: [ALL]`) and `allowPrivilegeEscalation: false`.
- Combine `EXECUTION_ISOLATION=PROCESS` with container memory/CPU limits and Kubernetes `NetworkPolicy` to isolate outbound network egress.
