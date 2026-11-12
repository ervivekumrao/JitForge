# JitForge Node.js / TypeScript SDK

Client library for integrating Node.js and TypeScript microservices with [JitForge](https://github.com/ervivekumrao/JitForge).

## Installation

```bash
npm install jitforge
```

## Quick Start

```typescript
import { JitForgeClient } from "jitforge";

const client = new JitForgeClient({
  endpoint: "http://localhost:8080",
  apiKey: "optional-secret-key"
});

// Check health
const alive = await client.isAlive();
const ready = await client.isReady();

// Compile Java in-memory
const code = `
package com.services;

public class DiscountService {
  public static double apply(double total, double percentage) {
    return total * (1.0 - percentage);
  }
}
`;

const res = await client.compile(code);
console.log("Compiled:", res.className);

// Execute dynamic method
const discounted = await client.execute("com.services.DiscountService", "apply", [100.0, 0.2]);
console.log("Discounted price:", discounted); // 80.0
```
