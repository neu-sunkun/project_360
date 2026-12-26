import { useState } from "react";
import PifSubmitForm from "./PifSubmitForm";
import PifVerifyPanel from "./PifVerifyPanel";

const tabStyle = (active) => ({
  padding: "8px 16px",
  fontSize: 13,
  fontWeight: 600,
  cursor: "pointer",
  border: "none",
  borderBottom: active ? "2px solid var(--wb-navy)" : "2px solid transparent",
  background: "transparent",
  color: active ? "var(--wb-navy)" : "var(--wb-n600)",
});

// Was: const { apiClient, roles = [] } = useOutletContext();
// Can't reach across the federation boundary with React context (this
// component's React instance is not the shell's), so the shell passes
// these in as plain props via entry.jsx's mount(container, props) instead.
export default function PifModule({ apiClient, roles = [] }) {
  const effectiveRoles = roles.map(role => String(role).toLowerCase());
  const canSubmit = effectiveRoles.some((r) => ["superadmin"].includes(r));
  const canVerify = effectiveRoles.some((r) => ["superadmin"].includes(r));

  const defaultTab = canSubmit ? "submit" : "verify";
  const [tab, setTab] = useState(defaultTab);

  if (!canSubmit && !canVerify) {
    return (
      <p style={{ color: "var(--wb-red)" }}>
        Your role does not include superadmin access
        to PIF Trade Notification.
      </p>
    );
  }

  return (
    <div>
      {canSubmit && canVerify && (
        <div style={{ borderBottom: "1px solid var(--wb-n100)", marginBottom: 20 }}>
          <button style={tabStyle(tab === "submit")} onClick={() => setTab("submit")}>
            Submit PIF
          </button>
          <button style={tabStyle(tab === "verify")} onClick={() => setTab("verify")}>
            Verify PIF
          </button>
        </div>
      )}

      {tab === "submit" && canSubmit && <PifSubmitForm apiClient={apiClient} />}
      {tab === "verify" && canVerify && <PifVerifyPanel apiClient={apiClient} />}
    </div>
  );
}
