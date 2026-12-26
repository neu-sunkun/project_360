import { useState } from 'react';
import type { RefObject } from 'react';
import type { ReviewOrder } from './orders';
import { canPreviewApproval, initialFields } from './review-model';
import type { ReviewFields } from './review-model';

type Props = { order: ReviewOrder; headingRef: RefObject<HTMLHeadingElement | null> };

const extractedFields: { key: Exclude<keyof ReviewFields, 'product' | 'barrier'>; label: string }[] = [
  { key: 'issuer', label: 'Issuer' },
  { key: 'underlying', label: 'Underlying' },
  { key: 'notional', label: 'Notional (SGD)' },
  { key: 'strike', label: 'Strike' },
  { key: 'coupon', label: 'Coupon' },
  { key: 'tenor', label: 'Tenor' },
];

export default function ReviewPage({ order, headingRef }: Props) {
  const [fields, setFields] = useState(() => initialFields(order));
  const [message, setMessage] = useState('');
  const missingBarrier = fields.barrier.trim() === '';
  const ownershipBlocked = order.status === 'error';
  const canApprove = canPreviewApproval(order, fields);
  const instruction = `Please book the following for ${order.client.split(' · ')[0]},
account ${order.client.split(' · ')[1] ?? 'not matched'}.

Issuer      [ISSUER]
Underlying  [UNDERLYING BASKET]
Notional    SGD [AMOUNT]
Strike      [STRIKE]% spot
Coupon      [COUPON]% p.a.
Tenor       [TENOR]${order.status === 'success' ? '\nKnock-in    [BARRIER]' : ''}

Quote valid till 5pm today. Thanks.`;

  function updateField(key: keyof ReviewFields, value: string) {
    setFields((previous) => ({ ...previous, [key]: value }));
    setMessage('');
  }

  return (
    <main className="review-page">
      <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="#/">Order notices</a><span aria-hidden="true"> › </span><span aria-current="page">Review</span></nav>

      <div className="review-layout">
        <aside className="instruction-card" aria-labelledby="instruction-heading">
          <h2 id="instruction-heading">Instruction as received</h2>
          <dl className="instruction-meta">
            <div><dt>From</dt><dd>[TR NAME]</dd></div>
            <div><dt>Sent</dt><dd><time dateTime={order.receivedAt}>{order.receivedAt.slice(8, 10)} Oct 2026, {order.reference === 'PIF-20261022-0417' ? '09:06' : order.received.slice(-5)}</time></dd></div>
            <div><dt>Subject</dt><dd>{order.product === 'Fixed coupon note' ? 'FCN' : order.product} order for {order.client.split(' · ')[0]}</dd></div>
          </dl>
          <pre className="instruction-text">{instruction}</pre>
        </aside>

        <section className="review-card" aria-labelledby="page-heading">
          <h1 id="page-heading" tabIndex={-1} ref={headingRef}>Review and approve</h1>
          <p className="review-introduction">Order details extracted from the instruction. Values read from free text are editable; anything that could not be read is flagged and blocks sending.</p>
          <p className="review-information">The client name, account and email address are resolved from the client record, not from the instruction text. This screen is behind an Entra login and is only reachable by the TR the client sits under.</p>

          <form onSubmit={(event) => { event.preventDefault(); if (canApprove) setMessage('Static preview only. No order has been approved and no notice or email has been sent.'); }}>
            <div className="review-fields">
              <label className="field">Client<input value={order.client} readOnly title={order.client} /></label>
              <label className="field">EAM<input value={ownershipBlocked ? 'Not matched' : '[EAM FIRM] · TR code E0142'} readOnly title={ownershipBlocked ? 'Not matched' : '[EAM FIRM] · TR code E0142'} /></label>
              <label className="field">Product<input required value={fields.product} onChange={(event) => updateField('product', event.target.value)} /></label>
              {extractedFields.map(({ key, label }) => (
                <label className="field" key={key}>{label}<input required value={fields[key]} onChange={(event) => updateField(key, event.target.value)} /></label>
              ))}
              <div className="barrier-field">
                <label className="field" htmlFor="knock-in-barrier">Knock-in barrier</label>
                <input id="knock-in-barrier" className={missingBarrier ? 'missing-input' : ''} required value={fields.barrier} placeholder="Not found in the instruction" aria-invalid={missingBarrier} aria-describedby={missingBarrier ? 'barrier-hint' : undefined} onChange={(event) => updateField('barrier', event.target.value)} />
                {missingBarrier && <p className="field-warning" id="barrier-hint">Required. Complete this before sending.</p>}
              </div>
            </div>

            {ownershipBlocked && <p className="ownership-warning" role="alert">Client not under your code. Approval is blocked; return this order for correction.</p>}
            <p className="send-note">On send, the notice goes to the client with the EAM copied, and the internal order email goes to the dealing desk. Sending does not hold the order.</p>
            <div className="review-actions">
              <button className="approve-button" type="submit" disabled={!canApprove}>Approve and send</button>
              <button className="correction-button" type="button" onClick={() => setMessage('Static preview only. No order has been returned for correction.')}>Return for correction</button>
            </div>
            <p className="review-message" role="status">{message}</p>
          </form>
        </section>
      </div>
    </main>
  );
}
