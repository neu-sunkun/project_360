import React, { useEffect, useMemo, useRef, useState } from "react";
import PdpaRelatedAccounts from "./PdpaRelatedAccounts";
import PdpaDeleteConsent from "./PdpaDeleteConsent";
import PdpaHistory from "./PdpaHistory";
import PdpaReports from "./PdpaReports";
import { formatDateTime, toDateInputValue } from "./utils/dateTime";
import { canReuseList } from "./utils/listFreshness";
import { loadLinkedConsent, pdpaEntry } from "./utils/pdpaNavigation";

const consentColor = value => value === "Yes" ? "var(--wb-teal, #0d6e56)" : value === "No" ? "var(--wb-red, #c0392b)" : undefined;
function ConsentIndicator({ value }) {
  return <span style={{ color: consentColor(value), fontWeight: value === "Yes" || value === "No" ? 650 : undefined }}>{value ?? "—"}</span>;
}

const TABS = [
  ["Accounts", "Accounts List"],
  ["Create", "Create PDPA DNC Consent"],
  ["Edit", "Edit PDPA DNC Consent"],
  ["Delete", "Delete PDPA DNC Consent"],
  ["Reports", "Reports"],
  ["History", "View History Log"],
];

const emptyForm = () => ({
  consentDate: "", updatedDate: "",
  nric: "", clino: "", accountId: "", productGroup: "", accountName: "", clientName: "",
  phone: "", textMessage: "", fax: "", remark: "",
});

export default function PdpaWorkspace({ apiClient, pathname, navigate, onBack }) {
  const entry = useMemo(() => pdpaEntry(pathname), [pathname]);
  const [tab, setTab] = useState(entry.tab);
  const [initialSelection, setInitialSelection] = useState(entry.selection);
  const [form, setForm] = useState(emptyForm);
  const [selectedRecord, setSelectedRecord] = useState(null);
  const [message, setMessage] = useState("");
  const [sourceState, setSourceState] = useState("Checking source");
  const [resetVersion, setResetVersion] = useState(0);
  const [saving, setSaving] = useState(false);
  const [reportsOpened, setReportsOpened] = useState(entry.tab === "Reports");
  const [dataVersion, setDataVersion] = useState(0);
  const update = (field, value) => { setMessage(""); setForm(current => ({ ...current, [field]: value })); };
  const reset = () => { setInitialSelection(null); setForm(emptyForm()); setSelectedRecord(null); setMessage(""); setResetVersion(value => value + 1); };
  const chooseTab = next => { setTab(next); if (next === "Reports") setReportsOpened(true); reset(); };
  const selectRecord = record => {
    setSelectedRecord(record);
    setForm(current => ({ ...current, nric: record.idNumber || "", clino: record.accountNumber || "", accountId: record.accountId || "", productGroup: record.accountGroupCode || "",
      accountName: record.accountName || "", clientName: record.clientName || "",
      consentDate: record.consentDate || "", updatedDate: record.updatedDate || "", remark: record.remark || "",
      phone: record.phoneIndicatorLabel || "", textMessage: record.textMessageIndicatorLabel || "", fax: record.faxIndicatorLabel || "" }));
    setMessage("PDPA record loaded. Account identity fields are read-only.");
  };
  const changeCreateClino = clino => { setMessage(""); setForm(current => ({ ...current, clino, accountId: "", productGroup: "", nric: "", accountName: "", clientName: "" })); };
  const creationComplete = record => { setDataVersion(value => value + 1); reset(); setMessage(`PDPA consents saved: ${record.batch.createdRecords} created, ${record.batch.updatedRecords} overwritten across ${record.batch.accountCount} account(s). Changes are recorded in View History Log.`); };
  const updateComplete = record => { setDataVersion(value => value + 1); selectRecord(record); setMessage(`PDPA consents updated: ${record.batch.updatedRecords} existing record(s) across ${record.batch.accountCount} account(s). No new consents were created.`); };
  const deletionComplete = result => { setDataVersion(value => value + 1); reset(); setMessage(`PDPA consent deleted successfully: ${result.deletedRecords} record(s) across ${result.deletedAccounts} account(s). Gold data was not changed.`); };
  const changeExistingClino = clino => { setSelectedRecord(null); setMessage(""); setForm({ ...emptyForm(), clino }); };
  const selectCreateAccount = account => setForm(current => ({ ...current, clino: account.accountNumber || "", accountId: account.accountId,
    productGroup: account.accountGroupCode || "", nric: account.idNumber || "", accountName: account.accountName || "", clientName: account.clientName || "" }));

  return (
    <section className="pdpa-root">
      <style>{styles}</style>
      <button className="pdpa-back" type="button" disabled={saving} onClick={onBack}>All regulatory services</button>
      <div className="pdpa-header">
        <div className="pdpa-header-top">
          <div><p className="pdpa-eyebrow">Clients / Regulatory Services / PDPA</p><h2>{TABS.find(([key]) => key === tab)[1]}</h2></div>
          <span className="pdpa-header-status">{sourceState}</span>
        </div>
        <div className="pdpa-nav" role="tablist" aria-label="PDPA DNC consent operations">
          {TABS.map(([key, label]) => (
            <button
              type="button" role="tab" key={key} disabled={saving} id={`pdpa-tab-${key.toLowerCase()}`}
              aria-selected={tab === key} aria-controls="pdpa-panel"
              className={tab === key ? "pdpa-nav-active" : ""}
              onClick={() => chooseTab(key)}
            >{label}</button>
          ))}
        </div>
      </div>

      <div className="pdpa-preview-note" role="status">
        Create, update or delete PDPA consent. Changes save to CARS only; gold account and client data remain read-only.
      </div>
      <div id="pdpa-panel" role="tabpanel" aria-labelledby={`pdpa-tab-${tab.toLowerCase()}`} className="pdpa-panel">
        {entry.error && tab === entry.tab && <p className="pdpa-list-error" role="alert">{entry.error}</p>}
        <div hidden={tab !== "Accounts"}><AccountsList apiClient={apiClient} navigate={navigate} onSourceState={setSourceState} active={tab === "Accounts"} refreshVersion={dataVersion} /></div>
        {tab === "Create" && <ConsentForm key={`create-${resetVersion}`} apiClient={apiClient} form={form} update={update} reset={reset} onAccountInput={changeCreateClino} onAccountSelect={selectCreateAccount} onCreated={creationComplete} onSavingChange={setSaving} />}
        {tab === "Edit" && <ConsentForm key={`edit-${resetVersion}`} mode="edit" apiClient={apiClient} initialSelection={initialSelection} form={form} update={update} reset={reset} selectedRecord={selectedRecord} onAccountInput={changeExistingClino} onAccountSelect={selectRecord} onUpdated={updateComplete} onSavingChange={setSaving} />}
        {tab === "Delete" && <ConsentForm key={`delete-${resetVersion}`} mode="delete" apiClient={apiClient} form={form} update={update} reset={reset} selectedRecord={selectedRecord} onAccountInput={changeExistingClino} onAccountSelect={selectRecord} onDeleted={deletionComplete} onSavingChange={setSaving} />}
        {reportsOpened && <div hidden={tab !== "Reports"}><PdpaReports apiClient={apiClient} linkedExportId={entry.exportId} /></div>}
        {tab === "History" && <PdpaHistory apiClient={apiClient} onSourceState={setSourceState} initialOperationId={entry.operationId} />}
        {message && <p className="pdpa-action-message" role="status">{message}</p>}
      </div>
    </section>
  );
}

