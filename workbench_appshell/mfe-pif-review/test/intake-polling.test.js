import test from "node:test";
import assert from "node:assert/strict";
import { isTerminalIntakeStatusError, pollIntakeStatus } from "../src/intakePolling.js";

test("polling stops on an order id even when extraction failed", async () => {
  let calls = 0;
  const result = await pollIntakeStatus({ get: async () => { calls += 1; return { data: { extractionStatus: "FAILED", orderId: "draft-1" } }; } }, 11,
    { intervalMs: 0, maxAttempts: 5 });
  assert.equal(result.state, "READY");
  assert.equal(calls, 1);
});

test("polling gives a failed extraction a short order-creation grace window", async () => {
  let calls = 0;
  const result = await pollIntakeStatus({ get: async () => { calls += 1; return { data: { extractionStatus: "FAILED" } }; } }, 12,
    { intervalMs: 0, maxAttempts: 6, failureGraceAttempts: 3 });
  assert.equal(result.state, "FAILED");
  assert.equal(calls, 3);
});

test("polling aborts before another status request", async () => {
  const controller = new AbortController();
  let calls = 0;
  await assert.rejects(pollIntakeStatus({ get: async () => {
    calls += 1;
    controller.abort();
    return { data: { extractionStatus: "PENDING" } };
  } }, 13, { signal: controller.signal, intervalMs: 0, maxAttempts: 5 }), error => error.name === "AbortError");
  assert.equal(calls, 1);
});

test("polling terminates at its configured timeout", async () => {
  let calls = 0;
  const result = await pollIntakeStatus({ get: async () => { calls += 1; return { data: { extractionStatus: "PENDING" } }; } }, 14,
    { intervalMs: 0, maxAttempts: 2 });
  assert.equal(result.state, "TIMEOUT");
  assert.equal(calls, 2);
});

test("status polling stops immediately for terminal HTTP errors", async () => {
  let calls = 0;
  const error = { response: { status: 404, data: { code: "INTAKE_NOT_FOUND" } } };
  const result = await pollIntakeStatus({ get: async () => { calls += 1; throw error; } }, 15,
    { intervalMs: 0, maxAttempts: 5 });
  assert.equal(isTerminalIntakeStatusError(error), true);
  assert.equal(result.state, "ERROR");
  assert.equal(result.error, error);
  assert.equal(calls, 1);
});

test("status polling retries transient HTTP errors within the bound", async () => {
  let calls = 0;
  const result = await pollIntakeStatus({ get: async () => {
    calls += 1;
    if (calls === 1) throw { response: { status: 503, data: { code: "TEMPORARY" } } };
    return { data: { extractionStatus: "DONE", orderId: "draft-2" } };
  } }, 16, { intervalMs: 0, maxAttempts: 3 });
  assert.equal(result.state, "READY");
  assert.equal(calls, 2);
});
