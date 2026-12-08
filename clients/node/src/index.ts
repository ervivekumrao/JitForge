/**
 * JitForge TypeScript / Node.js Client SDK
 * Zero external dependencies (uses native fetch in Node 18+).
 */

export interface CompileResult {
  success: boolean;
  compiler: string;
  className: string;
  compileTimeMs: number;
  cached: boolean;
  bytecode: string;
}

export interface ExecuteResult {
  success: boolean;
  className: string;
  methodName: string;
  result: string;
  executionTimeMs: number;
}

export interface ClientOptions {
  endpoint?: string;
  apiKey?: string;
  timeoutMs?: number;
}

export class JitForgeClient {
  private readonly endpoint: string;
  private readonly apiKey?: string;
  private readonly timeoutMs: number;

  constructor(options: ClientOptions = {}) {
    this.endpoint = (options.endpoint || "http://localhost:8080").replace(/\/$/, "");
    this.apiKey = options.apiKey;
    this.timeoutMs = options.timeoutMs || 10000;
  }

  headers(contentType = "application/json"): Record<string, string> {
    const headers: Record<string, string> = {
      Accept: "application/json",
      "Content-Type": contentType,
      "User-Agent": "JitForge-Node-Client/1.0.0",
    };
    if (this.apiKey) {
      headers["X-API-Key"] = this.apiKey;
    }
    return headers;
  }

  async isAlive(): Promise<boolean> {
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

  async isReady(): Promise<boolean> {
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

  async getMetrics(): Promise<string> {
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

  async compile(sourceCode: string, compiler = "JAVAC"): Promise<CompileResult> {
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
    return res.json() as Promise<CompileResult>;
  }

  async execute(
    className: string,
    methodName: string,
    args: (string | number | boolean)[] = [],
    paramTypes?: string[]
  ): Promise<string> {
    const strArgs = args.map((a) => String(a));
    const payload: Record<string, unknown> = { className, methodName, args: strArgs };
    if (paramTypes && paramTypes.length > 0) {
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
    const data = (await res.json()) as ExecuteResult;
    return data.result;
  }

  async getBytecode(className: string): Promise<ArrayBuffer> {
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
