// Profile routes use internal gold keys; never put a government ID in a URL.
export function rwsProfilePaths(record = {}) {
  const numericId = value => value != null && /^\d+$/.test(String(value)) ? String(value) : null;
  const account = numericId(record.accountId);
  const client = numericId(record.clientId);
  return {
    account: account ? `/clients/360/account-details/${encodeURIComponent(account)}` : null,
    client: client ? `/clients/360/client/${encodeURIComponent(client)}` : null,
  };
}
