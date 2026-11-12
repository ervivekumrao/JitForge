# ADR-0006: Memory-Aware Eviction & Enterprise 12-Factor Configuration

## Status
**Accepted** (2026-11-12)

## Context
1. **Large Enterprise Workloads**: Enterprise environments compiling thousands of dynamic rules, pricing calculators, or scripts can easily exceed the default 5,000-entry in-memory storage limit (often scaling to 100,000+ classes).
2. **OOMKilled Risk & Heap Headroom**: Bytecode byte arrays reside on the Java Heap, while loaded class metadata resides in JVM Metaspace. If heap memory spikes due to massive concurrent compilations or large payloads, unbounded heap retention risks JVM `OutOfMemoryError` or Kubernetes container `OOMKilled` termination.
3. **Shared Enterprise Redis**: Organizations frequently operate shared Redis clusters where multiple applications coexist. A dynamic compiler must be capable of:
   * Sharing an existing cluster without key collisions (`REDIS_KEY_PREFIX`).
   * Utilizing dedicated logical databases (`REDIS_DB_INDEX`).
   * Setting TTL expiration on generated classes (`REDIS_KEY_TTL_SECONDS`).
   * Tuning connection pooling knobs (`maxTotal`, `maxIdle`, `minIdle`, `timeoutMs`, `ssl`) via Jedis connection pool configuration.
   * Integrating an existing in-process `JedisPool` directly.
4. **Code-Free Adoption**: Enterprise adoption requires that all operational knobs be configurable via standard 12-Factor environment variables and system properties with zero code changes.

## Decision
1. **Configurable L1 In-Memory Storage Boundary**:
   * Replace hardcoded 5,000 entry limit with configurable `maxInMemoryEntries` (default 10,000, easily configurable to 100,000+).
   * Expose via `MAX_IN_MEMORY_ENTRIES` / `IN_MEMORY_CAPACITY` and `.withMaxInMemoryEntries(int)`.
2. **Proactive Memory-Aware Eviction**:
   * Implement real-time JVM heap pressure monitoring in `TieredBytecodeRegistry`:
     $$\text{Used Memory \%} = \frac{\text{totalMemory} - \text{freeMemory}}{\text{maxMemory}} \times 100$$
   * When heap usage $\ge$ `memoryThresholdPercent` (default 85%), trigger proactive eviction of `memoryEvictionBatchSize` (default 50) oldest entries from the L1 RAM map.
   * Evicted classes are safely retained in Redis and External Database tiers, eliminating data loss while freeing heap memory immediately.
   * Configurable via `MEMORY_AWARE_EVICTION_ENABLED`, `MEMORY_THRESHOLD_PERCENT`, `MEMORY_EVICTION_BATCH_SIZE`.
3. **Enterprise Redis Pooling & Multi-Tenancy**:
   * Expose Jedis connection pool tuning knobs: `REDIS_POOL_MAX_TOTAL`, `REDIS_POOL_MAX_IDLE`, `REDIS_POOL_MIN_IDLE`, `REDIS_TIMEOUT_MS`, `REDIS_SSL`.
   * Support namespacing and lifecycle: `REDIS_KEY_PREFIX` (default `runtime:bytecode:`), `REDIS_DB_INDEX` (default 0), `REDIS_KEY_TTL_SECONDS` (default 0 / persistent).
   * Provide overloaded constructors and `RedisBytecodeStore.builder().withJedisPool(existingPool)` for in-process shared pool integration.
4. **Unified 12-Factor Configuration**:
   * Centralize all environment parsing in `CompilerServiceConfig` supporting both POSIX environment variables and `-Djitforge.*` JVM system properties.

## Consequences
### Positive
* **Zero OOMKilled Failures**: High heap pressure automatically sheds L1 memory cache while preserving data in persistent L2/L4 tiers.
* **Seamless Multi-Tenancy**: Zero collision risk when sharing enterprise Redis clusters.
* **Instant Production Adoption**: DevOps and Platform engineers can configure the service completely via Helm charts, Docker Compose, or `.env` files without writing Java code.
* **Backward Compatible**: All existing public APIs and constructors remain 100% compatible.
