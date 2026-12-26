const BASE = "/clients/inhouse-systems/rws";
export function rwsOperationPath(record, mode) {
  const account = String(record?.accountNumber ?? "");
  if (!/^[A-Za-z0-9]{1,7}$/.test(account)) return null;
  if (mode === "create") return `${BASE}/create/${account}`;
  if (mode === "edit" && /^[a-f0-9]{32}$/.test(record?.revision ?? "")) return `${BASE}/edit/${account}/${record.revision}`;
  return null;
}
