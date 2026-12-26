import { useState } from 'react';

type Notice = {
  reference: string;
  client: string;
  account: string;
  product: string;
  sentDate: string;
  sentTime: string;
  sentAt: string;
  due: string;
  urgency: 'normal' | 'warning' | 'overdue';
};

const notices: Notice[] = [
  { reference: 'PIF-20261022-0417', client: '[CLIENT A]', account: '7024881', product: 'Fixed coupon note', sentDate: '22 Oct,', sentTime: '09:14', sentAt: '2026-10-22T09:14:00+08:00', due: '5 days left', urgency: 'normal' },
  { reference: 'PIF-20261021-0392', client: '[CLIENT B]', account: '7033310', product: 'Equity linked note', sentDate: '21 Oct,', sentTime: '14:02', sentAt: '2026-10-21T14:02:00+08:00', due: '4 days left', urgency: 'normal' },
  { reference: 'PIF-20261017-0310', client: '[CLIENT C]', account: '7047742', product: 'Fixed coupon note', sentDate: '17 Oct,', sentTime: '10:38', sentAt: '2026-10-17T10:38:00+08:00', due: 'Due tomorrow', urgency: 'warning' },
  { reference: 'PIF-20261014-0266', client: '[CLIENT D]', account: '7051095', product: 'Dual currency investment', sentDate: '14 Oct,', sentTime: '16:20', sentAt: '2026-10-14T16:20:00+08:00', due: 'Overdue, escalated', urgency: 'overdue' },
];

export default function App() {
  const [view, setView] = useState<'outstanding' | 'accepted'>('outstanding');
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [message, setMessage] = useState('');
  const allSelected = selected.size === notices.length;

  function toggleNotice(reference: string) {
    setSelected((previous) => {
      const next = new Set(previous);
      if (next.has(reference)) next.delete(reference);
      else next.add(reference);
      return next;
    });
    setMessage('');
  }

  function previewAcceptance() {
    setMessage('Static preview only. No notice acceptance has been recorded.');
  }

  return (
    <>
      <header className="site-header">
        <div className="header-content">
          <span className="firm-name">[FIRM NAME]</span>
          <span className="staff-details">[EAM STAFF NAME] · [EAM FIRM]</span>
        </div>
      </header>

      <main className="page-content">
        <h1>Outstanding Notices</h1>
        <p className="introduction">Notices awaiting your acceptance. Each is due within five business days of being sent.</p>

        <div className="view-switcher" role="group" aria-label="Notice view">
          <button className={view === 'outstanding' ? 'view-button active' : 'view-button'} type="button" aria-pressed={view === 'outstanding'} onClick={() => { setView('outstanding'); setMessage(''); }}>
            Outstanding ({notices.length})
          </button>
          <button className={view === 'accepted' ? 'view-button active' : 'view-button'} type="button" aria-pressed={view === 'accepted'} onClick={() => { setView('accepted'); setMessage(''); }}>
            Accepted
          </button>
        </div>

        <section className="notices-panel" aria-label={view === 'outstanding' ? 'Outstanding order notices' : 'Accepted order notices'}>
          {view === 'outstanding' ? (
            <>
              <div className="table-scroll" tabIndex={0} role="region" aria-label="Order notice table. Scroll horizontally on smaller screens.">
                <table>
                  <caption className="visually-hidden">Outstanding notices awaiting acceptance</caption>
                  <colgroup>
                    <col className="selection-column" /><col className="reference-column" /><col className="client-column" /><col className="product-column" /><col className="sent-column" /><col className="due-column" /><col className="action-column" />
                  </colgroup>
                  <thead>
                    <tr>
                      <th scope="col" className="checkbox-cell">
                        <input type="checkbox" aria-label="Select all outstanding notices" checked={allSelected} ref={(input) => { if (input) input.indeterminate = selected.size > 0 && !allSelected; }} onChange={() => { setSelected(allSelected ? new Set() : new Set(notices.map((notice) => notice.reference))); setMessage(''); }} />
                      </th>
                      <th scope="col">Reference</th><th scope="col">Client</th><th scope="col">Product</th><th scope="col">Sent</th><th scope="col">Due</th><th scope="col"><span className="visually-hidden">Action</span></th>
                    </tr>
                  </thead>
                  <tbody>
                    {notices.map((notice) => (
                      <tr key={notice.reference} className={selected.has(notice.reference) ? 'selected-row' : undefined}>
                        <td className="checkbox-cell"><input type="checkbox" aria-label={`Select notice ${notice.reference}`} checked={selected.has(notice.reference)} onChange={() => toggleNotice(notice.reference)} /></td>
                        <th scope="row" className="notice-reference">{notice.reference.slice(0, -4)}<br />{notice.reference.slice(-4)}</th>
                        <td>{notice.client} ·<br />{notice.account}</td>
                        <td>{notice.product}</td>
                        <td><time dateTime={notice.sentAt}>{notice.sentDate}<br />{notice.sentTime}</time></td>
                        <td><span className={`due-badge ${notice.urgency}`}>{notice.due}</span></td>
                        <td className="action-cell"><button className="accept-button" type="button" aria-label={`Accept notice ${notice.reference}`} onClick={previewAcceptance}>Accept</button></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div className="bulk-actions">
                <button className="accept-button bulk-button" type="button" disabled={selected.size === 0} onClick={previewAcceptance}>Accept selected</button>
                <p>Each acceptance is recorded against your signed-in user with the date and time.</p>
                <span className="visually-hidden" role="status">{selected.size} notices selected.</span>
              </div>
            </>
          ) : (
            <div className="empty-state"><h2>No accepted notices</h2><p>This static preview contains outstanding sample notices only.</p></div>
          )}
        </section>

        <p className="demo-message" role="status">{message}</p>

        <footer className="security-note">
          This page is behind an Entra login and shows only the clients under your firm. The order details are in the notice email sent to you and your client; this screen confirms acceptance and does not reproduce the terms. If anything does not match, contact the trading representative instead of accepting.
        </footer>
      </main>
    </>
  );
}
