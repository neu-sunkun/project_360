import React, { useEffect, useRef, useState } from "react";
import { APP_TIME_ZONE, formatDateTime } from "./utils/dateTime";
import { styles } from "./rwsStyles";
import { rwsProfilePaths } from "./utils/rwsProfilePaths";
import { rwsEntry } from "./utils/rwsNavigation";
import RwsReports from "./RwsReports";

const BASE = "/inhouse-systems/rws";
const TABS = ["Accounts List", "Create Input", "Edit Input", "Delete Input", "Reports", "View History Log"];
const DETAILS = [["accountName", "Account name"], ["nric", "NRIC/Passport no."], ["nationality", "Nationality"], ["countryOfResidence", "Country of residence"], ["prStatus", "PR status"], ["dealerCode", "Dealer code"], ["dealerName", "Dealer name"]];
const blank = () => ({ accountNumber: "", blocked: false, blockDate: "", blockRemarks: "", remarks: "", channelType: "" });
function today() {
  const parts = new Intl.DateTimeFormat("en", { timeZone: APP_TIME_ZONE, year: "numeric", month: "2-digit", day: "2-digit" }).formatToParts(new Date());
  return ["year", "month", "day"].map(key => parts.find(p => p.type === key).value).join("-");
}

export default function RwsWorkspace({ apiClient, navigate, pathname, onBack }) {
  const [entry] = useState(() => rwsEntry(pathname));
  const [tab, setTab] = useState(entry.tab);
  const [form, setForm] = useState(blank), [selected, setSelected] = useState(null);
  const [channels, setChannels] = useState([]), [error, setError] = useState(""), [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false), [version, setVersion] = useState(0), [confirmDelete, setConfirmDelete] = useState(false);
  const [reportsOpened, setReportsOpened] = useState(false);
  const saving = useRef(false), mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  useEffect(() => {
    const c = new AbortController();
    apiClient.get(`${BASE}/channels`, { signal: c.signal }).then(({ data }) => { if (!c.signal.aborted) setChannels(data.items || []); })
      .catch(() => { if (!c.signal.aborted) setError("RWS channels could not be loaded. Reload the workspace to retry."); });
    return () => c.abort();
  }, [apiClient]);
  const reset = () => { setForm(blank()); setSelected(null); setError(""); setMessage(""); setConfirmDelete(false); };
  const choose = next => { if (saving.current) return; reset(); setTab(next); if(next === "Reports") setReportsOpened(true); };
  const update = (key, value) => { setConfirmDelete(false); setMessage(""); setForm(current => ({ ...current, [key]: value })); };
  const load = record => { setSelected(record); setForm({ ...blank(), ...record, blocked: Boolean(record.blocked) }); setError(""); setMessage("Account details loaded."); setConfirmDelete(false); };
  useEffect(() => {
    if(entry.error) { setError(entry.error); return; }
    if(!entry.accountNumber) return;
    const c=new AbortController();
    setBusy(true);
    apiClient.get(entry.revision ? `${BASE}/existing-accounts/record` : `${BASE}/available-accounts/${encodeURIComponent(entry.accountNumber)}`,
      { params: entry.revision ? { accountNumber: entry.accountNumber, revision: entry.revision } : undefined, signal:c.signal })
      .then(({data})=>{ if(!c.signal.aborted) load(data); })
      .catch(()=>{ if(!c.signal.aborted) setError("The linked RWS input is no longer available or has changed. Search for the account below."); })
      .finally(()=>{ if(!c.signal.aborted) setBusy(false); });
    return ()=>c.abort();
  },[apiClient,entry]);
  const existing = tab !== "Create Input", deleting = tab === "Delete Input";
  const inputTab = ["Create Input", "Edit Input", "Delete Input"].includes(tab);
  const disabled = busy || !selected || deleting;
  const save = async () => {
    if (saving.current || busy || !selected || (!deleting && (!form.channelType || (form.blocked && !form.blockRemarks?.trim()))) || (deleting && !confirmDelete)) return;
    saving.current = true; setBusy(true); setError(""); setMessage("");
    try {
      const payload = { accountNumber: selected.accountNumber, revision: selected.revision, channelType: form.channelType,
        blocked: form.blocked, blockRemarks: form.blockRemarks || "", remarks: form.remarks || "", confirmed: deleting && confirmDelete };
      if (deleting) await apiClient.delete(`${BASE}/inputs`, { data: payload });
      else if (existing) await apiClient.put(`${BASE}/inputs`, payload);
      else await apiClient.post(`${BASE}/inputs`, payload);
      if (mounted.current) { reset(); setVersion(v => v + 1); setMessage(`RWS input ${deleting ? "deleted" : existing ? "updated" : "created"}. The change is recorded in View History Log.`); }
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || "The change could not be confirmed. Check Accounts List and reload the record before retrying.");
    } finally { saving.current = false; if (mounted.current) setBusy(false); }
  };
  return <section className="rws-root">
    <style>{styles}</style><button className="ihs-back" type="button" disabled={busy} onClick={onBack}>All regulatory services</button>
    <div className="rws-header"><div className="rws-header-top"><div><p className="rws-eyebrow">Clients / Regulatory Services / RWS</p><h2>{tab}</h2></div><span className="rws-status">RWS account management</span></div>
      <div className="rws-nav" role="tablist" aria-label="RWS operations">{TABS.map((label, i) => <button key={label} id={`rws-tab-${i}`} type="button" role="tab" disabled={busy} aria-selected={tab === label} aria-controls="rws-panel" className={tab === label ? "rws-nav-active" : ""} onClick={() => choose(label)}>{label}</button>)}</div></div>
    <p className="rws-notice">Create, update or delete an RWS input. Account and client details are populated from gold and remain read-only.</p>
    <div className="rws-panel" id="rws-panel" role="tabpanel" aria-labelledby={`rws-tab-${TABS.indexOf(tab)}`}>
      {inputTab ? <>
        <h3>{deleting ? "RWS Input Deletion" : existing ? "RWS Input Update" : "RWS Input"}</h3>
        <AccountPicker key={`${tab}-${version}`} apiClient={apiClient} existing={existing} selected={selected} value={form.accountNumber} busy={busy}
          onChange={value => { reset(); setForm({ ...blank(), accountNumber: value }); }} onSelect={load} />
        {selected && <p className="rws-profile-context">Account profile: <ProfileLink href={rwsProfilePaths(selected).account} navigate={navigate} disabled={busy}>{selected.accountNumber}</ProfileLink></p>}
        <div className="rws-form-grid"><div className="rws-field-stack">{DETAILS.slice(0, 4).map(([key, label]) => key === "nric" && selected ? <div className="rws-field" key={key}><span>{label}</span><ProfileLink href={rwsProfilePaths(selected).client} navigate={navigate} disabled={busy}>{form.nric || "—"}</ProfileLink></div> : <Field key={key} label={label} value={form[key]} disabled placeholder="Select an account first" />)}</div>
          <div className="rws-field-stack">{DETAILS.slice(4).map(([key, label]) => <Field key={key} label={label} value={form[key]} disabled placeholder="Select an account first" />)}
            <label className="rws-field"><span>Channel</span><select value={form.channelType || ""} disabled={disabled} onChange={e => update("channelType", e.target.value)}><option value="">Select channel</option>{channels.map(c => <option key={c.channelType} value={c.channelType}>{c.channelType} · {c.channelDescription}</option>)}</select></label>
            <label className="rws-checkbox"><span>Block account</span><input type="checkbox" checked={form.blocked} disabled={disabled} aria-controls="rws-block-details" onChange={e => {
              const checked = e.target.checked; setForm(current => ({ ...current, blocked: checked, blockDate: checked ? today() : "", blockRemarks: checked ? current.blockRemarks : "" }));
            }} /></label>
            <div id="rws-block-details" hidden={!form.blocked}><Field label="Block date" type="date" value={form.blockDate} readOnly /><p className="rws-date-help">Singapore date, stamped automatically when the account is blocked.</p><Field label="Block remarks" value={form.blockRemarks} required={!deleting && form.blocked} disabled={disabled} onChange={value => update("blockRemarks", value)} />{!deleting && !form.blockRemarks?.trim() && <p className="rws-date-help">Block remarks are required when Block account is checked.</p>}</div>
          </div></div>
        <label className="rws-field rws-remarks"><span>Remarks</span><textarea rows={3} value={form.remarks || ""} disabled={disabled} maxLength={20000} onChange={e => update("remarks", e.target.value)} /></label>
        {deleting && selected && <label className="rws-delete-confirm"><input type="checkbox" checked={confirmDelete} disabled={busy} onChange={e => setConfirmDelete(e.target.checked)} />Confirm permanent deletion of this RWS input for account {selected.accountNumber}, channel {selected.channelType || "—"}. Gold data will remain unchanged.</label>}
        <div className="rws-actions"><button className="ihs-secondary" type="button" disabled={busy} onClick={reset}>Clear Fields</button><button className={`ihs-primary${deleting ? " rws-danger" : ""}`} type="button" disabled={busy || !selected || (deleting ? !confirmDelete : !form.channelType || (form.blocked && !form.blockRemarks?.trim()))} onClick={save}>{busy ? "Saving…" : deleting ? "Delete Input" : existing ? "Save Changes" : "Create Input"}</button></div>
      </> : tab === "Accounts List" ? <Accounts key={version} apiClient={apiClient} navigate={navigate} onSelect={(record, mode) => { choose(mode); load(record); }} />
        : tab === "View History Log" ? <History apiClient={apiClient} /> : null}
      {reportsOpened && <div hidden={tab !== "Reports"}><RwsReports apiClient={apiClient} /></div>}
      {error && <p className="rws-error" role="alert">{error}</p>}{message && <p className="rws-success" role="status">{message}</p>}
    </div></section>;
}

