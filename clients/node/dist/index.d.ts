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

export declare class JitForgeClient {
  constructor(options?: ClientOptions);
  headers(contentType?: string): Record<string, string>;
  isAlive(): Promise<boolean>;
  isReady(): Promise<boolean>;
  getMetrics(): Promise<string>;
  compile(sourceCode: string, compiler?: string): Promise<CompileResult>;
  execute(className: string, methodName: string, args?: (string | number | boolean)[], paramTypes?: string[]): Promise<string>;
  getBytecode(className: string): Promise<ArrayBuffer>;
}
