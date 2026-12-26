// The host owns same-origin authentication, sessions and CSRF. No direct service URL.
export async function loadCdbWorkspace(apiClient, signal) {
  const { data } = await apiClient.get("/cdb/workspace", { signal });
  const valid = data?.mode === "LIVE_READ_ONLY" && data?.operationalFeatures === false || data?.mode === "LIVE_OPERATIONS" && data?.operationalFeatures === true;
  if (data?.service !== "cdb" || !valid)
    throw new Error("Unsupported CDB workspace contract");
  return data;
}
