export const NO_EAM = "No EAM found for this Account Number";

export function readEamResult(data, accountNumber) {
  if (typeof data?.matched !== "boolean" || !Array.isArray(data.items)
    || data.matched !== (data.items.length > 0)) throw new Error("Invalid EAM response");
  for (const item of data.items) {
    if (item.account?.accountNumber !== accountNumber || !String(item.dealer?.code || "").startsWith("E")
      || item.account.dealerCode !== item.dealer.code) throw new Error("Mismatched EAM response");
  }
  return data;
}

export function eamError(error) {
  const status = error?.response?.status;
  return status === 401 ? "Your session has expired. Sign in again to scan an account."
    : status === 403 ? "You do not have access to scan this account."
      : status === 400 ? "Enter a valid, complete account number."
        : "EAM details could not be loaded. Please try again.";
}
