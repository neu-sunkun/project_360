const BASE = "/clients/inhouse-systems/pdpa";

export function consentKey(record) {
  return JSON.stringify([record.accountId, record.applicantIndex ?? null]);
}

export function consentAction(data, selectedRecord) {
  if (!data.items.length && !data.hasPrevious && !data.hasNext) {
    return { label: "Create", path: `${BASE}/create` };
  }
  const accountId = String(selectedRecord?.accountId ?? "");
  const applicant = selectedRecord?.applicantIndex == null ? "null" : String(selectedRecord.applicantIndex);
  const validApplicant = applicant === "null" || (/^-?\d{1,10}$/.test(applicant) && Number(applicant) >= -2147483648 && Number(applicant) <= 2147483647);
  return { label: "Edit", path: /^\d{1,30}$/.test(accountId) && validApplicant
    ? `${BASE}/edit/account/${accountId}/applicant/${applicant}` : null };
}
