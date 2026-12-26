import React, { useState } from "react";

const areas = [["AML", "AML/CFT"], ["TAX", "Tax"]];

export default function CdbRiskTagFilter({ tags, selected, onChange, loading }) {
  const [search, setSearch] = useState("");
  const query = search.trim().toLowerCase();
  const visible = tags?.filter(tag =>
    tag.label.toLowerCase().includes(query) || tag.code?.toLowerCase().includes(query)
  ) ?? [];

  function toggle(tag, checked) {
    onChange(checked ? [...selected, tag.id] : selected.filter(id => id !== tag.id));
  }

  return <div className="cdb-tag-filter">
    <details>
      <summary>Risk tags{selected.length > 0 && ` (${selected.length} selected)`}</summary>
      <div className="cdb-tag-picker">
        <div className="cdb-tag-toolbar">
          <label className="cdb-field">Search risk tags
            <input type="search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Name or code" disabled={!tags}/>
          </label>
          {selected.length > 0 && <button type="button" onClick={() => {setSearch(""); onChange([]);}}>Clear risk tags</button>}
        </div>
        <p className="cdb-field-hint">Match any selected tag within each area. If you select tags in both areas, both must match.</p>
        {!tags ? <p className="cdb-field-hint" role="status">{loading ? "Loading risk tags…" : "Risk tags are unavailable."}</p>
          : !visible.length ? <p className="cdb-field-hint" role="status">{query ? "No risk tags match this search." : "No active risk tags for this account type."}</p>
          : <div className="cdb-two-columns cdb-tag-options">
            {areas.map(([area, label]) => {
              const options = visible.filter(tag => tag.area === area);
              return options.length > 0 && <fieldset key={area}>
                <legend>{label}</legend>
                {options.map(tag => <label key={tag.id}>
                  <input type="checkbox" checked={selected.includes(tag.id)} onChange={event => toggle(tag, event.target.checked)}/>
                  <span>{tag.label}{tag.code && <small>{tag.code}</small>}</span>
                </label>)}
              </fieldset>;
            })}
          </div>}
      </div>
    </details>
    {selected.length > 0 && <ul className="cdb-tag-chips" aria-label="Selected risk tags">
      {tags?.filter(tag => selected.includes(tag.id)).map(tag => <li key={tag.id}>
        <button type="button" aria-label={`Remove ${tag.label}${tag.code ? ` (${tag.code})` : ""} risk tag`}
          onClick={() => toggle(tag, false)}>{tag.label}{tag.code && ` · ${tag.code}`} <span aria-hidden="true">×</span></button>
      </li>)}
    </ul>}
  </div>;
}

export function CdbRiskTagMatches({ matches, area }) {
  const tags = matches?.filter(tag => tag.area === area) ?? [];
  if (!tags.length) return null;
  return <ul className="cdb-tag-matches" aria-label="Matching risk tags">
    {tags.map(tag => <li key={`${tag.id}:${tag.subjectKind}:${tag.subjectId}`}>
      <strong>{tag.label}{tag.code && ` · ${tag.code}`}</strong>
      <small>{tag.subjectRole}{tag.subjectName && ` · ${tag.subjectName}`}</small>
    </li>)}
  </ul>;
}
