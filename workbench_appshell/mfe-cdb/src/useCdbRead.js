import { useEffect, useState } from "react";

export default function useCdbRead(apiClient, path, params = {}) {
  const key = JSON.stringify(params);
  const scope = `${path}|${key}`;
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ scope, loading: Boolean(path), data: null, error: null });
  useEffect(() => {
    const controller = new AbortController();
    if (!path) { setState({ scope, loading: false, data: null, error: null }); return () => controller.abort(); }
    setState({ scope, loading: true, data: null, error: null });
    apiClient.get(path, { params: JSON.parse(key), signal: controller.signal }).then(({ data }) => {
      if (!controller.signal.aborted) setState({ scope, loading: false, data, error: null });
    }).catch(error => {
      if (!controller.signal.aborted) setState({ scope, loading: false, data: null, error: error?.response?.status || 503 });
    });
    return () => controller.abort();
  }, [apiClient, path, key, scope, revision]);
  return { ...(state.scope === scope ? state : { loading: Boolean(path), data: null, error: null }), retry: () => setRevision(value => value + 1) };
}
