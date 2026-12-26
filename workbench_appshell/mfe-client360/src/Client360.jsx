import React, { useEffect, useState } from "react";
import { TodpAccountDetails, TodpClientProfile } from "./TodpDetails";
import { formatDate as date } from "./utils/dateTime";

const card = { border: "1px solid var(--wb-n200, #dbe4ee)", borderRadius: 10, padding: 18, background: "#fff", boxShadow: "0 1px 2px #162a3d0d" };
const button = { border: "1px solid var(--wb-n300, #c8d3df)", background: "#fff", borderRadius: 6, padding: "7px 10px", cursor: "pointer", color: "var(--wb-navy, #1a3a5c)" };
const primary = { ...button, background: "var(--wb-navy, #1a3a5c)", color: "#fff", borderColor: "var(--wb-navy, #1a3a5c)" };
const text = value => value == null || value === "" ? "—" : String(value);
const DEFAULT_SORT = "lastUpdated";

export default function Client360({ apiClient, pathname = "/clients/360", navigate = () => {} }) {
  const base = "/clients/360"; const suffix = pathname.startsWith(base) ? pathname.slice(base.length) : "";
  if (suffix.startsWith("/client/")) return <TodpClientProfile key={suffix} apiClient={apiClient} clientId={decodeURIComponent(suffix.slice(8))} navigate={navigate}/>;
  if (suffix.startsWith("/account/")) return <TodpClientProfile key={suffix} apiClient={apiClient} accountId={decodeURIComponent(suffix.slice(9))} navigate={navigate}/>;
  if (suffix.startsWith("/account-details/")) return <TodpAccountDetails key={suffix} apiClient={apiClient} accountId={decodeURIComponent(suffix.slice(17))} navigate={navigate}/>;
  return <ClientList apiClient={apiClient} navigate={navigate}/>;
}

