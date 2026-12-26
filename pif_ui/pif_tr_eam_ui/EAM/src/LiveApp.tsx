import { useState } from 'react';
import { Portal, ErrorMessage, useQuery, useMutation, useQueryClient } from '@pif/portal';
import { request } from '@pif/portal/api';
import type { Notice, Page } from '@pif/portal/api';
import '@pif/portal/styles.css';

export default function LiveApp() { return <Portal portal="eam">{session => <Notices firm={session.scope} />}</Portal>; }
function Notices({ firm }: { firm: string }) {
  const cache = useQueryClient();
  const [accepted, setAccepted] = useState(false);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [message, setMessage] = useState('');
  const notices = useQuery({ queryKey: ['notices', firm, accepted, page], queryFn: ({ signal }) => request<Page<Notice>>(`/api/portal/eam/notices?accepted=${accepted}&page=${page}`, { signal }) });
  const pageItems = notices.data?.items ?? [];
  const selectedOnPage = pageItems.filter(row => selected.has(row.id)).length;
  const allOnPageSelected = pageItems.length > 0 && selectedOnPage === pageItems.length;
  const accept = useMutation({ mutationFn: async (rows: Notice[]) => {
    setMessage('');
    // Each notice commits independently. On partial failure, refresh shows exactly what was recorded.
    for (const row of rows) await request(`/api/portal/eam/notices/${row.id}/accept`, { method: 'POST', body: JSON.stringify({ version: row.version }) });
    setMessage(`${rows.length} notice${rows.length === 1 ? '' : 's'} accepted.`);
  }, onSettled: () => { setSelected(new Set()); void cache.invalidateQueries({ queryKey: ['notices'] }); } });
  function confirm(rows: Notice[]) {
    if (rows.length && window.confirm(`Record acceptance of ${rows.length} notice${rows.length === 1 ? '' : 's'} for your firm?`)) accept.mutate(rows);
  }
  return <main className="page-content"><h1>{accepted ? 'Accepted notices' : 'Outstanding Notices'}</h1><p className="introduction">Firm {firm} · Only notices assigned to your firm are shown.</p>
    <div className="catalogue-toolbar"><div className="view-switcher" role="group" aria-label="Notice view">
      <button className={`view-button ${!accepted ? 'active' : ''}`} aria-pressed={!accepted} disabled={accept.isPending} onClick={() => { setAccepted(false); setPage(0); setSelected(new Set()); }}>Outstanding</button>
      <button className={`view-button ${accepted ? 'active' : ''}`} aria-pressed={accepted} disabled={accept.isPending} onClick={() => { setAccepted(true); setPage(0); setSelected(new Set()); }}>Accepted</button>
    </div><button className="view-button" disabled={notices.isFetching || accept.isPending} onClick={() => void notices.refetch()}>Refresh</button></div>
    <ErrorMessage error={notices.error ?? accept.error} />
    <p role="status">{message}</p>
    {notices.isPending && <p role="status">Loading notices…</p>}
    {notices.data && <><section className="notices-panel">
      <div className="table-scroll" tabIndex={0} role="region" aria-label="Your firm notices">
      <table className="notice-table">
        <caption className="visually-hidden">Notices assigned to your firm</caption>
        <colgroup>{!accepted && <col className="selection-column" />}<col className="reference-column" /><col className="client-column" /><col className="product-column" /><col className="sent-column" /><col className="action-column" /></colgroup>
        <thead>
          <tr>
            {!accepted && <th scope="col" className="checkbox-cell"><input type="checkbox" aria-label="Select all outstanding notices"
              checked={allOnPageSelected} disabled={accept.isPending || notices.isFetching || !pageItems.length}
              ref={input => { if (input) input.indeterminate = selectedOnPage > 0 && !allOnPageSelected; }}
              onChange={() => setSelected(allOnPageSelected ? new Set() : new Set(pageItems.map(row => row.id)))} /></th>}
            <th scope="col">Reference</th>
            <th scope="col">Client</th>
            <th scope="col">Product</th>
            <th scope="col">Received</th>
            <th scope="col">{accepted ? 'Accepted' : 'Action'}</th>
          </tr>
        </thead>
        <tbody>
          {notices.data.items.map(row => 
            <tr key={row.id} className={selected.has(row.id) ? 'selected-row' : undefined}>{!accepted && 
              <td className="checkbox-cell"><input type="checkbox" aria-label={`Select notice ${row.id}`} checked={selected.has(row.id)} disabled={accept.isPending} onChange={e => setSelected(previous => { const next = new Set(previous); if (e.target.checked) next.add(row.id); else next.delete(row.id); return next; })} /></td>}
            <th scope="row" className="notice-reference">{row.reference ?? row.orderId} · R{row.version}</th>
            <td>{row.client} [{row.account}]</td>
            <td>{row.product}</td><td>{new Date(row.receivedAt ?? row.queuedAt).toLocaleString()}</td>
            <td className="action-cell">{accepted ? row.acceptedAt && new Date(row.acceptedAt).toLocaleString() : <button className="accept-button" disabled={accept.isPending} onClick={() => confirm([row])}>Accept</button>}</td>
            </tr>)}
        </tbody>
      </table>
      {!notices.data.items.length && <p className="portal-preview">No {accepted ? 'accepted' : 'outstanding'} notices.</p>}
        </div>
      {!accepted && <div className="bulk-actions"><button className="accept-button bulk-button" disabled={!selected.size || accept.isPending || notices.isFetching} onClick={() => confirm(notices.data.items.filter(row => selected.has(row.id)))}>Accept selected</button>
        <p>Acceptance is recorded against your signed-in identity with the date and time.</p></div>}
      </section>
      <div className="portal-actions">
        <button disabled={!page || notices.isFetching || accept.isPending} onClick={() => { setPage(page - 1); setSelected(new Set()); }}>Previous</button>
        <span>Page {page + 1} · {notices.data.totalElements} notices</span>
        <button disabled={(page + 1) * 25 >= notices.data.totalElements || notices.isFetching || accept.isPending} onClick={() => { setPage(page + 1); setSelected(new Set()); }}>Next</button>
      </div></>}
    <footer className="security-note">Queued means the notice was handed to Notification for delivery. Refer to your notice email for the terms. Acceptance is recorded against your signed-in identity.</footer>
  </main>;
}
