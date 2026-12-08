const test = require("node:test");
const assert = require("node:assert");
const { JitForgeClient } = require("../dist/index.js");

test("JitForgeClient initializes with correct options and custom headers", () => {
  const client = new JitForgeClient({
    endpoint: "http://compiler-service:8080/",
    apiKey: "test-node-key",
    timeoutMs: 5000,
  });

  const headers = client.headers("application/json");
  assert.strictEqual(headers["Accept"], "application/json");
  assert.strictEqual(headers["Content-Type"], "application/json");
  assert.strictEqual(headers["X-API-Key"], "test-node-key");
});

test("JitForgeClient executes mock HTTP requests with global fetch", async () => {
  const client = new JitForgeClient({ endpoint: "http://localhost:8080" });

  const originalFetch = global.fetch;
  try {
    // 1. Mock liveness
    global.fetch = async () => ({ status: 200, ok: true });
    assert.strictEqual(await client.isAlive(), true);

    // 2. Mock compile
    global.fetch = async () => ({
      ok: true,
      status: 200,
      json: async () => ({
        success: true,
        className: "com.test.DynamicClass",
        bytecode: "CAFE",
      }),
    });
    const compileRes = await client.compile("public class DynamicClass {}");
    assert.strictEqual(compileRes.success, true);
    assert.strictEqual(compileRes.className, "com.test.DynamicClass");

    // 3. Mock execute (with optional paramTypes)
    let capturedBody = null;
    global.fetch = async (_url, init) => {
      capturedBody = JSON.parse(init.body);
      return {
        ok: true,
        status: 200,
        json: async () => ({
          success: true,
          result: "Hello Node!",
        }),
      };
    };
    const execRes = await client.execute("com.test.DynamicClass", "greeting", ["world"], ["java.lang.String"]);
    assert.strictEqual(execRes, "Hello Node!");
    assert.deepStrictEqual(capturedBody.paramTypes, ["java.lang.String"]);
  } finally {
    global.fetch = originalFetch;
  }
});