function Field({ label, value, onChange, placeholder = "", type = "text", disabled = false }) {
  return <label className="pdpa-field"><span>{label}</span><input type={type} value={value || ""} onChange={event => onChange?.(event.target.value)} placeholder={placeholder} disabled={disabled} /></label>;
}

function Choice({ label, value, onChange, disabled = false }) {
  return (
    <fieldset className="pdpa-choice">
      <legend>{label}</legend>
      {["Yes", "No"].map(option => (
        <label key={option} style={{ color: consentColor(option) }}><input type="radio" disabled={disabled} style={{ accentColor: consentColor(option) }} name={label.replaceAll(" ", "-")} checked={value === option} onChange={() => onChange(option)} />{option}</label>
      ))}
    </fieldset>
  );
}

function ConsentForm({ apiClient, form, update, reset, onAccountInput, onAccountSelect, mode = "create", initialSelection = null, selectedRecord = null, onCreated, onUpdated, onDeleted, onSavingChange }) {
  const isEdit = mode === "edit";
  const isDelete = mode === "delete";
  const isExisting = isEdit || isDelete;
  const hasSelection = isExisting ? Boolean(selectedRecord) : Boolean(form.accountId);
  const action = isDelete ? "Delete" : isEdit ? "Update" : "Create";
  const [submitting, setSubmitting] = useState(false);
  const consentDisabled = submitting || isDelete || (isExisting && !hasSelection);
  const [suggestions, setSuggestions] = useState([]);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(false);
  const [selecting, setSelecting] = useState(false);
  const [error, setError] = useState("");
  const [open, setOpen] = useState(false);
  const [searched, setSearched] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const selectionVersion = useRef(0);
  const submissionInFlight = useRef(false);
  const mounted = useRef(true);
  const onSelectRef = useRef(onAccountSelect);
  onSelectRef.current = onAccountSelect;
  const canSave = !isDelete && hasSelection && (!isEdit || Boolean(selectedRecord.revision)) && Boolean(form.consentDate.trim()) && [form.phone, form.textMessage, form.fax].every(value => value === "Yes" || value === "No");

  useEffect(() => {
    const prefix = form.clino.trim();
    setSuggestions([]);
    setActiveIndex(-1);
    setError("");
    setSearched(false);
    setLoading(false);
    if (prefix.length < 3 || hasSelection) return;
    let active = true;
    const controller = new AbortController();
    setLoading(true);
    const timer = setTimeout(() => {
      apiClient.get(`/inhouse-systems/pdpa/${isExisting ? "existing-accounts" : "available-accounts"}`, { params: { prefix }, signal: controller.signal })
        .then(({ data }) => {
          if (!active) return;
          setSuggestions(data.items || []);
          setHasMore(Boolean(data.hasMore));
          setSearched(true);
        })
        .catch(() => { if (active) setError("Account suggestions could not be loaded. Try again."); })
        .finally(() => { if (active) setLoading(false); });
    }, 350);
    return () => { active = false; clearTimeout(timer); controller.abort(); };
  }, [apiClient, form.clino, hasSelection, isExisting]);

  useEffect(() => { mounted.current = true; return () => { mounted.current = false; selectionVersion.current += 1; }; }, []);

  useEffect(() => {
    if (!isEdit || !initialSelection) return;
    let active = true;
    const controller = new AbortController();
    const version = ++selectionVersion.current;
    setSelecting(true);
    setError("");
    loadLinkedConsent(apiClient, initialSelection, controller.signal)
      .then(record => { if (active && version === selectionVersion.current) onSelectRef.current(record); })
      .catch(failure => {
        if (!active || version !== selectionVersion.current) return;
        setError(failure.response?.status === 404 ? "The linked PDPA consent is no longer available. Search for another account below." : "The linked PDPA consent could not be loaded. Clear Fields and search for the account to try again.");
      })
      .finally(() => { if (active && version === selectionVersion.current) setSelecting(false); });
    return () => { active = false; controller.abort(); };
  }, [apiClient, isEdit, initialSelection]);

  const save = async () => {
    if (!canSave || submissionInFlight.current) return;
    submissionInFlight.current = true;
    setSubmitting(true);
    onSavingChange?.(true);
    setError("");
    try {
      const consent = {
        consentDate: form.consentDate,
        phone: form.phone, textMessage: form.textMessage, fax: form.fax, remark: form.remark,
      };
      const { data } = isEdit
        ? await apiClient.put("/inhouse-systems/pdpa/consents", {
          ...consent, accountNumber: selectedRecord.accountNumber, applicantIndex: selectedRecord.applicantIndex ?? null,
          revision: selectedRecord.revision,
        })
        : await apiClient.post("/inhouse-systems/pdpa/consents", { ...consent, accountId: form.accountId });
      if (mounted.current) { onSavingChange?.(false); if (isEdit) onUpdated?.(data); else onCreated?.(data); }
    } catch (failure) {
      if (mounted.current) setError(failure.response?.data?.error || (isEdit ? "Update could not be confirmed. Reload the record before trying again." : "Creation could not be confirmed. Check Accounts List before trying again."));
    } finally {
      submissionInFlight.current = false;
      if (mounted.current) { setSubmitting(false); onSavingChange?.(false); }
    }
  };

  const selectAccount = async candidate => {
    const version = ++selectionVersion.current;
    setSelecting(true);
    setError("");
    try {
      const { data } = isExisting
        ? await apiClient.get("/inhouse-systems/pdpa/existing-accounts/consent", { params: { accountNumber: candidate.accountNumber, ...(candidate.applicantIndex == null ? {} : { applicantIndex: candidate.applicantIndex }) } })
        : await apiClient.get(`/inhouse-systems/pdpa/available-accounts/${encodeURIComponent(candidate.accountId)}`);
      if (version !== selectionVersion.current) return;
      onAccountSelect(data);
      setOpen(false);
    } catch (failure) {
      if (version !== selectionVersion.current) return;
      setError(failure.response?.status === 404 ? (isExisting ? "This PDPA consent record is no longer available. Choose another record." : "This account is no longer available for a new consent. Choose another account.") : "The account details could not be loaded. Try again.");
    } finally {
      if (version === selectionVersion.current) setSelecting(false);
    }
  };
  const changeAccount = value => {
    selectionVersion.current += 1;
    setSelecting(false);
    setSuggestions([]);
    setError("");
    setSearched(false);
    setOpen(true);
    onAccountInput(value);
  };
  const handleKey = event => {
    if (event.key === "Escape") { setOpen(false); return; }
    if (!suggestions.length || selecting) return;
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      setOpen(true);
      setActiveIndex(index => event.key === "ArrowDown" ? (index + 1) % suggestions.length : (index <= 0 ? suggestions.length - 1 : index - 1));
    } else if (event.key === "Enter" && open && activeIndex >= 0) {
      event.preventDefault();
      selectAccount(suggestions[activeIndex]);
    }
  };
  return (
    <>
      <h3>{isDelete ? "PDPA DNC Consent Deletion" : isEdit ? "PDPA DNC Consent Update" : "PDPA DNC Consent Input"}</h3>
      {isDelete && <p className="pdpa-muted">Select an existing consent, then choose Delete to review the selected applicant and related accounts before confirming permanent deletion.</p>}
      <div className="pdpa-account-picker" onBlur={event => { if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false); }}>
        <label className="pdpa-field"><span>Clino</span><input role="combobox" aria-label="Clino" aria-autocomplete="list" aria-expanded={open && !hasSelection && form.clino.trim().length >= 3} aria-controls="pdpa-account-suggestions" aria-describedby="pdpa-clino-help" aria-activedescendant={open && activeIndex >= 0 ? `pdpa-suggestion-${activeIndex}` : undefined} autoComplete="off" maxLength={50} value={form.clino} onChange={event => changeAccount(event.target.value)} onFocus={() => setOpen(true)} onKeyDown={handleKey} placeholder="Enter account number" disabled={selecting || submitting} /></label>
        <p id="pdpa-clino-help" className="pdpa-picker-help">Enter at least 3 characters and select an account. {isExisting ? "Only existing PDPA records are offered. Select the applicable applicant when an account has multiple records." : "Only accounts without an existing PDPA record are offered."}</p>
        {open && !hasSelection && form.clino.trim().length >= 3 && <div className="pdpa-account-suggestions">
          {loading && <p role="status">Finding accounts…</p>}
          <div id="pdpa-account-suggestions" role="listbox" aria-label={isExisting ? "Existing PDPA accounts" : "Available accounts"}>
            {suggestions.map((account, index) => <button type="button" role="option" aria-selected={activeIndex === index} id={`pdpa-suggestion-${index}`} key={isExisting ? `${account.accountNumber}-${account.applicantIndex}-${index}` : account.accountId} className={`pdpa-lookup-result ${activeIndex === index ? "pdpa-suggestion-active" : ""}`} disabled={selecting} onClick={() => selectAccount(account)}>
              <span>{account.accountNumber} · {account.accountName || account.clientName || "Name unavailable"}</span>
              <small>{account.accountGroupCode || "Group unavailable"} · {account.clientName || "Client unavailable"}</small>
              {isExisting && <small>Applicant {account.applicantIndex ?? "—"} · Consent {account.consentDate || "—"}</small>}
            </button>)}
          </div>
          {!loading && searched && suggestions.length === 0 && <p role="status">{isExisting ? "No existing PDPA records match this account number." : "No available accounts match this number. Accounts already in PDPA are excluded."}</p>}
          {hasMore && searched && <p>First 10 matches shown. Enter more characters to narrow the list.</p>}
        </div>}
        {selecting && <p className="pdpa-picker-help" role="status">Loading account details…</p>}
        {error && <p className="pdpa-list-error" role="alert">{error}</p>}
        {hasSelection && <p className="pdpa-account-selected" role="status">{isExisting ? `PDPA record selected · Applicant ${selectedRecord.applicantIndex ?? "—"}. Existing consent values have been loaded below.` : "Account selected. The associated details have been populated below."}</p>}
      </div>
      <div className="pdpa-two-col">
        <div className="pdpa-field-stack">
          <Field label="Product Group" value={form.productGroup} disabled placeholder="Select an account first" />
          <Field label="NRIC/Passport No." value={form.nric} disabled placeholder="Select an account first" />
          <Field label="Account Name" value={form.accountName} disabled placeholder="Select an account first" />
          <Field label="Client Name" value={form.clientName} disabled placeholder="Select an account first" />
        </div>
        <div className="pdpa-field-stack">
          <Field label="Consent Date" type={isDelete ? "text" : "date"} value={isEdit ? toDateInputValue(form.consentDate) : form.consentDate} disabled={consentDisabled} onChange={value => update("consentDate", value)} placeholder="DD/MM/YYYY" />
          {isExisting && <Field label="Consent Updated Date" value={form.updatedDate} disabled placeholder={isEdit ? "Stamped automatically on update" : "DD/MM/YYYY"} />}
          <Choice label="Phone" value={form.phone} disabled={consentDisabled} onChange={value => update("phone", value)} />
          <Choice label="Text Message" value={form.textMessage} disabled={consentDisabled} onChange={value => update("textMessage", value)} />
          <Choice label="Fax" value={form.fax} disabled={consentDisabled} onChange={value => update("fax", value)} />
        </div>
      </div>
      <Field label="Remark" value={form.remark} disabled={consentDisabled} onChange={value => update("remark", value)} />
      {!isExisting && form.accountId && <PdpaRelatedAccounts key={form.accountId} apiClient={apiClient} accountId={form.accountId} />}
      {isEdit && selectedRecord && <PdpaRelatedAccounts key={`${selectedRecord.accountNumber}-${selectedRecord.applicantIndex}-${selectedRecord.revision}`} apiClient={apiClient} selectedRecord={selectedRecord} />}
      {!isExisting && <p className="pdpa-picker-help" style={{ margin: "14px 0 0" }}>Consent date and all three Yes/No choices are required. Create applies these values to the selected account and related non-closed accounts with the same NRIC: missing consents are created and existing consents are overwritten. New consents have no Consent Updated Date; overwritten consents are stamped with the current date.</p>}
      {isEdit && <p className="pdpa-picker-help" style={{ margin: "14px 0 0" }}>Update applies these values only to existing PDPA records for the selected applicant's NRIC. Related closed accounts are excluded; missing consents are not created. Consent Updated Date is stamped automatically with the current date on every updated record.</p>}
      {isDelete ? <PdpaDeleteConsent apiClient={apiClient} selectedRecord={selectedRecord} onDeleted={onDeleted} onClear={reset} onBusyChange={busy => { setSubmitting(busy); onSavingChange?.(busy); }} /> : <div className="pdpa-actions"><button type="button" className="pdpa-secondary" disabled={submitting} onClick={reset}>Clear Fields</button><button type="button" className="pdpa-primary" onClick={save} aria-busy={submitting} disabled={!canSave || submitting} title={isEdit ? "Update existing same-NRIC consents in CARS" : "Create missing and overwrite existing same-NRIC consents in CARS"}>{submitting && <span className="pdpa-spinner" aria-hidden="true" />}{submitting ? (isEdit ? "Updating…" : "Creating…") : action}</button></div>}
      {submitting && !isDelete && <p role="status" className="pdpa-picker-help" style={{ margin: "10px 0 0" }}>Saving consent batch and audit history to CARS…</p>}
    </>
  );
}

