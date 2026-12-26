import { useState, useSyncExternalStore } from 'react';
import { Portal, ErrorMessage, useQuery, useMutation, useQueryClient } from '@pif/portal';
import { request } from '@pif/portal/api';
import type { Detail, Page, Preview, Summary } from '@pif/portal/api';
import { getHash, subscribeToNavigation } from './navigation';
import { extractedFields, initialExtractedFields, parseNotional, serializeExtractedFields, serializeUnderlyings } from './extractedFields';
import '@pif/portal/styles.css';
import './extractedFields.css';

const base = '/api/portal/tr/orders';
const views = [
  { value: 'AWAITING_REVIEW', label: 'Awaiting Review' },
  { value: 'AWAITING_ACCEPTANCE', label: 'Awaiting Acceptance' },
  { value: 'RETURNED_FOR_CORRECTION', label: 'Returned for Correction' },
  { value: 'COMPLETED', label: 'Completed' },
];
function statusLabel(status: string) {
  const stage = ({ RECEIVED: 'AWAITING_REVIEW', AWAITING_VERIFICATION: 'AWAITING_REVIEW',
    SUBMITTED: 'AWAITING_ACCEPTANCE', SENT: 'AWAITING_ACCEPTANCE', RETURNED: 'RETURNED_FOR_CORRECTION' } as Record<string, string>)[status] ?? status;
  return views.find(view => view.value === stage)?.label ?? status;
}
export default function LiveApp() { return <Portal portal="tr">{session => <Orders scope={session.scope} commands={session.workflowCommandsEnabled === true} />}</Portal>; }
function Orders({ scope, commands }: { scope: string; commands: boolean }) {
  const hash = useSyncExternalStore(subscribeToNavigation, getHash, () => '');
  const match = /^#\/review\/([0-9a-f-]{36})$/i.exec(hash);
  const [status, setStatus] = useState('AWAITING_REVIEW');
  const [page, setPage] = useState(0);
  const list = useQuery({ queryKey: ['orders', scope, status, page], queryFn: ({ signal }) => request<Page<Summary>>(`${base}?status=${status}&page=${page}`, { signal }), enabled: !match });
  if (match) return <Review key={match[1]} id={match[1]} commands={commands} />;
  return <main className="page-content"><h1>Awaiting your review</h1>
    <p className="introduction">Orders assigned to TR {scope}. Review and save changes before approving.</p>
    <div className="catalogue-toolbar"><div className="view-switcher" role="group" aria-label="Order view">
      {views.map(view => <button key={view.value} type="button" className={`view-button${status === view.value ? ' active' : ''}`}
        aria-pressed={status === view.value} onClick={() => { setStatus(view.value); setPage(0); }}>{view.label}</button>)}
    </div><button type="button" className="view-button" disabled={list.isFetching} onClick={() => void list.refetch()}>Refresh</button></div>
    <ErrorMessage error={list.error} />{list.isPending && <p role="status">Loading orders…</p>}
    {list.data && <><section className="orders-panel"><div className="table-scroll" tabIndex={0} role="region" aria-label="Your orders"><table>
      <caption className="visually-hidden">Orders assigned to your TR code</caption>
      <colgroup><col className="reference-column" /><col className="client-column" /><col className="product-column" /><col className="received-column" /><col className="check-column" /><col className="action-column" /></colgroup>
      <thead><tr><th scope="col">Reference</th><th scope="col">Client</th><th scope="col">Product</th><th scope="col">Received</th><th scope="col">Status / Checks</th><th scope="col">Action</th></tr></thead>
      <tbody>{list.data.items.map(order => <tr key={order.id}><th scope="row" className="order-reference">{order.reference ?? order.caseNumber ?? order.id}</th>
        <td>{order.clients ? order.clients.map(client => `${client.name} [${client.accountNumber}]`).join(', ') : order.clientNames.join(', ')}</td><td>{order.product}</td><td><time dateTime={order.receivedAt}>{new Date(order.receivedAt).toLocaleString()}</time></td>
        <td><span className={`check-badge ${order.blockingChecks ? 'warning' : 'success'}`}>{statusLabel(order.businessStatus ?? order.status)}</span>
          {order.blockingChecks > 0 && <div>{order.blockingChecks} {order.blockingChecks === 1 ? 'check' : 'checks'}</div>}</td>
        <td className="action-cell"><a className="review-button" href={`#/review/${order.id}`}>Review</a></td></tr>)}</tbody></table>
      {!list.data.items.length && <p className="portal-preview">No orders in this view.</p>}</div>
      <p className="table-note">Missing or unmatched information must be corrected before submission.</p></section>
      <div className="portal-actions"><button disabled={!page || list.isFetching} onClick={() => setPage(page - 1)}>Previous</button>
        <span>Page {page + 1} · {list.data.totalElements} orders</span><button disabled={(page + 1) * 25 >= list.data.totalElements || list.isFetching} onClick={() => setPage(page + 1)}>Next</button></div></>}
    <footer className="security-note">Only orders assigned to your TR code are shown. Review the extracted information before submitting.</footer>
  </main>;
}
function Review({ id, commands }: { id: string; commands: boolean }) {
  const [message, setMessage] = useState('');
  const detail = useQuery({ queryKey: ['order', id], queryFn: ({ signal }) => request<Detail>(`${base}/${id}`, { signal }) });
  return <main className="review-page"><nav className="breadcrumbs" aria-label="Breadcrumb"><a href="#/">Order notices</a><span> › Review</span></nav>
    <ErrorMessage error={detail.error} />{detail.isPending && <p role="status">Loading order…</p>}
    {detail.data && <ReviewForm key={`${id}:${detail.data.version}:${detail.data.status}`} order={detail.data} commands={commands} message={message} setMessage={setMessage} />}</main>;
}
function ReviewForm({ order, commands, message, setMessage }: { order: Detail; commands: boolean; message: string; setMessage: (message: string) => void }) {
  const cache = useQueryClient();
  const initial = initialExtractedFields(order);
  const [draft, setDraft] = useState(initial);
  const [note, setNote] = useState('');
  const [preview, setPreview] = useState<Preview | null>(null);
  const dirty = JSON.stringify(initial) !== JSON.stringify(draft);
  const notionalErrors = draft.clients.map(client => {
    try { parseNotional(client.notional); return ''; } catch (error) { return (error as Error).message; }
  });
  const underlyingErrors = draft.clients.map(client => {
    try { serializeUnderlyings(client.assets, client.spots); return ''; } catch (error) { return (error as Error).message; }
  });
  const invalid = notionalErrors.some(Boolean) || underlyingErrors.some(Boolean) || draft.clients.some(client =>
    extractedFields.some(([key]) => order.fields.some(field => field.key === (key === 'notional' ? 'size' : key) && field.mandatory) && !client[key].trim()));
  const editable = ['RECEIVED', 'AWAITING_VERIFICATION'].includes(order.status);
  const action = useMutation({ mutationFn: async (kind: 'save' | 'preview' | 'submit' | 'return') => {
    setMessage('');
    if (kind === 'preview') { const value = await request<Preview>(`${base}/${order.id}/preview`, { method: 'POST' }); setPreview(value); return null; }
    const path = kind === 'save' ? 'fields' : kind;
    const body = kind === 'save' ? serializeExtractedFields(order, draft) : kind === 'submit'
      ? { version: order.version, templateVersions: preview?.templateVersions } : { version: order.version, note };
    return request<Detail>(`${base}/${order.id}/${path}`, { method: kind === 'save' ? 'PUT' : 'POST', body: JSON.stringify(body) });
  }, onSuccess: (value, kind) => {
    if (value) cache.setQueryData(['order', order.id], value);
    setMessage(kind === 'save' ? 'Draft saved.' : kind === 'preview' ? 'Review the email previews below before approving.' : kind === 'submit' ? 'Order submitted to the workflow.' : 'Order returned for correction.');
    void cache.invalidateQueries({ queryKey: ['orders'] });
  } });
  const blocked = action.isPending;
  const generalFlags = order.flags.filter(flag => !order.clients.some(client => client.accountNumber === flag.field));
  return <div className="review-layout"><aside className="instruction-card"><h2>Instruction as received</h2>
    <dl className="instruction-meta"><dt>From</dt><dd>{order.email.from}</dd><dt>Received</dt><dd><time dateTime={order.email.receivedAt}>{new Date(order.email.receivedAt).toLocaleString()}</time></dd><dt>Subject</dt><dd>{order.email.subject}</dd></dl>
    <pre className="instruction-text">{order.email.body}</pre></aside>
    <section className="review-card"><h1>Review and approve</h1><p className="review-introduction">{order.reference ?? order.id} · TR {order.trCode} · {statusLabel(order.businessStatus ?? order.status)} · Revision {order.version}</p>
      <p className="review-information">Client identity and ownership are checked by the backend. Save your changes, then preview the emails before submitting.</p>
      <fieldset className="portal-fields extracted-panel" disabled={blocked || !editable}><legend>Extracted fields</legend>
        <p className="extracted-hint">Filled in after an extraction, one set per client.</p>
        {draft.clients.map((client, index) => <div className="extracted-client" key={index}>
          {draft.clients.length > 1 && <h3 className="extracted-client-heading">Client {index + 1} of {draft.clients.length} · {order.clients[index]?.name || client.accountNumber}</h3>}
          <div className="review-fields extracted-grid">
          {extractedFields.map(([key, label]) => {
            const value = client[key];
            const mandatoryKey = key === 'notional' ? 'size' : key;
            const mandatory = order.fields.some(field => field.key === mandatoryKey && field.mandatory);
            const missing = mandatory && !value.trim();
            const error = key === 'notional' ? notionalErrors[index] : key === 'assets' || key === 'spots' ? underlyingErrors[index] : '';
            const warningId = `extracted-${index}-${key}-warning`;
            return <label className="field" key={key}>{label}{mandatory ? ' *' : ''}
              <input required={mandatory} className={missing || error ? 'missing-input' : undefined}
                aria-invalid={missing || !!error} aria-describedby={missing || error ? warningId : undefined}
                value={value} onChange={event => {
                  const value = event.target.value;
                  setDraft({ clients: draft.clients.map((item, i) => i === index ? { ...item, [key]: value } : item) });
                  setPreview(null);
                  setMessage('');
                }} />
              {(missing || error) && <span className="field-warning" id={warningId}>{error || 'Required.'}</span>}
            </label>;
          })}
          </div>
          {order.clients[index] && order.flags.some(flag => flag.field === order.clients[index].accountNumber) && <ul>{order.flags.filter(flag => flag.field === order.clients[index]?.accountNumber).map((flag, i) => <li key={i}>{flag.message}</li>)}</ul>}
        </div>)}
      </fieldset>
      {generalFlags.length > 0 && <ul>{generalFlags.map((f, i) => <li key={i}>{f.message}</li>)}</ul>}
      <ErrorMessage error={action.error} /><p role="status">{message}</p>
      <div className="portal-actions"><button disabled={blocked || !editable || !dirty || invalid} onClick={() => action.mutate('save')}>Save draft</button>
        <button disabled={blocked || dirty || !order.canSubmit} onClick={() => action.mutate('preview')}>Preview emails</button>
        <button className="approve-button" disabled={!commands || blocked || dirty || !order.canSubmit || !preview || preview.problems.length > 0}
          onClick={() => { if (window.confirm('Submit this saved order to the workflow and queue its notices?')) action.mutate('submit'); }}>Approve and send</button>
      </div>
      {order.status === 'AWAITING_VERIFICATION' && <><label className="field">Reason for return<textarea disabled={blocked} maxLength={2000} value={note} onChange={e => { setNote(e.target.value); setMessage(''); }} /></label>
        <div className="portal-actions"><button disabled={!commands || blocked || !note.trim()} onClick={() => action.mutate('return')}>Return for correction</button></div></>}
      {!commands && <p className="review-information">Draft saving is available. Submission and return are unavailable until the secured Workflow connection is configured.</p>}
      {preview && <section aria-label="Email previews"><h2>Email previews</h2>{preview.problems.map((p, i) => <p role="alert" key={i}>{p.message}</p>)}
        {preview.emails.map((email, i) => <article key={i} className="portal-preview"><h3>{email.subject}</h3><p>Template {email.templateKey} · V{email.templateVersion}</p><pre className="instruction-text">{email.textBody}</pre></article>)}</section>}
    </section></div>;
}
