import { useEffect, useRef, useState } from "react";

/**
 * Fetches the role-filtered module registry from the backend.
 * This single list drives BOTH the horizontal top navbar and the
 * vertical sidebar - add/remove/reorder a module in one place
 * (backend/src/config/modules.json) and both bars update.
 */
export function useModules(apiClient) {
  const [modules, setModules] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const reload = useRef(() => {});

  useEffect(() => {
    let cancelled = false, active;
    setModules([]); setError(null); setLoading(true);
    function load() {
      active?.abort();
      const abort = new AbortController(); active = abort;
      apiClient.get("/modules", { signal: abort.signal }).then(({ data }) => {
        if (!cancelled && !abort.signal.aborted) { setModules(data.modules); setError(null); }
      }).catch(err => {
        if (!cancelled && !abort.signal.aborted) { setModules([]); setError(err); }
      }).finally(() => { if (!cancelled && !abort.signal.aborted) setLoading(false); });
    }
    reload.current = load;
    load();
    // The shell owns navigation refresh; MFEs continue using only their injected API client.
    const interceptor = apiClient.interceptors?.response.use(response => {
      if (response.config?.method?.toLowerCase() === "patch" && /^\/(?:api\/)?rbac\/module-access\/[^/?]+(?:\?|$)/.test(response.config.url || "")) queueMicrotask(() => { if (!cancelled) load(); });
      return response;
    });
    const visible = () => { if (document.visibilityState === "visible") load(); };
    window.addEventListener("focus", load);
    document.addEventListener("visibilitychange", visible);

    return () => {
      cancelled = true;
      active?.abort(); reload.current = () => {};
      if (interceptor !== undefined) apiClient.interceptors.response.eject(interceptor);
      window.removeEventListener("focus", load);
      document.removeEventListener("visibilitychange", visible);
    };
  }, [apiClient]);

  return { modules, loading, error, refresh: () => reload.current() };
}
