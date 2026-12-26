// Contract v1 is intentionally package-local: no shell/backend/sibling imports.
// API scoping prevents accidental coupling; it is NOT an authorization boundary.
export const contractVersion = 1;
const methods = ["get", "post", "put", "patch", "delete"];

function cancelled() {
  const error = new Error("This module has been unmounted.");
  error.name = "AbortError";
  error.code = "ERR_CANCELED";
  return error;
}

export function validateMountProps(props, definition) {
  if (!props?.apiClient || methods.some(method => typeof props.apiClient[method] !== "function")) {
    throw new Error("MFE contract v1 requires the authenticated HTTP client.");
  }
  if (typeof props.navigate !== "function") throw new Error("MFE contract v1 requires navigate().");
  if (props.roles !== undefined && (!Array.isArray(props.roles) || props.roles.some(role => typeof role !== "string"))) {
    throw new Error("MFE roles must be an array of strings.");
  }
  const pathname = props.pathname ?? definition.basePath;
  if (typeof pathname !== "string" ||
      !(pathname === definition.basePath || pathname.startsWith(definition.basePath + "/"))) {
    throw new Error("This route does not belong to the selected module.");
  }
  return { pathname, roles: Object.freeze([...(props.roles || [])]) };
}

export function isAllowedApiPath(url, prefixes) {
  if (typeof url !== "string" || !url.startsWith("/") || url.startsWith("//")) return false;
  let pathname;
  try { pathname = decodeURIComponent(url.split(/[?#]/)[0]); } catch { return false; }
  if (pathname.includes("\\") || pathname.includes("%") || pathname.split("/").some(part => part === "." || part === "..")) return false;
  return prefixes.some(prefix => pathname === prefix || pathname.startsWith(prefix + "/"));
}

export function createScopedApiClient(client, prefixes) {
  const lifecycle = new AbortController();
  const scoped = {};
  for (const method of methods) {
    scoped[method] = async (url, ...args) => {
      if (lifecycle.signal.aborted) throw cancelled();
      if (!isAllowedApiPath(url, prefixes)) throw new Error("API path is outside this module's declared contract.");
      const configIndex = ["post", "put", "patch"].includes(method) ? 1 : 0;
      const original = args[configIndex] || {};
      const controller = new AbortController();
      const detach = [];
      for (const signal of [lifecycle.signal, original.signal].filter(Boolean)) {
        if (signal.aborted) controller.abort();
        else {
          const abort = () => controller.abort();
          signal.addEventListener("abort", abort, { once: true });
          detach.push(() => signal.removeEventListener("abort", abort));
        }
      }
      args[configIndex] = { ...original, signal: controller.signal };
      try {
        if (controller.signal.aborted) throw cancelled();
        return await client[method](url, ...args);
      }
      finally { detach.forEach(remove => remove()); }
    };
  }
  return { apiClient: Object.freeze(scoped), dispose: () => lifecycle.abort() };
}

export function createMfeLifecycle({ createRoot, render, definition }) {
  const instances = new WeakMap();
  function unmount(container) {
    const instance = instances.get(container);
    if (!instance) return;
    instances.delete(container);
    instance.client.dispose();
    instance.root.unmount();
  }
  function mount(container, props) {
    if (container?.nodeType !== 1) throw new Error("MFE mount requires an HTML element.");
    const normalized = validateMountProps(props, definition);
    // Repeated mount is deterministic and must never create two roots at once.
    unmount(container);
    const client = createScopedApiClient(props.apiClient, definition.apiPrefixes);
    let root;
    try {
      root = createRoot(container);
      const instance = { root, client };
      instances.set(container, instance);
      const navigate = (target, ...options) => {
        // A stale async handler cannot navigate after its root was replaced.
        if (instances.get(container) !== instance) return;
        if (typeof target !== "string" || !target.startsWith("/") || target.startsWith("//") || target.includes("\\")) {
          throw new Error("MFE navigation requires an internal absolute path.");
        }
        return props.navigate(target, ...options);
      };
      root.render(render({ apiClient: client.apiClient, navigate, ...normalized }));
    } catch (error) {
      client.dispose();
      instances.delete(container);
      root?.unmount();
      throw error;
    }
  }
  return { mount, unmount };
}
