// The opt-in LAN build uses its own origin for login and logout.
// Entra still requires each exact origin to be registered as an SPA redirect.
export function resolveEntraRedirectUri(configured, location = globalThis.location) {
  if (configured === 'origin') {
    if (!location?.origin) throw new Error('Browser origin is unavailable for Entra redirect.');
    return location.origin;
  }
  return configured || 'http://localhost:5173';
}
