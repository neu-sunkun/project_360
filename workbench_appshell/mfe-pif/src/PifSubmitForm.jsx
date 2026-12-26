import { useCallback, useEffect, useState } from "react";
import PifSubmissionsTable from "./PifSubmissionsTable";

const inputStyle = {
  width: "100%",
  padding: "8px 10px",
  border: "1px solid var(--wb-n200)",
  borderRadius: 4,
  fontSize: 14,
  fontFamily: "var(--wb-font)",
  boxSizing: "border-box",
};

const labelStyle = {
  display: "block",
  fontSize: 12,
  fontWeight: 600,
  color: "var(--wb-n600)",
  marginBottom: 4,
  textTransform: "uppercase",
  letterSpacing: 0.3,
};

const fieldWrap = { marginBottom: 14 };

function emptyClient() {
  return { id: "", name: "", email: "" };
}

export default function PifSubmitForm({ apiClient }) {
  const [clients, setClients] = useState([emptyClient()]);
  const [instrument, setInstrument] = useState("");
  const [orderType, setOrderType] = useState("buy");
  const [quantity, setQuantity] = useState("");
  const [priceType, setPriceType] = useState("market");
  const [price, setPrice] = useState("");
  const [tradeDate, setTradeDate] = useState("");
  const [notes, setNotes] = useState("");

  const [submitting, setSubmitting] = useState(false);
  const [errors, setErrors] = useState([]);
  const [result, setResult] = useState(null); // { uniqueId, status, statusHistory }
  const [mySubmissions, setMySubmissions] = useState([]);

  const loadMine = useCallback(async () => {
    try {
      const { data } = await apiClient.get("/pif");
      setMySubmissions(data.submissions || []);
    } catch {
      /* non-fatal — the form itself still works */
    }
  }, [apiClient]);

  useEffect(() => {
    loadMine();
  }, [loadMine]);

  function updateClient(i, field, value) {
    setClients((cs) => cs.map((c, idx) => (idx === i ? { ...c, [field]: value } : c)));
  }
  function addClient() {
    setClients((cs) => [...cs, emptyClient()]);
  }
  function removeClient(i) {
    setClients((cs) => cs.filter((_, idx) => idx !== i));
  }

  async function handleSubmit(e) {
    e.preventDefault();
    setErrors([]);
    setResult(null);
    setSubmitting(true);
    try {
      const { data } = await apiClient.post("/pif", {
        clients,
        instrument,
        orderType,
        quantity: Number(quantity),
        priceType,
        price: priceType === "limit" ? Number(price) : null,
        tradeDate,
        notes,
      });
      setResult(data);
      // Reset the form for the next PIF, but leave the confirmation visible.
      setClients([emptyClient()]);
      setInstrument("");
      setQuantity("");
      setPrice("");
      setTradeDate("");
      setNotes("");
      loadMine();
    } catch (err) {
      const apiErrors = err.response?.data?.errors || [err.response?.data?.error || "Submission failed"];
      setErrors(apiErrors);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div style={{ maxWidth: 760 }}>
      <h3 style={{ marginTop: 0 }}>Submit PIF</h3>
      <p style={{ color: "var(--wb-n600)", fontSize: 13, marginTop: -8 }}>
        Notifies the client(s) of the trade and issues a verification ID for the PWM desk.
      </p>

      {result && (
        // FR-06: on-screen information alert with the unique ID, shown
        // immediately after submission.
        <div
          style={{
            background: "var(--wb-teal-50)",
            border: "1px solid var(--wb-teal)",
            borderRadius: 6,
            padding: "14px 16px",
            marginBottom: 20,
          }}
        >
          <div style={{ fontWeight: 700, color: "var(--wb-teal)", marginBottom: 4 }}>
            PIF submitted — verification ID issued
          </div>
          <div style={{ fontFamily: "var(--wb-mono)", fontSize: 18, fontWeight: 700, letterSpacing: 0.5 }}>
            {result.uniqueId}
          </div>
          <div style={{ fontSize: 13, color: "var(--wb-n600)", marginTop: 6 }}>
            Status: {result.status}. This ID has also been emailed to you — relay it to the PWM
            desk to authorize execution.
          </div>
        </div>
      )}

      {errors.length > 0 && (
        <div
          style={{
            background: "var(--wb-red-50)",
            border: "1px solid var(--wb-red)",
            borderRadius: 6,
            padding: "10px 14px",
            marginBottom: 16,
            fontSize: 13,
            color: "var(--wb-red-600)",
          }}
        >
          <ul style={{ margin: 0, paddingLeft: 18 }}>
            {errors.map((e, i) => (
              <li key={i}>{e}</li>
            ))}
          </ul>
        </div>
      )}

      <form onSubmit={handleSubmit}>
        <div style={fieldWrap}>
          <label style={labelStyle}>Client(s)</label>
          {clients.map((c, i) => (
            <div key={i} style={{ display: "flex", gap: 8, marginBottom: 6, alignItems: "center" }}>
              <input
                style={inputStyle}
                placeholder="Client ID"
                value={c.id}
                onChange={(e) => updateClient(i, "id", e.target.value)}
                required
              />
              <input
                style={inputStyle}
                placeholder="Client name"
                value={c.name}
                onChange={(e) => updateClient(i, "name", e.target.value)}
              />
              <input
                style={inputStyle}
                placeholder="Client email"
                type="email"
                value={c.email}
                onChange={(e) => updateClient(i, "email", e.target.value)}
                required
              />
              {clients.length > 1 && (
                <button type="button" onClick={() => removeClient(i)} style={{ ...smallBtn, color: "var(--wb-red)" }}>
                  ✕
                </button>
              )}
            </div>
          ))}
          <button type="button" onClick={addClient} style={smallBtn}>
            + Add client
          </button>
        </div>

        <div style={{ display: "flex", gap: 12 }}>
          <div style={{ ...fieldWrap, flex: 2 }}>
            <label style={labelStyle}>Instrument / Product</label>
            <input style={inputStyle} value={instrument} onChange={(e) => setInstrument(e.target.value)} required />
          </div>
          <div style={{ ...fieldWrap, flex: 1 }}>
            <label style={labelStyle}>Order type</label>
            <select style={inputStyle} value={orderType} onChange={(e) => setOrderType(e.target.value)}>
              <option value="buy">Buy</option>
              <option value="sell">Sell</option>
            </select>
          </div>
        </div>

        <div style={{ display: "flex", gap: 12 }}>
          <div style={{ ...fieldWrap, flex: 1 }}>
            <label style={labelStyle}>Quantity</label>
            <input
              style={inputStyle}
              type="number"
              min="1"
              value={quantity}
              onChange={(e) => setQuantity(e.target.value)}
              required
            />
          </div>
          <div style={{ ...fieldWrap, flex: 1 }}>
            <label style={labelStyle}>Price type</label>
            <select style={inputStyle} value={priceType} onChange={(e) => setPriceType(e.target.value)}>
              <option value="market">Market</option>
              <option value="limit">Limit</option>
            </select>
          </div>
          {priceType === "limit" && (
            <div style={{ ...fieldWrap, flex: 1 }}>
              <label style={labelStyle}>Price</label>
              <input
                style={inputStyle}
                type="number"
                step="0.01"
                value={price}
                onChange={(e) => setPrice(e.target.value)}
                required
              />
            </div>
          )}
          <div style={{ ...fieldWrap, flex: 1 }}>
            <label style={labelStyle}>Trade date</label>
            <input
              style={inputStyle}
              type="date"
              value={tradeDate}
              onChange={(e) => setTradeDate(e.target.value)}
              required
            />
          </div>
        </div>

        <div style={fieldWrap}>
          <label style={labelStyle}>Notes (optional)</label>
          <textarea style={{ ...inputStyle, minHeight: 60 }} value={notes} onChange={(e) => setNotes(e.target.value)} />
        </div>

        <button
          type="submit"
          disabled={submitting}
          style={{
            background: "var(--wb-navy)",
            color: "#fff",
            border: "none",
            borderRadius: 6,
            padding: "10px 22px",
            fontSize: 14,
            fontWeight: 600,
            cursor: submitting ? "default" : "pointer",
            opacity: submitting ? 0.7 : 1,
          }}
        >
          {submitting ? "Submitting…" : "Submit PIF"}
        </button>
      </form>

      <h4 style={{ marginTop: 32, marginBottom: 8 }}>My submissions</h4>
      <PifSubmissionsTable submissions={mySubmissions} emptyText="You haven't submitted any PIFs yet." />
    </div>
  );
}

const smallBtn = {
  background: "var(--wb-n50)",
  border: "1px solid var(--wb-n200)",
  borderRadius: 4,
  padding: "6px 10px",
  fontSize: 13,
  cursor: "pointer",
};
