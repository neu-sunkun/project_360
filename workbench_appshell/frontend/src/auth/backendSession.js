// This mode never acquires, stores or returns Entra access/refresh tokens in JavaScript.
export function backendCallback(location, application = "workbench") {
  const query = new URLSearchParams(location.search);
  if (!query.has("state") || !(query.has("code") || query.has("error"))) return null;
  const forwarded = new URLSearchParams();
  for (const key of ["code", "state", "error", "error_description", "session_state"]) {
    if (query.has(key)) forwarded.set(key, query.get(key));
  }
  return `/api/auth/entra/callback/${encodeURIComponent(application)}?${forwarded}`;
}

export function backendLoginUrl(location) {
  const query = new URLSearchParams(location.search);
  query.delete("auth_error");
  const target = `${location.pathname}${query.size ? `?${query}` : ""}${location.hash || ""}`;
  return `/api/auth/entra/login?${new URLSearchParams({ returnTo: target })}`;
}

export async function authenticationMode(fetcher = fetch) {
  const response = await fetcher("/api/auth/config", { credentials: "same-origin", cache: "no-store" });
  if (!response.ok) throw new Error("Workbench authentication configuration is unavailable");
  const data = await response.json();
  if (!["backend", "msal"].includes(data.mode)) throw new Error("Workbench authentication configuration is invalid");
  return data;
}
