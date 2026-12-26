export default `
.mfe-admin { min-width:0; color:var(--wb-navy,#1a3a5c); font-family:inherit; font-size:13px; line-height:1.5; }
.mfe-admin *, .mfe-admin *::before, .mfe-admin *::after { box-sizing:border-box; }
.mfe-admin button, .mfe-admin input, .mfe-admin select { font:inherit; }
.mfe-admin .admin-heading { display:flex; align-items:flex-start; justify-content:space-between; gap:20px; margin-bottom:20px; }
.mfe-admin .admin-eyebrow { margin:0 0 4px; color:var(--wb-teal,#087c7c); text-transform:uppercase; font-size:11px; font-weight:700; letter-spacing:.06em; }
.mfe-admin h1 { font-size:24px; margin:0 0 4px; line-height:1.3; }
.mfe-admin h2 { font-size:16px; margin:0 0 5px; }
.mfe-admin .admin-subtitle, .mfe-admin .admin-panel-heading p { color:#52677c; margin:0; }
.mfe-admin .admin-source { display:inline-flex; align-items:center; gap:7px; white-space:nowrap; border:1px solid #d9e1e8; padding:6px 11px; border-radius:24px; color:#52677c; font-size:11px; }
.mfe-admin .admin-source--connected { color:#087353; background:#f1fbf7; border-color:#b3dfd0; }
.mfe-admin .admin-notice { padding:12px 15px; background:#f1f7fa; border-left:3px solid var(--wb-teal,#087c7c); border-radius:5px; margin-bottom:18px; color:#496176; }
.mfe-admin .admin-stats { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:14px; margin-bottom:18px; }
.mfe-admin .admin-stats>div { border:1px solid #d9e1e8; border-radius:9px; padding:15px 18px; background:#fff; }
.mfe-admin .admin-stats span { display:block; color:#62768a; font-size:12px; }
.mfe-admin .admin-stats strong { display:block; font-size:26px; font-weight:650; margin-top:4px; }
.mfe-admin .admin-panel { padding:20px; background:#fff; border:1px solid #d6dfe8; border-radius:9px; box-shadow:0 1px 2px #152f4710; }
.mfe-admin .admin-panel-heading { display:flex; justify-content:space-between; align-items:flex-start; gap:20px; margin-bottom:18px; }
.mfe-admin .admin-button { display:inline-flex; align-items:center; justify-content:center; gap:8px; padding:8px 13px; border:1px solid #c4d1df; border-radius:5px; background:#fff; color:var(--wb-navy,#1a3a5c); cursor:pointer; white-space:nowrap; }
.mfe-admin .admin-button--primary { background:var(--wb-navy,#1a3a5c); color:#fff; border-color:var(--wb-navy,#1a3a5c); }
.mfe-admin .admin-button:hover:not(:disabled) { filter:brightness(.94); }
.mfe-admin .admin-button:disabled { cursor:not-allowed; opacity:.55; }
.mfe-admin .admin-filters { display:flex; align-items:flex-end; gap:12px; margin-bottom:18px; }
.mfe-admin label { display:flex; flex-direction:column; gap:5px; color:#52677c; font-size:12px; }
.mfe-admin .admin-search { flex:1; min-width:160px; }
.mfe-admin input, .mfe-admin select { border:1px solid #c4d1df; border-radius:5px; padding:8px 10px; color:var(--wb-navy,#1a3a5c); background:#fff; min-height:36px; }
.mfe-admin input:focus-visible, .mfe-admin select:focus-visible, .mfe-admin button:focus-visible { outline:2px solid var(--wb-teal,#087c7c); outline-offset:2px; }
.mfe-admin .admin-empty { padding:32px 15px; text-align:center; color:#62768a; }
.mfe-admin .admin-error { padding:15px; border:1px solid #edc4c4; border-radius:6px; background:#fff7f7; color:#a32929; }
.mfe-admin .admin-error p { margin:0 0 12px; }
.mfe-admin .admin-result-summary { display:flex; justify-content:space-between; gap:12px; flex-wrap:wrap; color:#62768a; font-size:11px; padding:0 0 10px; }
.mfe-admin .admin-table-scroll { overflow-x:auto; width:100%; }
.mfe-admin table { width:100%; border-collapse:collapse; text-align:left; font-size:12px; }
.mfe-admin th { color:#62768a; font-weight:600; font-size:11px; background:#f5f8fb; }
.mfe-admin th, .mfe-admin td { padding:12px 10px; border-bottom:1px solid #e5edf3; vertical-align:middle; }
.mfe-admin tbody tr:hover { background:#f4f8fc; }
.mfe-admin .admin-group-name { font-weight:600; min-width:190px; overflow-wrap:anywhere; }
.mfe-admin .admin-object-id { color:#536b82; font-variant-numeric:tabular-nums; white-space:nowrap; font-size:11px; }
.mfe-admin .admin-group-link, .mfe-admin .admin-back { color:var(--wb-navy,#1a3a5c); text-decoration:none; }
.mfe-admin .admin-group-link:hover, .mfe-admin .admin-back:hover { color:var(--wb-teal,#087c7c); text-decoration:underline; }
.mfe-admin .admin-group-link:focus-visible, .mfe-admin .admin-back:focus-visible { outline:2px solid var(--wb-teal,#087c7c); outline-offset:3px; }
.mfe-admin .admin-back { display:inline-block; margin-bottom:16px; font-weight:600; }
.mfe-admin .admin-group-summary { display:flex; flex-wrap:wrap; gap:20px 40px; border:1px solid #d9e1e8; border-radius:9px; padding:16px 18px; margin-bottom:18px; }
.mfe-admin .admin-group-summary span { display:block; color:#62768a; font-size:11px; margin-bottom:4px; }
.mfe-admin .admin-group-summary strong { display:block; font-size:16px; }
.mfe-admin .admin-group-summary .admin-object-id { font-size:12px; }
.mfe-admin .admin-user-contact { overflow-wrap:anywhere; min-width:150px; }
.mfe-admin .admin-notice--warning { background:#fff9eb; color:#89600c; border-left-color:#b78517; }
.mfe-admin .admin-tabs { display:flex; gap:5px; padding:5px; border:1px solid #d9e1e8; background:#f0f4f7; border-radius:8px; margin-bottom:18px; }
.mfe-admin .admin-tabs button { border:0; border-radius:5px; background:transparent; padding:8px 14px; color:var(--wb-navy,#1a3a5c); cursor:pointer; }
.mfe-admin .admin-tabs button[aria-selected=true] { background:#fff; box-shadow:0 1px 3px #152f4720; font-weight:600; }
.mfe-admin .admin-members-table { max-height:420px; overflow:auto; }
.mfe-admin .admin-members-table th { position:sticky; top:0; }
.mfe-admin .admin-indicator { display:inline-block; font-size:10px; border-radius:20px; padding:3px 8px; }
.mfe-admin .admin-indicator--yes { color:#087353; background:#eef9f4; }
.mfe-admin .admin-indicator--neutral { color:#52677c; background:#f0f3f6; }
.mfe-admin .admin-sort { border:0; padding:0; background:transparent; color:inherit; font:inherit; cursor:pointer; display:inline-flex; gap:7px; align-items:center; }
.mfe-admin .admin-pagination { display:flex; justify-content:space-between; align-items:center; gap:16px; flex-wrap:wrap; margin-top:16px; color:#62768a; font-size:11px; }
.mfe-admin .admin-pagination>div { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
.mfe-admin .admin-pagination label { flex-direction:row; align-items:center; gap:7px; }
.mfe-admin .admin-pagination select { min-height:30px; padding:5px 8px; }
.mfe-admin .admin-spinner { width:13px; height:13px; border:2px solid #ffffff60; border-top-color:#fff; border-radius:50%; animation:mfe-admin-spin .8s linear infinite; }
@keyframes mfe-admin-spin { to { transform:rotate(360deg); } }
@media(prefers-reduced-motion:reduce) { .mfe-admin .admin-spinner { animation:none; } }
@media(max-width:760px) { .mfe-admin .admin-heading, .mfe-admin .admin-panel-heading { flex-direction:column; gap:12px; } .mfe-admin .admin-filters { flex-wrap:wrap; } .mfe-admin .admin-stats { grid-template-columns:1fr; gap:8px; } .mfe-admin .admin-stats>div { display:flex; justify-content:space-between; align-items:center; } .mfe-admin .admin-stats strong { font-size:21px; margin:0; } .mfe-admin .admin-panel { padding:15px; } }
`;
