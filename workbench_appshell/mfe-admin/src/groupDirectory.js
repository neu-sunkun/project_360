const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const invalid = () => Object.assign(new Error("The group directory response is invalid."), { code: "GROUP_DIRECTORY_INVALID" });

export async function loadGroupDirectory(apiClient, signal) {
  const { data } = await apiClient.get("/entra/groups", { signal });
  if (!data || data.source !== "microsoft-graph" || !Array.isArray(data.items) ||
      data.total !== data.items.length || !uuid.test(data.tenantId || "") ||
      !Number.isFinite(Date.parse(data.fetchedAt)) || !Number.isFinite(Date.parse(data.cacheExpiresAt)) ||
      typeof data.cached !== "boolean") throw invalid();
  const ids = new Set();
  const items = data.items.map(group => {
    if (!group || !uuid.test(group.id || "") || ids.has(group.id.toLowerCase()) ||
        (group.displayName != null && typeof group.displayName !== "string") ||
        (group.securityEnabled != null && typeof group.securityEnabled !== "boolean") ||
        (group.mailEnabled != null && typeof group.mailEnabled !== "boolean") ||
        !Array.isArray(group.groupTypes) || group.groupTypes.some(type => typeof type !== "string")) throw invalid();
    ids.add(group.id.toLowerCase());
    return { id: group.id, displayName: group.displayName || "Unnamed group",
      securityEnabled: group.securityEnabled, mailEnabled: group.mailEnabled, groupTypes: [...group.groupTypes] };
  });
  return { ...data, items };
}

export function groupKind(group) {
  if (group.groupTypes.includes("Unified")) return "microsoft365";
  if (group.securityEnabled === true) return "security";
  if (group.mailEnabled === true) return "distribution";
  return "other";
}

export function selectGroups(items, search = "", kind = "all", descending = false) {
  const term = search.trim().toLocaleLowerCase("en");
  return items.filter(group => (kind === "all" || groupKind(group) === kind) &&
    (!term || group.displayName.toLocaleLowerCase("en").includes(term) || group.id.toLowerCase().includes(term)))
    .sort((a, b) => (descending ? -1 : 1) * a.displayName.localeCompare(b.displayName, "en", { sensitivity: "base", numeric: true }) || a.id.localeCompare(b.id));
}

export function directoryError(error) {
  if (error?.response?.status === 401) return "Your Workbench session could not be verified. Renew your Workbench sign-in and try again.";
  if (error?.response?.status === 403) return "This directory is restricted to authorised Entra superadmins. Contact your administrator if you need access.";
  const messages = {
    GRAPH_NOT_CONFIGURED: "Microsoft Graph directory access is not configured in the backend. Ask your administrator to check the Graph settings.",
    GRAPH_AUTHENTICATION_FAILED: "The backend could not authenticate to Microsoft Graph. Ask your administrator to check the application credential.",
    GRAPH_PERMISSION_DENIED: "The Graph application needs approved group-read permissions and admin consent. Contact your administrator.",
    GRAPH_TENANT_MISMATCH: "The Graph tenant does not match the Workbench tenant. Contact your administrator.",
    GRAPH_TIMEOUT: "Retrieving the Entra directory timed out. Please try again.",
    GRAPH_THROTTLED: "Microsoft Graph is busy. Please wait a moment and try again.",
    GRAPH_RESULT_LIMIT: "The directory exceeds the configured retrieval limit. No partial list is displayed; contact your administrator.",
    GRAPH_GROUP_NOT_FOUND: "This Entra group is no longer available. Return to Access Rights and refresh the group directory.",
    GRAPH_GROUP_ID_INVALID: "The group link does not contain a valid Object ID. Return to Access Rights and select a group.",
    GROUP_DIRECTORY_INVALID: "The backend returned an unexpected group directory. No partial list is displayed; please try again or contact your administrator.",
    GROUP_USERS_INVALID: "The backend returned an unexpected member list. No partial list is displayed; please try again or contact your administrator.",
  };
  const code = error?.response?.data?.code || error?.code;
  return Object.hasOwn(messages, code) ? messages[code] : "The Entra group directory could not be retrieved. Check your connection and try again.";
}

export function formatDirectoryTime(value) {
  return new Intl.DateTimeFormat("en-SG", { timeZone: "Asia/Singapore", dateStyle: "medium", timeStyle: "short" }).format(new Date(value)) + " GMT+8";
}

export function groupIdFromPath(pathname) {
  const match = /^\/admin\/access\/groups\/([^/]+)\/?$/.exec(pathname);
  return match && uuid.test(match[1]) ? match[1] : null;
}

export async function loadGroupUsers(apiClient, groupId, signal) {
  if (!uuid.test(groupId || "")) throw Object.assign(new Error("Invalid group Object ID"), { code: "GRAPH_GROUP_ID_INVALID" });
  const { data } = await apiClient.get(`/entra/groups/${groupId}/users`, { signal });
  const fail = () => { throw Object.assign(new Error("Invalid group user response"), { code: "GROUP_USERS_INVALID" }); };
  if (!data || data.source !== "microsoft-graph" || data.membership !== "direct" ||
      typeof data.group?.id !== "string" || data.group.id.toLowerCase() !== groupId.toLowerCase() ||
      (data.group.displayName != null && typeof data.group.displayName !== "string") ||
      !uuid.test(data.tenantId || "") || !Array.isArray(data.items) || data.total !== data.items.length ||
      !Number.isFinite(Date.parse(data.fetchedAt)) || !Number.isFinite(Date.parse(data.cacheExpiresAt)) ||
      typeof data.cached !== "boolean" || !Number.isInteger(data.limitedProfileCount) ||
      !Array.isArray(data.groups) || data.groupCount !== data.groups.length) fail();
  const ids = new Set();
  const items = data.items.map(user => {
    if (!user || !uuid.test(user.id || "") || ids.has(user.id.toLowerCase()) ||
        ["displayName", "mail", "userPrincipalName"].some(field => user[field] != null && typeof user[field] !== "string")) fail();
    ids.add(user.id.toLowerCase());
    return { id: user.id, displayName: user.displayName ?? null, mail: user.mail ?? null, userPrincipalName: user.userPrincipalName ?? null };
  });
  const limited = items.filter(user => ["displayName", "mail", "userPrincipalName"].every(field => !user[field]?.trim())).length;
  if (data.limitedProfileCount !== limited) fail();
  const groupIds = new Set();
  const groups = data.groups.map(group => {
    if (!group || !uuid.test(group.id || "") || groupIds.has(group.id.toLowerCase()) ||
        (group.displayName != null && typeof group.displayName !== "string")) fail();
    groupIds.add(group.id.toLowerCase());
    return { id: group.id, displayName: group.displayName || "Unnamed group" };
  });
  return { ...data, items, groups };
}

export function selectUsers(items, search = "", descending = false) {
  const term = search.trim().toLocaleLowerCase("en");
  const name = user => user.displayName || user.userPrincipalName || user.id;
  return items.filter(user => !term || [user.displayName, user.userPrincipalName, user.mail, user.id]
    .some(value => value?.toLocaleLowerCase("en").includes(term)))
    .sort((a, b) => (descending ? -1 : 1) * name(a).localeCompare(name(b), "en", { sensitivity: "base", numeric: true }) || a.id.localeCompare(b.id));
}
