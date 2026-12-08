/**
 * JitForge Node.js / JavaScript Client SDK
 * Zero external dependencies (uses native fetch in Node 18+).
 */
class JitForgeClient {
  constructor(options = {}) {
    this.endpoint = (options.endpoint || "http://localhost:8080").replace(/\/$/, "");
    this.apiKey = options.apiKey;
    this.timeoutMs = options.timeoutMs || 10000;
  }

  headers(contentType = "application/json") {
    const headers = {
      Accept: "application/json",
      "Content-Type": contentType,
      "User-Agent": "JitForge-Node-Client/1.0.0",
    };
    if (this.apiKey) {
      headers["X-API-Key"] = this.apiKey;
    }
    return headers;
  }

  async isAlive() {
    try {
      const res = await fetch(`${this.endpoint}/api/live`, {
        method: "GET",
        headers: this.headers(),
        signal: AbortSignal.timeout(this.timeoutMs),
      });
      return res.status === 200;
    } catch {
      return false;
    }
  }

  async isReady() {
    try {
      const res = await fetch(`${this.endpoint}/api/ready`, {
        method: "GET",
        headers: this.headers(),
        signal: AbortSignal.timeout(this.timeoutMs),
      });
      return res.status === 200;
    } catch {
      return false;
    }
  }

  async getMetrics() {
    const res = await fetch(`${this.endpoint}/api/metrics`, {
      method: "GET",
      headers: this.headers("text/plain"),
      signal: AbortSignal.timeout(this.timeoutMs),
    });
    if (!res.ok) {
      throw new Error(`Failed to retrieve metrics: HTTP ${res.status}`);
    }
    return res.text();
  }

  async compile(sourceCode, compiler = "JAVAC") {
    const res = await fetch(`${this.endpoint}/api/compile`, {
      method: "POST",
      headers: this.headers(),
      body: JSON.stringify({ sourceCode, compiler }),
      signal: AbortSignal.timeout(this.timeoutMs),
    });
    if (!res.ok) {
      const err = await res.text();
      throw new Error(`Compilation failed (HTTP ${res.status}): ${err}`);
    }
    return res.json();
  }

  async execute(className, methodName, args = [], paramTypes = undefined) {
    const strArgs = args.map((a) => String(a));
    const payload = { className, methodName, args: strArgs };
    if (Array.isArray(paramTypes) && paramTypes.length > 0) {
      payload.paramTypes = paramTypes;
    }
    const res = await fetch(`${this.endpoint}/api/execute`, {
      method: "POST",
      headers: this.headers(),
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(this.timeoutMs),
    });
    if (!res.ok) {
      const err = await res.text();
      throw new Error(`Execution failed (HTTP ${res.status}): ${err}`);
    }
    const data = await res.json();
    return data.result;
  }

  async getBytecode(className) {
    const res = await fetch(`${this.endpoint}/api/bytecode?class=${encodeURIComponent(className)}`, {
      method: "GET",
      headers: {
        Accept: "application/octet-stream",
        ...(this.apiKey ? { "X-API-Key": this.apiKey } : {}),
      },
      signal: AbortSignal.timeout(this.timeoutMs),
    });
    if (!res.ok) {
      throw new Error(`Failed to fetch bytecode for ${className}: HTTP ${res.status}`);
    }
    return res.arrayBuffer();
  }
}

module.exports = { JitForgeClient };
