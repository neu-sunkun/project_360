export async function readNotificationEvents(stream, onEvent, signal) {
  const reader = stream.getReader();
  const decoder = new TextDecoder();
  let pending = '', event = 'message', data = [], id;
  const abort = () => { void reader.cancel().catch(() => {}); };
  signal.addEventListener('abort', abort, { once: true });
  const line = text => {
    if (!text) {
      if (data.length) onEvent({ event, id, data: JSON.parse(data.join('\n')) });
      event = 'message'; data = []; return;
    }
    if (text.startsWith(':')) return;
    const colon = text.indexOf(':');
    const field = colon < 0 ? text : text.slice(0,colon);
    const value = colon < 0 ? '' : text.slice(colon+1).replace(/^ /,'');
    if (field === 'event') event = value;
    if (field === 'data') data.push(value);
    if (field === 'id' && !value.includes('\0')) id = value;
  };
  try {
    while (!signal.aborted) {
      const next = await reader.read();
      if (next.done) break;
      pending += decoder.decode(next.value,{ stream:true });
      if (pending.length > 65536) throw new Error('Notification stream frame too large');
      let index;
      while ((index = pending.indexOf('\n')) >= 0) {
        const text = pending.slice(0,index).replace(/\r$/,''); pending = pending.slice(index+1);
        if (!signal.aborted) line(text);
      }
    }
  } finally { signal.removeEventListener('abort',abort); await reader.cancel().catch(() => {}); reader.releaseLock(); }
}

function wait(ms,signal) {
  return new Promise(resolve => {
    const finish = () => { clearTimeout(timer); signal.removeEventListener('abort',finish); resolve(); };
    const timer = setTimeout(finish,ms);
    signal.addEventListener('abort',finish,{ once:true });
    if (signal.aborted) finish();
  });
}

export async function followNotifications(apiClient, { signal, onSummary, onError, onAuthExpired }) {
  let lastId, failures = 0;
  while (!signal.aborted) {
    try {
      // Axios's fetch adapter retains the existing fresh-token/session interceptors.
      // Native EventSource cannot supply the bearer/session headers this API requires.
      const response = await apiClient.get('/notifications/stream', {
        adapter:'fetch', responseType:'stream', signal,
        headers:{ Accept:'text/event-stream', ...(lastId ? { 'Last-Event-ID':lastId } : {}) },
      });
      if (!String(response.headers['content-type'] || '').includes('text/event-stream')) throw new Error('Unexpected notification response');
      await readNotificationEvents(response.data, message => {
        if (message.event === 'session-expired') { onAuthExpired?.(); return; }
        if (message.event !== 'notifications' || !Number.isSafeInteger(message.data.unreadCount) ||
            message.data.unreadCount < 0 || !Array.isArray(message.data.items)) return;
        failures = 0; lastId = message.id; onSummary(message.data);
      }, signal);
    } catch (error) {
      if (signal.aborted) return;
      if ([401,403].includes(error.response?.status) || error.code === 'WORKBENCH_SIGN_IN_REQUIRED') { onAuthExpired?.(); return; }
      onError?.(); failures++;
    }
    if (!signal.aborted) await wait(Math.min(30000,1000 * 2**Math.min(failures,5)),signal);
  }
}
