// Which identity provider the SPA authenticates against. Entra ID is the
// default (unchanged behavior); set VITE_AUTH_PROVIDER=keycloak to switch
// the whole app (main.jsx/App.jsx) onto the Keycloak flow instead. Both
// providers can be trusted by the backend at once (AUTH_PROVIDERS on the
// backend) - this flag only controls which one *this* SPA build logs in
// against.
export const AUTH_PROVIDER = (import.meta.env.VITE_AUTH_PROVIDER || "entra").toLowerCase();