function AccountPicker({ apiClient, existing, selected, value, busy, onChange, onSelect }) {
  const [items, setItems] = useState([]), [loading, setLoading] = useState(false), [error, setError] = useState("");
  const [searched, setSearched] = useState(false), [hasMore, setHasMore] = useState(false), [open, setOpen] = useState(false), [activeIndex, setActiveIndex] = useState(-1);
  const generation = useRef(0), onSelectRef = useRef(onSelect); onSelectRef.current = onSelect;
  const detail = async (candidate, signal) => (await apiClient.get(existing ? `${BASE}/existing-accounts/record` : `${BASE}/available-accounts/${encodeURIComponent(candidate.accountNumber)}`,
    { params: existing ? { accountNumber: candidate.accountNumber, revision: candidate.revision } : undefined, signal })).data;
  useEffect(() => {
    const controller = new AbortController(); const id = ++generation.current;
    setItems([]); setLoading(false); setError(""); setSearched(false); setActiveIndex(-1);
    if (selected || value.trim().length < 3) return () => { controller.abort(); generation.current++; };
    setLoading(true);
    const timer = setTimeout(async () => {
      try {
        const { data } = await apiClient.get(`${BASE}/${existing ? "existing" : "available"}-accounts`, { params: { prefix: value.trim() }, signal: controller.signal });
        if (controller.signal.aborted || id !== generation.current) return;
        setItems(data.items || []); setHasMore(Boolean(data.hasMore)); setSearched(true);
        const exact = (data.items || []).filter(row => row.accountNumber === value.trim());
        if (exact.length === 1 && !data.hasMore) {
          const record = await detail(exact[0], controller.signal);
          if (!controller.signal.aborted && id === generation.current) { onSelectRef.current(record); setOpen(false); }
        }
      } catch { if (!controller.signal.aborted && id === generation.current) setError("Account details could not be loaded. Try again."); }
      finally { if (!controller.signal.aborted && id === generation.current) setLoading(false); }
    }, 350);
    return () => { clearTimeout(timer); controller.abort(); generation.current++; };
  }, [apiClient, value, existing, selected]);
  const select = async candidate => {
    const id = ++generation.current; setLoading(true); setError("");
    try { const record = await detail(candidate); if (id === generation.current) { onSelectRef.current(record); setOpen(false); } }
    catch { if (id === generation.current) setError("This record could not be loaded. Search again; duplicate inputs may require administrator review."); }
    finally { if (id === generation.current) setLoading(false); }
  };
  const handleKey = e => {
    if (e.key === "Escape") { setOpen(false); return; }
    if (!items.length || loading) return;
    if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); setOpen(true); setActiveIndex(i => e.key === "ArrowDown" ? (i + 1) % items.length : (i <= 0 ? items.length - 1 : i - 1)); }
    else if (e.key === "Enter" && open && activeIndex >= 0) { e.preventDefault(); select(items[activeIndex]); }
  };
  return <div className="rws-picker" onBlur={e => { if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false); }}>
    <label className="rws-field"><span>Account number</span><input role="combobox" aria-label="Account number" aria-autocomplete="list" aria-controls="rws-suggestions" aria-expanded={open && !selected && value.trim().length >= 3} aria-activedescendant={open && activeIndex >= 0 ? `rws-option-${activeIndex}` : undefined} aria-describedby="rws-picker-help" autoComplete="off" maxLength={7} value={value || ""} disabled={busy}
      onChange={e => { generation.current++; setOpen(true); onChange(e.target.value); }} onFocus={() => setOpen(true)} onKeyDown={handleKey} placeholder="Enter account number" /></label>
    <p className="rws-picker-help" id="rws-picker-help">Enter at least 3 characters. {existing ? "Search existing RWS inputs. Select the correct record and channel when multiple inputs exist." : "Only gold accounts without an RWS input are offered. Enter a valid full account number to populate its details."}</p>
    {open && !selected && value.trim().length >= 3 && <div className="rws-suggestions">{loading && <p role="status">Loading account details…</p>}
      <div id="rws-suggestions" role="listbox" aria-label="Matching RWS accounts">{items.map((r, i) => <button key={`${r.accountNumber}-${r.revision || i}`} id={`rws-option-${i}`} type="button" role="option" aria-selected={activeIndex === i} disabled={loading} className={activeIndex === i ? "rws-option-active" : ""} onClick={() => select(r)}><strong>{r.accountNumber} · {r.accountName || "Name unavailable"}</strong>{existing && <small>Channel {r.channelType || "—"} · {r.channelDescription || "Description unavailable"} · RWS date {r.rwsDate || "—"} · NRIC {r.nric || "—"}</small>}</button>)}</div>
      {searched && !loading && !items.length && <p role="status">{existing ? "No existing RWS inputs match this account number." : "No available gold accounts match. Accounts already in RWS are excluded."}</p>}{hasMore && <p>First 10 matches shown. Enter more characters to narrow the list.</p>}
    </div>}{error && <p role="alert" className="rws-error">{error}</p>}{selected && <p className="rws-selected" role="status">{existing ? "RWS input selected. Saved input values and available gold details have been loaded." : "Gold account selected. Account details have been populated."}</p>}
  </div>;
}
function Field({ label, value, onChange, type = "text", readOnly = false, disabled = false, required = false, placeholder = "" }) {
  return <label className="rws-field"><span>{label}{required && " *"}</span><input type={type} value={value ?? ""} required={required} aria-required={required || undefined} readOnly={readOnly} disabled={disabled} placeholder={placeholder} maxLength={type === "text" ? 20000 : undefined} onChange={e => onChange?.(e.target.value)} /></label>;
}
function Accounts({ apiClient, navigate, onSelect }) {
  const [search, setSearch] = useState(""), [applied, setApplied] = useState(""), [page, setPage] = useState(0), [refresh, setRefresh] = useState(0);
  const [expandedIndex, setExpandedIndex] = useState(null);
  const [data, setData] = useState({ items: [], hasMore: false }), [loading, setLoading] = useState(false), [error, setError] = useState("");
  useEffect(() => {
    const c = new AbortController(); setLoading(true); setError(""); setData({ items: [], hasMore: false }); setExpandedIndex(null);
    apiClient.get(`${BASE}/accounts`, { params: { search: applied, page, size: 25 }, signal: c.signal }).then(({ data }) => { if (!c.signal.aborted) setData(data); })
      .catch(() => { if (!c.signal.aborted) setError("RWS accounts could not be loaded. Try Search again."); }).finally(() => { if (!c.signal.aborted) setLoading(false); });
    return () => c.abort();
  }, [apiClient, applied, page, refresh]);
  return <><div className="rws-list-heading"><div><h3>Accounts List</h3><p>Browse RWS inputs with account details from gold.</p></div><span className="ihs-count">{loading ? "Loading…" : `${data.items.length} shown`}</span></div>
    <form className="rws-search-form" onSubmit={e => { e.preventDefault(); setApplied(search.trim()); setPage(0); setRefresh(v => v + 1); }}><label>Search accounts<input value={search} maxLength={100} onChange={e => setSearch(e.target.value)} placeholder="Account number, name or NRIC/Passport no." /></label><button className="ihs-primary" type="submit" disabled={loading}>Search</button><button className="ihs-secondary" type="button" onClick={() => { setSearch(""); setApplied(""); setPage(0); }}>Clear</button></form>
    {error && <p className="rws-error" role="alert">{error}</p>}
    <Table columns={["Account number", "Account name", "NRIC/Passport no.", "Nationality", "Country of residence", "PR status", "Dealer code", "Dealer name", "RWS date", "Actions"]} empty={loading ? "Loading RWS accounts…" : error ? "Accounts unavailable." : "No RWS accounts match the selected criteria."}>
      {data.items.map((r, i) => <React.Fragment key={`${r.revision}-${i}`}>
        <tr><td><ProfileLink href={rwsProfilePaths(r).account} navigate={navigate}>{r.accountNumber}</ProfileLink></td><td>{r.accountName || "—"}</td><td><ProfileLink href={rwsProfilePaths(r).client} navigate={navigate}>{r.nric || "—"}</ProfileLink></td>{["nationality", "countryOfResidence", "prStatus", "dealerCode", "dealerName", "rwsDate"].map(key => <td key={key}>{r[key] || "—"}</td>)}
          <td><button className="ihs-secondary" type="button" aria-expanded={expandedIndex === i} aria-controls={`rws-record-details-${i}`} aria-label={`${expandedIndex === i ? "Hide" : "View"} RWS details for account ${r.accountNumber}, row ${i + 1}`} onClick={() => setExpandedIndex(current => current === i ? null : i)}>{expandedIndex === i ? "Hide" : "View"}</button></td>
        </tr>
        {expandedIndex === i && <tr><td colSpan={10} className="rws-expanded-cell">
          <section className="rws-record-detail" id={`rws-record-details-${i}`} aria-label={`RWS details for account ${r.accountNumber}`}>
            <dl>{[["Channel", r.channelDescription || r.channelType], ["Block account", r.blocked ? "Yes" : "No"], ["Block date", r.blockDate], ["Block remarks", r.blockRemarks], ["Remarks", r.remarks]].map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || "—"}</dd></div>)}</dl>
            <div className="rws-record-operations"><strong>Actions</strong><div><button className="ihs-secondary" type="button" onClick={() => onSelect(r, "Edit Input")}>Edit Input</button><button className="ihs-secondary rws-delete-link" type="button" onClick={() => onSelect(r, "Delete Input")}>Delete Input</button></div></div>
          </section>
        </td></tr>}
      </React.Fragment>)}
    </Table><div className="rws-actions"><button className="ihs-secondary" type="button" disabled={loading || page === 0} onClick={() => setPage(p => p - 1)}>Previous</button><span>Page {page + 1}</span><button className="ihs-secondary" type="button" disabled={loading || !data.hasMore} onClick={() => setPage(p => p + 1)}>Next</button></div></>;
}
function History({ apiClient }) {
  const [items, setItems] = useState([]), [error, setError] = useState(""), [loading, setLoading] = useState(true);
  useEffect(() => { const c = new AbortController(); apiClient.get(`${BASE}/history`, { signal: c.signal }).then(({ data }) => { if (!c.signal.aborted) setItems(data.items || []); }).catch(() => { if (!c.signal.aborted) setError("RWS history could not be loaded."); }).finally(() => { if (!c.signal.aborted) setLoading(false); }); return () => c.abort(); }, [apiClient]);
  return <><h3>RWS History Log</h3><p className="rws-help">Latest 100 events. Times use Singapore time (GMT+8).</p>{error && <p className="rws-error" role="alert">{error}</p>}<Table columns={["Date / time", "Action", "Account number", "Channel", "Changed fields", "Updated by"]} empty={loading ? "Loading history…" : error ? "History unavailable." : "No RWS changes have been recorded."}>{items.map(r => <tr key={r.id}><td>{formatDateTime(r.occurredAt)}</td><td>{r.action}</td><td>{r.accountNumber}</td><td>{r.channelType || "—"}</td><td>{r.changedFields}</td><td>{r.updatedBy}</td></tr>)}</Table></>;
}
function Table({ columns, children, empty }) {
  return <div className="rws-table-scroll" tabIndex={0} role="region" aria-label="RWS records"><table><thead><tr>{columns.map(c => <th key={c}>{c}</th>)}</tr></thead><tbody>{React.Children.count(children) ? children : <tr><td colSpan={columns.length} className="rws-empty">{empty}</td></tr>}</tbody></table></div>;
}

function ProfileLink({ href, navigate, disabled = false, children }) {
  if (!href || disabled) return <span>{children}</span>;
  return <a className="rws-profile-link" href={href} onClick={event => {
    if (navigate && event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
      event.preventDefault(); navigate(href);
    }
  }}>{children}</a>;
}
