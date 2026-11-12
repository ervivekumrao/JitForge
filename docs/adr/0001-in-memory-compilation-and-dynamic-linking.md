# ADR-0001: In-Memory Zero-Disk Java Compilation & MemoryClassLoader

## Status
**Accepted** (2026-11-01)

## Context
Standard runtime compilation in Java typically requires writing source code strings to disk files in temporary folders (`/tmp`), executing `javac` as an external process or via `javax.tools.JavaCompiler`, reading the resulting `.class` files back from disk, and cleaning up temporary files.

This traditional approach has severe drawbacks in enterprise microservices:
1. **Disk I/O Latency**: Writing and deleting thousands of temporary files creates disk bottlenecks.
2. **Container Filesystem Bloat & Leaks**: In containerized environments (Kubernetes/Podman), uncleaned temporary files cause container storage leaks and disk pressure.
3. **Linkage & Redefinition Errors**: Standard Java classloaders throw `java.lang.LinkageError: duplicate class definition` when attempting to reload or redefine an already loaded class.
4. **Inter-class Dynamic Linking**: Classes compiled dynamically at runtime often depend on other previously compiled dynamic classes without being packaged into a jar file.

## Decision
1. **Zero-Disk Compilation Engine**:
   * Wrap Java source code inside in-memory `SourceJavaFileObject` extending `SimpleJavaFileObject` with URI scheme `string:///`.
   * Intercept bytecode emission via `BytecodeJavaFileObject` which writes directly into a `ByteArrayOutputStream` buffer in RAM.
   * Forward compiler lookups via `InMemoryFileManager` so that dependent in-memory classes can be queried and resolved directly from memory buffers.
2. **Parallel-Capable MemoryClassLoader**:
   * Implement `MemoryClassLoader` registered as `ClassLoader.registerAsParallelCapable()`.
   * Implement child-first lookup: checks in-memory bytecode buffer first before delegating to the parent ClassLoader.
   * Class redefinition guard: when a class is recompiled with the same fully-qualified name, branch into an isolated child `MemoryClassLoader` to avoid `LinkageError`.

## Consequences
### Positive
* Zero disk I/O, zero filesystem residue, sub-millisecond compilation.
* Dynamic classes can reference other dynamic classes in-memory without jar packaging.
* Reflection-free invocation API via `CompilationResult.invoke()`.

### Negative / Trade-offs
* Loaded classes and their bytecodes reside in JVM Heap and Metaspace, requiring bounds to avoid memory exhaustion under high compilation churn.
