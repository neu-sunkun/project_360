const cellStyle = { padding: "8px 10px", fontSize: 13, borderBottom: "1px solid var(--wb-n100)" };
const headStyle = { ...cellStyle, fontWeight: 700, color: "var(--wb-n600)", fontSize: 11, textTransform: "uppercase", letterSpacing: 0.3, background: "var(--wb-n25)" };

const STATUS_COLORS = {
  Submitted: "var(--wb-n600)",
  "Client Notified": "var(--wb-n600)",
  "Pending Verification": "var(--wb-amber)",
  Verified: "var(--wb-teal)",
  "Rejected/Discrepancy": "var(--wb-red)",
  Expired: "var(--wb-red)",
};

export default function PifSubmissionsTable({ submissions, onSelect, emptyText = "No submissions." }) {
  if (!submissions?.length) {
    return <p style={{ color: "var(--wb-n600)", fontSize: 13 }}>{emptyText}</p>;
  }

  return (
    <table style={{ width: "100%", borderCollapse: "collapse" }}>
      <thead>
        <tr>
          <th style={headStyle}>Unique ID</th>
          <th style={headStyle}>Client(s)</th>
          <th style={headStyle}>Instrument</th>
          <th style={headStyle}>Order</th>
          <th style={headStyle}>Trade date</th>
          <th style={headStyle}>Status</th>
        </tr>
      </thead>
      <tbody>
        {submissions.map((s) => (
          <tr
            key={s.submissionId}
            onClick={() => onSelect?.(s.uniqueId)}
            style={{ cursor: onSelect ? "pointer" : "default" }}
          >
            <td style={{ ...cellStyle, fontFamily: "var(--wb-mono)" }}>{s.uniqueId}</td>
            <td style={cellStyle}>{(s.clients || []).join(", ")}</td>
            <td style={cellStyle}>{s.instrument}</td>
            <td style={cellStyle}>
              {s.orderType} × {s.quantity}
            </td>
            <td style={cellStyle}>{s.tradeDate}</td>
            <td style={{ ...cellStyle, color: STATUS_COLORS[s.status] || "var(--wb-n800)", fontWeight: 600 }}>
              {s.status}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
