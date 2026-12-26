import {
  INTAKE_FAILURE_GRACE_ATTEMPTS,
  INTAKE_POLL_INTERVAL_MS,
  INTAKE_POLL_MAX_ATTEMPTS,
  intakePollState,
  intakeStatusPath,
  isCancelled,
} from "./view.js";

function wait(delay, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(Object.assign(new Error("Polling was cancelled."), { name: "AbortError", code: "ERR_CANCELED" }));
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", abort);
      resolve();
    }, delay);
    const abort = () => {
      clearTimeout(timer);
      signal?.removeEventListener("abort", abort);
      reject(Object.assign(new Error("Polling was cancelled."), { name: "AbortError", code: "ERR_CANCELED" }));
    };
    signal?.addEventListener("abort", abort, { once: true });
  });
}

export function isTerminalIntakeStatusError(error) {
  return [400, 401, 403, 404, 405, 409, 422].includes(error?.response?.status);
}

export async function pollIntakeStatus(apiClient, inboundEmailId, options = {}) {
  const signal = options.signal;
  const intervalMs = options.intervalMs ?? INTAKE_POLL_INTERVAL_MS;
  const maxAttempts = options.maxAttempts ?? INTAKE_POLL_MAX_ATTEMPTS;
  const failureGraceAttempts = options.failureGraceAttempts ?? INTAKE_FAILURE_GRACE_ATTEMPTS;
  let failedAttempts = 0;
  let lastError = null;

  for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
    if (signal?.aborted) throw Object.assign(new Error("Polling was cancelled."), { name: "AbortError", code: "ERR_CANCELED" });
    try {
      const response = await apiClient.get(intakeStatusPath(inboundEmailId), { signal });
      const status = response?.data || {};
      failedAttempts = status.extractionStatus === "FAILED" ? failedAttempts + 1 : 0;
      const state = intakePollState(status, failedAttempts, failureGraceAttempts);
      if (state !== "PENDING") return { state, status, error: null };
      lastError = null;
    } catch (error) {
      if (isCancelled(error)) throw error;
      if (isTerminalIntakeStatusError(error)) return { state: "ERROR", status: null, error };
      lastError = error;
    }
    if (attempt + 1 < maxAttempts) await wait(intervalMs, signal);
  }
  return { state: "TIMEOUT", status: null, error: lastError };
}
