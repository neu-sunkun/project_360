import { resolveEntraRedirectUri } from './redirectUri';

const redirectUri = resolveEntraRedirectUri(import.meta.env.VITE_ENTRA_REDIRECT_URI);

export const msalConfig = {
  auth: {
    clientId: import.meta.env.VITE_ENTRA_CLIENT_ID,
    authority: `https://login.microsoftonline.com/${import.meta.env.VITE_ENTRA_TENANT_ID}`,
    redirectUri,
    postLogoutRedirectUri: redirectUri,
  },
  cache: {
    cacheLocation: "sessionStorage",
    storeAuthStateInCookie: false,
  },
};

// Full workbench API scope. This is not a Microsoft Graph access token.
export const apiRequest = {
  scopes: [import.meta.env.VITE_ENTRA_API_SCOPE],
};

// Obtain consent for our API at sign-in. MSAL adds the standard OIDC scopes;
// Microsoft Graph User.Read is not needed for the existing workbench screens.
export const loginRequest = {
  ...apiRequest,
};
