type Route = { kind: 'list' } | { kind: 'review'; reference: string } | { kind: 'not-found' };

export function readRoute(hash: string): Route {
  if (hash === '' || hash === '#' || hash === '#/') return { kind: 'list' };
  const match = /^#\/review\/(PIF-\d{8}-\d{4})$/.exec(hash);
  return match ? { kind: 'review', reference: match[1] } : { kind: 'not-found' };
}

export function reviewLink(reference: string) {
  return `#/review/${reference}`;
}

export function subscribeToNavigation(onChange: () => void) {
  window.addEventListener('hashchange', onChange);
  return () => window.removeEventListener('hashchange', onChange);
}

export function getHash() {
  return window.location.hash;
}
