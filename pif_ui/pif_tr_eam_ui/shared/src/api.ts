export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); }
}
let csrf = '';
export function setCsrf(value: string) { csrf = value; }
export async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers);
  if (options.body) headers.set('Content-Type', 'application/json');
  if (!['GET', 'HEAD', 'OPTIONS'].includes(options.method ?? 'GET')) headers.set('X-CSRF-Token', csrf);
  const response = await fetch(path, { ...options, headers, credentials: 'same-origin', cache: 'no-store',
    signal: options.signal ?? AbortSignal.timeout(30000) });
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    if (response.status === 401) { csrf = ''; if (!path.endsWith('/session')) window.dispatchEvent(new Event('pif:signout')); }
    throw new ApiError(response.status, error.code ?? 'REQUEST_FAILED', error.message ?? 'The request could not be completed.');
  }
  return response.json() as Promise<T>;
}
export type Session = { name: string; authorized: boolean; csrf: string; scope: string; binding: string; portal: 'tr' | 'eam'; workflowCommandsEnabled?: boolean };
export type Page<T> = { items: T[]; page: number; size: number; totalElements: number };
export type Summary = { id: string; status: string; reference?: string; businessStatus?: string; version: number; caseNumber?: string; product: string;
  receivedAt: string; clientNames: string[]; clients?: { name: string; accountNumber: string }[]; blockingChecks: number };
export type Detail = { id: string; status: string; reference?: string; businessStatus?: string; version: number; trCode: string; trName: string;
  email: { from: string; subject: string; receivedAt: string; body: string };
  fields: { key: string; label: string; value: string | null; mandatory: boolean; internal: boolean }[];
  underlyings?: { ticker: string; name: string | null; spot: string | null; source?: string }[];
  clients: { accountNumber: string; name: string; registered: boolean; trCode: string; currency?: string | null; amount?: number | string | null;
    terms?: { product: string | null; strike: string | null; tenor: string | null; coupon: string | null };
    underlyings?: NonNullable<Detail['underlyings']> }[];
  flags: { code: string; field?: string | null; message: string; blocking: boolean }[]; canSubmit: boolean };
export type Preview = { emails: { subject: string; textBody: string; templateKey: string; templateVersion: number }[];
  problems: { message: string }[]; templateVersions: Record<string, number> };
export type Notice = { id: string; orderId: string; reference?: string; version: number; account: string; client: string; product: string;
  queuedAt: string; receivedAt?: string; acceptedAt: string | null };
