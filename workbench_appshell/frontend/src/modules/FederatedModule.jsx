import { useEffect, useRef, useState } from "react";
import { createRemoteLoader } from "./remoteLoader";

// Cache only immutable bundles; module state is owned by each mounted root.
const loader = createRemoteLoader();

export default function FederatedModule({ moduleKey, basePath, manifestUrl, apiClient, roles, pathname, navigate, fullHeight = false }) {
  const containerRef = useRef(null);
  const [error, setError] = useState(false);
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const container = containerRef.current;
    let remote;
    let cancelled = false;
    setError(false);
    setLoading(true);

    const cleanup = () => {
      try { remote?.unmount(container); }
      catch { container?.replaceChildren(); }
    };

    loader.load(manifestUrl, { moduleKey, basePath })
      .then(module => {
        if (cancelled) return;
        remote = module;
        remote.mount(container, { apiClient, roles, pathname, navigate, styleText: remote.styleText || "" });
        setLoading(false);
      })
      .catch(() => {
        if (cancelled) return;
        cleanup();
        setError(true);
        setLoading(false);
      });

    return () => {
      cancelled = true;
      cleanup();
    };
    // Preserve existing route/identity remount behaviour, but reuse the verified
    // bundle. Switching accounts must never retain another user's module state.
  }, [moduleKey, basePath, manifestUrl, apiClient, roles, pathname, navigate, attempt]);

  return (
    <section aria-busy={loading} data-module={moduleKey} style={fullHeight ? {flex:1,minHeight:0,minWidth:0,width:"100%",display:"flex",flexDirection:"column"} : undefined}>
      {loading && <p role="status" style={{ color: "var(--wb-n600)" }}>Loading module…</p>}
      {error && (
        <div role="alert" style={{ border: "1px solid var(--wb-n200)", borderRadius: 8, padding: 18 }}>
          <h3 style={{ marginTop: 0 }}>This module is currently unavailable</h3>
          <p>Try again, or continue using another module from the sidebar.</p>
          <button type="button" onClick={() => {
            loader.invalidate(manifestUrl);
            setAttempt(value => value + 1);
          }}>Retry module</button>
        </div>
      )}
      <div ref={containerRef} hidden={error} style={fullHeight ? {flex:1,minHeight:0,minWidth:0,width:"100%"} : undefined} />
    </section>
  );
}
