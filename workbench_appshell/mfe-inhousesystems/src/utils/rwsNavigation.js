const BASE = "/clients/inhouse-systems/rws";
export function rwsEntry(pathname = BASE) {
  const create = new RegExp(`^${BASE}/create(?:/([A-Za-z0-9]{1,7}))?/?$`).exec(pathname);
  if (create) return { tab: "Create Input", accountNumber: create[1] || "" };
  const edit = new RegExp(`^${BASE}/edit/([A-Za-z0-9]{1,7})/([a-f0-9]{32})/?$`).exec(pathname);
  if (edit) return { tab: "Edit Input", accountNumber: edit[1], revision: edit[2] };
  if (pathname.startsWith(`${BASE}/edit`) || pathname.startsWith(`${BASE}/create`))
    return { tab: pathname.startsWith(`${BASE}/edit`) ? "Edit Input" : "Create Input", error: "This RWS link is invalid. Search for the account below." };
  return { tab: "Accounts List" };
}
