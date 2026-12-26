export default `
.mfe-admin .rbac-heading{display:flex;justify-content:space-between;gap:24px;align-items:center;margin:4px 0 24px}
.mfe-admin .rbac-heading h1{font-size:28px;letter-spacing:-.6px;margin-bottom:7px}
.mfe-admin .rbac-heading-actions{display:flex;gap:10px;flex-shrink:0}
.mfe-admin .rbac-tabs{padding:0;border:0;border-bottom:1px solid #d9e3ec;border-radius:0;background:transparent;gap:24px;overflow-x:auto;margin-bottom:24px}
.mfe-admin .rbac-tabs button{padding:12px 1px;border-radius:0;white-space:nowrap;font-size:13px;color:#60748a;border-bottom:3px solid transparent}
.mfe-admin .rbac-tabs button[aria-selected=true]{background:transparent;box-shadow:none;border-bottom-color:var(--wb-teal,#087c7c);color:var(--wb-teal,#087c7c)}
.mfe-admin .rbac-metrics{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px;margin-bottom:22px}
.mfe-admin .rbac-metric{text-align:left;padding:20px;border:1px solid #dce5ed;border-radius:10px;background:#fff;color:inherit;cursor:pointer;transition:border-color .15s,box-shadow .15s}
.mfe-admin .rbac-metric:hover{border-color:#7bb7b5;box-shadow:0 3px 13px #102f4910}
.mfe-admin .rbac-metric-top,.mfe-admin .rbac-metric-foot{display:flex;align-items:center;justify-content:space-between;gap:12px}
.mfe-admin .rbac-metric-top{font-size:12px;font-weight:600;color:#526b80}
.mfe-admin .rbac-metric-top>span{display:grid;place-items:center;width:30px;height:30px;border-radius:8px;background:#edf5f5;color:#2b8983;font-size:10px}
.mfe-admin .rbac-metric>strong{display:block;font-size:34px;font-weight:650;letter-spacing:-1px;line-height:1.2;margin:13px 0}
.mfe-admin .rbac-metric-foot{font-size:11px;color:#6c7e8e}
.mfe-admin .rbac-overview-grid{display:grid;grid-template-columns:1.15fr 1fr;gap:20px}
.mfe-admin .rbac-section-title{display:flex;justify-content:space-between;align-items:center;gap:16px;margin-bottom:12px}
.mfe-admin .rbac-section-title h2{font-size:17px}
.mfe-admin .rbac-muted{color:#6a7e90;font-size:12px}
.mfe-admin .rbac-bars{display:grid;gap:16px;margin-top:23px}
.mfe-admin .rbac-bars>div>div:first-child{display:flex;justify-content:space-between;font-size:12px;margin-bottom:6px}
.mfe-admin .rbac-bar-track{height:7px;border-radius:5px;overflow:hidden;background:#edf2f6}
.mfe-admin .rbac-bar-track>span{display:block;height:100%;min-width:0;border-radius:5px;background:#248d89}
.mfe-admin .rbac-sync-card{border:1px solid #cfdfe4;border-radius:10px;padding:23px;background:linear-gradient(145deg,#eef8f7,#f5f8fc)}
.mfe-admin .rbac-sync-title{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;margin:10px 0 12px}
.mfe-admin .rbac-sync-card>p:not(.admin-eyebrow){color:#526c7c;font-size:12px;max-width:440px}
.mfe-admin .rbac-sync-card dl{margin:20px 0;display:grid;gap:13px}
.mfe-admin .rbac-sync-card dl>div{display:flex;justify-content:space-between;gap:15px;font-size:12px}
.mfe-admin .rbac-sync-card dt{color:#63798b}.mfe-admin .rbac-sync-card dd{margin:0;font-weight:600;text-align:right}
.mfe-admin .rbac-sync-note{font-size:11px;color:#5c7482;border-top:1px solid #ccdfdf;padding-top:14px}
.mfe-admin .rbac-badge{display:inline-flex;align-items:center;border-radius:5px;padding:3px 7px;font-size:10px;font-weight:600;background:#edf1f5;color:#546b82;white-space:nowrap}
.mfe-admin .rbac-badge--good{background:#e5f5ed;color:#21714f}.mfe-admin .rbac-badge--accent{background:#e3f2f3;color:#177e82}
.mfe-admin .rbac-badge--warning{background:#fff0cc;color:#8a5f08}.mfe-admin .rbac-badge--danger{background:#fce9e7;color:#a43832}
.mfe-admin .rbac-recent{grid-column:1/-1}.mfe-admin .rbac-timeline{list-style:none;margin:10px 0 0;padding:0}
.mfe-admin .rbac-timeline li{display:flex;align-items:start;gap:13px;padding:13px 0;border-bottom:1px solid #edf1f5}
.mfe-admin .rbac-timeline li:last-child{border-bottom:0}.mfe-admin .rbac-event-dot{width:7px;height:7px;border-radius:50%;background:#499e98;flex-shrink:0;margin-top:6px}
.mfe-admin .rbac-timeline li>div{flex:1}.mfe-admin .rbac-timeline strong{font-size:12px;font-weight:600}.mfe-admin .rbac-timeline p{margin:3px 0 0;color:#667d90;font-size:11px}
.mfe-admin .rbac-timeline time{font-size:10px;color:#708495;white-space:nowrap}
.mfe-admin .rbac-link{border:0;background:none;padding:3px 0;color:#087e80;cursor:pointer;font-size:12px;text-align:left}
.mfe-admin .rbac-link:hover:not(:disabled){text-decoration:underline}.mfe-admin .rbac-link:disabled{color:#98a8b6;cursor:not-allowed}
.mfe-admin .rbac-link-danger{color:#ac423c}.mfe-admin .rbac-actions{display:flex;gap:13px;flex-wrap:wrap;min-width:100px}
.mfe-admin .rbac-records td{font-size:12px}.mfe-admin .rbac-records td strong{display:block;font-size:12px;font-weight:600}
.mfe-admin .rbac-records small{display:block;color:#788b9c;font-size:10px;margin-top:3px;overflow-wrap:anywhere;max-width:290px}
.mfe-admin .rbac-records td:first-child{min-width:180px;max-width:300px;overflow-wrap:anywhere}.mfe-admin .rbac-records .rbac-reason{max-width:230px;overflow-wrap:anywhere}
.mfe-admin .rbac-tags{display:flex;gap:4px;flex-wrap:wrap}.mfe-admin .rbac-nowrap{white-space:nowrap}
.mfe-admin .rbac-records details{margin-top:6px}.mfe-admin .rbac-records summary{color:#087e80;cursor:pointer;font-size:11px}
.mfe-admin .rbac-records pre{font-size:10px;white-space:pre-wrap;overflow-wrap:anywhere;max-width:460px;max-height:260px;overflow:auto;padding:10px;background:#f4f7fa}
.mfe-admin .rbac-context{display:flex;justify-content:space-between;align-items:center;gap:15px;padding:10px 13px;background:#eef6f6;border-radius:5px;margin-bottom:15px;font-size:12px}
.mfe-admin .rbac-result-count{white-space:nowrap;font-size:11px;color:#708495;padding-bottom:10px}
.mfe-admin .rbac-page-footer{display:flex;justify-content:space-between;gap:20px;color:#8190a0;font-size:10px;margin-top:22px;padding:10px 0}
.mfe-admin .rbac-success{display:flex;justify-content:space-between;align-items:center;padding:11px 15px;margin-bottom:18px;border-radius:6px;background:#edf8f0;color:#256c47;font-size:12px}
.mfe-admin .rbac-loading{padding:50px;text-align:center;color:#668096}.mfe-admin .rbac-loading-line{display:block;height:5px;max-width:200px;background:linear-gradient(90deg,#e8f3f2,#208f89,#e8f3f2);margin:0 auto 20px;border-radius:6px}
.mfe-admin .rbac-dialog{width:min(560px,calc(100vw - 32px));max-width:calc(100vw - 32px);max-height:90vh;max-height:90dvh;overflow:hidden;border:1px solid #d1dee7;border-radius:12px;padding:0;color:var(--wb-navy,#1a3a5c);box-shadow:0 22px 80px #09283e40;font-family:inherit;font-size:13px}
.mfe-admin .rbac-dialog::backdrop{background:#112d455c;backdrop-filter:blur(2px)}
.mfe-admin .rbac-dialog form{display:flex;flex-direction:column;width:100%;min-width:0;max-height:calc(90vh - 2px);max-height:calc(90dvh - 2px);margin:0}
.mfe-admin .rbac-dialog header{display:flex;justify-content:space-between;align-items:start;gap:15px;padding:24px;flex-shrink:0}
.mfe-admin .rbac-dialog header>div{min-width:0}.mfe-admin .rbac-dialog h2,.mfe-admin .rbac-dialog p,.mfe-admin .rbac-dialog .admin-notice{overflow-wrap:anywhere}
.mfe-admin .rbac-dialog-body{overflow-y:auto;overflow-x:hidden;min-height:0;min-width:0;padding:2px 24px 6px;scrollbar-gutter:stable}
.mfe-admin .rbac-dialog label{min-width:0;margin-bottom:15px}.mfe-admin .rbac-dialog input,.mfe-admin .rbac-dialog select,.mfe-admin .rbac-dialog textarea{width:100%;min-width:0;max-width:100%}
.mfe-admin .rbac-grant-field{overflow-wrap:anywhere}
.mfe-admin .rbac-dialog textarea{font:inherit;min-height:70px;resize:vertical;border:1px solid #c4d1df;border-radius:5px;padding:9px;color:inherit}
.mfe-admin .rbac-dialog footer{display:flex;justify-content:end;gap:10px;border-top:1px solid #e1e8ee;padding:16px 24px;flex-shrink:0}
.mfe-admin .rbac-dialog .rbac-check{display:flex;flex-direction:row;align-items:center;gap:8px}.mfe-admin .rbac-check input{min-height:0;width:auto}
.mfe-admin .rbac-close{border:0;background:none;font-size:25px;color:#688095;cursor:pointer;line-height:1;padding:0 4px}
.mfe-admin .rbac-danger{color:#fff;background:#ad433c;border-color:#ad433c}.mfe-admin .rbac-hint{color:#8b5346;font-size:11px}
.mfe-admin .rbac-picker{margin:0 0 15px;min-width:0;max-width:100%}
.mfe-admin .rbac-picker-label{display:block;font-size:12px;color:#52677c;margin-bottom:5px}
.mfe-admin .rbac-picker-trigger{display:flex;align-items:center;justify-content:space-between;gap:10px;width:100%;min-width:0;min-height:38px;padding:8px 10px;border:1px solid #c4d1df;border-radius:5px;background:#fff;color:inherit;text-align:left;cursor:pointer}
.mfe-admin .rbac-picker-trigger>span:first-child{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.mfe-admin .rbac-picker-trigger>span:last-child{flex-shrink:0}
.mfe-admin .rbac-picker-trigger[aria-expanded=true]{border-color:#288f8a;border-radius:5px 5px 0 0}
.mfe-admin .rbac-picker-popup{min-width:0;border:1px solid #a8c9cc;border-top:0;border-radius:0 0 6px 6px;padding:9px;background:#fff;box-shadow:0 4px 10px #102f4910}
.mfe-admin .rbac-picker-options{max-height:180px;overflow-y:auto;overscroll-behavior:contain;margin-top:8px}
.mfe-admin .rbac-picker-option{padding:8px;border-radius:4px;cursor:pointer;overflow-wrap:anywhere}
.mfe-admin .rbac-picker-option:hover,.mfe-admin .rbac-picker-option--active{background:#edf6f5;color:#096d69}
.mfe-admin .rbac-picker-option[aria-selected=true]{background:#e1f1ef;font-weight:600}
.mfe-admin .rbac-picker-option[aria-disabled=true]{color:#8a99a6;cursor:not-allowed;background:#f5f7f9}
.mfe-admin .rbac-picker-option small{display:block;font-size:11px;font-weight:400;color:#6b8091;margin-top:2px}
.mfe-admin .rbac-picker-tick{margin-right:7px;color:#087c7c}.mfe-admin .rbac-picker-menu-footer{display:flex;justify-content:space-between;align-items:center;gap:10px;margin-top:7px;padding-top:7px;border-top:1px solid #e1e8ee;color:#6b8091}
.mfe-admin .rbac-picker-selections{display:flex;flex-wrap:wrap;gap:5px;list-style:none;padding:0;margin:7px 0 0;max-height:110px;overflow-y:auto}
.mfe-admin .rbac-picker-selections li{display:flex;align-items:center;gap:5px;min-width:0;max-width:100%;padding:4px 6px 4px 8px;border-radius:5px;background:#edf6f5;font-size:11px}
.mfe-admin .rbac-picker-selections li>span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;min-width:0}.mfe-admin .rbac-picker-selections button{flex-shrink:0;border:0;background:transparent;color:#397976;cursor:pointer;padding:0 3px;font-size:17px;line-height:1.1}
.mfe-admin .rbac-picker-popup p{margin:8px 3px 2px;font-size:11px;color:#6b8091}.mfe-admin .rbac-picker-error{font-size:12px;color:#a32929;overflow-wrap:anywhere}.mfe-admin .rbac-picker-error button{display:block}
.mfe-admin .module-role-options{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(180px,100%),1fr));gap:8px;min-width:0;max-height:260px;overflow:auto;padding:12px;border:1px solid #d1dfe8;border-radius:7px}
.mfe-admin .module-role-options .rbac-check{display:flex;align-items:center;gap:8px;margin:0;min-width:0}
.mfe-admin .module-role-options small{display:block;color:#6a7e90;font-size:10px;overflow-wrap:anywhere}
@media(max-width:1050px){.mfe-admin .rbac-metrics{grid-template-columns:repeat(2,minmax(0,1fr))}.mfe-admin .rbac-overview-grid{grid-template-columns:1fr}.mfe-admin .rbac-tabs{gap:18px}}
@media(max-width:620px){.mfe-admin .rbac-heading{align-items:start;flex-direction:column;gap:15px}.mfe-admin .rbac-metrics{gap:10px}.mfe-admin .rbac-metric{padding:14px}.mfe-admin .rbac-metric>strong{font-size:27px}.mfe-admin .rbac-metric-foot{font-size:10px}.mfe-admin .rbac-timeline li{flex-wrap:wrap}.mfe-admin .rbac-timeline time{margin-left:20px}.mfe-admin .rbac-page-footer{flex-direction:column;gap:4px}}
.mfe-admin dialog.rta-dialog{width:90vw;min-width:min(600px,calc(100vw - 32px));max-width:calc(100vw - 32px);height:90vh;height:90dvh;min-height:min(580px,calc(100dvh - 32px));max-height:calc(100dvh - 32px);margin:auto;padding:0;border:1px solid #d1dee7;border-radius:12px;background:#fff;color:var(--wb-navy,#1a3a5c);box-shadow:0 22px 80px #09283e47;overflow:hidden;font-size:13px}
.mfe-admin .rta-dialog [hidden]{display:none!important}
.mfe-admin .rta-dialog .sr-only{position:absolute;width:1px;height:1px;padding:0;margin:-1px;overflow:hidden;clip:rect(0,0,0,0);white-space:nowrap;border:0}
.mfe-admin :where(.rta-dialog) :where(button,input,select,textarea){font:inherit;color:inherit}
.mfe-admin .rta-dialog textarea:focus-visible{outline:2px solid var(--wb-teal,#087c7c);outline-offset:2px}
.mfe-admin .rta-dialog .rta-form{display:flex;flex-direction:column;width:100%;height:100%;max-height:100%;min-width:0;min-height:0;margin:0;overflow:hidden}
.mfe-admin .rta-dialog .rta-header{display:flex;align-items:flex-start;justify-content:space-between;gap:14px;padding:14px 20px 12px;border-bottom:1px solid #e1e8ee;flex-shrink:0;background:#fff}
.mfe-admin .rta-header-main{min-width:0;flex:1}
.mfe-admin .rta-header h2{margin:0 0 2px;font-size:16px;line-height:1.3;color:var(--wb-navy,#1a3a5c);overflow-wrap:anywhere}
.mfe-admin .rta-legend{margin:0;font-size:12px;color:#52677c;line-height:1.4}
.mfe-admin .rta-header-right{display:flex;align-items:center;gap:10px;flex-shrink:0}
.mfe-admin .rta-grant-summary{display:inline-flex;align-items:center;gap:6px;padding:4px 10px;border-radius:999px;background:#eef6f6;border:1px solid #c2dfdf;color:#096d69;font-size:11px;font-weight:600;font-variant-numeric:tabular-nums;white-space:nowrap}
.mfe-admin .rta-readonly-pill{display:inline-flex;align-items:center;padding:4px 10px;border-radius:999px;background:#edf1f5;border:1px solid #d1dee7;color:var(--wb-navy,#1a3a5c);font-size:11px;font-weight:600;white-space:nowrap}
.mfe-admin .rta-close{display:inline-flex;align-items:center;justify-content:center;width:30px;height:30px;border:1px solid transparent;border-radius:6px;background:transparent;color:#52677c;font-size:22px;line-height:1;cursor:pointer;padding:0}
.mfe-admin .rta-close:hover:not(:disabled){background:#f0f4f7;color:var(--wb-navy,#1a3a5c)}
.mfe-admin .rta-close:disabled{opacity:.55;cursor:not-allowed}
.mfe-admin .rta-mobile-legend{display:none}
.mfe-admin .rta-status-body{padding:24px 20px}
.mfe-admin .rta-status-msg{margin:0;color:#52677c}
.mfe-admin .rta-banner-error{padding:10px 20px 0;flex-shrink:0}
.mfe-admin .rta-toolbar{display:flex;align-items:center;gap:10px;padding:8px 20px;border-bottom:1px solid #e1e8ee;background:#fff;flex-shrink:0}
.mfe-admin .rta-search-wrap{position:relative;flex:1 1 210px;min-width:170px;display:flex;align-items:center}
.mfe-admin .rta-search-icon{position:absolute;left:10px;color:#52677c;pointer-events:none;display:inline-flex;align-items:center}
.mfe-admin .rta-dialog .rta-search-input{width:100%;height:32px;min-height:32px;padding:4px 28px 4px 30px;border:1px solid #c4d1df;border-radius:5px;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:12px}
.mfe-admin .rta-search-input::placeholder{color:#52677c}
.mfe-admin .rta-search-clear{position:absolute;right:4px;width:24px;height:24px;border:0;border-radius:4px;background:transparent;color:#52677c;font-size:16px;line-height:1;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;padding:0}
.mfe-admin .rta-search-clear:hover{background:#f0f4f7;color:var(--wb-navy,#1a3a5c)}
.mfe-admin .rta-filters{display:flex;align-items:center;gap:5px;flex-shrink:0}
.mfe-admin .rta-filter-pill{display:inline-flex;align-items:center;gap:5px;height:30px;padding:0 9px;border:1px solid #d1dee7;border-radius:999px;background:#fff;color:#52677c;font-size:11px;font-weight:600;cursor:pointer;white-space:nowrap;font-variant-numeric:tabular-nums;transition:background-color .12s ease,border-color .12s ease,color .12s ease}
.mfe-admin .rta-filter-pill:hover{background:#f5f8fb;color:var(--wb-navy,#1a3a5c);border-color:#c4d1df}
.mfe-admin .rta-filter-pill[aria-pressed=true]{background:var(--wb-navy,#1a3a5c);border-color:var(--wb-navy,#1a3a5c);color:#fff}
.mfe-admin .rta-filter-pill[data-filter=modified].has-dirty:not([aria-pressed=true]){border-color:var(--wb-teal,#087c7c);color:#096d69;background:#eef6f6}
.mfe-admin .rta-filter-pill[data-filter=unknown]:not([aria-pressed=true]){border-color:#d9b664;color:#7a5306;background:#fff9eb}
.mfe-admin .rta-filter-dot{width:6px;height:6px;border-radius:50%;background:currentColor;flex-shrink:0}
.mfe-admin .rta-dialog .rta-sort-select{width:auto;height:32px;min-height:32px;padding:4px 8px;border:1px solid #c4d1df;border-radius:5px;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:12px;font-weight:500;flex-shrink:0;cursor:pointer}
.mfe-admin .rta-subbar{display:flex;align-items:center;justify-content:space-between;gap:12px;min-height:40px;padding:5px 20px;border-bottom:1px solid #e1e8ee;background:#f5f8fb;flex-shrink:0;font-size:12px}
.mfe-admin .rta-subbar.is-bulk{background:#eef6f6;border-bottom-color:#a8c9cc}
.mfe-admin .rta-subbar-left{display:flex;align-items:center;gap:10px;min-width:0}
.mfe-admin .rta-dialog .rta-master-check-label{display:inline-flex;flex-direction:row;align-items:center;gap:8px;margin:0;cursor:pointer;font-weight:600;color:var(--wb-navy,#1a3a5c);font-size:12px;user-select:none}
.mfe-admin .rta-dialog .rta-checkbox{width:15px;height:15px;min-height:0;padding:0;border:0;margin:0;accent-color:var(--wb-teal,#087c7c);cursor:pointer;flex-shrink:0}
.mfe-admin .rta-showing-text{color:#52677c;font-size:11px;font-weight:600;font-variant-numeric:tabular-nums}
.mfe-admin .rta-subbar-right-idle{display:flex;align-items:center;gap:14px;flex-shrink:0}
.mfe-admin .rta-group-controls{display:inline-flex;align-items:center;gap:5px;flex-shrink:0}
.mfe-admin .rta-subbar-btn{height:24px;padding:0 8px;border:1px solid #d1dee7;border-radius:4px;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:11px;font-weight:600;cursor:pointer;white-space:nowrap;transition:background-color .1s ease,border-color .1s ease}
.mfe-admin .rta-subbar-btn:hover:not(:disabled){background:#eef3f7;border-color:#c4d1df}
.mfe-admin .rta-subbar-btn:disabled{opacity:.5;cursor:not-allowed}
.mfe-admin .rta-subbar-col-label{color:#52677c;font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.04em;padding-right:44px;flex-shrink:0}
.mfe-admin .rta-bulk-clear{border:0;background:transparent;padding:2px 4px;color:#096d69;font-size:12px;font-weight:600;cursor:pointer;text-decoration:underline}
.mfe-admin .rta-bulk-actions{display:flex;align-items:center;gap:6px;flex-wrap:wrap;justify-content:flex-end}
.mfe-admin .rta-bulk-prefix{font-size:11px;font-weight:600;color:#52677c;margin-right:2px}
.mfe-admin .rta-bulk-btn{height:26px;padding:0 10px;border-radius:5px;border:1px solid #c4d1df;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:11px;font-weight:600;cursor:pointer;white-space:nowrap}
.mfe-admin .rta-bulk-btn:hover:not(:disabled){background:#f0f4f7;border-color:#93acc4}
.mfe-admin .rta-bulk-btn--read{border-color:var(--wb-teal,#087c7c);background:#e1f1ef;color:#096d69}
.mfe-admin .rta-bulk-btn--read:hover:not(:disabled){background:#cfe8e5}
.mfe-admin .rta-bulk-btn--write{border-color:var(--wb-navy,#1a3a5c);background:var(--wb-navy,#1a3a5c);color:#fff}
.mfe-admin .rta-bulk-btn--write:hover:not(:disabled){background:#132c47}
.mfe-admin .rta-list-scroll{flex:1 1 auto;min-height:0;overflow-y:auto;overflow-x:hidden;overscroll-behavior:contain;scrollbar-gutter:stable;background:#fff}
.mfe-admin .rta-undo-strip{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:7px 20px;background:#eef6f6;border-bottom:1px solid #a8c9cc;color:var(--wb-navy,#1a3a5c);font-size:12px;position:sticky;top:0;z-index:3}
.mfe-admin .rta-undo-actions{display:flex;align-items:center;gap:8px;flex-shrink:0}
.mfe-admin .rta-undo-btn{padding:3px 9px;border:1px solid var(--wb-teal,#087c7c);border-radius:4px;background:#fff;color:#096d69;font-size:11px;font-weight:700;cursor:pointer}
.mfe-admin .rta-undo-btn:hover:not(:disabled){background:#e1f1ef}
.mfe-admin .rta-undo-dismiss{border:0;background:transparent;color:#52677c;font-size:16px;line-height:1;cursor:pointer;padding:2px 4px}
.mfe-admin .rta-group-toggle{width:100%;display:flex;align-items:center;justify-content:space-between;gap:10px;padding:7px 20px;border:0;border-bottom:1px solid #e1e8ee;background:#f5f8fb;color:#52677c;font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.04em;text-align:left;cursor:pointer;transition:background-color .1s ease,color .1s ease}
.mfe-admin .rta-group-toggle:hover{background:#eaf0f5;color:var(--wb-navy,#1a3a5c)}
.mfe-admin .rta-group-toggle:focus-visible{outline:2px solid var(--wb-teal,#087c7c);outline-offset:-2px}
.mfe-admin .rta-group-toggle--unknown{background:#fff9eb;color:#7a5306;border-bottom-color:#ebd6a0;box-shadow:inset 3px 0 0 #b78517}
.mfe-admin .rta-group-toggle--unknown:hover{background:#faeccb;color:#7a5306}
.mfe-admin .rta-group-toggle-main{display:inline-flex;align-items:center;gap:8px;min-width:0}
.mfe-admin .rta-group-toggle-label{overflow-wrap:anywhere}
.mfe-admin .rta-chevron{width:12px;height:12px;flex-shrink:0;transition:transform .14s ease;transform:rotate(0deg)}
.mfe-admin .rta-group-toggle[aria-expanded=true] .rta-chevron{transform:rotate(90deg)}
.mfe-admin .rta-group-edited{padding:1px 7px;border-radius:999px;background:#e1f1ef;border:1px solid #a8c9cc;color:#096d69;font-size:10px;font-weight:700;text-transform:none;letter-spacing:0;white-space:nowrap;flex-shrink:0}
.mfe-admin .rta-group-toggle--unknown .rta-group-edited{background:#fff0cc;border-color:#d9b664;color:#7a5306}
.mfe-admin .rta-list{list-style:none;margin:0;padding:0}
.mfe-admin .rta-row{display:grid;grid-template-columns:28px minmax(0,1fr) 252px 32px;align-items:center;gap:12px;min-height:44px;padding:6px 20px;border-bottom:1px solid #e5edf3;background:#fff;transition:background-color .1s ease}
.mfe-admin .rta-row.is-readonly{grid-template-columns:minmax(0,1fr) 252px}
.mfe-admin .rta-row:hover{background:#f8fbfd}
.mfe-admin .rta-row.is-dirty-add{background:#eef6f6;box-shadow:inset 3px 0 0 var(--wb-teal,#087c7c)}
.mfe-admin .rta-row.is-dirty-add:hover{background:#e6f2f1}
.mfe-admin .rta-row.is-dirty-revoke{background:#fff9eb;box-shadow:inset 3px 0 0 #b78517}
.mfe-admin .rta-row.is-dirty-revoke:hover{background:#fdf3dc}
.mfe-admin .rta-row.is-unknown:not(.is-dirty-add):not(.is-dirty-revoke){background:#fffcf4;box-shadow:inset 3px 0 0 #b78517}
.mfe-admin .rta-row-check{display:flex;align-items:center;justify-content:center}
.mfe-admin .rta-row-info{min-width:0;display:flex;flex-wrap:wrap;align-items:baseline;gap:4px 8px}
.mfe-admin .rta-row-name{font-size:13px;font-weight:600;color:var(--wb-navy,#1a3a5c);overflow-wrap:anywhere;line-height:1.35}
.mfe-admin .rta-row-code{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,"Liberation Mono",monospace;font-size:11px;color:#52677c;background:#f0f4f7;border:1px solid #dce5ed;border-radius:4px;padding:1px 6px;overflow-wrap:anywhere}
.mfe-admin .rta-badge-delta{display:inline-flex;align-items:center;padding:1px 7px;border-radius:4px;font-size:11px;font-weight:700;white-space:nowrap}
.mfe-admin .rta-badge-delta--up{background:#e5f5ed;color:#087353}
.mfe-admin .rta-badge-delta--down{background:#fff0cc;color:#7a5306}
.mfe-admin .rta-badge-unknown{display:inline-flex;align-items:center;padding:1px 7px;border-radius:4px;font-size:11px;font-weight:700;background:#fff0cc;color:#7a5306;white-space:nowrap}
.mfe-admin .rta-seg{border:1px solid #d1dee7;margin:0;padding:2px;display:grid;grid-template-columns:64px 66px 1fr;gap:2px;background:#f0f4f7;border-radius:6px;width:252px;flex-shrink:0}
.mfe-admin .rta-dialog .rta-seg-opt{position:relative;display:flex;flex-direction:row;gap:0;margin:0;cursor:pointer}
.mfe-admin .rta-dialog .rta-seg-opt.is-disabled{cursor:not-allowed}
.mfe-admin .rta-dialog .rta-seg-opt input{min-height:0;padding:0;border:0}
.mfe-admin .rta-seg-text{width:100%;min-height:28px;display:inline-flex;align-items:center;justify-content:center;padding:3px 6px;border-radius:4px;border:1px solid transparent;font-size:11px;font-weight:600;color:#52677c;user-select:none;white-space:nowrap;transition:background-color .1s ease,color .1s ease,border-color .1s ease}
.mfe-admin .rta-seg-opt:not(.is-disabled):hover .rta-seg-text{background:#e4edf3;color:var(--wb-navy,#1a3a5c)}
.mfe-admin .rta-seg-opt input:checked+.rta-seg-text[data-level=NONE]{background:#fff;border-color:#c4d1df;color:var(--wb-navy,#1a3a5c);font-weight:700;box-shadow:0 1px 2px #1a3a5c14}
.mfe-admin .rta-seg-opt input:checked+.rta-seg-text[data-level=READ]{background:#e1f1ef;border-color:var(--wb-teal,#087c7c);color:#096d69;font-weight:700}
.mfe-admin .rta-seg-opt input:checked+.rta-seg-text[data-level=WRITE]{background:var(--wb-navy,#1a3a5c);border-color:var(--wb-navy,#1a3a5c);color:#fff;font-weight:700}
.mfe-admin .rta-seg-opt input:disabled+.rta-seg-text{color:#52677c}
.mfe-admin .rta-seg-opt.is-unavailable .rta-seg-text{text-decoration:line-through;background:transparent;border-color:transparent;color:#52677c}
.mfe-admin .rta-seg-opt input:focus-visible+.rta-seg-text,.mfe-admin .rta-seg-opt:has(input:focus-visible) .rta-seg-text{outline:2px solid var(--wb-teal,#087c7c);outline-offset:1px}
.mfe-admin .rta-revert-slot{width:32px;display:flex;align-items:center;justify-content:center;flex-shrink:0}
.mfe-admin .rta-revert-btn{width:28px;height:28px;border:1px solid #c4d1df;border-radius:5px;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:14px;line-height:1;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;padding:0}
.mfe-admin .rta-revert-btn:hover:not(:disabled){background:#f0f4f7;border-color:var(--wb-teal,#087c7c);color:#096d69}
.mfe-admin .rta-empty-state{padding:40px 20px;text-align:center;color:#52677c}
.mfe-admin .rta-empty-state p{margin:0 0 12px;font-size:13px}
.mfe-admin .rta-audit-strip{flex-shrink:0;background:#f7fafc;border-top:1px solid #d1dee7;padding:8px 20px 9px}
.mfe-admin .rta-inline-error{margin-bottom:6px;padding:7px 10px;border:1px solid #edc4c4;border-radius:5px;background:#fff7f7;color:#a32929;font-size:12px;font-weight:600}
.mfe-admin .rta-audit-meta{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:4px}
.mfe-admin .rta-dialog .rta-audit-label{display:inline-flex;flex-direction:row;align-items:center;gap:6px;margin:0;font-size:12px;font-weight:600;color:var(--wb-navy,#1a3a5c)}
.mfe-admin .rta-req-badge{padding:1px 6px;border-radius:4px;background:#fff7f7;border:1px solid #edc4c4;color:#a32929;font-size:10px;font-weight:700;text-transform:uppercase;letter-spacing:.03em}
.mfe-admin .rta-char-count{font-size:11px;font-weight:600;color:#52677c;font-variant-numeric:tabular-nums}
.mfe-admin .rta-char-count.is-near-limit{color:#7a5306}
.mfe-admin .rta-dialog .rta-audit-textarea{width:100%;height:42px;min-height:36px;padding:6px 10px;border:1px solid #c4d1df;border-radius:5px;background:#fff;color:var(--wb-navy,#1a3a5c);font-size:12px;line-height:1.4;resize:none;display:block}
.mfe-admin .rta-audit-textarea::placeholder{color:#52677c}
.mfe-admin .rta-dialog .rta-audit-textarea[aria-invalid=true]{border-color:#a32929;background:#fff7f7}
.mfe-admin .rta-dialog .rta-footer{display:flex;align-items:center;justify-content:space-between;gap:12px;min-height:54px;padding:9px 20px;border-top:1px solid #e1e8ee;background:#fff;flex-shrink:0}
.mfe-admin .rta-footer-default{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%}
.mfe-admin .rta-footer-left{display:flex;align-items:center;gap:10px;min-width:0;flex-wrap:wrap}
.mfe-admin .rta-footer-right{display:flex;align-items:center;gap:8px;flex-shrink:0}
.mfe-admin .rta-dialog .admin-button{gap:6px;padding:7px 13px;min-height:34px;font-size:12px;font-weight:600}
.mfe-admin .rta-clean-status{font-size:12px;color:#52677c}
.mfe-admin .rta-dirty-summary{display:inline-flex;align-items:center;gap:6px;padding:4px 9px;border:1px solid var(--wb-teal,#087c7c);border-radius:5px;background:#eef6f6;color:#096d69;font-size:12px;font-weight:700;cursor:pointer}
.mfe-admin .rta-dirty-summary:hover{background:#e1f1ef}
.mfe-admin .rta-dirty-breakdown{font-weight:500;color:var(--wb-navy,#1a3a5c);font-size:11px}
.mfe-admin .rta-reset-btn{border:0;background:transparent;padding:4px 6px;color:var(--wb-navy,#1a3a5c);font-size:12px;font-weight:600;cursor:pointer;text-decoration:underline}
.mfe-admin .rta-reset-btn:hover:not(:disabled){color:#096d69}
.mfe-admin .rta-discard-bar{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%}
.mfe-admin .rta-discard-msg{font-size:12px;font-weight:700;color:#a32929}
.mfe-admin .rta-danger{color:#fff;background:#ad433c;border-color:#ad433c}
.mfe-admin .rta-danger:hover:not(:disabled){background:#92352f;border-color:#92352f;filter:none}
@media(max-width:1000px){.mfe-admin .rta-toolbar{flex-wrap:wrap;gap:8px}.mfe-admin .rta-filters{order:3;width:100%;overflow-x:auto;padding-bottom:2px}}
@media(max-width:640px){.mfe-admin dialog.rta-dialog{width:100vw;min-width:0;max-width:100vw;height:100dvh;min-height:0;max-height:100dvh;margin:0;border:0;border-radius:0;box-shadow:none}.mfe-admin .rta-dialog .rta-header{padding:10px 14px 9px}.mfe-admin .rta-header h2{font-size:15px}.mfe-admin .rta-legend:not(.rta-legend--readonly),.mfe-admin .rta-grant-summary{display:none}.mfe-admin .rta-mobile-legend{display:block;margin-top:4px;font-size:11px;color:#52677c}.mfe-admin .rta-mobile-legend summary{cursor:pointer;color:#096d69;font-weight:600;list-style:none}.mfe-admin .rta-mobile-legend summary::-webkit-details-marker{display:none}.mfe-admin .rta-mobile-legend p{margin:4px 0 0;line-height:1.35}.mfe-admin .rta-toolbar{flex-wrap:wrap;gap:7px;padding:8px 14px}.mfe-admin .rta-search-wrap{flex:1 1 0;min-width:0}.mfe-admin .rta-dialog .rta-sort-select{max-width:156px}.mfe-admin .rta-filters{order:3;width:100%;overflow-x:auto;padding-bottom:2px;scrollbar-width:none}.mfe-admin .rta-filters::-webkit-scrollbar{display:none}.mfe-admin .rta-subbar{flex-wrap:wrap;padding:6px 14px;gap:6px;min-height:36px}.mfe-admin .rta-subbar-col-label{display:none}.mfe-admin .rta-subbar-right-idle{gap:6px}.mfe-admin .rta-bulk-actions{width:100%;justify-content:flex-start}.mfe-admin .rta-undo-strip{padding:7px 14px;flex-wrap:wrap}.mfe-admin .rta-group-toggle{padding:8px 14px}.mfe-admin .rta-row{grid-template-columns:24px minmax(0,1fr) 30px;grid-template-areas:"check info revert" "seg seg seg";gap:8px;padding:10px 14px}.mfe-admin .rta-row.is-readonly{grid-template-columns:minmax(0,1fr);grid-template-areas:"info" "seg"}.mfe-admin .rta-row-check{grid-area:check;align-self:start;padding-top:2px}.mfe-admin .rta-row-info{grid-area:info}.mfe-admin .rta-revert-slot{grid-area:revert;align-self:start;width:30px}.mfe-admin .rta-seg{grid-area:seg;width:100%;grid-template-columns:1fr 1fr 1.35fr}.mfe-admin .rta-seg-text{min-height:36px;font-size:12px}.mfe-admin .rta-audit-strip{padding:7px 14px 8px}.mfe-admin .rta-dialog .rta-audit-textarea{height:36px;transition:height .14s ease}.mfe-admin .rta-dialog .rta-audit-textarea:focus{height:68px}.mfe-admin .rta-dialog .rta-footer{padding:8px 14px;gap:8px}.mfe-admin .rta-dirty-breakdown{display:none}.mfe-admin .rta-footer-right .admin-button{padding:7px 10px}.mfe-admin .rta-discard-bar{flex-wrap:wrap;gap:8px}}
@media(prefers-reduced-motion:reduce){.mfe-admin .rta-dialog *,.mfe-admin .rta-dialog *::before,.mfe-admin .rta-dialog *::after{transition:none!important;animation:none!important}}
`;
