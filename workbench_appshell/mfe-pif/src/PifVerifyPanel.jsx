import { useCallback, useEffect, useState } from "react";
import PifSubmissionsTable from "./PifSubmissionsTable";
import { formatDateTime } from "./utils/dateTime";

const inputStyle = {
  padding: "8px 10px",
  border: "1px solid var(--wb-n200)",
  borderRadius: 4,
  fontSize: 14,
  fontFamily: "var(--wb-mono)",
};

export default function PifVerifyPanel({ apiClient }) {
  const [uniqueIdInput, setUniqueIdInput] = useState("");
  const [clientNameInput, setClientNameInput] = useState("");
  const [searchResults, setSearchResults] = useState(null);
  const [searchError, setSearchError] = useState(null);

  const [record, setRecord] = useState(null);
  const [detailError, setDetailError] = useState(null);
  const [notes, setNotes] = useState("");
  const [deciding, setDeciding] = useState(false);
  const [decisionError, setDecisionError] = useState(null);

  const [pending, setPending] = useState([]);

  const loadPending = useCallback(async () => {
    try {
      const { data } = await apiClient.get("/pif/pending");
      setPending(data.submissions || []);
    } catch {
      /* non-fatal */
    }
  }, [apiClient]);

  useEffect(() => {
    loadPending();
  }, [loadPending]);

  async function openByUniqueId(uniqueId) {
    setDetailError(null);
    setDecisionError(null);
    setNotes("");
    try {
      const { data } = await apiClient.get(`/pif/${encodeURIComponent(uniqueId)}`);
      setRecord(data);
    } catch (err) {
      setRecord(null);
      setDetailError(err.response?.data?.error || "Submission not found");
    }
  }

  async function handleLookup(e) {
    e.preventDefault();
    if (uniqueIdInput.trim()) {
      openByUniqueId(uniqueIdInput.trim());
      return;
    }
    // BRD risk mitigation: fallback search by client name when the
    // unique ID was mistyped or not on hand.
    setSearchError(null);
    setSearchResults(null);
    try {
      const { data } = await apiClient.get("/pif", {
        params: { clientName: clientNameInput },
      });
      setSearchResults(data.submissions || []);
    } catch (err) {
      setSearchError(err.response?.data?.error || "Search failed");
    }
  }

  async function decide(outcome) {
    if (!record) return;
    setDeciding(true);
    setDecisionError(null);
    try {
      const { data } = await apiClient.post(`/pif/${encodeURIComponent(record.uniqueId)}/verify`, {
        outcome,
        notes,
      });
      setRecord((r) => ({ ...r, status: data.status, verification: data.verification }));
      loadPending();
    } catch (err) {
      setDecisionError(err.response?.data?.error || "Decision failed");
    } finally {
      setDeciding(false);
    }
  }

  const isTerminal = record && ["Verified", "Rejected/Discrepancy", "Expired"].includes(record.status);

  return (
    <div style={{ maxWidth: 900 }}>
      <h3 style={{ marginTop: 0 }}>Verify PIF</h3>
      <p style={{ color: "var(--wb-n600)", fontSize: 13, marginTop: -8 }}>
        Look up the submission using the verification ID quoted by the TR, confirm the details
        match, and mark it Verified or Rejected before trade execution proceeds.
      </p>

      <form onSubmit={handleLookup} style={{ display: "flex", gap: 8, marginBottom: 20, flexWrap: "wrap" }}>
        <input
          style={{ ...inputStyle, width: 220 }}
          placeholder="PIF-XXXXXXXXXXXXXXXXXXXX"
          value={uniqueIdInput}
          onChange={(e) => setUniqueIdInput(e.target.value)}
        />
        <span style={{ alignSelf: "center", color: "var(--wb-n600)", fontSize: 13 }}>or</span>
        <input
          style={{ ...inputStyle, fontFamily: "var(--wb-font)", width: 200 }}
          placeholder="Search by client name"
          value={clientNameInput}
          onChange={(e) => setClientNameInput(e.target.value)}
        />
        <button
          type="submit"
          style={{
            background: "var(--wb-navy)",
            color: "#fff",
            border: "none",
            borderRadius: 6,
            padding: "8px 18px",
            fontSize: 14,
            fontWeight: 600,
            cursor: "pointer",
          }}
        >
          Look up
        </button>
      </form>

      {searchError && <p style={{ color: "var(--wb-red)", fontSize: 13 }}>{searchError}</p>}
      {searchResults && (
        <div style={{ marginBottom: 24 }}>
          <PifSubmissionsTable
            submissions={searchResults}
            onSelect={openByUniqueId}
            emptyText="No submissions match that client name."
          />
        </div>
      )}

      {detailError && <p style={{ color: "var(--wb-red)", fontSize: 13 }}>{detailError}</p>}

      {record && (
        <div
          style={{
            border: "1px solid var(--wb-n200)",
            borderRadius: 8,
            padding: 18,
            marginBottom: 28,
            background: "var(--wb-n0)",
          }}
        >
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "baseline" }}>
            <div style={{ fontFamily: "var(--wb-mono)", fontWeight: 700, fontSize: 16 }}>{record.uniqueId}</div>
            <div style={{ fontWeight: 700, color: statusColor(record.status) }}>{record.status}</div>
          </div>

          <dl style={{ display: "grid", gridTemplateColumns: "140px 1fr", rowGap: 6, fontSize: 13, marginTop: 12 }}>
            <dt style={{ color: "var(--wb-n600)" }}>Submitted by</dt>
            <dd style={{ margin: 0 }}>{record.trName}</dd>
            <dt style={{ color: "var(--wb-n600)" }}>Client(s)</dt>
            <dd style={{ margin: 0 }}>
              {record.clients.map((c) => `${c.name || c.id} <${c.email}>`).join(", ")}
            </dd>
            <dt style={{ color: "var(--wb-n600)" }}>Instrument</dt>
            <dd style={{ margin: 0 }}>{record.instrument}</dd>
            <dt style={{ color: "var(--wb-n600)" }}>Order</dt>
            <dd style={{ margin: 0 }}>
              {record.orderType} × {record.quantity} @ {record.priceType}
              {record.price ? ` (${record.price})` : ""}
            </dd>
            <dt style={{ color: "var(--wb-n600)" }}>Trade date</dt>
            <dd style={{ margin: 0 }}>{record.tradeDate}</dd>
            {record.notes && (
              <>
                <dt style={{ color: "var(--wb-n600)" }}>Notes</dt>
                <dd style={{ margin: 0 }}>{record.notes}</dd>
              </>
            )}
          </dl>

          {!isTerminal ? (
            <div style={{ marginTop: 16 }}>
              <textarea
                placeholder="Verification notes (optional)"
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                style={{
                  width: "100%",
                  minHeight: 50,
                  padding: 8,
                  border: "1px solid var(--wb-n200)",
                  borderRadius: 4,
                  fontFamily: "var(--wb-font)",
                  fontSize: 13,
                  boxSizing: "border-box",
                  marginBottom: 10,
                }}
              />
              {decisionError && <p style={{ color: "var(--wb-red)", fontSize: 13 }}>{decisionError}</p>}
              <div style={{ display: "flex", gap: 10 }}>
                <button
                  disabled={deciding}
                  onClick={() => decide("Verified")}
                  style={{ ...decisionBtn, background: "var(--wb-teal)" }}
                >
                  Mark Verified
                </button>
                <button
                  disabled={deciding}
                  onClick={() => decide("Rejected/Discrepancy")}
                  style={{ ...decisionBtn, background: "var(--wb-red)" }}
                >
                  Reject / Discrepancy
                </button>
              </div>
            </div>
          ) : (
            record.verification && (
              <div style={{ marginTop: 16, fontSize: 13, color: "var(--wb-n600)" }}>
                Decided by {record.verification.verifiedByName} at{" "}
                {formatDateTime(record.verification.at)}
                {record.verification.notes ? ` — "${record.verification.notes}"` : ""}
              </div>
            )
          )}
        </div>
      )}

      <h4 style={{ marginBottom: 8 }}>Pending verification (overdue)</h4>
      <p style={{ color: "var(--wb-n600)", fontSize: 12, marginTop: -6 }}>
        Submissions still awaiting a decision past the reminder threshold.
      </p>
      <PifSubmissionsTable
        submissions={pending}
        onSelect={openByUniqueId}
        emptyText="Nothing overdue right now."
      />
    </div>
  );
}

function statusColor(status) {
  if (status === "Verified") return "var(--wb-teal)";
  if (status === "Rejected/Discrepancy" || status === "Expired") return "var(--wb-red)";
  if (status === "Pending Verification") return "var(--wb-amber)";
  return "var(--wb-n700)";
}

const decisionBtn = {
  color: "#fff",
  border: "none",
  borderRadius: 6,
  padding: "9px 18px",
  fontSize: 14,
  fontWeight: 600,
  cursor: "pointer",
};