function ClientList({ apiClient, navigate }) {
  const [data, setData] = useState({ items: [] });
  const [categories, setCategories] = useState([]);
  const [category, setCategory] = useState("");
  const [search, setSearch] = useState("");
  const [sort, setSort] = useState(DEFAULT_SORT);
  const [applied, setApplied] = useState({ category: "", search: "", sort: DEFAULT_SORT });
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [source, setSource] = useState(null);

  const runSearch = () => setApplied({ category, search, sort });
  const reset = () => {
    setSearch("");
    setCategory("");
    setSort(DEFAULT_SORT);
    setApplied({ category: "", search: "", sort: DEFAULT_SORT });
  };

  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    apiClient.get("/client-information/account-categories", { signal: controller.signal })
      .then(result => { if (active) setCategories(result.data); }).catch(() => {});
    return () => { active = false; controller.abort(); };
  }, [apiClient]);
  // Status is informative, not a prerequisite for displaying retrieved rows.
  // The authenticated endpoint throttles database checks (30s success / 5s failure).
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    apiClient.get("/client-information/source-status", { signal: controller.signal })
      .then(result => { if (active) setSource(result.data); })
      .catch(() => { if (active) setSource({ enabled: true, connected: false }); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, applied]);
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    setError("");
    apiClient.get("/client-information/clients", { params: { accountCategory: applied.category, search: applied.search, sort: applied.sort, size: 50 }, signal: controller.signal }).then(accounts => {
      if (!active) return;
      setData(accounts.data);
    }).catch(() => {
      if (!active) return;
      setError("Client data could not be loaded.");
      setSource({ enabled: true, connected: false });
    }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, applied]);

  return <section>
    <div style={{ display: "flex", justifyContent: "space-between", alignItems: "flex-start", gap: 14, flexWrap: "wrap" }}>
      <Header title="Client 360" subtitle="Search client accounts across all account types and statuses."/>
      <SourceState source={source}/>
    </div>
    <div style={{ ...card, marginBottom: 16, display: "flex", gap: 10, flexWrap: "wrap" }}>
      <input aria-label="Search clients or accounts" value={search} onChange={event => setSearch(event.target.value)}
        onKeyDown={event => event.key === "Enter" && runSearch()} placeholder="Client, ID, account name or number"
        style={{ flex: "1 1 280px", padding: 9, border: "1px solid #c8d3df", borderRadius: 6 }}/>
      <select aria-label="Account category" value={category} onChange={event => {
        setCategory(event.target.value);
        setApplied({ category: event.target.value, search, sort });
      }} style={control}>
        <option value="">All accounts</option>
        {categories.map(value => <option key={value}>{value}</option>)}
      </select>
      <select aria-label="Sort results" value={sort} onChange={event => {
        setSort(event.target.value);
        setApplied({ category, search, sort: event.target.value });
      }} style={control}>
        <option value={DEFAULT_SORT}>Latest Gold update</option>
        <option value="clientName">Client name</option>
        <option value="accountName">Account name</option>
        <option value="accountNumber">Account number</option>
      </select>
      <button type="button" style={{ ...primary, opacity: loading ? .72 : 1 }} onClick={runSearch} disabled={loading}>{loading ? "Searching…" : "Search"}</button>
      <button type="button" style={{ ...button, opacity: loading ? .72 : 1 }} onClick={reset} aria-label="Reset client search">Reset</button>
    </div>
    <div aria-live="polite">
      {loading && <p style={{ color: "var(--wb-n600, #607080)", margin: "0 0 12px" }}>Retrieving client information…</p>}
      {error && <Notice text={error}/>}
      {!loading && !error && data.recencyAvailable === false && <p style={{ color: "#607080" }}>
        Gold update dates are unavailable. Results are sorted by client name.
      </p>}
    </div>
    {!error && !loading && <div style={{ ...card, overflowX: "auto" }}>
      <table style={{ width: "100%", minWidth: 760, borderCollapse: "collapse", fontSize: 13 }}>
        <thead><tr>
          {["Client", "ID number", "Account", "Account number", "Category", "Opened", "Status"].map(label => <th key={label} style={th}>{label}</th>)}
          {data.recencyAvailable && <th style={th}>Last Gold update</th>}
        </tr></thead>
        <tbody>{data.items.map(item => <tr key={item.accountId}>
          <td style={td}>{text(item.clientName)}</td>
          <td style={td}>{item.clientId ? (
            <button type="button" style={link} title="Open client profile" onClick={() => navigate(`/clients/360/client/${encodeURIComponent(item.clientId)}`)}>
              {String(item.idNumber ?? "").trim() || "Open client"}
            </button>
          ) : text(item.idNumber)}</td>
          <td style={td}>{text(item.accountName)}</td>
          <td style={td}>{item.accountId ? (
            <button type="button" style={link} title="Open account profile" onClick={() => navigate(`/clients/360/account-details/${encodeURIComponent(item.accountId)}`)}>
              {String(item.accountNumber ?? "").trim() || "Open account"}
            </button>
          ) : text(item.accountNumber)}</td>
          <td style={td}>{text(item.accountCategory)}</td>
          <td style={td}>{date(item.accountOpenDate)}</td>
          <td style={td}>{text(item.accountStatus)}</td>
          {data.recencyAvailable && <td style={td}>{date(item.lastUpdatedAt)}</td>}
        </tr>)}</tbody>
      </table>
      {!data.items.length && <p style={{ color: "var(--wb-n600, #607080)" }}>No accounts match the selected criteria.</p>}
    </div>}
  </section>;
}

