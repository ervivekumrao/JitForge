# JitForge Python SDK

Client library for integrating Python services with [JitForge](https://github.com/ervivekumrao/JitForge).

## Installation

```bash
pip install jitforge
```

## Quick Start

```python
from jitforge import JitForgeClient

# Initialize client
client = JitForgeClient(endpoint="http://localhost:8080", api_key="optional-key")

# Health & Readiness checks
print("Is alive:", client.is_alive())
print("Is ready:", client.is_ready())

# In-memory Java compilation
source = """
package com.analytics;

public class RiskEngine {
    public static double compute(double score, double factor) {
        return score * factor * 1.05;
    }
}
"""

res = client.compile(source)
print("Compiled class:", res["className"])

# Dynamic method invocation
result = client.execute("com.analytics.RiskEngine", "compute", [85.5, 1.2])
print("Execution result:", result)

# Retrieve raw compiled bytecode (.class binary)
raw_bytes = client.get_bytecode("com.analytics.RiskEngine")
print("Bytecode size:", len(raw_bytes), "bytes")
```
