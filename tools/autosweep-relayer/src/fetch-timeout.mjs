// Bounded fetch for RPC / TronGrid calls. A hung endpoint must
// defer one sweep, never hold the poll loop (or a serverless
// invocation) hostage. The whole operation — connect, headers and
// body parse — runs under one deadline; the AbortSignal lets a
// compliant fetch cancel the socket, and the race unblocks the
// caller even if an implementation ignores the signal.

export const DEFAULT_FETCH_TIMEOUT_MS = 15_000;

export function parseTimeoutMs(name, raw, fallback = DEFAULT_FETCH_TIMEOUT_MS) {
  if (raw === undefined || raw === '') return fallback;
  if (!/^(0|[1-9][0-9]*)$/.test(String(raw))) {
    throw new Error(`${name} must be a non-negative integer (milliseconds; 0 disables)`);
  }
  const value = Number(raw);
  if (value > 600_000) throw new Error(`${name} must be at most 600000`);
  return value;
}

export async function withFetchTimeout(timeoutMs, label, operation) {
  if (!timeoutMs) return operation(undefined);
  const controller = new AbortController();
  let timer;
  const deadline = new Promise((_, reject) => {
    timer = setTimeout(() => {
      controller.abort();
      const error = new Error(`${label} timed out after ${timeoutMs}ms`);
      error.code = 'FETCH_TIMEOUT';
      reject(error);
    }, timeoutMs);
  });
  try {
    return await Promise.race([operation(controller.signal), deadline]);
  } catch (error) {
    // A compliant fetch rejects with AbortError when our timer
    // fires; normalise it to the same timeout error either way.
    if (controller.signal.aborted && error?.code !== 'FETCH_TIMEOUT') {
      const timeout = new Error(`${label} timed out after ${timeoutMs}ms`);
      timeout.code = 'FETCH_TIMEOUT';
      throw timeout;
    }
    throw error;
  } finally {
    clearTimeout(timer);
  }
}
