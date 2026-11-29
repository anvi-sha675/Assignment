/** Thin fetch wrapper: session cookie, CSRF cookie-to-header, RFC 7807 errors. */

export type FieldError = { field: string; message: string };

export class ApiError extends Error {
  status: number;
  code: string;
  errors: FieldError[];
  details: Record<string, unknown>;
  traceId?: string;

  constructor(status: number, body: Record<string, unknown> | null, fallback: string) {
    super((body?.detail as string) || fallback);
    this.status = status;
    this.code = (body?.code as string) || 'HTTP_' + status;
    this.errors = (body?.errors as FieldError[]) || [];
    this.details = (body?.details as Record<string, unknown>) || {};
    this.traceId = body?.traceId as string | undefined;
  }

  fieldMap(): Record<string, string> {
    return Object.fromEntries(this.errors.map((e) => [e.field, e.message]));
  }
}

function readCookie(name: string): string | null {
  const m = document.cookie.split('; ').find((c) => c.startsWith(name + '='));
  return m ? decodeURIComponent(m.slice(name.length + 1)) : null;
}

let csrfLoading: Promise<void> | null = null;

async function ensureCsrf(): Promise<string | null> {
  if (!readCookie('XSRF-TOKEN')) {
    csrfLoading ??= fetch('/api/v1/auth/csrf', { credentials: 'same-origin' }).then(() => undefined);
    await csrfLoading;
    csrfLoading = null;
  }
  return readCookie('XSRF-TOKEN');
}

type Options = { headers?: Record<string, string>; signal?: AbortSignal };

async function request<T>(method: string, url: string, body?: unknown, opts: Options = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json', ...opts.headers };
  if (method !== 'GET') {
    const token = await ensureCsrf();
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const res = await fetch(url, {
    method,
    headers,
    credentials: 'same-origin',
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: opts.signal,
  });
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  let json: unknown = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  if (!res.ok) {
    const err = new ApiError(res.status, json as Record<string, unknown>, `Request failed (${res.status})`);
    if (res.status === 401 && !url.endsWith('/auth/login') && !url.endsWith('/auth/me')) {
      window.dispatchEvent(new CustomEvent('los:unauthorized'));
    }
    if (err.code === 'PASSWORD_CHANGE_REQUIRED') {
      window.dispatchEvent(new CustomEvent('los:password-change'));
    }
    throw err;
  }
  return json as T;
}

export const api = {
  get: <T>(url: string, opts?: Options) => request<T>('GET', url, undefined, opts),
  post: <T>(url: string, body?: unknown, opts?: Options) => request<T>('POST', url, body ?? {}, opts),
  put: <T>(url: string, body?: unknown, opts?: Options) => request<T>('PUT', url, body ?? {}, opts),
  del: <T>(url: string, opts?: Options) => request<T>('DELETE', url, undefined, opts),
};

/** Builds a query string, skipping empty values. */
export function qs(params: Record<string, string | number | boolean | null | undefined>): string {
  const p = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') p.set(k, String(v));
  });
  const s = p.toString();
  return s ? `?${s}` : '';
}

/** Random idempotency key for one user action (re-used if the same action is retried). */
export function newIdempotencyKey(prefix: string): string {
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  return `${prefix}-${Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')}`;
}
