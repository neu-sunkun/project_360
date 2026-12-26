import { useState } from "react";
import { InteractionStatus } from "@azure/msal-browser";
import { useMsal } from "@azure/msal-react";
import { apiRequest, loginRequest } from "../auth/msalConfig";
import { describeEntraError } from "../auth/entraErrors";
import "./Login.css";

export default function Login({ initialError, reauthenticate = false, notice }) {
  const { instance, inProgress } = useMsal();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState(initialError ? describeEntraError(initialError) : "");
  const busy = pending || inProgress !== InteractionStatus.None;

  async function signIn() {
    if (busy) return;
    setPending(true);
    setError("");
    try {
      const account = instance.getActiveAccount();
      if (reauthenticate && account) {
        await instance.acquireTokenRedirect({ ...apiRequest, account });
      } else {
        await instance.loginRedirect(loginRequest);
      }
    } catch (err) {
      setError(describeEntraError(err));
      setPending(false);
    }
  }

  return (
    <div
      style={{
        height: "100vh",
        display: "flex",
        flexDirection: "column",
        alignItems: "center",
        justifyContent: "center",
        gap: 16,
        background: "var(--wb-navy)",
        color: "#fff",
      }}
    >
      <h1 style={{ margin: 0 }}>360 Platform</h1>
      <p style={{ color: "rgba(255,255,255,0.7)", margin: 0 }}>
        {notice || (reauthenticate ? "Your sign-in needs attention. Continue to Microsoft to verify your account." : "Sign in with your organisation account to continue.")}
      </p>
      {error && <div role="alert" style={{ maxWidth: 520, padding: 16, borderRadius: 6, background: "#fff", color: "#9f1239" }}>{error}</div>}
      <button
        type="button"
        className="wb-login-button"
        onClick={signIn}
        disabled={busy}
        aria-busy={busy}
      >
        {busy ? "Connecting to Microsoft…" : reauthenticate ? "Continue sign-in" : "Sign in with Microsoft Entra ID"}
      </button>
    </div>
  );
}
