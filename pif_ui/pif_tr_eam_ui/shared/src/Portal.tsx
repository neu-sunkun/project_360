import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { QueryClient, QueryClientProvider, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, request, setCsrf } from './api';
import type { Session } from './api';

export { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
export function Portal({ portal, children }: { portal: 'tr' | 'eam'; children: (session: Session) => ReactNode }) {
  const [client] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false, staleTime: 15000 }, mutations: { retry: false } } }));
  return <QueryClientProvider client={client}><SessionGate portal={portal}>{children}</SessionGate></QueryClientProvider>;
}
function SessionGate({ portal, children }: { portal: 'tr' | 'eam'; children: (session: Session) => ReactNode }) {
  const cache = useQueryClient();
  const session = useQuery({ queryKey: ['session', portal], queryFn: async ({ signal }) => {
    const value = await request<Session>(`/api/portal/${portal}/session`, { signal });
    if (value.portal !== portal || typeof value.csrf !== 'string' || typeof value.authorized !== 'boolean') throw new Error('Invalid session response.');
    setCsrf(value.csrf); return value;
  } });
  useEffect(() => {
    const expired = () => { setCsrf(''); cache.removeQueries({ predicate: q => q.queryKey[0] !== 'session' });
      cache.setQueryData(['session', portal], null); void cache.invalidateQueries({ queryKey: ['session', portal] }); };
    window.addEventListener('pif:signout', expired);
    return () => window.removeEventListener('pif:signout', expired);
  }, [cache, portal]);
  if (session.isPending) return <main className="login-card" aria-busy="true"><h1>Checking sign-in…</h1></main>;
  if (!session.data) {
    const signInCode = session.error instanceof ApiError && session.error.status === 401 ? session.error.code : null;
    const signedOut = signInCode !== null;
    const signInAgain = signInCode === 'SIGN_IN_AGAIN';
    const returnTo = location.pathname + location.search + location.hash;
    const message = signInCode === 'SESSION_EXPIRED' ? 'Your session has ended. Please sign in with your password.'
      : signInAgain ? 'Your session timed out.'
      : signedOut ? 'Sign in with your Microsoft account to continue.' : session.error?.message ?? 'Please sign in to continue.';
    return <main className="login-card"><div className="login-brand">PIF</div><h1>{portal === 'tr' ? 'TR Login' : 'EAM Login'}</h1>
      <p>{message}</p>
      {location.search.includes('auth_error=') && <p role="alert">Microsoft sign-in did not complete. Please try again.</p>}
      <a className="portal-primary" href={`/api/portal/${portal}/auth/login?returnTo=${encodeURIComponent(returnTo)}`}>{signInAgain ? 'Sign in again' : 'Sign in with Microsoft'}</a>
      {signInAgain && <form method="post" action={`/api/portal/${portal}/auth/switch`}>
        <input type="hidden" name="returnTo" value={returnTo} />
        <button type="submit">Sign in with other account</button>
      </form>}
      {!signedOut && <button type="button" onClick={() => void session.refetch()}>Try again</button>}</main>;
  }
  async function logout() {
    try { await request(`/api/portal/${portal}/auth/logout`, { method: 'POST' }); setCsrf(''); cache.clear(); location.assign('/'); }
    catch { void session.refetch(); }
  }
  return <><header className="site-header"><div className="portal-header">
    <div className="brand"><span className="brand-mark">PIF</span><span className="brand-label">{portal === 'tr' ? 'Order notices' : 'EAM notices'}</span></div>
    <div className="portal-user"><span className="staff-details">{session.data.name}</span><button type="button" onClick={() => void logout()}>Sign out</button></div>
    </div></header>
    {session.data.authorized ? children(session.data) : <main className="login-card"><h1>Access not configured</h1>
      <p>Your Microsoft sign-in succeeded. An administrator must assign your {portal === 'tr' ? 'TR code' : 'EAM firm'} before you can view records.</p>
      <button onClick={() => void session.refetch()}>Check access again</button></main>}</>;
}
export function ErrorMessage({ error }: { error: Error | null }) {
  return error ? <p className="portal-error" role="alert">{error.message}</p> : null;
}
