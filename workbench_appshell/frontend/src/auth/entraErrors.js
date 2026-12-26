// Never render raw identity-provider responses, token data or claims.
export function describeEntraError(error) {
  const message = String(error?.errorMessage || error?.message || "");
  const code = message.match(/AADSTS\d+/)?.[0];
  const explanations = {
    AADSTS50011: "The redirect URL is not registered in Entra. Ask your administrator to check the SPA redirect URL.",
    AADSTS65001: "Permission to access the workbench API has not been consented. Contact your administrator.",
    AADSTS70011: "The workbench API scope is not configured correctly. Contact your administrator.",
    AADSTS500011: "The workbench API registration could not be found in this tenant. Contact your administrator.",
    AADSTS50105: "Your account has not been assigned access to this application. Contact your administrator.",
    AADSTS53003: "Your organisation's access policy blocked this sign-in. Contact your administrator.",
  };
  if (code) return `${explanations[code] || "Microsoft Entra could not complete sign-in. Contact your administrator."} (${code})`;
  if (error?.errorCode === "interaction_in_progress") return "A sign-in is already in progress. Finish it before trying again.";
  if (error?.errorCode === "user_cancelled") return "Sign-in was cancelled. You can try again.";
  return "Unable to complete Microsoft Entra sign-in. Check your connection and try again.";
}
