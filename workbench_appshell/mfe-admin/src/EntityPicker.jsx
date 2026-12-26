import { useEffect, useId, useRef, useState } from "react";
import { apiError, label, privilegedRoles } from "./rbac";

// One remote picker for roles, users and groups. Search belongs to the opened menu.
export default function EntityPicker({ apiClient, type, value, onChange, localOnly, title, root, selectedLabel, multiple = false }) {
  const id = useId();
  const container = useRef(null);
  const trigger = useRef(null);
  const searchInput = useRef(null);
  const [open, setOpen] = useState(false);
  const [search, setSearch] = useState("");
  const [retry, setRetry] = useState(0);
  const [active, setActive] = useState(-1);
  const [names, setNames] = useState({});
  const [state, setState] = useState({ items: [], loading: true, error: "" });
  const values = multiple ? value : value ? [value] : [];
  const disabled = item => item.is_active === false || Boolean(item.directory_deleted_at)
    || type === "roles" && !root && privilegedRoles.has(item.code)
    || multiple && values.length >= 100 && !values.includes(item.id);
  const itemLabel = item => `${label(item)}${item.user_principal_name ? ` · ${item.user_principal_name}` : ""}`;
  const nameFor = selectedId => names[selectedId] || selectedLabel || `Selected ${title.toLowerCase()}`;
  const caption = values.length > 1 ? `${values.length} selected` : values.length ? nameFor(values[0]) : `Choose ${title.toLowerCase()}…`;

  useEffect(() => {
    if (!open) return undefined;
    searchInput.current?.focus();
    const outside = event => { if (!event.composedPath().includes(container.current)) setOpen(false); };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, [open]);
  useEffect(() => {
    if (!open) return undefined;
    const controller = new AbortController();
    setState({ items: [], loading: true, error: "" });
    setActive(-1);
    const timer = setTimeout(() => {
      apiClient.get(`/rbac/${type}`, { params: { search, size: 50, source: localOnly ? "LOCAL" : undefined }, signal: controller.signal })
        .then(({ data }) => {
          if (controller.signal.aborted) return;
          setState({ items: data.items, loading: false, error: "" });
          setNames(old => ({ ...old, ...Object.fromEntries(data.items.map(item => [item.id, itemLabel(item)])) }));
        })
        .catch(error => { if (!controller.signal.aborted) setState({ items: [], loading: false, error: apiError(error) }); });
    }, 250);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [apiClient, type, search, localOnly, open, retry]);
  useEffect(() => {
    if (active >= 0) container.current?.querySelector(`[data-option-index="${active}"]`)?.scrollIntoView({ block: "nearest" });
  }, [active]);
  function close() { setOpen(false); trigger.current?.focus(); }
  function choose(item) {
    if (disabled(item)) return;
    setNames(old => ({ ...old, [item.id]: itemLabel(item) }));
    if (multiple) onChange(values.includes(item.id) ? values.filter(id => id !== item.id) : [...values, item.id]);
    else { onChange(item.id); close(); }
  }
  function keyDown(event) {
    if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(); }
    else if (["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key) && (event.key.startsWith("Arrow") || event.altKey)) {
      event.preventDefault();
      const available = state.items.map((item, index) => disabled(item) ? -1 : index).filter(index => index >= 0);
      if (!available.length) return;
      const position = available.indexOf(active);
      const next = event.key === "Home" ? 0 : event.key === "End" ? available.length - 1 : (position + (event.key === "ArrowDown" ? 1 : position < 0 ? 0 : -1) + available.length) % available.length;
      setActive(available[next]);
    } else if (event.key === "Enter") {
      // Enter in search never submits the surrounding maintenance form.
      event.preventDefault();
      if (active >= 0 && state.items[active]) choose(state.items[active]);
    }
  }
  return <div className="rbac-picker" ref={container} onBlur={event => {
    if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpen(false);
  }}>
    <span className="rbac-picker-label" id={`${id}-label`}>{title}</span>
    <button ref={trigger} className="rbac-picker-trigger" type="button" aria-labelledby={`${id}-label ${id}-value`}
      aria-haspopup="dialog" aria-expanded={open} aria-controls={open ? `${id}-popup` : undefined}
      onClick={() => { setSearch(""); setOpen(!open); }} onKeyDown={event => {
        if (["ArrowDown", "ArrowUp"].includes(event.key)) { event.preventDefault(); setSearch(""); setOpen(true); }
      }}><span id={`${id}-value`} title={caption}>{caption}</span><span aria-hidden="true">⌄</span></button>
    {open && <div className="rbac-picker-popup" id={`${id}-popup`} role="dialog" aria-label={`Choose ${title.toLowerCase()}`} onKeyDown={event => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(); }
    }}>
      <input ref={searchInput} role="combobox" type="search" aria-label={`Search ${title.toLowerCase()}`} aria-autocomplete="list"
        aria-expanded="true" aria-controls={`${id}-options`} aria-activedescendant={active >= 0 ? `${id}-option-${active}` : undefined}
        maxLength={100} placeholder="Search by name or code…" value={search} onChange={event => setSearch(event.target.value)} onKeyDown={keyDown} />
      <div id={`${id}-options`} role="listbox" aria-label={`${title} matches`} aria-multiselectable={multiple || undefined} aria-busy={state.loading} className="rbac-picker-options">
        {!state.loading && !state.error && state.items.map((item, index) => <div key={item.id} id={`${id}-option-${index}`} role="option"
          aria-selected={values.includes(item.id)} aria-disabled={disabled(item)} data-option-index={index}
          className={index === active ? "rbac-picker-option rbac-picker-option--active" : "rbac-picker-option"}
          onMouseDown={event => event.preventDefault()} onClick={() => choose(item)}>
          <span>{multiple && <span className="rbac-picker-tick" aria-hidden="true">{values.includes(item.id) ? "☑" : "☐"}</span>}{label(item)}</span>{item.user_principal_name && <small>{item.user_principal_name}</small>}
          {disabled(item) && <small>Unavailable{type === "roles" && privilegedRoles.has(item.code) ? " · superadmin only" : ""}</small>}
        </div>)}
      </div>
      {state.loading ? <p role="status">Searching…</p> : state.error ? <div className="rbac-picker-error" role="alert">{state.error}<button type="button" className="rbac-link" onClick={() => setRetry(n => n + 1)}>Retry search</button></div>
        : <p role="status">{state.items.length ? `${state.items.length} matches. Type to refine your search.` : "No matches. Try another search."}</p>}
      {multiple && <div className="rbac-picker-menu-footer"><small>{values.length} selected · up to 100</small><button className="rbac-link" type="button" onClick={close}>Done</button></div>}
    </div>}
    {multiple && values.length > 0 && <ul className="rbac-picker-selections" aria-label={`Selected ${title.toLowerCase()}`}>
      {values.map(selectedId => <li key={selectedId}><span title={nameFor(selectedId)}>{nameFor(selectedId)}</span><button type="button" aria-label={`Remove ${nameFor(selectedId)}`} onClick={() => onChange(values.filter(id => id !== selectedId))}>×</button></li>)}
    </ul>}
  </div>;
}
