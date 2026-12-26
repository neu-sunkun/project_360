import React, { useEffect, useState } from "react";
import PdpaWorkspace from "./PdpaWorkspace";
import RwsWorkspace from "./RwsWorkspace";

const BASE_PATH = "/clients/inhouse-systems";
const SYSTEMS = ["CDB", "FATCA", "W8BEN", "PDPA", "RWS", "SIP"];
const TABS = ["Accounts", "Create", "Edit", "Delete", "Reports"];

function systemFromPath(pathname) {
  const segment = pathname?.startsWith(`${BASE_PATH}/`)
    ? pathname.slice(BASE_PATH.length + 1).split("/")[0]
    : "";
  return SYSTEMS.find(system => system.toLowerCase() === segment?.toLowerCase()) || "";
}

export default function InhouseSystems({ apiClient, pathname = BASE_PATH, navigate }) {
  const [localSystem, setLocalSystem] = useState("");
  const system = systemFromPath(pathname) || localSystem;
  const [tab, setTab] = useState("Accounts");
  const [search, setSearch] = useState("");
  const [appliedSearch, setAppliedSearch] = useState("");

  useEffect(() => {
    setTab("Accounts");
    setSearch("");
    setAppliedSearch("");
  }, [system]);

  const openSystem = name => {
    if (name === "CDB") { navigate?.(`${BASE_PATH}/cdb`); return; }
    setLocalSystem(name);
    navigate?.(`${BASE_PATH}/${name.toLowerCase()}`);
  };
  const backToSystems = () => {
    setLocalSystem("");
    navigate?.(BASE_PATH);
  };

  return (
    <section className="ihs-root">
      <style>{styles}</style>
      {!system ? (
        <Entrance onOpen={openSystem} />
      ) : system === "PDPA" ? (
        <PdpaWorkspace key={pathname} apiClient={apiClient} pathname={pathname} navigate={navigate} onBack={backToSystems} />
      ) : system === "RWS" ? (
        <RwsWorkspace key={pathname} pathname={pathname} apiClient={apiClient} navigate={navigate} onBack={backToSystems} />
      ) : (
        <Workspace
          system={system} tab={tab} setTab={setTab}
          search={search} setSearch={setSearch}
          appliedSearch={appliedSearch} setAppliedSearch={setAppliedSearch}
          onBack={backToSystems}
        />
      )}
    </section>
  );
}

function Heading({ system }) {
  return (
    <div className="ihs-heading">
      <div>
        <p className="ihs-eyebrow">Clients / Regulatory Services{system ? ` / ${system}` : ""}</p>
        <h2>{system ? `${system} workspace` : "Choose a system"}</h2>
        <p>{system ? "Review accounts and access standard operations for this system." : "Select a workspace to access its accounts, maintenance and reports."}</p>
      </div>
      {system && <span className="ihs-status">Source integration pending</span>}
    </div>
  );
}

function Entrance({ onOpen }) {
  return (
    <>
      <Heading />
      <div className="ihs-system-grid" role="group" aria-label="Regulatory service workspaces">
        {SYSTEMS.map(system => (
          <button className="ihs-system-card" type="button" key={system} aria-label={`Open ${system} workspace`} onClick={() => onOpen(system)}>
            <span className="ihs-system-heading">
              <span className="ihs-system-icon" aria-hidden="true">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5">
                  <rect x="3.5" y="3.5" width="17" height="17" rx="3" />
                  <path d="M8 8h8M8 12h8M8 16h5" strokeLinecap="round" />
                </svg>
              </span>
              <span className="ihs-system-name">{system}</span>
            </span>
            <span className="ihs-system-caption">{system === "CDB" ? "Review account profiles, AML and tax risk, connected accounts and history." : system === "PDPA" ? "Manage DNC consents, review audit history and generate reports." : system === "RWS" ? "Manage acknowledgments, account blocks and audit history." : `Access ${system} accounts, maintenance and reporting.`}</span>
            <span className={`ihs-system-badge${["CDB", "PDPA", "RWS"].includes(system) ? " ihs-system-badge-configured" : ""}`}>
              {system === "CDB" ? "Risk Management" : system === "PDPA" ? "Consent management" : system === "RWS" ? "Acknowledgment management" : "Integration pending"}
            </span>
          </button>
        ))}
      </div>
      <p className="ihs-footnote">Each system is a separate workspace; there is no required order. PDPA consent management and RWS acknowledgment management are configured. CDB provides account risk management and history; other systems provide preview workspaces.</p>
    </>
  );
}

