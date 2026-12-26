import { useEffect, useState } from "react";
import { NavLink, useLocation } from "react-router-dom";
import { groupModules } from "../../modules/groupModules";
import "./SideBar.css";

const RECENT_KEY = "wb_recent_modules";
const RECENT_MAX = 3;

function readRecent() {
  try {
    return JSON.parse(sessionStorage.getItem(RECENT_KEY) || "[]");
  } catch {
    return [];
  }
}

function pushRecent(entry) {
  const existing = readRecent().filter((r) => r.path !== entry.path);
  const next = [entry, ...existing].slice(0, RECENT_MAX);
  sessionStorage.setItem(RECENT_KEY, JSON.stringify(next));
  return next;
}

/**
 * Vertical sidebar - navy, collapsible, grouped by business domain.
 * Entirely driven by the module registry (GET /api/modules): each group
 * title and item comes straight from backend/src/config/modules.json,
 * so reordering, renaming, or role-gating a module needs no FE changes.
 */
export default function SideBar({ modules }) {
  const [expanded, setExpanded] = useState(true);
  const [recent, setRecent] = useState(readRecent());
  const location = useLocation();

  useEffect(() => {
    const match = modules.find((m) => m.path === location.pathname && m.showInNavigation !== false);
    if (match) setRecent(pushRecent({ path: match.path, label: match.label }));
  }, [location.pathname, modules]);

  const groups = groupModules(modules);
  const visibleRecent = recent.filter((entry) => modules.some((module) =>
    module.path === entry.path && module.showInNavigation !== false));

  return (
    <nav
      className="wb-sidebar"
      style={{ width: expanded ? 240 : 60 }}
    >
      <div className="wb-sidebar__header">
        <button
          className="wb-sidebar__toggle"
          onClick={() => setExpanded((e) => !e)}
          title="Collapse navigation"
        >
          {expanded ? "\u2039" : "\u203A"}
        </button>
        {expanded && <span className="wb-sidebar__brand">WORKBENCH</span>}
      </div>

      <div className="wb-sidebar__scroll">
        {groups.map((grp) => (
          <div className="wb-sidebar__group" key={grp.title || "_top"}>
            {grp.title && expanded && (
              <div className="wb-sidebar__group-title">{grp.title}</div>
            )}
            {grp.items.map((it) => (
              <NavLink
                key={it.key}
                to={it.path}
                title={it.label}
                className={({ isActive }) =>
                  "wb-sidebar__item" + (isActive ? " wb-sidebar__item--active" : "")
                }
              >
                <span className="wb-sidebar__abbr">{it.abbr}</span>
                {expanded && <span className="wb-sidebar__label">{it.label}</span>}
                {expanded && it.count > 0 && (
                  <span className="wb-sidebar__count">{it.count}</span>
                )}
              </NavLink>
            ))}
          </div>
        ))}
      </div>

      {expanded && visibleRecent.length > 0 && (
        <div className="wb-sidebar__recent">
          <div className="wb-sidebar__recent-title">Recent</div>
          {visibleRecent.map((r) => (
            <NavLink key={r.path} to={r.path} className="wb-sidebar__recent-link">
              {r.label}
            </NavLink>
          ))}
        </div>
      )}
    </nav>
  );
}
