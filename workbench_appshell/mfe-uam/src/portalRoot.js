// Bridges the shell's contract-v1 root to <uam-customer-portal>. The element owns
// its React root, shadow DOM and UAM session; this bridge only creates it, answers
// its host-token requests from the workbench backend, and removes it again.
export const HOST_TOKEN_PATH = "/uam/host-token";
const LOCALE = "en-SG";

async function fetchHostToken(apiClient) {
  const { data } = await apiClient.post(HOST_TOKEN_PATH);
  if (typeof data?.token !== "string" || typeof data?.apiBase !== "string") {
    throw new Error("Malformed UAM host token response.");
  }
  return data;
}

export function createPortalRoot(container, { tagName = "uam-customer-portal", document = globalThis.document } = {}) {
  let disposed = false;
  let element;
  let notice;

  function showNotice(text) {
    notice = document.createElement("p");
    notice.setAttribute("role", "alert");
    notice.style.color = "var(--wb-n600, #5a5a6e)";
    notice.textContent = text;
    container.append(notice);
  }

  function mountPortal(apiClient, first) {
    // The first token also tells us where UAM lives; api-base is read only on connect.
    let unused = first.token;
    const portal = document.createElement(tagName);
    portal.setAttribute("auth-mode", "embedded");
    portal.setAttribute("locale", LOCALE);
    portal.setAttribute("api-base", first.apiBase);
    // Registered before connecting: the Portal asks for its first token on connect.
    portal.addEventListener("uam:host-token-requested", () => {
      if (disposed) return;
      const reuse = unused;
      unused = undefined;
      const next = reuse !== undefined ? Promise.resolve(reuse) : fetchHostToken(apiClient).then(data => data.token);
      // On failure the Portal times the request out and offers its own retry.
      next.then(hostToken => { if (!disposed) portal.hostToken = hostToken; }, () => {});
    });
    element = portal;
    container.append(portal);
  }

  return {
    render({ apiClient }) {
      fetchHostToken(apiClient).then(
        first => { if (!disposed) mountPortal(apiClient, first); },
        error => {
          if (disposed) return;
          showNotice(error?.response?.status === 403
            ? "You do not have access to the UAM Customer Portal."
            : "The UAM Customer Portal is unavailable. Try again later.");
        },
      );
    },
    unmount() {
      disposed = true;
      element?.remove();
      notice?.remove();
      element = undefined;
      notice = undefined;
    },
  };
}
