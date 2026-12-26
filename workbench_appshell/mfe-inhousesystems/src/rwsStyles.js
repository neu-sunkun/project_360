export const styles = `
  .rws-root { container-type: inline-size; color: var(--wb-n800, #2d2d2d); font: 13px var(--wb-font, Inter, Arial, sans-serif); }
  .rws-header { overflow: hidden; border-radius: 9px; background: var(--wb-navy, #1a3a5c); color: #fff; }
  .rws-header-top { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; padding: 17px 20px 12px; }
  .rws-eyebrow { margin: 0 0 5px; color: #a8ddd1; font-size: 11px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase; }
  .rws-header h2 { margin: 0; color: #fff; font-size: 20px; line-height: 1.25; }
  .rws-status { padding: 5px 10px; border: 1px solid #7db8b1; border-radius: 999px; color: #e5fbf5; font-size: 11px; white-space: nowrap; }
  .rws-nav { display: flex; flex-wrap: wrap; padding: 0 10px; border-bottom: 3px solid var(--wb-teal, #0d6e56); }
  .rws-nav button { padding: 10px 11px; border: 0; border-bottom: 3px solid transparent; margin-bottom: -3px; background: transparent; color: #dbe8f1; font: inherit; font-size: 12px; cursor: pointer; }
  .rws-nav button:hover, .rws-nav .rws-nav-active { color: #fff; background: rgba(255,255,255,.11); }
  .rws-nav .rws-nav-active { border-bottom-color: #56c9ae; font-weight: 700; }
  .rws-notice { margin: 16px 0; padding: 11px 14px; border: 1px solid #efd9aa; border-radius: 7px; background: var(--wb-amber-50, #fff8e6); color: #765700; line-height: 1.5; }
  .rws-panel { padding: 20px; border: 1px solid #d7e0e8; border-radius: 9px; background: #fff; }
  .rws-panel h3 { margin: 0 0 20px; color: var(--wb-navy, #1a3a5c); font-size: 17px; }
  .rws-help { margin: -8px 0 20px; color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .rws-form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 24px; max-width: 1050px; margin-bottom: 18px; }
  .rws-field-stack { display: grid; align-content: start; gap: 12px; min-width: 0; }
  .rws-field, .rws-checkbox { display: grid; grid-template-columns: 160px minmax(0, 1fr); gap: 12px; align-items: center; font-weight: 650; min-height: 36px; }
  .rws-field input, .rws-field textarea { width: 100%; min-width: 0; min-height: 34px; padding: 6px 9px; border: 1px solid #bfcbd6; border-radius: 5px; color: inherit; background: #fff; font: inherit; font-weight: 400; }
  .rws-field input:read-only, .rws-field input:disabled { background: #f5f7f8; }
  .rws-field textarea { resize: vertical; }
  .rws-checkbox input[type=checkbox] { width: 16px; height: 16px; min-height: 0; padding: 0; margin: 0; accent-color: var(--wb-teal, #0d6e56); cursor: pointer; }
  .rws-date-help { margin: 6px 0 12px 172px; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.5; }
  .rws-remarks { max-width: 1050px; align-items: start; }
  .rws-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-top: 25px; padding-top: 17px; border-top: 1px solid #e8edf1; }
  .rws-actions span { color: var(--wb-n600, #5c5c5c); font-size: 12px; }
  .rws-list-heading { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; margin-bottom: 20px; }
  .rws-list-heading h3 { margin-bottom: 4px; }
  .rws-list-heading p { margin: 0; color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .rws-list-heading .ihs-count { flex: none; line-height: 1.5; white-space: nowrap; }
  .rws-table-scroll { max-width: 100%; overflow: auto; }
  .rws-table-scroll table { width: 100%; border-collapse: collapse; }
  .rws-table-scroll th { padding: 10px; border-bottom: 1px solid #dbe4ee; background: #f8fafc; color: var(--wb-n600, #5c5c5c); font-size: 12px; text-align: left; white-space: nowrap; }
  .rws-table-scroll td { padding: 10px; border-bottom: 1px solid #eef2f6; max-width: 320px; overflow-wrap: anywhere; }
  .rws-table-scroll tbody tr:hover { background: #f3f8fa; }
  .rws-table-scroll .rws-expanded-cell { padding: 14px; background: #f8fafc; }
  .rws-record-detail { display: flex; flex-wrap: wrap; align-items: flex-start; gap: 20px 28px; }
  .rws-record-detail dl { display: grid; grid-template-columns: repeat(4, minmax(140px, 1fr)); flex: 1 1 600px; gap: 16px 24px; margin: 0; min-width: 0; }
  .rws-record-detail dt, .rws-record-operations > strong { display: block; margin-bottom: 6px; color: var(--wb-navy, #1a3a5c); font-size: 12px; font-weight: 650; }
  .rws-record-detail dd { margin: 0; color: var(--wb-n600, #5c5c5c); line-height: 1.5; overflow-wrap: anywhere; white-space: pre-wrap; }
  .rws-record-detail dl > div:last-child { grid-column: 1 / -1; }
  .rws-record-operations > div { display: flex; flex-wrap: wrap; gap: 8px; }
  .rws-delete-link { color: var(--wb-red, #c0392b); }
  @media (max-width: 800px) { .rws-record-detail dl { grid-template-columns: repeat(2, minmax(140px, 1fr)); } }
  .rws-field select { width: 100%; min-width: 0; min-height: 34px; padding: 6px 9px; border: 1px solid #bfcbd6; border-radius: 5px; color: inherit; background: #fff; font: inherit; font-weight: 400; }
  .rws-field select:disabled, .rws-field textarea:disabled { background: #f5f7f8; color: #77818b; }
  .rws-picker { max-width: 1050px; margin-bottom: 22px; padding-bottom: 18px; border-bottom: 1px solid #e8edf1; }
  .rws-picker .rws-field { max-width: 650px; }
  .rws-picker-help { margin: 8px 0 10px 172px; color: var(--wb-n600, #5c5c5c); font-size: 12px; line-height: 1.5; }
  .rws-suggestions { margin-left: 172px; padding: 8px; border: 1px solid #d7e0e8; border-radius: 6px; background: #f8fafc; }
  .rws-suggestions [role=listbox] { display: grid; gap: 6px; max-height: 260px; overflow: auto; }
  .rws-suggestions button { display: grid; gap: 4px; padding: 9px 10px; border: 1px solid #d7e0e8; border-radius: 5px; background: #fff; color: var(--wb-navy, #1a3a5c); font: inherit; text-align: left; cursor: pointer; }
  .rws-suggestions button:hover, .rws-suggestions .rws-option-active { border-color: var(--wb-teal, #0d6e56); background: #edf7f3; }
  .rws-suggestions small, .rws-suggestions p { color: var(--wb-n600, #5c5c5c); }
  .rws-selected, .rws-success { color: var(--wb-teal, #0d6e56); line-height: 1.5; }
  .rws-error { color: var(--wb-red, #c0392b); line-height: 1.5; }
  .rws-root .ihs-primary.rws-danger { background: var(--wb-red, #c0392b); border-color: var(--wb-red, #c0392b); }
  .rws-root .ihs-primary.rws-danger:hover:not(:disabled) { background: var(--wb-red-700, #9f241a); }
  .rws-delete-confirm { display: flex; align-items: flex-start; gap: 8px; margin-top: 20px; padding: 14px; border: 1px solid #eabbb6; border-radius: 7px; background: #fff5f3; line-height: 1.5; }
  .rws-delete-confirm input { min-height: 0; margin-top: 3px; }
  .rws-link { display: block; border: 0; padding: 4px; background: transparent; color: var(--wb-navy-500, #2563a8); font: inherit; text-decoration: underline; white-space: nowrap; cursor: pointer; }
  .rws-profile-link { color: var(--wb-navy-500, #2563a8); font-weight: 650; text-underline-offset: 3px; }
  .rws-profile-link:hover { color: var(--wb-teal, #0d6e56); }
  .rws-profile-link:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 3px; }
  .rws-profile-context { margin: -8px 0 20px; color: var(--wb-n600, #5c5c5c); }
  .rws-search-form { display: grid; grid-template-columns: minmax(0, 1fr) auto auto; align-items: end; gap: 9px; margin-bottom: 20px; }
  .rws-search-form label { display: grid; gap: 6px; min-width: 0; font-weight: 650; }
  .rws-search-form input { width: 100%; min-width: 0; font-weight: 400; }
  @container (max-width: 480px) {
    .rws-search-form { grid-template-columns: auto auto minmax(0, 1fr); }
    .rws-search-form label { grid-column: 1 / -1; }
  }
  .rws-root select:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 2px; }
  .rws-empty { padding: 32px 16px; text-align: center; color: var(--wb-n600, #5c5c5c); }
  .rws-root textarea:focus-visible, .rws-table-scroll:focus-visible { outline: 2px solid var(--wb-navy-500, #2563a8); outline-offset: 2px; }
  .rws-primary, .rws-secondary { min-height: 36px; padding: 7px 14px; border-radius: 6px; font: inherit; font-weight: 650; cursor: pointer; }
  .rws-primary { border: 1px solid var(--wb-navy, #1a3a5c); background: var(--wb-navy, #1a3a5c); color: #fff; }
  .rws-secondary { border: 1px solid #c8d3df; background: #fff; color: var(--wb-navy, #1a3a5c); }
  .rws-primary:disabled, .rws-secondary:disabled { opacity: .5; cursor: not-allowed; }
  .rws-muted { color: var(--wb-n600, #5c5c5c); line-height: 1.5; }
  .rws-report-fields { padding: 0; margin: 0; border: 0; min-width: 0; }
  .rws-report-fields .rws-field { margin-bottom: 14px; }
  .rws-report-fields small { font-size: 11px; color: var(--wb-n600, #5c5c5c); font-weight: 400; }
  .rws-narrow { max-width: 650px; }
  .rws-report-help { color: var(--wb-n600, #5c5c5c); line-height: 1.6; font-size: 12px; }
  .rws-report-preview { margin-top: 20px; padding-top: 20px; border-top: 1px solid #e8edf1; min-width: 0; }
  .rws-report-preview h4, .rws-report-status h4 { margin: 0 0 8px; color: var(--wb-navy, #1a3a5c); font-size: 15px; }
  .rws-report-preview p, .rws-report-status p { margin: 8px 0; line-height: 1.5; color: var(--wb-n600, #5c5c5c); }
  .rws-report-preview-scroll { max-height: 420px; overflow: auto; }
  .rws-report-preview-scroll th { position: sticky; top: 0; z-index: 1; }
  .rws-report-status { margin-top: 20px; padding: 16px; border: 1px solid #d7e0e8; border-radius: 7px; background: #f8fafc; }
  .rws-report-progress { height: 8px; margin-top: 12px; border-radius: 999px; background: #dfe8ed; overflow: hidden; }
  .rws-report-progress span { display: block; height: 100%; background: var(--wb-teal, #0d6e56); transition: width .3s; }
  .rws-report-indeterminate { animation: rws-report-slide 1.5s ease-in-out infinite alternate; }
  .rws-spinner { display: inline-block; width: 12px; height: 12px; margin-right: 6px; border: 2px solid currentColor; border-right-color: transparent; border-radius: 50%; animation: rws-report-spin 1s linear infinite; }
  .rws-indicator-yes { color: var(--wb-teal, #0d6e56); font-weight: 650; }
  .rws-indicator-no { color: var(--wb-red, #c0392b); font-weight: 650; }
  @keyframes rws-report-slide { to { transform: translateX(230%); } }
  @keyframes rws-report-spin { to { transform: rotate(360deg); } }
  @media (prefers-reduced-motion: reduce) { .rws-report-indeterminate, .rws-spinner { animation: none; } }
  @media (max-width: 1000px) { .rws-form-grid { grid-template-columns: 1fr; gap: 12px; } }
  @media (max-width: 540px) { .rws-panel { padding: 16px; } .rws-field, .rws-checkbox { grid-template-columns: 1fr; gap: 6px; } .rws-date-help, .rws-picker-help, .rws-suggestions { margin-left: 0; } }
`;
