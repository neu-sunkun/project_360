import { useEffect, useState } from "react";
import { loadWorkbenchProfile, describeWorkbenchProfileError } from "../auth/workbenchProfile";

export function useWorkbenchUser(apiClient, authAdapter) {
  const enabled = authAdapter.provider === "entra";
  const accountKey = authAdapter.subject || authAdapter.username;
  const [result, setResult] = useState(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    if (!enabled) return undefined;
    const controller = new AbortController();
    let cancelled = false;
    loadWorkbenchProfile(apiClient, controller.signal)
      .then(user => {
        if (!cancelled) setResult({ apiClient, accountKey, revision, user });
      })
      .catch(error => {
        if (!cancelled) setResult({ apiClient, accountKey, revision, error: describeWorkbenchProfileError(error) });
      });
    return () => { cancelled = true; controller.abort(); };
  }, [apiClient, enabled, accountKey, revision]);

  if (!enabled) return { user: authAdapter, loading: false, error: null };
  // Never reuse an earlier account's permissions or fall back to ID-token roles.
  const current = result?.apiClient === apiClient && result?.accountKey === accountKey && result?.revision === revision;
  return {
    user: current ? result.user : null,
    loading: !current,
    error: current ? result.error : null,
    retry: () => setRevision(value => value + 1),
  };
}
