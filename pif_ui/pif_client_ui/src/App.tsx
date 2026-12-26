import { useEffect, useRef, useState } from 'react';

// Keep the bearer token in memory only; strip it before making any requests.
const token = new URLSearchParams(location.hash.slice(1)).get('t') ?? '';
history.replaceState(history.state, '', location.pathname + location.search);
const validToken = /^[A-Za-z0-9_-]{43}$/.test(token);
type Summary = { state: 'PENDING'; clientName: string; reference: string; accountMasked: string; noticeSentAt: string; expiresAt: string };
type Result = Summary | { state: 'ACCEPTED'; acceptedAt?: string } | { state: 'EXPIRED' | 'CLOSED' };
type Screen = Result | { state: 'LOADING' | 'INVALID' | 'RATE_LIMITED' | 'ERROR' };
const expiryFormat = new Intl.DateTimeFormat('en-SG', { timeZone: 'Asia/Singapore', day: 'numeric', month: 'long', year: 'numeric' });
const dateFormat = new Intl.DateTimeFormat('en-SG', { timeZone: 'Asia/Singapore', day: 'numeric', month: 'long', year: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
function Timestamp({ value }: { value: string }) {
  return <time dateTime={value}>{dateFormat.formatToParts(new Date(value)).map(part => part.type === 'literal' && part.value.includes('at') ? ', ' : part.value).join('')} SGT</time>;
}
function parseResult(value: unknown): Result {
  if (!value || typeof value !== 'object') throw new Error('Invalid response');
  const data = value as Record<string, unknown>;
  const isDate = (key: string) => typeof data[key] === 'string' && Number.isFinite(Date.parse(data[key]));
  if (data.state === 'PENDING' && ['clientName', 'reference', 'accountMasked'].every(key => typeof data[key] === 'string') && isDate('noticeSentAt') && isDate('expiresAt')) return data as Summary;
  if (data.state === 'ACCEPTED' && (data.acceptedAt === undefined || isDate('acceptedAt'))) return data as Result;
  if (data.state === 'EXPIRED' || data.state === 'CLOSED') return { state: data.state };
  throw new Error('Invalid response');
}
export default function App() {
  const [screen, setScreen] = useState<Screen>({ state: validToken ? 'LOADING' : 'INVALID' });
  const [confirming, setConfirming] = useState(false);
  const acceptButton = useRef<HTMLButtonElement>(null);
  const confirmButton = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (confirming) confirmButton.current?.focus();
  }, [confirming]);
  const [accepting, setAccepting] = useState(false);
  const busy = useRef(false);
  async function request(action: 'view' | 'accept') {
    if (!validToken || busy.current) return;
    busy.current = true;
    if (action === 'view') setConfirming(false);
    if (action === 'accept') setAccepting(true);
    else setScreen({ state: 'LOADING' });
    try {
      const configResponse = await fetch('/config.json', { credentials: 'omit', cache: 'no-store' });
      if (!configResponse.ok) throw new Error('Configuration unavailable');
      const config = await configResponse.json();
      if (typeof config.apiBaseUrl !== 'string') throw new Error('Invalid configuration');
      const origin = new URL(config.apiBaseUrl, location.origin);
      if (!['http:', 'https:'].includes(origin.protocol) || origin.username || origin.password || origin.pathname !== '/' || origin.search || origin.hash) throw new Error('Invalid gateway origin');
      const response = await fetch(`${origin.origin}/api/public/pif/acceptance/${action}`, {
        method: 'POST', credentials: 'omit', cache: 'no-store',
        headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ token }),
      });
      if (response.ok) {
        const result = parseResult(await response.json());
        if (action === 'accept' && (result.state !== 'ACCEPTED' || !result.acceptedAt)) throw new Error('Invalid acceptance response');
        setScreen(result);
      } else {
        const states = { 404: 'INVALID', 410: 'EXPIRED', 409: 'CLOSED', 429: 'RATE_LIMITED' } as const;
        setScreen({ state: states[response.status as keyof typeof states] ?? 'ERROR' });
      }
    } catch {
      setScreen({ state: 'ERROR' });
    } finally {
      busy.current = false;
      setAccepting(false);
    }
  }
  useEffect(() => { void request('view'); }, []);
  const headings = { LOADING: 'Loading your order notice', PENDING: 'Confirm receipt of your order notice', ACCEPTED: 'Order accepted', EXPIRED: 'This link has expired', CLOSED: 'This order is no longer available', INVALID: 'Invalid link', RATE_LIMITED: 'Please try again shortly', ERROR: 'Service temporarily unavailable' };
  return <>
    <header className="site-header"><div className="header-content">
      {screen.state === 'PENDING' && <strong className="client-name">{screen.clientName}</strong>}
      <span className="page-label">Order notice</span>
    </div></header>
    <main className="page-content">
      <section className={`notice-card${screen.state === 'PENDING' ? ' pending-card' : ''}`} aria-labelledby="notice-heading" aria-busy={screen.state === 'LOADING' || accepting}>
        {screen.state === 'PENDING' ? <>
          <div className="summary-column">
            <h1 id="notice-heading">{headings.PENDING}</h1>
            <p className="introduction">An order has been placed on your account. Please check the details in the notice emailed to you, then confirm receipt below.</p>
            <dl className="order-summary">
              <div><dt>Reference</dt><dd className="reference">{screen.reference}</dd></div>
              <div><dt>Account</dt><dd>{screen.accountMasked}</dd></div>
              <div><dt>Notice sent</dt><dd><Timestamp value={screen.noticeSentAt} /></dd></div>
            </dl>
          </div>
          <div className="action-column">
            <p className="information-box">The order details are in the email sent to you, which is the record of what was issued. This page does not repeat them. If anything does not match your instruction, contact your trading representative instead of accepting.</p>
            {confirming ? <div className="confirm-panel" role="region" aria-labelledby="confirm-heading" aria-live="polite">
              <h2 id="confirm-heading">Accept order {screen.reference}?</h2>
              <p>Only accept if the details in the email match your instruction.</p>
              <div className="confirm-buttons">
                <button ref={confirmButton} type="button" disabled={accepting} onClick={() => void request('accept')}>{accepting ? 'Accepting…' : 'Yes, accept order'}</button>
                <button className="secondary" type="button" disabled={accepting} onClick={() => { setConfirming(false); requestAnimationFrame(() => acceptButton.current?.focus()); }}>Go back</button>
              </div>
            </div> : <button ref={acceptButton} type="button" onClick={() => setConfirming(true)}>Accept order</button>}
            <p className="validity-note">This link can be used once and is valid until <time dateTime={screen.expiresAt}>{expiryFormat.format(new Date(screen.expiresAt))}</time>. Accepting records the date and time against your order record.</p>
          </div>
        </> : <>
          {screen.state === 'ACCEPTED' && <div className="done-mark" aria-hidden="true"><svg width="34" height="34" viewBox="0 0 20 20"><path d="M4 10.5l4 4 8-9" fill="none" stroke="currentColor" strokeWidth="2.6" /></svg></div>}
          <h1 id="notice-heading" aria-live="polite">{headings[screen.state]}</h1>
          {screen.state === 'LOADING' && <p role="status">Please wait while we retrieve your notice.</p>}
          {screen.state === 'ACCEPTED' && <div role="status"><p>{screen.acceptedAt ? <>Your acceptance was recorded on <strong className="accepted-time"><Timestamp value={screen.acceptedAt} /></strong></> : 'Your acceptance has been recorded.'}</p><p className="validity-note">You can close this page. Nothing else is needed from you.</p></div>}
          {screen.state === 'EXPIRED' && <p>Contact your trading representative for a new link.</p>}
          {screen.state === 'CLOSED' && <p>You can no longer accept this order. Contact your trading representative if you need help.</p>}
          {screen.state === 'INVALID' && <p>Open the complete link from your order notice email. If it still does not work, contact your trading representative.</p>}
          {(screen.state === 'RATE_LIMITED' || screen.state === 'ERROR') && <><p role="alert">{screen.state === 'RATE_LIMITED' ? 'Too many requests. Wait a moment before retrying.' : 'We could not check the result. Retry to retrieve the latest status before accepting again.'}</p><button type="button" onClick={() => void request('view')}>Retry</button></>}
        </>}
      </section>
      <footer className="security-note">This page will never ask for your password or payment details. If you did not expect this notice, contact your trading representative using your usual contact details.</footer>
    </main>
  </>;
}