function AccountsList({ apiClient, navigate, onSourceState, active, refreshVersion }) {
  const [search, setSearch] = useState("");
  const [accountGroupCode, setAccountGroupCode] = useState("");
  const [groups, setGroups] = useState([]);
  const [criteria, setCriteria] = useState({ search: "", accountGroupCode: "" });
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ items: [], hasPrevious: false, hasNext: false });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [expandedIndex, setExpandedIndex] = useState(null);
  const loaded = useRef(null);

  useEffect(() => {
    let active = true;
    apiClient.get("/inhouse-systems/pdpa/account-groups")
      .then(result => { if (active) setGroups(result.data); })
      .catch(() => { if (active) setGroups([]); });
    return () => { active = false; };
  }, [apiClient, refreshVersion]);

  useEffect(() => {
    if (!active) return;
    const request = { apiClient, criteria, page, refreshVersion };
    if (canReuseList(loaded.current, request)) {
      setLoading(false);
      return;
    }
    let current = true;
    const controller = new AbortController();
    setLoading(true);
    setError("");
    setExpandedIndex(null);
    apiClient.get("/inhouse-systems/pdpa/accounts", { params: { ...criteria, page, size: 50 }, signal: controller.signal })
      .then(result => {
        if (!current) return;
        loaded.current = { ...request, loadedAt: Date.now() };
        setData(result.data);
        onSourceState("PostgreSQL connected");
      })
      .catch(() => {
        if (!current) return;
        loaded.current = null;
        setData({ items: [], hasPrevious: false, hasNext: false });
        setError("PDPA accounts could not be loaded. Check PostgreSQL connectivity and SELECT access to cars.pdpa_clients.");
        onSourceState("Source unavailable");
      })
      .finally(() => { if (current) setLoading(false); });
    return () => { current = false; controller.abort(); };
  }, [apiClient, criteria, page, onSourceState, active, refreshVersion]);

  const reset = () => {
    setSearch("");
    setAccountGroupCode("");
    setPage(0);
    setCriteria({ search: "", accountGroupCode: "" });
  };
  const submit = event => {
    event.preventDefault();
    setPage(0);
    setCriteria({ search: search.trim(), accountGroupCode });
  };
  const items = data.items || [];
  const show = value => value == null || value === "" ? "—" : String(value);
  return (
    <>
      <div className="pdpa-list-heading"><div><h3>Accounts List</h3><p>Browse PDPA consent records, with account information filled from the gold source where available.</p></div><span>{loading ? "Loading…" : `${items.length} shown`}</span></div>
      <form className="pdpa-list-search" onSubmit={submit}>
        <label>Search accounts<input value={search} onChange={event => setSearch(event.target.value)} placeholder="Account number, account name, client name or ID number" /></label>
        <label>Account group code<select value={accountGroupCode} onChange={event => setAccountGroupCode(event.target.value)}>
          <option value="">All account groups</option>{groups.map(group => <option key={group} value={group}>{group}</option>)}
        </select></label>
        <button type="submit" className="pdpa-primary" disabled={loading}>{loading ? "Searching…" : "Search"}</button>
        <button type="button" className="pdpa-secondary" onClick={reset} disabled={loading}>Reset</button>
      </form>
      {(criteria.search || criteria.accountGroupCode) && <p className="pdpa-list-filter-status">Filter applied{criteria.search ? `: ${criteria.search}` : ""}{criteria.accountGroupCode ? ` · ${criteria.accountGroupCode}` : ""}</p>}
      {error && <p className="pdpa-list-error" role="alert">{error}</p>}
      {!error && <><div className="pdpa-table-scroll"><table><thead><tr>{["Clino / Account Number", "Account Name", "Client ID", "Client Name", "ID Number", "Category", "Account Group Code", "Consent Date", "Updated Date", ""].map((column, index) => <th key={`${column}-${index}`}>{column}</th>)}</tr></thead>
        <tbody>{items.length ? items.map((account, index) => <React.Fragment key={`${account.accountNumber}-${account.applicantIndex}-${page}-${index}`}>
          <tr><td>{show(account.accountNumber)}</td><td>{show(account.accountName)}</td><td>{account.clientId ? <a className="pdpa-client-link" href={`/clients/360/client/${encodeURIComponent(account.clientId)}`} onClick={event => { if (navigate && event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) { event.preventDefault(); navigate(`/clients/360/client/${encodeURIComponent(account.clientId)}`); } }} title="Open Client 360 profile">{account.clientId}</a> : "—"}</td><td>{show(account.clientName)}</td><td>{show(account.idNumber)}</td><td>{show(account.accountCategory)}</td><td>{show(account.accountGroupCode)}</td><td>{show(account.consentDate)}</td><td>{show(account.updatedDate)}</td><td><button type="button" className="pdpa-secondary" aria-expanded={expandedIndex === index} onClick={() => setExpandedIndex(current => current === index ? null : index)}>{expandedIndex === index ? "Hide" : "View"}</button></td></tr>
          {expandedIndex === index && <tr><td colSpan={10} className="pdpa-expanded-cell"><div className="pdpa-record-detail">
            <div><strong>Account status</strong><span>{show(account.accountStatus)}</span></div>
            <div><strong>Applicant index</strong><span>{show(account.applicantIndex)}</span></div>
            <div><strong>Phone indicator</strong><ConsentIndicator value={account.phoneIndicatorLabel} /></div>
            <div><strong>Text message indicator</strong><ConsentIndicator value={account.textMessageIndicatorLabel} /></div>
            <div><strong>Fax indicator</strong><ConsentIndicator value={account.faxIndicatorLabel} /></div>
            <div><strong>Updated by</strong><span>{show(account.updatedBy)}</span></div>
            <div><strong>Source updated at</strong><span>{formatDateTime(account.sourceUpdatedAt)}</span></div>
            <div className="pdpa-record-remark"><strong>Remark</strong><span>{show(account.remark)}</span></div>
          </div></td></tr>}
        </React.Fragment>) : <tr><td colSpan={10} className="pdpa-table-empty">{loading ? "Loading PDPA accounts…" : "No PDPA accounts match the selected criteria."}</td></tr>}</tbody></table></div>
        <div className="pdpa-list-pagination"><span>Page {page + 1}{items.length ? ` · ${items.length} records shown` : ""}</span><div><button type="button" className="pdpa-secondary" disabled={loading || !data.hasPrevious} onClick={() => setPage(current => current - 1)}>Previous</button><button type="button" className="pdpa-secondary" disabled={loading || !data.hasNext} onClick={() => setPage(current => current + 1)}>Next</button></div></div>
      </>}
    </>
  );
}

