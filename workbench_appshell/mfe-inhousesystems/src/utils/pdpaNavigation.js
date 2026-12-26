const BASE = "/clients/inhouse-systems/pdpa";

// Deep links use pathname only: the host passes no query-string/router context.
export function pdpaEntry(pathname = BASE) {
  if (pathname === `${BASE}/create`) return { tab: "Create", selection: null };
  const reference = "([a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12})";
  const history = pathname.match(new RegExp(`^${BASE}/history/${reference}$`, "i"));
  if (history) return { tab: "History", selection: null, operationId: history[1] };
  if (pathname === `${BASE}/history`) return { tab: "History", selection: null };
  if (pathname.startsWith(`${BASE}/history/`)) return { tab: "History", selection: null, error: "This audit notification link is invalid. Search the history below instead." };
  const report = pathname.match(new RegExp(`^${BASE}/reports/exports/${reference}$`, "i"));
  if (report) return { tab: "Reports", selection: null, exportId: report[1] };
  if (pathname === `${BASE}/reports`) return { tab: "Reports", selection: null };
  if (pathname.startsWith(`${BASE}/reports/`)) return { tab: "Reports", selection: null, error: "This report notification link is invalid. Generate a new report below instead." };
  const match = pathname.match(/^\/clients\/inhouse-systems\/pdpa\/edit\/account\/(\d{1,30})\/applicant\/(null|-?\d{1,10})$/);
  if (match) {
    const applicantIndex = match[2] === "null" ? null : match[2];
    if (applicantIndex === null || (Number(applicantIndex) >= -2147483648 && Number(applicantIndex) <= 2147483647)) {
      return { tab: "Edit", selection: { accountId: match[1], applicantIndex } };
    }
  }
  if (pathname.startsWith(`${BASE}/edit`)) return { tab: "Edit", selection: null, error: "This PDPA consent link is invalid. Search for the account below instead." };
  return { tab: "Accounts", selection: null };
}

export async function loadLinkedConsent(apiClient, selection, signal) {
  const { data } = await apiClient.get(`/inhouse-systems/pdpa/existing-accounts/by-account/${encodeURIComponent(selection.accountId)}`, {
    params: selection.applicantIndex == null ? {} : { applicantIndex: selection.applicantIndex }, signal,
  });
  return data;
}
