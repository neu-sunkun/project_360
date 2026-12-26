// Retain this workspace's list for brief tab switches, not across logins or mounts.
// Explicit Search/Reset creates a new criteria object and always fetches again.
export function canReuseList(previous, request, now = Date.now()) {
  return Boolean(previous && previous.apiClient === request.apiClient
    && previous.criteria === request.criteria && previous.page === request.page
    && previous.refreshVersion === request.refreshVersion
    && now >= previous.loadedAt && now - previous.loadedAt < 60000);
}
