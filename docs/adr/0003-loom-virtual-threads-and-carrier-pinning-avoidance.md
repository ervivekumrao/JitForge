# ADR-0003: Project Loom Virtual Threads & Carrier Pinning Elimination

## Status
**Accepted** (2026-11-12)

## Context
JitForge runs on Java 21 LTS, which introduced lightweight Virtual Threads (Project Loom / JEP 444). `CompilerHttpService` uses `Executors.newVirtualThreadPerTaskExecutor()` to handle incoming REST requests asynchronously with high concurrency.

However, in Java 21, virtual threads suffer from **carrier thread pinning** when executing code inside:
1. `synchronized` blocks or methods (Java object monitor locks).
2. Native methods (JNI) or foreign function calls.

When a virtual thread is pinned while running blocking operations (such as socket I/O to Redis, JDBC queries to PostgreSQL, or lock contention), its underlying OS carrier thread cannot unmount. Because the default carrier pool is sized to `availableProcessors()` (e.g. 8–16 threads), a burst of pinned requests exhausts the carrier thread pool, causing the entire JVM to freeze.

## Decision
1. **Eliminate Object Monitor Locks**:
   * Replace all `synchronized` methods and blocks with `java.util.concurrent.locks.ReentrantLock` across:
     - `CompilerHttpService` (`lifecycleLock` for `start()`, `stop()`, `isRunning()`).
     - `InMemoryCompiler` (`classLoaderLock` for classloader mutation and definition).
     - `LruCompilationCache` (`lock` for cache lookups and mutations).
2. **Virtual Thread Unmounting**:
   * When a virtual thread waits on a `ReentrantLock` under contention, it unmounts from its carrier thread cleanly without pinning.
3. **Compilation Deduplication**:
   * Prevent thundering herd / compilation stampedes by deduplicating in-flight compilations of identical source code using keyed locks/futures.

## Consequences
### Positive
* Zero carrier thread pinning during high-concurrency compilation and execution requests.
* High throughput under Project Loom without thread starvation.

### Negative / Trade-offs
* Requires careful `try ... finally { lock.unlock(); }` discipline across all critical sections.
