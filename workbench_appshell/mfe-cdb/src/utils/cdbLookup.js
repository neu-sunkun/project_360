export const LOOKUP_MIN_CHARACTERS = 3;
export const LOOKUP_DELAY_MS = 300;

// Cancelling also invalidates responses from clients that cannot abort an in-flight request.
export function createLookupSearch(apiClient, kind, publish, accountType) {
  let timer, controller, generation = 0;
  function cancel() { clearTimeout(timer); controller?.abort(); generation += 1; }
  function update(raw, enabled = true) {
    cancel();
    const query = raw.trim(), current = generation;
    const eligible = enabled && query.length >= LOOKUP_MIN_CHARACTERS;
    publish({ query, loading: eligible, items: [], error: null });
    if (!eligible) return;
    controller = new AbortController();
    const signal = controller.signal;
    timer = setTimeout(async () => {
      try {
        const { data } = await apiClient.get('/cdb/lookup', { params: { kind, query, ...(accountType?{type:accountType}:{}) }, signal });
        if (!signal.aborted && current === generation) publish({ query, loading: false, items: Array.isArray(data) ? data : [], error: null });
      } catch (error) {
        if (!signal.aborted && current === generation) publish({ query, loading: false, items: [], error: error?.response?.status || 503 });
      }
    }, LOOKUP_DELAY_MS);
  }
  return { update, dispose: cancel };
}