function Workspace({ system, tab, setTab, search, setSearch, appliedSearch, setAppliedSearch, onBack }) {
  return (
    <>
      <button className="ihs-back" type="button" onClick={onBack}>All regulatory services</button>
      <Heading system={system} />
      <div className="ihs-notice" role="status">
        <span className="ihs-notice-dot" aria-hidden="true" />
        <div>
          <strong>{system} is not connected yet</strong>
          <p>The workspace is ready, but no account source or write API has been configured. Changes and reports are unavailable until that integration is added.</p>
        </div>
      </div>
      <div className="ihs-tabs" role="tablist" aria-label={`${system} operations`}>
        {TABS.map(item => (
          <button
            key={item} id={`ihs-tab-${item.toLowerCase()}`}
            className={`ihs-tab ${tab === item ? "ihs-tab-active" : ""}`}
            type="button" role="tab" aria-selected={tab === item}
            aria-controls="ihs-panel" onClick={() => setTab(item)}
          >{item}</button>
        ))}
      </div>
      <div id="ihs-panel" role="tabpanel" aria-labelledby={`ihs-tab-${tab.toLowerCase()}`}>
        {tab === "Accounts" ? (
          <Accounts system={system} search={search} setSearch={setSearch} appliedSearch={appliedSearch} setAppliedSearch={setAppliedSearch} />
        ) : (
          <Operation system={system} tab={tab} />
        )}
      </div>
    </>
  );
}

function Accounts({ system, search, setSearch, appliedSearch, setAppliedSearch }) {
  // No inhouse-system API exists yet. Do not invent account records.
  const accounts = [];
  const filtered = accounts.filter(account =>
    [account.accountName, account.accountNumber, account.clientName, account.idNumber]
      .some(value => String(value || "").toLowerCase().includes(appliedSearch.toLowerCase()))
  );

  return (
    <div className="ihs-panel-card">
      <div className="ihs-panel-heading">
        <div><h3>Accounts</h3><p>Search account or client details within {system}.</p></div>
        <span className="ihs-count">{filtered.length} accounts</span>
      </div>
      <form className="ihs-search" onSubmit={event => { event.preventDefault(); setAppliedSearch(search.trim()); }}>
        <label className="ihs-search-label" htmlFor="ihs-account-search">Search accounts</label>
        <div className="ihs-search-row">
          <input id="ihs-account-search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Account name, number, client or ID number" />
          <button className="ihs-primary" type="submit">Search</button>
          {(search || appliedSearch) && <button className="ihs-secondary" type="button" onClick={() => { setSearch(""); setAppliedSearch(""); }}>Reset</button>}
        </div>
      </form>
      <div className="ihs-table-scroll">
        <table>
          <thead><tr>{["Account name", "Account number", "Client", "ID number", "Status"].map(label => <th key={label}>{label}</th>)}</tr></thead>
          <tbody>{filtered.map(account => <tr key={account.accountId}><td>{account.accountName}</td><td>{account.accountNumber}</td><td>{account.clientName}</td><td>{account.idNumber}</td><td>{account.status}</td></tr>)}</tbody>
        </table>
      </div>
      <div className="ihs-empty" aria-live="polite">
        <span className="ihs-empty-icon" aria-hidden="true">▤</span>
        <strong>No accounts available</strong>
        <p>{appliedSearch ? `No ${system} results can be shown for “${appliedSearch}” because the source is not connected.` : `Connect the ${system} account source to display its initial account list here.`}</p>
      </div>
    </div>
  );
}

function Operation({ system, tab }) {
  const content = {
    Create: { title: "Create account", description: `Create a new account in ${system}.`, action: "Create account", fields: ["Client / ID number", "Account name", "Account number"] },
    Edit: { title: "Edit account", description: `Find an existing ${system} account before updating its details.`, action: "Save changes", fields: ["Select account", "Account name", "Status"] },
    Delete: { title: "Delete account", description: `Select an existing ${system} account to review before removal.`, action: "Delete account", fields: ["Select account"] },
    Reports: { title: "Reports", description: `Generate account reports for ${system}.`, action: "Generate report", fields: ["Report type", "Date range"] },
  }[tab];
  return (
    <div className="ihs-panel-card">
      <div className="ihs-panel-heading">
        <div><h3>{content.title}</h3><p>{content.description}</p></div>
        <span className="ihs-pending-pill">Not yet available</span>
      </div>
      <div className="ihs-operation-body">
        <div className="ihs-operation-fields">
          {content.fields.map(field => (
            <label key={field}>{field}<input disabled placeholder={field === "Select account" ? "No account source connected" : "Available after integration"} /></label>
          ))}
        </div>
        <div className="ihs-operation-note">
          <strong>Awaiting {system} integration</strong>
          <p>{tab === "Reports" ? "A report adapter and data source must be registered before this action can run." : "This action requires a connected account source and an authorized backend operation."}</p>
        </div>
      </div>
      <div className="ihs-panel-actions"><button className="ihs-primary" type="button" disabled>{content.action}</button></div>
    </div>
  );
}

