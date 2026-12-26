import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Portal } from '../src/Portal';
import { request } from '../src/api';
import TrApp from '../../TR/src/LiveApp';
import EamApp from '../../EAM/src/LiveApp';

const session = { name: 'Synthetic user', portal: 'tr', authorized: true, csrf: 'synthetic-csrf', scope: 'SYN-TR', binding: 'synthetic-binding', workflowCommandsEnabled: false };
function reply(value: unknown, status = 200) { return new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } }); }
beforeEach(() => { history.replaceState(null, '', '/'); vi.spyOn(window, 'confirm').mockReturnValue(true); });
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });
describe('shared confidential sign-in', () => {
  it('shows Microsoft sign-in without exposing protected content', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => reply({ code: 'SIGN_IN_REQUIRED' }, 401)));
    render(<Portal portal="tr">{() => <p>Protected orders</p>}</Portal>);
    const link = await screen.findByRole('link', { name: 'Sign in with Microsoft' });
    expect(link.getAttribute('href')).toContain('/api/portal/tr/auth/login?returnTo=');
    expect(screen.queryByRole('button', { name: 'Sign in with other account' })).toBeNull();
    expect(screen.queryByText('Protected orders')).toBeNull();
  });
  it.each(['tr', 'eam'] as const)('shows the ended-session message and normal login link for %s', async portal => {
    vi.stubGlobal('fetch', vi.fn(async () => reply({ code: 'SESSION_EXPIRED' }, 401)));
    render(<Portal portal={portal}>{() => <p>Protected orders</p>}</Portal>);
    await screen.findByText('Your session has ended. Please sign in with your password.');
    expect(screen.getByRole('link', { name: 'Sign in with Microsoft' }).getAttribute('href'))
      .toBe(`/api/portal/${portal}/auth/login?returnTo=%2F`);
    expect(screen.queryByRole('button', { name: 'Sign in with other account' })).toBeNull();
    expect(screen.queryByText('Protected orders')).toBeNull();
  });
  it.each(['tr', 'eam'] as const)('offers normal login and an account-switch form after %s idle timeout', async portal => {
    history.replaceState(null, '', '/?view=notices#/review/synthetic');
    vi.stubGlobal('fetch', vi.fn(async () => reply({ code: 'SIGN_IN_AGAIN' }, 401)));
    render(<Portal portal={portal}>{() => <p>Protected orders</p>}</Portal>);
    await screen.findByText('Your session timed out.');
    expect(screen.getByRole('link', { name: 'Sign in again' }).getAttribute('href'))
      .toBe(`/api/portal/${portal}/auth/login?returnTo=${encodeURIComponent('/?view=notices#/review/synthetic')}`);
    const switchButton = screen.getByRole('button', { name: 'Sign in with other account' });
    const form = switchButton.closest('form')!;
    expect(switchButton.getAttribute('type')).toBe('submit');
    expect(form.getAttribute('method')).toBe('post');
    expect(form.getAttribute('action')).toBe(`/api/portal/${portal}/auth/switch`);
    expect(form.querySelector('input[type="hidden"][name="returnTo"]')?.getAttribute('value'))
      .toBe('/?view=notices#/review/synthetic');
    expect(screen.queryByRole('link', { name: 'Sign in with Microsoft' })).toBeNull();
    expect(screen.queryByText('Protected orders')).toBeNull();
  });
  it('keeps the Microsoft auth-error alert with session-state messaging', async () => {
    history.replaceState(null, '', '/?auth_error=login');
    vi.stubGlobal('fetch', vi.fn(async () => reply({ code: 'SIGN_IN_AGAIN' }, 401)));
    render(<Portal portal="tr">{() => <p>Protected orders</p>}</Portal>);
    await screen.findByText('Your session timed out.');
    expect(screen.getByRole('alert').textContent).toBe('Microsoft sign-in did not complete. Please try again.');
  });
  it('keeps Try again for non-401 errors and reloads the session', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(reply({ code: 'UNAVAILABLE', message: 'Sign-in is temporarily unavailable.' }, 503))
      .mockResolvedValueOnce(reply({ code: 'SIGN_IN_REQUIRED' }, 401));
    vi.stubGlobal('fetch', fetch);
    render(<Portal portal="eam">{() => <p>Protected orders</p>}</Portal>);
    await screen.findByText('Sign-in is temporarily unavailable.');
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    await screen.findByText('Sign in with your Microsoft account to continue.');
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull();
    expect(fetch).toHaveBeenCalledTimes(2);
  });
  it('requires an explicit mapping after successful Microsoft sign-in', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => reply({ ...session, authorized: false })));
    render(<Portal portal="tr">{() => <p>Protected orders</p>}</Portal>);
    await screen.findByRole('heading', { name: 'Access not configured' });
    expect(screen.queryByText('Protected orders')).toBeNull();
  });
  it('clears protected views when a data read reports session expiry', async () => {
    let expired = false;
    vi.stubGlobal('fetch', vi.fn(async (input: string) => input.endsWith('/session')
      ? reply(expired ? { code: 'SIGN_IN_REQUIRED' } : session, expired ? 401 : 200) : reply({}, 401)));
    render(<Portal portal="tr">{() => <button onClick={() => { expired = true; void request('/api/portal/tr/orders').catch(() => {}); }}>Read protected orders</button>}</Portal>);
    fireEvent.click(await screen.findByRole('button', { name: 'Read protected orders' }));
    await screen.findByRole('link', { name: 'Sign in with Microsoft' });
    expect(screen.queryByRole('button', { name: 'Read protected orders' })).toBeNull();
  });
  it('sends session cookies and CSRF on writes, never an Entra bearer token', async () => {
    const fetch = vi.fn(async (path: string) => reply(path.endsWith('/session') ? session : { accepted: true }));
    vi.stubGlobal('fetch', fetch);
    render(<Portal portal="tr">{() => <button onClick={() => void request('/api/portal/tr/write', { method: 'POST', body: '{}' })}>Write</button>}</Portal>);
    fireEvent.click(await screen.findByRole('button', { name: 'Write' }));
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
    const options = fetch.mock.calls[1][1] as RequestInit;
    expect(options.credentials).toBe('same-origin');
    expect(new Headers(options.headers).get('X-CSRF-Token')).toBe(session.csrf);
    expect(new Headers(options.headers).has('Authorization')).toBe(false);
  });
});
describe('live portal data', () => {
  it('renders actual TR API records without sample orders', async () => {
    vi.stubGlobal('fetch', vi.fn(async (path: string) => reply(path.endsWith('/session') ? session : {
      items: [{ id: '11111111-1111-4111-8111-111111111111', caseNumber: 'SYN-CASE', reference: 'PIF-2026-11-0001', businessStatus: 'AWAITING_REVIEW', product: 'Synthetic product', clientNames: ['Alicia Tan'], clients: [{ name: 'Alicia Tan', accountNumber: '0123456' }], receivedAt: '2026-11-04T00:00:00Z', blockingChecks: 0, status: 'AWAITING_VERIFICATION' }], totalElements: 1,
    })));
    render(<TrApp />);
    await screen.findByRole('rowheader', { name: 'PIF-2026-11-0001' });
    expect(screen.getByText('Alicia Tan [0123456]', { exact: true })).toBeTruthy();
    expect(screen.getByText('PIF', { exact: true })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Review' }).getAttribute('href')).toContain('11111111-1111-4111-8111-111111111111');
  });
  it('defaults to Awaiting Review and filters Awaiting Acceptance on the server', async () => {
    const fetch = vi.fn(async (path: string) => reply(path.endsWith('/session') ? session : {
      items: path.includes('status=AWAITING_ACCEPTANCE') ? [{ id: '11111111-1111-4111-8111-111111111111', reference: 'PIF-2026-11-0002', product: 'Synthetic product', clientNames: ['Synthetic client'], receivedAt: '2026-11-04T00:00:00Z', blockingChecks: 1, status: 'SENT', businessStatus: 'AWAITING_ACCEPTANCE' }] : [], totalElements: path.includes('status=AWAITING_ACCEPTANCE') ? 1 : 0,
    }));
    vi.stubGlobal('fetch', fetch);render(<TrApp />);
    const defaultTab = await screen.findByRole('button', { name: 'Awaiting Review', exact: true });
    expect(defaultTab.getAttribute('aria-pressed')).toBe('true');
    await waitFor(() => expect(fetch.mock.calls.some(([path]) => path.includes('status=AWAITING_REVIEW'))).toBe(true));
    const tab = screen.getByRole('button', { name: 'Awaiting Acceptance', exact: true });
    fireEvent.click(tab);
    await screen.findByRole('rowheader', { name: 'PIF-2026-11-0002' });
    expect(tab.getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByText('1 check', { exact: true })).toBeTruthy();
  });
  it('records acceptance at the exact version and refreshes the outstanding list', async () => {
    let accepted = false;
    const fetch = vi.fn(async (path: string, options?: RequestInit) => {
      if (path.endsWith('/session')) return reply({ ...session, portal: 'eam', scope: 'SYN-FIRM' });
      if (options?.method === 'POST') { expect(JSON.parse(options.body as string)).toEqual({ version: 3 }); accepted = true; return reply({ accepted: true }); }
      return reply({ items: accepted ? [] : [{ id: 'synthetic-notice', orderId: 'SYN-ORDER', version: 3, account: '0123456', client: 'Alicia Tan', product: 'Synthetic product', receivedAt: '2026-11-03T00:00:00Z', queuedAt: '2026-11-04T00:00:00Z', acceptedAt: null }], totalElements: accepted ? 0 : 1 });
    });
    vi.stubGlobal('fetch', fetch);render(<EamApp />);
    const selectAll = await screen.findByRole('checkbox', { name: 'Select all outstanding notices' });
    expect(screen.getByText('Alicia Tan [0123456]', { exact: true })).toBeTruthy();
    await waitFor(() => expect(selectAll.hasAttribute('disabled')).toBe(false));
    fireEvent.click(selectAll);
    expect((screen.getByRole('checkbox', { name: 'Select notice synthetic-notice' }) as HTMLInputElement).checked).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Accept selected' }));
    await screen.findByText('No outstanding notices.');
    expect(accepted).toBe(true);
  });
});
