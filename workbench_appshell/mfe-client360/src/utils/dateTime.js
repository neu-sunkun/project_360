// Kept package-local so this UI can still build/deploy independently of the shell.
// backend/test/businessTime.test.js verifies the same policy in every UI package.
export const APP_TIME_ZONE = "Asia/Singapore";
export const APP_TIME_ZONE_LABEL = "GMT+8";

function parseInstant(value) {
  if (value == null || value === "") return null;
  // Legacy PDPA snapshot timestamps have no suffix but were stored in UTC.
  const normalized = typeof value === "string" && /^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}(\.\d+)?$/.test(value)
    ? value.replace(" ", "T") + "Z" : value;
  const date = normalized instanceof Date ? normalized : new Date(normalized);
  return Number.isFinite(date.getTime()) ? date : null;
}

export function formatDate(value) {
  const date = parseInstant(value);
  return date ? new Intl.DateTimeFormat("en-SG", {
    timeZone: APP_TIME_ZONE, day: "2-digit", month: "short", year: "numeric",
  }).format(date) : "—";
}

export function formatDateTime(value) {
  const date = parseInstant(value);
  return date ? new Intl.DateTimeFormat("en-SG", {
    timeZone: APP_TIME_ZONE, dateStyle: "medium", timeStyle: "medium", hourCycle: "h23",
  }).format(date) + " " + APP_TIME_ZONE_LABEL : "—";
}
