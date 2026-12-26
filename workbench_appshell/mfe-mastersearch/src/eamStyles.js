export const eamStyles = `
.mfe-mastersearch .ms-tools{display:flex;gap:6px;border-bottom:1px solid var(--wb-n200,#dbe4ee);margin-bottom:18px;overflow-x:auto}
.mfe-mastersearch .ms-tools button{border:0;border-bottom:3px solid transparent;background:transparent;padding:12px 18px;color:var(--wb-n600,#607080);font:inherit;font-size:14px;white-space:nowrap;cursor:pointer}
.mfe-mastersearch .ms-tools button[aria-selected=true]{border-color:var(--wb-teal,#0f766e);color:var(--wb-navy,#1a3a5c);font-weight:700;background:#f0f8f7;border-radius:6px 6px 0 0}
.mfe-mastersearch .ms-tools button:focus-visible,.mfe-mastersearch .eam-workspace button:focus-visible,.mfe-mastersearch .eam-workspace input:focus-visible{outline:2px solid var(--wb-teal,#0f766e);outline-offset:3px}
.mfe-mastersearch .eam-workspace{color:var(--wb-navy,#1a3a5c);min-width:0}
.mfe-mastersearch .eam-intro,.mfe-mastersearch .eam-match-heading{display:flex;justify-content:space-between;align-items:center;gap:16px;flex-wrap:wrap;margin-bottom:18px}
.mfe-mastersearch .eam-eyebrow{font-size:11px;text-transform:uppercase;letter-spacing:.07em;font-weight:700;color:var(--wb-teal,#0f766e);margin:0 0 6px}
.mfe-mastersearch .eam-intro h3{font-size:20px;margin:0 0 6px}
.mfe-mastersearch .eam-intro p:not(.eam-eyebrow){color:var(--wb-n600,#607080);font-size:13px;margin:0}
.mfe-mastersearch .eam-rule{background:#edf8f4;color:#0f766e;border:1px solid #c6e5db;border-radius:999px;padding:7px 11px;font-size:12px}
.mfe-mastersearch .eam-search-card,.mfe-mastersearch .eam-match{border:1px solid var(--wb-n200,#dbe4ee);border-radius:10px;background:#fff;padding:20px}
.mfe-mastersearch .eam-search-card>label{display:block;font-size:13px;font-weight:650;margin-bottom:8px}
.mfe-mastersearch .eam-input-row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.mfe-mastersearch .eam-input-row input{flex:1 1 260px;min-width:0;border:1px solid #c8d3df;border-radius:6px;padding:10px 12px;font:inherit;font-size:14px;color:var(--wb-navy,#1a3a5c);background:#fff}
.mfe-mastersearch .eam-primary,.mfe-mastersearch .eam-secondary{display:inline-flex;align-items:center;justify-content:center;gap:8px;border:1px solid #c8d3df;border-radius:6px;padding:9px 13px;font:inherit;font-size:13px;cursor:pointer;color:var(--wb-navy,#1a3a5c);background:#fff}
.mfe-mastersearch .eam-primary{background:var(--wb-navy,#1a3a5c);color:#fff;border-color:var(--wb-navy,#1a3a5c)}
.mfe-mastersearch .eam-workspace button:disabled{opacity:.6;cursor:not-allowed}
.mfe-mastersearch #eam-search-help{margin:10px 0 0;font-size:12px;color:var(--wb-n600,#607080);line-height:1.6}
.mfe-mastersearch .eam-feedback{border:1px solid #dbe4ee;border-radius:8px;padding:18px;margin-top:16px;font-size:13px;background:#f7f9fb;color:#536b80}
.mfe-mastersearch .eam-empty{text-align:center;padding:30px 18px}
.mfe-mastersearch .eam-feedback p{margin:7px 0 0;color:#607080}
.mfe-mastersearch .eam-error{background:#fff7f6;border-color:#e8bbb7;color:var(--wb-red,#b91c1c);display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.mfe-mastersearch .eam-matches{margin-top:18px;display:grid;gap:16px}
.mfe-mastersearch .eam-match-status{padding:12px 16px;border:1px solid #c6e5db;border-radius:8px;background:#edf8f4;color:#0f766e;font-size:13px;font-weight:650}
.mfe-mastersearch .eam-match-heading h4{font-size:17px;margin:0;overflow-wrap:anywhere}
.mfe-mastersearch .eam-details-grid{display:grid;grid-template-columns:minmax(0,1.2fr) minmax(0,1fr);gap:18px;align-items:start}
.mfe-mastersearch .eam-details{border:1px solid #dbe4ee;border-radius:8px;overflow:hidden;min-width:0}
.mfe-mastersearch .eam-details h5{margin:0;padding:13px 16px;background:#f7f9fb;font-size:14px;border-bottom:1px solid #dbe4ee}
.mfe-mastersearch .eam-dealer h5{background:#eef8f5;color:#0f766e}
.mfe-mastersearch .eam-details dl{margin:0;padding:0 16px}
.mfe-mastersearch .eam-details dl>div{display:grid;grid-template-columns:minmax(110px,.8fr) minmax(0,1.2fr);gap:12px;padding:11px 0;border-bottom:1px solid #edf1f5;font-size:13px}
.mfe-mastersearch .eam-details dl>div:last-child{border-bottom:0}
.mfe-mastersearch .eam-details dt{color:#607080}
.mfe-mastersearch .eam-details dd{margin:0;overflow-wrap:anywhere}
@media(max-width:760px){.mfe-mastersearch .eam-details-grid{grid-template-columns:minmax(0,1fr)}.mfe-mastersearch .eam-search-card,.mfe-mastersearch .eam-match{padding:16px}}
`;