function Profile({ apiClient, clientId, accountId, navigate }) { const [profile, setProfile] = useState(null); const [error, setError] = useState(""); useEffect(() => { const path = accountId ? `/client-information/clients/by-account/${encodeURIComponent(accountId)}` : `/client-information/clients/${encodeURIComponent(clientId)}`; apiClient.get(path).then(result => setProfile(result.data)).catch(() => setError("The Client 360 profile could not be loaded.")); }, [apiClient, clientId, accountId]); if (error) return <><Back navigate={navigate}/><Notice text={error}/></>; if (!profile) return <p>Loading Client 360 profile…</p>; return <section><Back navigate={navigate}/><Header title={profile.fullName || "Client 360"} subtitle={`Client ${text(profile.clientId)} · ${text(profile.residenceCountry)}`}/><div style={grid}><Details title="Identity" values={{ "ID type": profile.idType, "ID number": profile.idNumber, "Date of birth": date(profile.dateOfBirth), Nationality: profile.nationality, Residence: profile.residenceCountry }}/><Details title="Contact" values={{ Email: profile.email, "Mobile phone": profile.mobilePhone, "Home phone": profile.homePhone, Address: profile.residentialAddress }}/></div><div style={{ ...card, marginTop: 16, overflowX: "auto" }}><h3 style={{ marginTop: 0 }}>Eligible accounts</h3><table style={{ width: "100%", minWidth: 520, borderCollapse: "collapse", fontSize: 13 }}><thead><tr>{["Account", "Number", "Category", "Status"].map(label => <th key={label} style={th}>{label}</th>)}</tr></thead><tbody>{(profile.accounts || []).map(account => <tr key={account.accountId}><td style={td}><button style={link} onClick={() => navigate(`/clients/360/account-details/${encodeURIComponent(account.accountId)}`)}>{text(account.accountName)}</button></td><td style={td}>{text(account.accountNumber)}</td><td style={td}>{text(account.accountCategory)}</td><td style={td}>{text(account.accountStatus)}</td></tr>)}</tbody></table></div></section>; }
function Account({ apiClient, accountId, navigate }) { const [account, setAccount] = useState(null); const [error, setError] = useState(""); useEffect(() => { apiClient.get(`/client-information/accounts/${encodeURIComponent(accountId)}`).then(result => setAccount(result.data)).catch(() => setError("The account details could not be loaded.")); }, [apiClient, accountId]); if (error) return <><Back navigate={navigate}/><Notice text={error}/></>; if (!account) return <p>Loading account details…</p>; return <section><Back navigate={navigate}/><Header title={account.accountName || "Account details"} subtitle={`Account ${text(account.accountNumber)} · ${text(account.accountStatus)}`}/><div style={grid}><Details title="Account identity" values={{ "Account ID": account.accountId, "Account number": account.accountNumber, Category: account.accountCategory, Opened: date(account.accountOpenDate), Currency: account.baseCurrency }}/><Details title="Client and contact" values={{ Client: account.fullName, "ID number": account.idNumber, Email: account.email, Phone: account.mobilePhone, Address: account.residentialAddress }}/><Details title="Controls and indicators" values={{ "Special code": account.specialCode, "Margin indicator": account.marginIndicator, Relationship: account.relationship, Capacity: account.capacity }}/></div></section>; }
function Header({ title, subtitle }) { return <div style={{ marginBottom: 18 }}><p style={{ margin: 0, color: "var(--wb-teal, #0f766e)", fontSize: 12, fontWeight: 700, textTransform: "uppercase" }}>Clients</p><h2 style={{ color: "var(--wb-navy, #1a3a5c)", margin: "5px 0" }}>{title}</h2><p style={{ color: "var(--wb-n600, #607080)", margin: 0 }}>{subtitle}</p></div>; }
function Details({ title, values }) { return <div style={card}><h3 style={{ marginTop: 0, color: "var(--wb-navy, #1a3a5c)" }}>{title}</h3>{Object.entries(values).map(([label, value]) => <div key={label} style={{ display: "grid", gridTemplateColumns: "125px 1fr", gap: 8, padding: "7px 0", borderTop: "1px solid #eef2f6", fontSize: 13 }}><strong style={{ color: "#607080" }}>{label}</strong><span>{text(value)}</span></div>)}</div>; }
function Back({ navigate }) { return <button style={{ ...button, marginBottom: 14 }} onClick={() => navigate("/clients/360")}>← Client 360</button>; }
function Notice({ text: message }) { return <div style={{ ...card, color: "var(--wb-red, #b91c1c)" }}>{message}</div>; }
function SourceState({ source }) { const state = source?.connected ? ["#17734a", "#f2fbf6", "#b9dfd4", `PostgreSQL connected · ${source.database || "database ready"}`] : source?.enabled ? ["#b42318", "#fff5f4", "#f0d0cd", "PostgreSQL configured · connection unavailable"] : ["#607080", "#f6f7f8", "#dbe4ee", source ? "PostgreSQL configuration missing" : "Checking PostgreSQL connection…"]; return <div title="Live status of the client-data source" style={{ display: "inline-flex", alignItems: "center", gap: 8, border: `1px solid ${state[2]}`, borderRadius: 999, padding: "7px 11px", background: state[1], color: state[0], fontSize: 11, fontWeight: 650, whiteSpace: "nowrap" }}><span style={{ width: 8, height: 8, borderRadius: "50%", background: state[0] }}/>{state[3]}</div>; }
const control = { padding: 9, border: "1px solid #c8d3df", borderRadius: 6 }, grid = { display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(260px, 1fr))", gap: 16 }, th = { textAlign: "left", padding: "9px 8px", color: "#607080", borderBottom: "1px solid #dbe4ee" }, td = { padding: "10px 8px", borderBottom: "1px solid #eef2f6", verticalAlign: "top" }, link = { background: "none", border: 0, color: "var(--wb-navy, #1a3a5c)", cursor: "pointer", padding: 0, fontWeight: 650, textAlign: "left" };
