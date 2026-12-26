import { beforeEach, describe, expect, it, vi } from 'vitest';

const state = vi.hoisted(() => ({ request: null as any, response: null as any, create: vi.fn(), acquire: vi.fn() }));
vi.mock('axios', () => ({ default: { create: (...args: any[]) => {
  state.create(...args);
  return { interceptors: { request: { use: (fn: any) => { state.request = fn; } }, response: { use: (fn: any) => { state.response = fn; } } } };
} } }));
vi.mock('./entraToken', () => ({ createEntraTokenProvider: state.acquire }));
import { createApiClient, clearCurrentSessionId } from './apiClient';

describe('backend-managed Entra requests', () => {
  beforeEach(() => { clearCurrentSessionId(); vi.clearAllMocks(); });
  it('uses cookies and never creates a browser token provider', async () => {
    createApiClient({ mode: 'backend' });
    expect(state.create).toHaveBeenCalledWith({ baseURL: '/api', withCredentials: true });
    expect(state.acquire).not.toHaveBeenCalled();
    const request = await state.request({ method: 'get', headers: { authorization: 'forged' } });
    expect(request.headers.authorization).toBeUndefined();
  });
  it('echoes session and CSRF proof on writes and clears both when sign-in expires', async () => {
    createApiClient({ mode: 'backend' });
    state.response({ headers: { 'x-session-id': 'bound-session', 'x-csrf-token': 'csrf-proof' } });
    let request = await state.request({ method: 'post', headers: {} });
    expect(request.headers['x-session-id']).toBe('bound-session');
    expect(request.headers['X-CSRF-Token']).toBe('csrf-proof');
    clearCurrentSessionId();
    request = await state.request({ method: 'post', headers: {} });
    expect(request.headers['x-session-id']).toBeUndefined();expect(request.headers['X-CSRF-Token']).toBeUndefined();
  });
});
