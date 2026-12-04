// Set VITE_API_BASE at build time for production, e.g. https://your-api.example.com/api
const BASE = import.meta.env.VITE_API_BASE || "/api";

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

/** Calls the API. Throws ApiError with the server's error code and message on failure. */
export async function api(path, { method = "GET", body, token, idemKey } = {}) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (token) headers["Authorization"] = `Bearer ${token}`;
  if (idemKey) headers["Idempotency-Key"] = idemKey;

  const res = await fetch(BASE + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    throw new ApiError(res.status, data?.error, data?.message || `Request failed (${res.status})`);
  }
  return data;
}

/**
 * One idempotency key per reservation, saved in localStorage. A retry after a timeout or a page
 * reload sends the same key, so the server returns the same booking and does not create a second one.
 */
export function idemKeyFor(reservationId) {
  const storageKey = `idem:${reservationId}`;
  try {
    let key = localStorage.getItem(storageKey);
    if (!key) {
      key = crypto.randomUUID();
      localStorage.setItem(storageKey, key);
    }
    return key;
  } catch {
    return crypto.randomUUID(); // storage blocked: still works, but retries across reloads are not protected
  }
}