function EmptyTable({ columns, text }) {
  return (
    <div className="pdpa-table-scroll"><table><thead><tr>{columns.map(column => <th key={column}>{column}</th>)}</tr></thead>
      <tbody><tr><td colSpan={columns.length} className="pdpa-table-empty">{text}</td></tr></tbody></table></div>
  );
}

const styles = `
  .pdpa-root { font-family: var(--wb-font, Inter, Arial, sans-serif); color: var(--wb-n800, #2d2d2d); font-size: 13px; }
  .pdpa-root * { box-sizing: border-box; }
  .pdpa-back { padding: 0; margin: 0 0 16px; border: 0; background: none; color: var(--wb-navy-500, #2563a8); font: inherit; font-weight: 700; cursor: pointer; }
  .pdpa-back:hover { text-decoration: underline; }
  .pdpa-header { overflow: hidden; border-radius: 9px; background: var(--wb-navy, #1a3a5c); color: #fff; }
  .pdpa-header-top { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; padding: 17px 20px 12px; }
  .pdpa-eyebrow { margin: 0 0 5px; color: #a8ddd1; font-size: 11px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase; }
  .pdpa-header h2 { margin: 0; color: #fff; font-size: 20px; line-height: 1.25; }
  .pdpa-header-status { padding: 5px 10px; border: 1px solid #7db8b1; border-radius: 999px; color: #e5fbf5; font-size: 11px; white-space: nowrap; }
  .pdpa-nav { display: flex; flex-wrap: wrap; padding: 0 10px; border-bottom: 3px solid var(--wb-teal, #0d6e56); }
  .pdpa-nav button { padding: 10px 11px; border: 0; border-bottom: 3px solid transparent; margin-bottom: -3px; background: transparent; color: #dbe8f1; font: inherit; font-size: 12px; cursor: pointer; }
  .pdpa-nav button:hover, .pdpa-nav .pdpa-nav-active { color: #fff; background: rgba(255,255,255,.11); }
  .pdpa-nav .pdpa-nav-active { border-bottom-color: #56c9ae; font-weight: 700; }
  .pdpa-preview-note { margin: 16px 0; padding: 11px 14px; border: 1px solid #efd9aa; border-radius: 7px; background: var(--wb-amber-50, #fff8e6); color: #765700; line-height: 1.5; }
  .pdpa-panel { padding: 20px; border: 1px solid #d7e0e8; border-radius: 9px; background: #fff; }
  .pdpa-panel h3 { margin: 0 0 20px; color: var(--wb-navy, #1a3a5c); font-size: 17px; }
  .pdpa-muted { margin: -8px 0 18px; color: var(--wb-n600, #5c5c5c); }
  .pdpa-report-fields { border: 0; margin: 0; padding: 0; min-width: 0; }
  .pdpa-report-fields small { font-size: 11px; color: var(--wb-n600, #5c5c5c); font-weight: 400; }
  .pdpa-report-help { margin: 0; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.6; }
  .pdpa-report-status { margin-top: 20px; padding: 16px; border: 1px solid #d7e0e8; border-radius: 7px; background: #f8fafc; }
  .pdpa-report-status h4 { margin: 0 0 8px; color: var(--wb-navy, #1a3a5c); }
  .pdpa-report-status p { margin: 8px 0 0; line-height: 1.5; }
  .pdpa-report-preview { margin-top: 20px; padding-top: 20px; border-top: 1px solid #e8edf1; min-width: 0; }
  .pdpa-report-preview h4 { margin: 0 0 8px; color: var(--wb-navy, #1a3a5c); font-size: 15px; }
  .pdpa-report-preview p { margin: 8px 0; line-height: 1.5; color: var(--wb-n600, #5c5c5c); }
  .pdpa-report-preview-scroll { max-height: 420px; overflow: auto; max-width: 100%; }
  .pdpa-report-preview-scroll th { position: sticky; top: 0; background: #f8fafc; white-space: nowrap; z-index: 1; }
  .pdpa-report-preview-scroll td { min-width: 130px; max-width: 320px; overflow-wrap: anywhere; }
  .pdpa-report-preview-scroll tbody tr:hover { background: #f3f8fa; }
  .pdpa-report-preview .pdpa-indicator-yes { color: var(--wb-teal, #0d6e56); font-weight: 650; }
  .pdpa-report-preview .pdpa-indicator-no { color: var(--wb-red, #c0392b); font-weight: 650; }
  .pdpa-report-progress { height: 8px; margin-top: 12px; border-radius: 999px; background: #dfe8ed; overflow: hidden; }
  .pdpa-report-progress span { display: block; height: 100%; background: var(--wb-teal, #0d6e56); transition: width .3s; }
  .pdpa-report-indeterminate { animation: pdpa-report-slide 1.5s ease-in-out infinite alternate; }
  @keyframes pdpa-report-slide { to { transform: translateX(230%); } }
  @media (prefers-reduced-motion: reduce) { .pdpa-report-indeterminate { animation: none; } }
  .pdpa-two-col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 24px; max-width: 940px; margin-bottom: 18px; }
  .pdpa-field-stack { display: grid; align-content: start; gap: 11px; }
  .pdpa-field { display: grid; grid-template-columns: 160px minmax(0, 1fr); gap: 12px; align-items: center; margin-bottom: 11px; font-weight: 650; }
  .pdpa-field-stack .pdpa-field { margin: 0; }
  .pdpa-field input, .pdpa-field select, .pdpa-product > input { width: 100%; min-height: 34px; padding: 6px 9px; border: 1px solid #bfcbd6; border-radius: 5px; background: #fff; color: var(--wb-n800, #2d2d2d); font: inherit; font-weight: 400; }
  .pdpa-field input:disabled, .pdpa-product > input:disabled { background: #f5f7f8; color: #77818b; }
  .pdpa-product, .pdpa-choice { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; padding: 0; margin: 0 0 14px; border: 0; }
  .pdpa-product legend, .pdpa-choice legend { float: left; width: 160px; padding: 0; margin-right: 12px; font-weight: 650; }
  .pdpa-product label, .pdpa-choice label { display: inline-flex; align-items: center; gap: 4px; white-space: nowrap; cursor: pointer; font-weight: 400; }
  .pdpa-product input[type=radio], .pdpa-choice input[type=radio] { width: 14px; height: 14px; min-height: 0; padding: 0; margin: 0; accent-color: var(--wb-teal, #0d6e56); }
  .pdpa-product > input { width: min(220px, 100%); }
  .pdpa-field-stack .pdpa-choice { margin: 0; min-height: 34px; }
  .pdpa-narrow { max-width: 650px; }
  .pdpa-lookup { display: flex; align-items: flex-start; gap: 10px; }
  .pdpa-lookup .pdpa-field { flex: 1; }
  .pdpa-account-picker { max-width: 940px; margin-bottom: 22px; padding-bottom: 18px; border-bottom: 1px solid #e8edf1; }
  .pdpa-picker-help { margin: -4px 0 10px 172px; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.5; }
  .pdpa-account-suggestions { margin-left: 172px; padding: 8px; border: 1px solid #d7e0e8; border-radius: 6px; background: #f8fafc; }
  .pdpa-account-suggestions [role=listbox] { display: grid; gap: 6px; max-height: 260px; overflow-y: auto; }
  .pdpa-account-suggestions p { margin: 7px 3px; color: var(--wb-n600, #5c5c5c); font-size: 12px; }
  .pdpa-suggestion-active { border-color: var(--wb-teal, #0d6e56); background: #edf7f3; }
  .pdpa-account-selected { margin: 8px 0 0 172px; color: var(--wb-teal, #0d6e56); font-size: 12px; }
  .pdpa-client-link { color: var(--wb-navy, #1a3a5c); font-weight: 650; text-underline-offset: 3px; }
  .pdpa-client-link:hover { color: var(--wb-teal, #0d6e56); }
  .pdpa-client-link:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 3px; }
  .pdpa-lookup-results { display: grid; gap: 7px; margin: 0 0 14px 172px; padding: 10px; max-height: 250px; overflow-y: auto; border: 1px solid #d7e0e8; border-radius: 6px; background: #f8fafc; }
  .pdpa-lookup-result { display: grid; gap: 3px; padding: 8px 10px; border: 1px solid #d7e0e8; border-radius: 5px; background: #fff; color: var(--wb-navy, #1a3a5c); text-align: left; cursor: pointer; }
  .pdpa-lookup-result:hover { border-color: var(--wb-teal, #0d6e56); background: #edf7f3; }
  .pdpa-lookup-result small { color: var(--wb-n600, #5c5c5c); }
  .pdpa-lookup-results p { margin: 3px 0; color: var(--wb-n600, #5c5c5c); }
  .pdpa-selected-record { display: grid; gap: 3px; margin: 0 0 13px 172px; padding: 10px; border: 1px solid #dce7ed; border-radius: 6px; background: #f3f8fa; }
  .pdpa-selected-record small { color: var(--wb-n600, #5c5c5c); }
  .pdpa-readonly { display: grid; grid-template-columns: 160px 1fr; gap: 12px; min-height: 34px; align-items: center; font-weight: 650; }
  .pdpa-readonly span:last-child { color: var(--wb-n600, #5c5c5c); font-weight: 400; }
  .pdpa-updated-row { display: flex; align-items: center; gap: 10px; }
  .pdpa-updated-row .pdpa-field { flex: 1; }
  .pdpa-updated-row > span { max-width: 250px; color: var(--wb-red, #c0392b); font-size: 12px; line-height: 1.3; }
  .pdpa-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 25px; padding-top: 17px; border-top: 1px solid #e8edf1; }
  .pdpa-related-accounts { margin-top: 22px; padding: 16px; min-width: 0; border: 1px solid #d7e0e8; border-radius: 7px; background: #f8fafc; }
  .pdpa-related-accounts h4 { margin: 0 0 8px; color: var(--wb-navy, #1a3a5c); font-size: 14px; }
  .pdpa-related-help { margin: 0; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.5; }
  .pdpa-related-scroll { max-height: 300px; overflow-y: auto; }
  .pdpa-related-scroll thead th { position: sticky; top: 0; background: #f8fafc; }
  .pdpa-history-filters label:first-child { flex: 0 1 190px; }
  .pdpa-history-scroll { max-height: 520px; overflow-y: auto; }
  .pdpa-history-scroll > table > thead th { position: sticky; top: 0; z-index: 1; background: #f8fafc; }
  .pdpa-history-action { display: inline-block; padding: 4px 8px; border-radius: 999px; font-size: 11px; font-weight: 700; }
  .pdpa-history-create { color: var(--wb-teal, #0d6e56); background: #e9f7f1; }
  .pdpa-history-update { color: #765700; background: #fff3d6; }
  .pdpa-history-delete { color: var(--wb-red, #c0392b); background: #fdece9; }
  .pdpa-history-provider { display: block; margin-top: 4px; color: var(--wb-n600, #5c5c5c); }
  .pdpa-history-detail { padding: 8px; }
  .pdpa-history-detail > details { margin-top: 16px; }
  .pdpa-history-detail summary { color: var(--wb-navy, #1a3a5c); font-weight: 650; cursor: pointer; }
  .pdpa-history-values { table-layout: fixed; }
  .pdpa-history-values th:first-child { width: 25%; }
  .pdpa-history-values th, .pdpa-history-values td { overflow-wrap: anywhere; }
  .pdpa-history-absent { color: var(--wb-n600, #5c5c5c); font-style: italic; }
  .pdpa-history-references { display: grid; grid-template-columns: minmax(120px, 180px) minmax(0, 1fr); gap: 8px 16px; }
  .pdpa-history-references dt { font-weight: 650; }
  .pdpa-history-references dd { margin: 0; overflow-wrap: anywhere; }
  .pdpa-primary, .pdpa-secondary { min-height: 34px; padding: 7px 12px; border-radius: 5px; font: inherit; font-weight: 650; cursor: pointer; }
  .pdpa-primary { border: 1px solid var(--wb-navy, #1a3a5c); background: var(--wb-navy, #1a3a5c); color: #fff; }
  .pdpa-primary.pdpa-danger { border-color: var(--wb-red, #c0392b); background: var(--wb-red, #c0392b); }
  .pdpa-delete-confirm { margin-top: 18px; padding: 18px; border: 1px solid #edc4bf; border-radius: 7px; background: #fff8f7; }
  .pdpa-delete-confirm h4 { margin: 0 0 10px; color: var(--wb-red, #c0392b); font-size: 15px; }
  .pdpa-delete-confirm p { line-height: 1.5; }
  .pdpa-delete-confirm .pdpa-related-scroll thead th { background: #fff8f7; }
  .pdpa-spinner { display: inline-block; width: 13px; height: 13px; margin-right: 7px; vertical-align: -2px; border: 2px solid #ffffff66; border-top-color: #fff; border-radius: 50%; animation: pdpa-spin .8s linear infinite; }
  @keyframes pdpa-spin { to { transform: rotate(360deg); } }
  @media (prefers-reduced-motion: reduce) { .pdpa-spinner { animation: none; } }
  .pdpa-primary:disabled { opacity: .5; cursor: not-allowed; }
  .pdpa-secondary { border: 1px solid #c8d3df; background: #fff; color: var(--wb-navy, #1a3a5c); }
  .pdpa-secondary:hover { background: #f5f8fb; }
  .pdpa-root button:focus-visible, .pdpa-root input:focus-visible, .pdpa-root select:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 2px; }
  .pdpa-action-message { margin: 15px 0 0; padding: 10px 12px; border-radius: 6px; background: #f2f7fa; color: var(--wb-navy, #1a3a5c); }
  .pdpa-list-heading { display: flex; justify-content: space-between; align-items: start; gap: 12px; }
  .pdpa-list-heading h3 { margin-bottom: 4px; }
  .pdpa-list-heading p { margin: 0; color: var(--wb-n600, #5c5c5c); }
  .pdpa-list-heading > span { padding: 5px 9px; border-radius: 6px; background: var(--wb-navy-50, #e8f0f8); color: var(--wb-navy, #1a3a5c); font-size: 11px; font-weight: 700; white-space: nowrap; }
  .pdpa-list-search { display: flex; align-items: end; flex-wrap: wrap; gap: 9px; margin-top: 20px; }
  .pdpa-list-search label { display: grid; gap: 6px; font-weight: 650; }
  .pdpa-list-search label:first-child { flex: 1 1 280px; }
  .pdpa-list-search input, .pdpa-list-search select { width: 100%; min-height: 34px; padding: 6px 9px; border: 1px solid #bfcbd6; border-radius: 5px; background: #fff; color: var(--wb-n800, #2d2d2d); font: inherit; font-weight: 400; }
  .pdpa-list-filter-status { margin: 12px 0 0; color: var(--wb-n600, #5c5c5c); }
  .pdpa-list-error { padding: 12px 14px; margin: 18px 0 0; border: 1px solid #edc4bf; border-radius: 6px; background: #fff5f4; color: #9f241a; }
  .pdpa-list-pagination { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-top: 14px; color: var(--wb-n600, #5c5c5c); }
  .pdpa-list-pagination > div { display: flex; gap: 8px; }
  .pdpa-root button:disabled { opacity: .55; cursor: not-allowed; }
  .pdpa-table-scroll { overflow-x: auto; margin-top: 18px; }
  .pdpa-table-scroll table { width: 100%; min-width: 600px; border-collapse: collapse; }
  .pdpa-table-scroll th { padding: 10px 8px; border-bottom: 1px solid #dbe4ee; color: var(--wb-n600, #5c5c5c); text-align: left; }
  .pdpa-table-scroll td { padding: 10px 8px; border-bottom: 1px solid #eef2f6; vertical-align: top; }
  .pdpa-table-empty { padding: 28px 8px; color: var(--wb-n600, #5c5c5c); text-align: center; }
  .pdpa-expanded-cell { background: #f7fafc; }
  .pdpa-record-detail { display: grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap: 12px; padding: 8px; }
  .pdpa-record-detail > div { display: grid; gap: 4px; min-width: 0; overflow-wrap: anywhere; }
  .pdpa-record-detail strong { color: var(--wb-n600, #5c5c5c); font-size: 11px; }
  .pdpa-record-remark { grid-column: 1 / -1; }
  @media (max-width: 780px) { .pdpa-two-col { grid-template-columns: 1fr; gap: 11px; } .pdpa-updated-row { align-items: flex-start; flex-direction: column; } }
  @media (max-width: 520px) { .pdpa-panel { padding: 15px; } .pdpa-header-top { padding: 15px; } .pdpa-header-status { display: none; } .pdpa-field, .pdpa-readonly { grid-template-columns: 1fr; gap: 5px; } .pdpa-product legend, .pdpa-choice legend { float: none; width: 100%; margin-bottom: 6px; } .pdpa-lookup { flex-direction: column; } .pdpa-lookup .pdpa-field { width: 100%; } .pdpa-lookup-results, .pdpa-selected-record, .pdpa-picker-help, .pdpa-account-suggestions, .pdpa-account-selected { margin-left: 0; } }
`;
