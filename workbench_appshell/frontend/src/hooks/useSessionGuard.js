import { useCallback, useEffect, useRef, useState } from "react";

/**
 * Client-side companion to the backend's session control
 * (backend/src/auth/sessionStore.js). Two things a bare access token
 * can't give the UI on its own:
 *
 * 1. An idle-timeout warning: polls GET /api/auth/session for the
 *    server's configured idle timeout and tracks local user activity,
 *    so an inactive tab warns before signing out instead of just
 *    quietly 401-ing on the next click.
 * 2. Revocation detection: if the session was ended elsewhere (another
 *    device's "sign out everywhere", an admin revoke, or the server-side
 *    idle/absolute timeout firing first), the next poll's 401 is caught
 *    and surfaced within one poll interval instead of leaving the user
 *    looking at a UI that silently stops working.
 */
export function useSessionGuard(
  apiClient,
  { onExpired, pollMs = 60000, warnBeforeMs = 60000 } = {}
) {
  const [idleTimeoutMs, setIdleTimeoutMs] = useState(null);
  const [warning, setWarning] = useState(false);
  const lastActivityRef = useRef(Date.now());
  const expiredRef = useRef(false);

  const markActivity = useCallback(() => {
    lastActivityRef.current = Date.now();
    setWarning(false);
  }, []);

  useEffect(() => {
    const events = ["mousedown", "keydown", "touchstart", "scroll"];
    events.forEach((e) => window.addEventListener(e, markActivity, { passive: true }));
    return () => events.forEach((e) => window.removeEventListener(e, markActivity));
  }, [markActivity]);

  useEffect(() => {
    let cancelled = false;

    async function poll() {
      try {
        const { data } = await apiClient.get("/auth/session");
        if (cancelled) return;
        setIdleTimeoutMs(data.idleTimeoutMs);
      } catch (err) {
        if (cancelled || expiredRef.current) return;
        if (err.response?.status === 401) {
          expiredRef.current = true;
          onExpired?.();
        }
      }
    }

    poll();
    const id = setInterval(poll, pollMs);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [apiClient, onExpired, pollMs]);

  useEffect(() => {
    if (!idleTimeoutMs) return undefined;
    const id = setInterval(() => {
      const idleFor = Date.now() - lastActivityRef.current;
      if (idleFor > idleTimeoutMs) {
        if (!expiredRef.current) {
          expiredRef.current = true;
          onExpired?.();
        }
      } else if (idleTimeoutMs - idleFor < warnBeforeMs) {
        setWarning(true);
      }
    }, 5000);
    return () => clearInterval(id);
  }, [idleTimeoutMs, onExpired, warnBeforeMs]);

  return { warning, dismissWarning: markActivity };
}
