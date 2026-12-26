import React, { useEffect, useRef, useState } from "react";
import { formatDate } from "./utils/dateTime";
import { NO_EAM, readEamResult, eamError } from "./eam";

const value = item => item == null || item === "" ? "—" : typeof item === "boolean" ? item ? "Yes" : "No" : String(item);

export default function EamScanning({ apiClient, navigate, active }) {
  const [input, setInput] = useState("");
  const [request, setRequest] = useState(null);
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const latestRequest = useRef(null);

  useEffect(() => {
    if (!active || !request?.number) { setBusy(false); return; }
    const controller = new AbortController();
    setBusy(false);
    setError("");
    const timer = setTimeout(async () => {
      setBusy(true);
      try {
        const response = await apiClient.get("/master-search/eam", {
          params: { accountNumber: request.number }, signal: controller.signal,
        });
        if (!controller.signal.aborted && latestRequest.current === request) setResult(readEamResult(response.data, request.number));
      } catch (failure) {
        if (!controller.signal.aborted && latestRequest.current === request) { setResult(null); setError(eamError(failure)); }
      } finally {
        if (!controller.signal.aborted && latestRequest.current === request) setBusy(false);
      }
    }, request.delay);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [apiClient, active, request]);

  const change = number => {
    setInput(number);
    setResult(null);
    setError("");
    setBusy(false);
    latestRequest.current = { number: number.trim(), delay: 500 };
    setRequest(latestRequest.current);
  };
  const scan = event => {
    event.preventDefault();
    if (input.trim()) {
      setResult(null);
      latestRequest.current = { number: input.trim(), delay: 0 };
      setRequest(latestRequest.current);
    }
  };

  return <div className="eam-workspace">
    <div className="eam-intro"><div><p className="eam-eyebrow">Account & dealer lookup</p>
      <h3>EAM Scanning</h3><p>Find the assigned EAM and review the account’s static information.</p></div>
      <span className="eam-rule" title="The account's assigned dealer code must start with E">Dealer code starts with E</span></div>
    <form onSubmit={scan} className="eam-search-card">
      <label htmlFor="eam-account-number">Account number</label>
      <div className="eam-input-row"><input id="eam-account-number" value={input} maxLength={80}
        autoComplete="off" spellCheck={false} onChange={event => change(event.target.value)}
        placeholder="Enter the complete account number" aria-describedby="eam-search-help"/>
        <button type="submit" className="eam-primary" disabled={!input.trim() || busy} aria-busy={busy}>
          {busy && <span className="master-search-export-spinner" aria-hidden="true"/>}{busy ? "Scanning…" : "Scan account"}</button>
        <button type="button" className="eam-secondary" disabled={!input} onClick={() => change("")}>Reset</button></div>
      <p id="eam-search-help">Exact account number only. Scanning starts automatically after you pause typing. Leading zeros are preserved.</p>
    </form>
    <div aria-live="polite" aria-atomic="true">
      {busy && <div className="eam-feedback" role="status">Checking the account and its assigned dealer…</div>}
      {error && <div className="eam-feedback eam-error" role="alert">{error} <button type="button" className="eam-secondary" onClick={scan}>Retry</button></div>}
      {!busy && !error && result && !result.matched && <div className="eam-feedback eam-empty"><strong>{NO_EAM}</strong><p>Check the complete account number and try again.</p></div>}
      {!busy && !error && !result && <div className="eam-feedback eam-empty"><strong>Ready to scan</strong><p>Enter an account number to check whether its assigned dealer is an EAM.</p></div>}
    </div>
    {!busy && !error && result?.matched && <div className="eam-matches">
      <div className="eam-match-status" role="status"><span aria-hidden="true">✓</span> EAM found · {result.items.length} matching account{result.items.length === 1 ? "" : "s"}</div>
      {result.items.map((item, index) => <article className="eam-match" key={`${item.account.accountId}-${index}`}>
        <div className="eam-match-heading"><div><p className="eam-eyebrow">Account {value(item.account.accountNumber)}</p><h4>{value(item.account.accountName)}</h4></div>
          {item.account.accountId && <button type="button" className="eam-secondary" onClick={() => navigate(`/clients/360/account-details/${encodeURIComponent(item.account.accountId)}`)}>View account details</button>}</div>
        <div className="eam-details-grid">
          <Details title="Account static data" fields={[
            ["Account number", item.account.accountNumber], ["Account name", item.account.accountName],
            ["Client name", item.account.clientName], ["Client ID", item.account.clientId], ["ID number", item.account.idNumber],
            ["Account group", item.account.accountGroupCode], ["Account type", item.account.accountTypeCode],
            ["Category", item.account.accountCategory], ["Status", item.account.accountStatus],
            ["Base currency", item.account.baseCurrency], ["Opened", formatDate(item.account.accountOpenDate)],
            ["Assigned dealer code", item.account.dealerCode], ["Email", item.account.email], ["Mobile phone", item.account.mobilePhone],
            ["Margin indicator", item.account.marginIndicator], ["Position account", item.account.positionAccount],
            ["Master account", item.account.masterAccount], ["Acts as principal", item.account.actsAsPrincipal],
            ["Institutional account", item.account.institutionalAccount], ["Special code", item.account.specialCode],
            ["Correspondence address", item.account.correspondenceAddress],
          ]}/>
          <Details title="Assigned EAM dealer" accent fields={[
            ["Dealer code", item.dealer.code], ["Dealer name", item.dealer.name], ["Title", item.dealer.title],
            ["Status", item.dealer.isActive == null ? null : item.dealer.isActive ? "Active" : "Inactive"],
            ["Email", item.dealer.email], ["Office phone", item.dealer.officePhone], ["Mobile phone", item.dealer.mobilePhone],
            ["Address", item.dealer.address], ["Postal code", item.dealer.postalCode], ["State", item.dealer.state],
            ["Country", item.dealer.country], ["OIC name", item.dealer.oicName], ["OIC code", item.dealer.oicCode], ["ED name", item.dealer.edName],
          ]}/>
        </div>
      </article>)}
    </div>}
  </div>;
}

function Details({ title, fields, accent }) {
  return <section className={`eam-details${accent ? " eam-dealer" : ""}`}><h5>{title}</h5><dl>
    {fields.map(([label, item]) => <div key={label}><dt>{label}</dt><dd>{value(item)}</dd></div>)}
  </dl></section>;
}
