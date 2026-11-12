# ADR-0004: Configurable Tier Resolution Order (Redis vs. Filesystem Priority)

## Status
**Accepted** (2026-11-12)

## Context
In a multi-node Kubernetes cluster with 10 pods, each pod runs with an isolated ephemeral filesystem (`emptyDir` or container rootfs). A class compiled on Pod 1 is not present on Pod 7's local disk. In this scenario, checking Redis before the local filesystem has a high probability of a cache hit, whereas checking local filesystem first would result in a 90% miss rate and wasted disk syscalls.

However, in single-node bare-metal deployments or environments with ultra-fast local PCIe Gen4/Gen5 NVMe SSDs, reading from the local disk page cache (10–30 μs) or NVMe SSD (80–200 μs) is noticeably faster than an in-memory Redis round-trip over a network socket (500–1500 μs).

Users need the flexibility to choose the lookup priority based on their deployment topology without changing application code.

## Decision
1. **TierResolutionOrder Enumeration**:
   * Introduce `TierResolutionOrder`:
     - `REDIS_FIRST` (default): `RAM > Redis > Filesystem > Database` (optimized for multi-node Kubernetes clusters).
     - `FILESYSTEM_FIRST`: `RAM > Filesystem > Redis > Database` (optimized for single-node / local NVMe SSD deployments).
2. **12-Factor Dynamic Configuration**:
   * Expose setting via environment variable `TIER_RESOLUTION_ORDER` (or `TIER_ORDER`) and JVM system property `-Dtier.resolution.order`.
   * Accept values: `REDIS_FIRST` or `FILESYSTEM_FIRST` / `LOCAL_FIRST`.
3. **Programmatic Builder Support**:
   * Add `.withTierResolutionOrder(TierResolutionOrder)` to both `TieredBytecodeRegistry.Builder` and `InMemoryCompiler.Builder`.

## Consequences
### Positive
* Single-node users can optimize for ultra-low latency local NVMe SSD storage.
* Multi-node cloud users retain cluster-wide cache prioritization by default.
* Seamless 12-factor configuration change with zero code modification.