const styles = `
  .ihs-root { color: var(--wb-n800, #2d2d2d); font-family: var(--wb-font, Inter, Arial, sans-serif); font-size: 13px; }
  .ihs-root * { box-sizing: border-box; }
  .ihs-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; flex-wrap: wrap; margin-bottom: 20px; }
  .ihs-heading h2 { margin: 4px 0 6px; color: var(--wb-navy, #1a3a5c); font-size: 24px; line-height: 1.2; }
  .ihs-heading p:not(.ihs-eyebrow) { margin: 0; color: var(--wb-n600, #5c5c5c); font-size: 14px; }
  .ihs-eyebrow { margin: 0; color: var(--wb-teal, #0d6e56); font-size: 11px; font-weight: 700; letter-spacing: .07em; text-transform: uppercase; }
  .ihs-status, .ihs-pending-pill { display: inline-flex; align-items: center; min-height: 29px; padding: 5px 11px; border: 1px solid #efd9aa; border-radius: 999px; background: var(--wb-amber-50, #fff8e6); color: var(--wb-amber, #996600); font-size: 11px; font-weight: 700; white-space: nowrap; }
  .ihs-system-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
  .ihs-system-card { display: flex; flex-direction: column; align-items: flex-start; gap: 14px; min-width: 0; padding: 22px; border: 1px solid #d5dfe8; border-radius: 10px; background: #fff; color: var(--wb-navy, #1a3a5c); font: inherit; text-align: left; cursor: pointer; box-shadow: 0 1px 2px rgba(18, 50, 80, .05); transition: border-color .15s, background .15s, box-shadow .15s; }
  .ihs-system-card:hover { border-color: var(--wb-teal, #0d6e56); background: #f7fbf9; box-shadow: 0 3px 12px rgba(18, 50, 80, .08); }
  .ihs-system-card:active { background: #eaf5ef; }
  .ihs-system-card:focus-visible, .ihs-root button:focus-visible, .ihs-root input:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 2px; }
  .ihs-system-heading { display: flex; align-items: center; gap: 12px; }
  .ihs-system-icon { display: inline-flex; align-items: center; justify-content: center; width: 40px; height: 40px; border-radius: 9px; background: var(--wb-navy-50, #e8f0f8); color: var(--wb-teal, #0d6e56); flex: none; }
  .ihs-system-icon svg { width: 23px; height: 23px; }
  .ihs-system-name { font-size: 18px; font-weight: 700; }
  .ihs-system-caption { color: var(--wb-n600, #5c5c5c); font-size: 13px; line-height: 1.5; }
  .ihs-system-badge { margin-top: auto; padding: 4px 8px; border-radius: 5px; background: #f1f4f7; color: var(--wb-n600, #5c5c5c); font-size: 11px; font-weight: 650; }
  .ihs-system-badge-configured { background: #eaf5ef; color: var(--wb-teal, #0d6e56); }
  .ihs-footnote { margin: 18px 0 0; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.6; }
  .ihs-back { padding: 0; margin: 0 0 18px; border: 0; background: none; color: var(--wb-navy-500, #2563a8); font: inherit; font-weight: 700; cursor: pointer; }
  .ihs-back:hover { text-decoration: underline; }
  .ihs-notice { display: flex; align-items: flex-start; gap: 11px; padding: 13px 15px; margin-bottom: 19px; border: 1px solid #dce7ed; border-radius: 9px; background: #f4f8fa; }
  .ihs-notice-dot { width: 8px; height: 8px; margin-top: 5px; border-radius: 50%; background: var(--wb-teal, #0d6e56); flex: none; }
  .ihs-notice strong { color: var(--wb-navy, #1a3a5c); }
  .ihs-notice p { margin: 3px 0 0; color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .ihs-tabs { display: flex; flex-wrap: wrap; gap: 2px; padding: 0 7px; border-bottom: 1px solid #d5dfe8; }
  .ihs-tab { position: relative; padding: 12px 16px; border: 0; background: transparent; color: var(--wb-n600, #5c5c5c); font: inherit; font-weight: 650; cursor: pointer; }
  .ihs-tab:hover { color: var(--wb-navy, #1a3a5c); background: #f7fafc; }
  .ihs-tab-active { color: var(--wb-navy, #1a3a5c); }
  .ihs-tab-active::after { content: ''; position: absolute; bottom: -1px; left: 12px; right: 12px; height: 3px; border-radius: 3px 3px 0 0; background: var(--wb-teal, #0d6e56); }
  .ihs-panel-card { margin-top: 18px; padding: 20px; border: 1px solid #d7e0e8; border-radius: 10px; background: #fff; box-shadow: 0 1px 2px rgba(18, 50, 80, .04); }
  .ihs-panel-heading { display: flex; justify-content: space-between; align-items: flex-start; gap: 15px; flex-wrap: wrap; margin-bottom: 20px; }
  .ihs-panel-heading h3 { margin: 0 0 5px; color: var(--wb-navy, #1a3a5c); font-size: 17px; }
  .ihs-panel-heading p { margin: 0; color: var(--wb-n600, #5c5c5c); }
  .ihs-count { padding: 5px 9px; border-radius: 6px; background: var(--wb-navy-50, #e8f0f8); color: var(--wb-navy, #1a3a5c); font-size: 11px; font-weight: 700; }
  .ihs-search { margin-bottom: 18px; }
  .ihs-search-label { display: block; margin-bottom: 7px; color: var(--wb-navy, #1a3a5c); font-weight: 700; }
  .ihs-search-row { display: flex; gap: 9px; flex-wrap: wrap; }
  .ihs-search-row input { flex: 1 1 280px; min-width: 0; }
  .ihs-root input { min-height: 36px; padding: 8px 10px; border: 1px solid #c8d3df; border-radius: 6px; background: #fff; color: var(--wb-n800, #2d2d2d); font: inherit; }
  .ihs-root input:disabled { background: #f7f8fa; color: #858e98; cursor: not-allowed; }
  .ihs-primary, .ihs-secondary { min-height: 36px; padding: 7px 14px; border-radius: 6px; font: inherit; font-weight: 700; cursor: pointer; }
  .ihs-primary { border: 1px solid var(--wb-navy, #1a3a5c); background: var(--wb-navy, #1a3a5c); color: #fff; }
  .ihs-primary:hover:not(:disabled) { background: #254e75; }
  .ihs-primary:disabled { opacity: .5; cursor: not-allowed; }
  .ihs-secondary { border: 1px solid #c8d3df; background: #fff; color: var(--wb-navy, #1a3a5c); }
  .ihs-secondary:hover { background: #f5f8fb; }
  .ihs-table-scroll { width: 100%; overflow-x: auto; }
  .ihs-table-scroll table { width: 100%; min-width: 650px; border-collapse: collapse; }
  .ihs-table-scroll th { padding: 10px 8px; border-bottom: 1px solid #dbe4ee; color: var(--wb-n600, #5c5c5c); font-size: 12px; font-weight: 700; text-align: left; }
  .ihs-table-scroll td { padding: 11px 8px; border-bottom: 1px solid #eef2f6; }
  .ihs-empty { display: flex; flex-direction: column; align-items: center; padding: 33px 16px 22px; text-align: center; }
  .ihs-empty-icon { display: flex; align-items: center; justify-content: center; width: 42px; height: 42px; margin-bottom: 12px; border-radius: 10px; background: var(--wb-navy-50, #e8f0f8); color: var(--wb-navy, #1a3a5c); font-size: 25px; }
  .ihs-empty strong { color: var(--wb-navy, #1a3a5c); font-size: 14px; }
  .ihs-empty p { max-width: 470px; margin: 6px 0 0; color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .ihs-operation-body { display: grid; grid-template-columns: minmax(250px, 1fr) minmax(220px, .8fr); gap: 24px; }
  .ihs-operation-fields { display: grid; gap: 13px; }
  .ihs-operation-fields label { display: grid; gap: 6px; color: var(--wb-navy, #1a3a5c); font-weight: 650; }
  .ihs-operation-note { align-self: start; padding: 15px; border: 1px solid #dce7ed; border-radius: 8px; background: #f7fafc; }
  .ihs-operation-note strong { color: var(--wb-navy, #1a3a5c); }
  .ihs-operation-note p { margin: 6px 0 0; color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .ihs-panel-actions { display: flex; justify-content: flex-end; margin-top: 24px; padding-top: 16px; border-top: 1px solid #e7edf2; }
  @media (max-width: 960px) { .ihs-system-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 680px) { .ihs-system-grid { grid-template-columns: 1fr; } .ihs-operation-body { grid-template-columns: 1fr; } .ihs-tabs { padding: 0; } .ihs-tab { padding: 11px 12px; } .ihs-panel-card { padding: 16px; } }
`;
