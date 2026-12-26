import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import TrApp from '../../TR/src/LiveApp';
import { order, session } from '../../TR/e2e/review.fixture';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

it.each([0, 2])('shows %s clients with independent values and validation', async count => {
  history.replaceState(null, '', `/#/review/${order.id}`);
  const clients = Array.from({ length: count }, (_, i) => ({ ...order.clients[0], accountNumber: `012345${i}` }));
  vi.stubGlobal('fetch', vi.fn(async (path: string) => new Response(JSON.stringify(path.endsWith('/session') ? session : { ...order, clients }))));
  render(<TrApp />);
  await screen.findByRole('group', { name: 'Extracted fields' });
  const structure = screen.getAllByLabelText('Structure type *') as HTMLInputElement[];
  expect(structure).toHaveLength(count || 1);
  expect(screen.getByRole('group', { name: 'Extracted fields' }).querySelectorAll('input')).toHaveLength((count || 1) * 8);
  fireEvent.change(structure[0], { target: { value: 'Updated note' } });
  expect(structure[0].value).toBe('Updated note');
  if (count > 1) expect(structure[1].value).toBe('Equity note');
  const assets = screen.getAllByLabelText('Underlying asset(s)') as HTMLInputElement[];
  fireEvent.change(assets[0], { target: { value: 'MSFT' } });
  expect(assets[0].value).toBe('MSFT');
  if (count > 1) expect(assets[1].value).toBe('AAPL');
  const ids = screen.getAllByLabelText('Client ID') as HTMLInputElement[];
  expect(ids[0].value).toBe(count ? '0123450' : '');
  fireEvent.change(ids[0], { target: { value: '0000001' } });
  if (count > 1) expect(ids[1].value).toBe('0123451');
  const strikes = screen.getAllByLabelText('Strike level *') as HTMLInputElement[];
  fireEvent.change(strikes[0], { target: { value: '' } });
  expect(strikes[0].getAttribute('aria-invalid')).toBe('true');
  if (count > 1) expect(strikes[1].getAttribute('aria-invalid')).toBe('false');
  expect((screen.getByRole('button', { name: 'Save draft' }) as HTMLButtonElement).disabled).toBe(true);
});

it.each(['save', 'return'])('preserves the %s confirmation across server revision resets and clears it on edit', async kind => {
  history.replaceState(null, '', `/#/review/${order.id}`);
  vi.stubGlobal('fetch', vi.fn(async (path: string, options?: RequestInit) => {
    if (path.endsWith('/session')) return new Response(JSON.stringify(session));
    const changed = options?.method === 'PUT' || path.endsWith('/return');
    return new Response(JSON.stringify(changed ? { ...order, version: 2,
      clients: [{ ...order.clients[0], terms: { ...order.clients[0].terms, strike: '89%' } }] } : order));
  }));
  render(<TrApp />);
  await screen.findByRole('group', { name: 'Extracted fields' });
  if (kind === 'save') {
    fireEvent.change(screen.getByLabelText('Strike level *'), { target: { value: '90%' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }));
  } else {
    fireEvent.change(screen.getByLabelText('Reason for return'), { target: { value: 'Please correct this order' } });
    fireEvent.click(screen.getByRole('button', { name: 'Return for correction' }));
  }
  const message = kind === 'save' ? 'Draft saved.' : 'Order returned for correction.';
  await screen.findByText(/Revision 2/);
  expect((screen.getByLabelText('Strike level *') as HTMLInputElement).value).toBe('89%');
  expect(await screen.findByText(message)).toBeTruthy();
  fireEvent.change(screen.getByLabelText(kind === 'save' ? 'Strike level *' : 'Reason for return'), { target: { value: 'Next edit' } });
  expect(screen.queryByText(message)).toBeNull();
});

it('places client flags under their original client and keeps general flags below the blocks', async () => {
  history.replaceState(null, '', `/#/review/${order.id}`);
  const detail = { ...order, clients: [order.clients[0], { ...order.clients[0], accountNumber: '0234567' }], flags: [
    ...order.flags, { code: 'READ_FROM_FREE_TEXT', field: '0234567', message: 'Second client terms read from free text', blocking: false },
  ] };
  vi.stubGlobal('fetch', vi.fn(async (path: string) => new Response(JSON.stringify(path.endsWith('/session') ? session : detail))));
  render(<TrApp />);
  const panel = await screen.findByRole('group', { name: 'Extracted fields' });
  const blocks = panel.querySelectorAll('.extracted-client');
  expect(within(blocks[1] as HTMLElement).getByText(detail.flags[1].message)).toBeTruthy();
  expect(within(blocks[0] as HTMLElement).queryByText(detail.flags[1].message)).toBeNull();
  expect(screen.getAllByText(detail.flags[1].message)).toHaveLength(1);
  expect(within(panel).queryByText(order.flags[0].message)).toBeNull();
  expect(screen.getByText(order.flags[0].message)).toBeTruthy();
});
