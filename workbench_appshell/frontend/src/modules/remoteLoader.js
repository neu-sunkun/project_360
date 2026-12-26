// The shell owns loading, not feature code. No imports from any MFE package.
const CONTRACT_VERSION = 1;

export function validateManifest(manifest, { moduleKey, basePath } = {}) {
  if (!manifest || typeof manifest !== "object" || Array.isArray(manifest)) throw new Error("Invalid module manifest.");
  // Existing manifests remain deployable during a gradual shell/remote rollout.
  const version = manifest.contractVersion === undefined ? 1 : manifest.contractVersion;
  if (version !== CONTRACT_VERSION) throw new Error("Unsupported module contract version.");
  if (typeof manifest.version !== "string" || !manifest.version) throw new Error("Missing module release version.");
  if (!/^mount\.[A-Za-z0-9_-]+\.js$/.test(manifest.entry || "")) throw new Error("Invalid module bundle path.");
  if (!/^sha(?:256|384|512)-[A-Za-z0-9+/]+={0,2}$/.test(manifest.integrity || "")) throw new Error("Missing or invalid module integrity.");
  if (manifest.moduleKey !== undefined && moduleKey && manifest.moduleKey !== moduleKey) throw new Error("Module identity does not match its registration.");
  if (manifest.basePath !== undefined && basePath && manifest.basePath !== basePath) throw new Error("Module route does not match its registration.");
  if (manifest.styles !== undefined && (!Array.isArray(manifest.styles) || manifest.styles.some(style => !/^styles\.[A-Za-z0-9_-]+\.css$/.test(style?.file || "") || !/^sha(?:256|384|512)-[A-Za-z0-9+/]+={0,2}$/.test(style?.integrity || "")))) throw new Error("Invalid module styles manifest.");
  return manifest;
}

export async function verifyIntegrity(bytes, integrity, cryptoImpl = globalThis.crypto) {
  const [algorithm, expected] = integrity.split("-");
  const digestAlgorithm = { sha256: "SHA-256", sha384: "SHA-384", sha512: "SHA-512" }[algorithm];
  if (!digestAlgorithm || !cryptoImpl?.subtle) throw new Error("Module integrity verification is unavailable.");
  const digest = await cryptoImpl.subtle.digest(digestAlgorithm, bytes);
  const actual = btoa(String.fromCharCode(...new Uint8Array(digest)));
  if (actual !== expected) throw new Error("Module integrity check failed.");
}

export function createRemoteLoader({
  fetchImpl = (...args) => fetch(...args),
  importModule = url => import(/* @vite-ignore */ url),
  createObjectURL = blob => URL.createObjectURL(blob),
  revokeObjectURL = url => URL.revokeObjectURL(url),
  cryptoImpl = globalThis.crypto,
  now = Date.now,
  manifestTtlMs = 60_000,
  maxEntries = 20,
  baseUrl = () => globalThis.location?.href,
} = {}) {
  const manifests = new Map();
  const bundles = new Map();
  function trim(cache) {
    while (cache.size > maxEntries) cache.delete(cache.keys().next().value);
  }
  async function getManifest(url) {
    let entry = manifests.get(url);
    if (!entry || entry.expiresAt <= now()) {
      const promise = Promise.resolve().then(() => fetchImpl(url, { cache: "no-store" })).then(response => {
        if (!response.ok) throw new Error("Module manifest could not be retrieved.");
        return response.json();
      });
      entry = { promise, expiresAt: now() + manifestTtlMs };
      manifests.set(url, entry);
      trim(manifests);
    }
    try { return await entry.promise; }
    catch (error) {
      if (manifests.get(url) === entry) manifests.delete(url);
      throw error;
    }
  }
  async function load(manifestUrl, expected) {
    const manifest = validateManifest(await getManifest(manifestUrl), expected);
    const absoluteManifestUrl = new URL(manifestUrl, baseUrl()).href;
    const entryUrl = new URL(manifest.entry, absoluteManifestUrl).toString();
    const cacheKey = entryUrl + "|" + manifest.integrity + "|" + JSON.stringify(manifest.styles || []);
    let promise = bundles.get(cacheKey);
    if (!promise) {
      promise = Promise.resolve().then(async () => {
        const response = await fetchImpl(entryUrl);
        if (!response.ok) throw new Error("Module bundle could not be retrieved.");
        const bytes = await response.arrayBuffer();
        await verifyIntegrity(bytes, manifest.integrity, cryptoImpl);
        const styleText = (await Promise.all((manifest.styles || []).map(async style => {
          const response = await fetchImpl(new URL(style.file, absoluteManifestUrl).href);
          if(!response.ok)throw new Error('Module styles could not be retrieved.');
          const bytes = await response.arrayBuffer();
          await verifyIntegrity(bytes,style.integrity,cryptoImpl);
          return new TextDecoder().decode(bytes);
        }))).join('\n');
        const objectUrl = createObjectURL(new Blob([bytes], { type: "text/javascript" }));
        try {
          const remote = await importModule(objectUrl);
          if (typeof remote.mount !== "function" || typeof remote.unmount !== "function") throw new Error("Module lifecycle contract is incomplete.");
          if (remote.contractVersion !== undefined && remote.contractVersion !== CONTRACT_VERSION) throw new Error("Module lifecycle version is unsupported.");
          return manifest.styles?.length ? {...remote,styleText} : remote;
        } finally { revokeObjectURL(objectUrl); }
      });
      bundles.set(cacheKey, promise);
      trim(bundles);
    }
    try { return await promise; }
    catch (error) {
      if (bundles.get(cacheKey) === promise) bundles.delete(cacheKey);
      manifests.delete(manifestUrl);
      throw error;
    }
  }
  return { load, invalidate: url => manifests.delete(url) };
}
