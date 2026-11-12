# Architectural Decision Records (ADR)

This directory contains records of significant architectural decisions made in the **JitForge** project. Each record describes the context, decision, consequences, and alternatives considered, following the Michael Nygard ADR specification.

---

## 📋 ADR Index

| ADR ID | Title | Status | Date |
| :--- | :--- | :--- | :--- |
| **[ADR-0001](0001-in-memory-compilation-and-dynamic-linking.md)** | In-Memory Zero-Disk Java Compilation & MemoryClassLoader | **Accepted** | 2026-11-01 |
| **[ADR-0002](0002-four-tier-bytecode-storage-hierarchy.md)** | Four-Tier Bytecode Storage & Read-Through Upstream Warming | **Accepted** | 2026-11-01 |
| **[ADR-0003](0003-loom-virtual-threads-and-carrier-pinning-avoidance.md)** | Project Loom Virtual Threads & Carrier Pinning Elimination | **Accepted** | 2026-11-12 |
| **[ADR-0004](0004-configurable-tier-resolution-order.md)** | Configurable Tier Resolution Order (Redis vs. Filesystem Priority) | **Accepted** | 2026-11-12 |
| **[ADR-0005](0005-defense-in-depth-sandboxing-and-metaspace-limits.md)** | Defense-in-Depth Sandboxing, Unicode Normalization & Metaspace Bounds | **Accepted** | 2026-11-12 |
| **[ADR-0006](0006-memory-aware-eviction-and-enterprise-configuration.md)** | Memory-Aware Eviction & Enterprise 12-Factor Configuration | **Accepted** | 2026-11-12 |
| **[ADR-0007](0007-centralized-hashing-utility-and-pipeline-enforcement.md)** | Centralized Hashing Utility & Build Pipeline Enforcement | **Accepted** | 2026-11-12 |

---

## 📐 Template Structure

Each ADR records:
* **Context**: The forces, requirements, constraints, and problems at play.
* **Decision**: What architectural choice was selected and how it is implemented.
* **Consequences**: Positive benefits, trade-offs, limitations, and operational impacts.
