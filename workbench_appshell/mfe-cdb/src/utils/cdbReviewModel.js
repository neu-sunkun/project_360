export const CDB_ACCOUNT_TYPES = Object.freeze([
  { key: "individual", label: "Individual" },
  { key: "joint", label: "Joint" },
  { key: "corporate", label: "Corporate" },
  { key: "third-party", label: "Third Party" },
  { key: "estate-trustee", label: "Estate & Trustee" },
  { key: "da-sub", label: "DA Sub Account" },
]);

const unusableIds = new Set(["0", "NIL", "NA", "N/A", "UNKNOWN", "NOT AVAILABLE", "NOT APPLICABLE", "NULL", "NONE"]);
export function normaliseCdbIdentity(value) {
  const id = typeof value === "string" ? value.trim().toUpperCase() : "";
  return !id || unusableIds.has(id) || /[*#•]|MASKED|REDACT/.test(id) ? "" : id;
}

// Only account owners/holders/applicants participate. A director, trustee or
// authorised person association is never evidence of account ownership.
// A future adapter must supply the already-authorised account set from its API.
export function multipleAccounts(accounts, current, selectedOwnerId) {
  const owner = current.owners.find(subject => subject.id === selectedOwnerId);
  const identity = normaliseCdbIdentity(owner?.idNumber);
  if (!identity) return [];
  const matches = new Map();
  for (const account of accounts) {
    if (account.id === current.id) continue;
    const matchedOwners = account.owners.filter(subject => normaliseCdbIdentity(subject.idNumber) === identity);
    if (matchedOwners.length && !matches.has(account.id)) matches.set(account.id, { account, matchedOwners });
  }
  return [...matches.values()];
}

export const blankCdbFilters = () => ({ query: "", aml: "all", tax: "all", status: "all", riskTagIds: [] });
const matchesClassification = (value, filter) => filter === "all" ||
  (filter === "high" && value === true) || (filter === "standard" && value === false) ||
  (filter === "unknown" && value == null);

export function filterCdbAccounts(accounts, type, filters) {
  const query = filters.query.trim().toLocaleLowerCase("en-SG");
  return accounts.filter(account => account.type === type &&
    matchesClassification(account.amlHigh, filters.aml) && matchesClassification(account.taxHigh, filters.tax) &&
    (filters.status === "all" || account.status === filters.status) &&
    (!query || [account.number, account.name, account.dealerCode, ...account.owners.flatMap(owner => [owner.name, owner.idNumber])]
      .some(value => String(value || "").toLocaleLowerCase("en-SG").includes(query))));
}

export function cdbRiskSubjects(account) {
  if (account.type === "joint") return [{
    id: account.id, name: account.name, idNumber: account.number, role: "Joint account assessment",
    amlRisks: account.amlRisks || [], taxRisks: account.taxRisks || [],
  }, ...account.owners];
  return ["third-party", "estate-trustee"].includes(account.type)
    ? account.people : [...account.owners, ...account.people];
}

export function cdbCalendarDate(value) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value || "")) return "Not recorded";
  const date = new Date(`${value}T00:00:00Z`);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
    ? new Intl.DateTimeFormat("en-SG", { day: "2-digit", month: "short", year: "numeric", timeZone: "UTC" }).format(date)
    : "Not recorded";
}

export function cdbTypeFromPath(pathname) {
  const path = String(pathname || "").split(/[?#]/)[0].split("/");
  const key = path[path.indexOf("cdb") + 1];
  return CDB_ACCOUNT_TYPES.some(type => type.key === key) ? key : "individual";
}
