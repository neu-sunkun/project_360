import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { orders } from './orders';
import { getHash, readRoute, reviewLink, subscribeToNavigation } from './navigation';
import ReviewPage from './ReviewPage';

type View = 'review' | 'acceptance' | 'completed';

export default function App() {
  const [view, setView] = useState<View>('review');
  const hash = useSyncExternalStore(subscribeToNavigation, getHash, () => '');
  const route = readRoute(hash);
  const selectedOrder = route.kind === 'review' ? orders.find((order) => order.reference === route.reference) : undefined;
  const headingRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    document.title = selectedOrder ? `Review and approve | ${selectedOrder.reference}` : 'Awaiting Approval';
    headingRef.current?.focus();
    window.scrollTo(0, 0);
  }, [hash, selectedOrder]);

  function changeView(next: View) {
    setView(next);
  }

  return (
    <>
      <header className={`site-header${route.kind !== 'list' ? ' detail-header' : ''}`}>
        <div className="header-content">
          <div className="brand"><span className="brand-mark">PIF</span><span className="brand-label">Order notices</span></div>
          <span className="staff-details">{selectedOrder && <span className="header-reference">{selectedOrder.reference} </span>}[TR NAME] · E0142</span>
        </div>
      </header>

      {selectedOrder ? <ReviewPage key={selectedOrder.reference} order={selectedOrder} headingRef={headingRef} /> : route.kind !== 'list' ? (
        <main className="page-content"><h1 id="page-heading" tabIndex={-1} ref={headingRef}>Order not found</h1><p className="introduction">This order is not available in the preview.</p><a className="back-link" href="#/">Back to order notices</a></main>
      ) : <main className="page-content">
        <h1 id="page-heading" tabIndex={-1} ref={headingRef}>Awaiting your review</h1>
        <p className="introduction">Orders received from your mailbox and extracted, ready to check before the notice goes out. Nothing is sent until you approve.</p>

        <div className="view-switcher" role="group" aria-label="Order notice view">
          <button className={`view-button${view === 'review' ? ' active' : ''}`} type="button" aria-pressed={view === 'review'} onClick={() => changeView('review')}>Awaiting review ({orders.length})</button>
          <button className={`view-button${view === 'acceptance' ? ' active' : ''}`} type="button" aria-pressed={view === 'acceptance'} onClick={() => changeView('acceptance')}>Awaiting acceptance (4)</button>
          <button className={`view-button${view === 'completed' ? ' active' : ''}`} type="button" aria-pressed={view === 'completed'} onClick={() => changeView('completed')}>Completed</button>
        </div>

        <section className="orders-panel" aria-label={view === 'review' ? 'Orders awaiting review' : view === 'acceptance' ? 'Orders awaiting acceptance' : 'Completed orders'}>
          {view === 'review' ? (
            <>
              <div className="table-scroll" tabIndex={0} role="region" aria-label="Orders awaiting review table. Scroll horizontally on smaller screens.">
                <table>
                  <caption className="visually-hidden">Extracted orders awaiting review and approval</caption>
                  <colgroup><col className="reference-column" /><col className="client-column" /><col className="product-column" /><col className="received-column" /><col className="check-column" /><col className="action-column" /></colgroup>
                  <thead>
                    <tr><th scope="col">Reference</th><th scope="col">Client</th><th scope="col">Product</th><th scope="col">Received</th><th scope="col">Check</th><th scope="col"><span className="visually-hidden">Action</span></th></tr>
                  </thead>
                  <tbody>
                    {orders.map((order) => (
                      <tr key={order.reference}>
                        <th scope="row" className="order-reference">{order.reference}</th>
                        <td>{order.client}</td>
                        <td>{order.product}</td>
                        <td><time dateTime={order.receivedAt}>{order.received}</time></td>
                        <td><span className={`check-badge ${order.status}`}>{order.check}</span></td>
                        <td className="action-cell"><a className="review-button" aria-label={`Review order ${order.reference}`} href={reviewLink(order.reference)}>Review</a></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="table-note">Orders that fail the sender or client ownership check are held here and never processed automatically.</p>
            </>
          ) : (
            <div className="empty-state">
              <h2>{view === 'acceptance' ? 'Awaiting acceptance' : 'No completed orders'}</h2>
              <p>{view === 'acceptance' ? 'Notice details are not available in this preview.' : 'Completed orders will appear here.'}</p>
            </div>
          )}
        </section>

        <footer className="security-note">Client details are resolved from the client record, not from the instruction text. This page is behind an Entra login and shows only orders under your TR code.</footer>
      </main>}
    </>
  );
}
