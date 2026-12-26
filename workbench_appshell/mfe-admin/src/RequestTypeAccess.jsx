import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { apiError } from "./rbac";

const grantsPath = "/rbac/request-type-access";
const requestTypesPath = "/services/workflow-platform-cases/api/v1/request-types";
const levels = { "": "None", READ: "Read", WRITE: "Read & Write" };
const shortLevels = { "": "None", READ: "Read", WRITE: "R&W" };
const levelRank = { "": 0, READ: 1, WRITE: 2 };
const levelOptions = [
  { value: "", label: "None", levelKey: "NONE" },
  { value: "READ", label: "Read", levelKey: "READ" },
  { value: "WRITE", label: "Read & Write", levelKey: "WRITE" },
];

function getGrantLevel(map, code) {
  return Object.hasOwn(map, code) ? map[code] : "";
}

function captureRowPosition(element) {
  const rowEl = element?.closest?.(".rta-row");
  const sourceList = rowEl?.closest?.("ul.rta-list");
  const sourceListId = sourceList?.id || "";
  const sourceGroupKey = sourceListId.replace(/^rta-group-list-/, "");
  let oldIndex = -1;
  if (sourceList && rowEl) {
    const rows = Array.from(sourceList.children).filter(node => node.classList?.contains("rta-row"));
    oldIndex = rows.indexOf(rowEl);
  }
  return { sourceListId, sourceGroupKey, oldIndex };
}

function findByDataAttr(root, selector, attr, value) {
  if (!root) return null;
  return Array.from(root.querySelectorAll(selector)).find(el => el.dataset?.[attr] === value) || null;
}

export default function RequestTypeAccess({ apiClient, role, onClose, onSaved }) {
  const [access, setAccess] = useState({ loading: true });
  const [catalogue, setCatalogue] = useState({ loading: true });
  const [grants, setGrants] = useState({});
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState("all");
  const [sort, setSort] = useState("granted-first");
  const [collapsedGroups, setCollapsedGroups] = useState(() => new Set());
  const [selectedCodes, setSelectedCodes] = useState(() => new Set());
  const [auditNote, setAuditNote] = useState("");
  const [error, setError] = useState("");
  const [conflict, setConflict] = useState(false);
  const [busy, setBusy] = useState(false);
  const [confirmingDiscard, setConfirmingDiscard] = useState(false);
  const [undoState, setUndoState] = useState(null);
  const [announcement, setAnnouncement] = useState("");

  const submitting = useRef(false);
  const dialogRef = useRef(null);
  const listScrollRef = useRef(null);
  const searchInputRef = useRef(null);
  const masterCheckRef = useRef(null);
  const auditNoteRef = useRef(null);
  const keepEditingRef = useRef(null);
  const expandAllRef = useRef(null);
  const collapseAllRef = useRef(null);
  const undoStripRef = useRef(null);
  const undoBtnRef = useRef(null);
  const preSearchCollapsedRef = useRef(null);
  const undoTimerRef = useRef(null);
  const undoHoverRef = useRef(false);
  const undoFocusWithinRef = useRef(false);
  const pendingPostRenderRef = useRef(null);
  const announceTimerRef = useRef(null);

  function announce(message) {
    if (announceTimerRef.current !== null) {
      clearTimeout(announceTimerRef.current);
    }
    setAnnouncement("");
    announceTimerRef.current = setTimeout(() => {
      announceTimerRef.current = null;
      setAnnouncement(message);
    }, 20);
  }

  function clearUndoTimer() {
    if (undoTimerRef.current !== null) {
      clearTimeout(undoTimerRef.current);
      undoTimerRef.current = null;
    }
  }

  function dismissUndoStrip({ moveFocusIfInside = false } = {}) {
    const strip = undoStripRef.current;
    const active = dialogRef.current?.getRootNode?.().activeElement || document.activeElement;
    const hadFocusInside = Boolean(strip && active && strip.contains(active));
    clearUndoTimer();
    undoHoverRef.current = false;
    undoFocusWithinRef.current = false;
    setUndoState(null);
    if (moveFocusIfInside && hadFocusInside) {
      listScrollRef.current?.focus?.({ preventScroll: true });
    }
  }

  function scheduleUndoDismiss(nextUndoState) {
    clearUndoTimer();
    const target = nextUndoState === undefined ? undoState : nextUndoState;
    if (!target || !access.canManage) return;
    const strip = undoStripRef.current;
    const active = dialogRef.current?.getRootNode?.().activeElement || document.activeElement;
    if (undoHoverRef.current || undoFocusWithinRef.current || (strip && active && strip.contains(active))) {
      return;
    }
    undoTimerRef.current = setTimeout(() => {
      undoTimerRef.current = null;
      const currentStrip = undoStripRef.current;
      const currentActive = dialogRef.current?.getRootNode?.().activeElement || document.activeElement;
      if (!undoHoverRef.current && !undoFocusWithinRef.current && !(currentStrip && currentActive && currentStrip.contains(currentActive))) {
        dismissUndoStrip({ moveFocusIfInside: true });
      }
    }, 3000);
  }

  function showUndoStrip(snapshot, message) {
    const next = { snapshot, message };
    setUndoState(next);
    scheduleUndoDismiss(next);
  }

  useEffect(() => {
    const element = dialogRef.current;
    const prior = element.getRootNode().activeElement || document.activeElement;
    element.showModal();
    return () => {
      clearUndoTimer();
      if (announceTimerRef.current !== null) clearTimeout(announceTimerRef.current);
      element.close();
      prior?.focus?.();
    };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    apiClient.get(grantsPath, { signal }).then(({ data }) => {
      if (signal.aborted) return;
      const item = data.roles.find(entry => entry.code === role.code);
      if (!item) {
        setAccess({ error: "This role is no longer available. Refresh the Roles list." });
        return;
      }
      setGrants(item.grants);
      setAccess({ item, canManage: data.canManage === true });
    }).catch(failure => {
      if (!signal.aborted) setAccess({ error: apiError(failure) });
    });
    apiClient.get(requestTypesPath, { signal }).then(({ data }) => {
      if (!Array.isArray(data)) throw new Error("Invalid request type catalogue");
      if (!signal.aborted) setCatalogue({ types: data });
    }).catch(() => {
      if (!signal.aborted) {
        setCatalogue({ error: "Could not load request types. Close and reopen this form to try again." });
      }
    });
    return () => controller.abort();
  }, [apiClient, role.code]);

  const savedGrants = access.item?.grants || {};
  const types = catalogue.types || [];
  const hasCatalogue = Boolean(catalogue.types);
  const loading = access.loading || catalogue.loading;
  const canInteract = Boolean(access.canManage && hasCatalogue && !conflict && !busy);

  const { unknownItems, knownItems, allItems } = useMemo(() => {
    if (!hasCatalogue) {
      const savedOnly = Object.keys(savedGrants)
        .sort((a, b) => a.localeCompare(b))
        .map(code => {
          const savedLevel = getGrantLevel(savedGrants, code);
          return {
            code,
            name: code,
            displayName: code,
            unknown: false,
            savedLevel,
            availableLevels: savedLevel ? ["", savedLevel] : [""],
          };
        });
      return { unknownItems: [], knownItems: savedOnly, allItems: savedOnly };
    }

    const knownCodeSet = new Set(types.map(type => type.code));
    const unknownCodes = Object.keys(savedGrants)
      .filter(code => !knownCodeSet.has(code))
      .sort((a, b) => a.localeCompare(b));

    const unk = unknownCodes.map(code => {
      const savedLevel = getGrantLevel(savedGrants, code);
      return {
        code,
        name: `Unknown request type (${code})`,
        displayName: code,
        unknown: true,
        savedLevel,
        availableLevels: savedLevel ? ["", savedLevel] : [""],
      };
    });

    const known = types.map(type => ({
      code: type.code,
      name: type.name,
      displayName: type.name,
      unknown: false,
      savedLevel: getGrantLevel(savedGrants, type.code),
      availableLevels: ["", "READ", "WRITE"],
    }));

    return { unknownItems: unk, knownItems: known, allItems: unk.concat(known) };
  }, [types, savedGrants, hasCatalogue]);

  const counts = useMemo(() => {
    let totalGranted = 0;
    let readCount = 0;
    let writeCount = 0;
    let catalogueGrantedCount = 0;
    let catalogueNoneCount = 0;
    let unknownCount = 0;
    let unknownGrantedCount = 0;
    let added = 0;
    let upgraded = 0;
    let downgradedOrRevoked = 0;

    for (const item of allItems) {
      const curr = getGrantLevel(grants, item.code);
      const prev = item.savedLevel;
      if (curr === "READ") { totalGranted += 1; readCount += 1; }
      else if (curr === "WRITE") { totalGranted += 1; writeCount += 1; }

      if (item.unknown) {
        unknownCount += 1;
        if (curr !== "") unknownGrantedCount += 1;
      } else {
        if (curr !== "") catalogueGrantedCount += 1;
        else catalogueNoneCount += 1;
      }

      if (prev !== curr) {
        if (!prev && curr) added += 1;
        else if (levelRank[curr] > levelRank[prev]) upgraded += 1;
        else downgradedOrRevoked += 1;
      }
    }

    return {
      totalGranted,
      readCount,
      writeCount,
      catalogueGrantedCount,
      catalogueNoneCount,
      unknownCount,
      unknownGrantedCount,
      dirtyTotal: added + upgraded + downgradedOrRevoked,
      added,
      upgraded,
      downgradedOrRevoked,
    };
  }, [allItems, grants]);

  const effectiveFilter = !hasCatalogue || (!access.canManage && filter === "modified") || (counts.unknownCount === 0 && filter === "unknown")
    ? "all"
    : filter;
  const effectiveSort = !access.canManage && sort === "modified-first" ? "granted-first" : sort;
  const isGroupedView = hasCatalogue && (effectiveSort === "granted-first" || effectiveSort === "none-first") && effectiveFilter === "all";

  const visibleData = useMemo(() => {
    const q = search.trim().toLowerCase();

    function matches(item) {
      if (q) {
        const hay = `${item.name} ${item.code}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      const curr = getGrantLevel(grants, item.code);
      if (effectiveFilter === "granted") return !item.unknown && curr !== "";
      if (effectiveFilter === "none") return !item.unknown && curr === "";
      if (effectiveFilter === "modified") return curr !== item.savedLevel;
      if (effectiveFilter === "unknown") return item.unknown;
      return true;
    }

    function compareItems(a, b) {
      if (effectiveSort === "name-asc") return a.name.localeCompare(b.name);
      if (effectiveSort === "name-desc") return b.name.localeCompare(a.name);
      if (effectiveSort === "code-asc") return a.code.localeCompare(b.code);
      if (effectiveSort === "modified-first") {
        const da = getGrantLevel(grants, a.code) !== a.savedLevel ? 0 : 1;
        const db = getGrantLevel(grants, b.code) !== b.savedLevel ? 0 : 1;
        if (da !== db) return da - db;
        return a.name.localeCompare(b.name);
      }
      const ca = getGrantLevel(grants, a.code) ? 0 : 1;
      const cb = getGrantLevel(grants, b.code) ? 0 : 1;
      if (ca !== cb) return effectiveSort === "none-first" ? cb - ca : ca - cb;
      return a.name.localeCompare(b.name);
    }

    const visibleUnknown = unknownItems.filter(matches).sort(compareItems);
    const visibleKnown = knownItems.filter(matches).sort(compareItems);
    const visibleAll = visibleUnknown.concat(visibleKnown);
    return { visibleUnknown, visibleKnown, visibleAll };
  }, [unknownItems, knownItems, grants, search, effectiveFilter, effectiveSort]);

  const sectionInfo = useMemo(() => {
    const { visibleUnknown, visibleKnown } = visibleData;
    const sections = [];

    if (!hasCatalogue) {
      if (visibleKnown.length > 0) {
        sections.push({
          key: "flat",
          heading: "",
          label: "Saved request type grants",
          unknown: false,
          collapsible: false,
          items: visibleKnown,
        });
      }
      return { sections, activeGroupKeys: [], shownItems: visibleKnown };
    }

    if (visibleUnknown.length > 0) {
      sections.push({
        key: "unknown",
        heading: `Removed from catalogue (${visibleUnknown.length}) — keep saved level or revoke to None`,
        label: "Removed from catalogue",
        unknown: true,
        collapsible: true,
        items: visibleUnknown,
      });
    }

    if (visibleKnown.length > 0 || (isGroupedView && search.trim() === "")) {
      if (isGroupedView) {
        const grantedItems = visibleKnown.filter(item => getGrantLevel(grants, item.code) !== "");
        const notGrantedItems = visibleKnown.filter(item => getGrantLevel(grants, item.code) === "");
        const showEmptyGroups = search.trim() === "";
        const groups = [
          {
            key: "granted",
            heading: `Granted (${grantedItems.length})`,
            label: "Granted",
            unknown: false,
            collapsible: true,
            items: grantedItems,
          },
          {
            key: "not-granted",
            heading: `Not Granted (${notGrantedItems.length})`,
            label: "Not Granted",
            unknown: false,
            collapsible: true,
            items: notGrantedItems,
          },
        ];
        if (effectiveSort === "none-first") groups.reverse();
        for (const group of groups) {
          if (group.items.length > 0 || showEmptyGroups) sections.push(group);
        }
      } else if (visibleKnown.length > 0) {
        sections.push({
          key: "flat",
          heading: "",
          label: "Request types",
          unknown: false,
          collapsible: false,
          items: visibleKnown,
        });
      }
    }

    const activeGroupKeys = [];
    const shownItems = [];
    for (const sec of sections) {
      if (sec.collapsible) activeGroupKeys.push(sec.key);
      if (!sec.collapsible || !collapsedGroups.has(sec.key)) {
        for (const item of sec.items) shownItems.push(item);
      }
    }

    return { sections, activeGroupKeys, shownItems };
  }, [visibleData, hasCatalogue, isGroupedView, search, grants, effectiveSort, collapsedGroups]);

  const shownCodeSet = useMemo(
    () => new Set(sectionInfo.shownItems.map(item => item.code)),
    [sectionInfo.shownItems],
  );

  const visibleSelectedCodes = useMemo(() => {
    const next = new Set();
    for (const code of selectedCodes) {
      if (shownCodeSet.has(code)) next.add(code);
    }
    return next;
  }, [selectedCodes, shownCodeSet]);

  // Drop selected codes hidden by search/filter/collapse so hidden items are never counted or resurrected
  useEffect(() => {
    if (visibleSelectedCodes.size !== selectedCodes.size) {
      setSelectedCodes(visibleSelectedCodes);
    }
  }, [visibleSelectedCodes, selectedCodes]);

  // Keep master checkbox indeterminate state synced
  useEffect(() => {
    const el = masterCheckRef.current;
    if (!el) return;
    const shown = sectionInfo.shownItems;
    el.indeterminate = visibleSelectedCodes.size > 0 && visibleSelectedCodes.size < shown.length;
  }, [sectionInfo.shownItems, visibleSelectedCodes]);

  // Focus first useful control once loaded (if still on dialog or initial load)
  const initialFocusDone = useRef(false);
  useEffect(() => {
    if (!loading && access.item && !initialFocusDone.current) {
      initialFocusDone.current = true;
      if (hasCatalogue) {
        searchInputRef.current?.focus?.({ preventScroll: true });
      }
    }
  }, [loading, access.item, hasCatalogue]);

  // Restore scrollTop & in-place focus after row moves / bulk / undo / group toggles
  useLayoutEffect(() => {
    const pending = pendingPostRenderRef.current;
    if (!pending) return;
    pendingPostRenderRef.current = null;

    const listEl = listScrollRef.current;
    if (listEl && typeof pending.scrollTop === "number") {
      listEl.scrollTop = pending.scrollTop;
    }

    if (pending.type === "slot") {
      let focused = false;
      if (pending.sameRowCode) {
        const rowNode = findByDataAttr(listEl, ".rta-row", "code", pending.sameRowCode);
        const checkedRadio = rowNode?.querySelector?.('input[type="radio"]:checked');
        if (checkedRadio && !checkedRadio.disabled) {
          checkedRadio.focus({ preventScroll: true });
          focused = true;
        }
      }
      if (!focused && pending.pos) {
        const sourceListEl = pending.pos.sourceListId ? dialogRef.current?.querySelector?.(`#${pending.pos.sourceListId}`) : null;
        if (sourceListEl) {
          const rows = Array.from(sourceListEl.children).filter(node => node.classList?.contains("rta-row"));
          if (rows.length > 0) {
            const idx = pending.pos.oldIndex >= 0 ? Math.min(pending.pos.oldIndex, rows.length - 1) : 0;
            const slotRadio = rows[idx].querySelector('input[type="radio"]:checked') ||
              rows[idx].querySelector('input[type="radio"]:not(:disabled)');
            if (slotRadio) {
              slotRadio.focus({ preventScroll: true });
              focused = true;
            }
          }
        }
        if (!focused && pending.pos.sourceGroupKey) {
          const groupBtn = findByDataAttr(listEl, "[data-group-toggle]", "groupToggle", pending.pos.sourceGroupKey);
          if (groupBtn) {
            groupBtn.focus({ preventScroll: true });
            focused = true;
          }
        }
      }
      if (!focused) {
        const fallbackBtn = listEl?.querySelector?.("[data-group-toggle]");
        if (fallbackBtn) fallbackBtn.focus({ preventScroll: true });
        else searchInputRef.current?.focus?.({ preventScroll: true });
      }
    } else if (pending.type === "master") {
      if (masterCheckRef.current && !masterCheckRef.current.disabled) {
        masterCheckRef.current.focus({ preventScroll: true });
      } else {
        listEl?.focus?.({ preventScroll: true });
      }
    } else if (pending.type === "list") {
      listEl?.focus?.({ preventScroll: true });
    } else if (pending.type === "group-toggle") {
      const btn = findByDataAttr(listEl, "[data-group-toggle]", "groupToggle", pending.key);
      btn?.focus?.({ preventScroll: true });
    } else if (pending.type === "undo-btn") {
      if (undoBtnRef.current && !undoBtnRef.current.disabled) {
        undoBtnRef.current.focus({ preventScroll: true });
      } else {
        listEl?.focus?.({ preventScroll: true });
      }
    } else if (pending.type === "expand-btn") {
      if (expandAllRef.current?.disabled) collapseAllRef.current?.focus?.({ preventScroll: true });
    } else if (pending.type === "collapse-btn") {
      if (collapseAllRef.current?.disabled) expandAllRef.current?.focus?.({ preventScroll: true });
    }

    if (listEl && typeof pending.scrollTop === "number") {
      listEl.scrollTop = pending.scrollTop;
    }
  });

  const canSave = canInteract && counts.dirtyTotal > 0;

  function applyGrantUpdate(currentMap, code, value) {
    const next = { ...currentMap };
    if (value) next[code] = value;
    else delete next[code];
    return next;
  }

  function handleRadioChange(item, nextVal, inputElement) {
    if (!canInteract) return;
    const prevVal = getGrantLevel(grants, item.code);
    if (prevVal === nextVal) return;

    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const pos = captureRowPosition(inputElement);
    const movedBetweenGroups = !item.unknown && ((prevVal !== "") !== (nextVal !== ""));

    dismissUndoStrip();
    setConfirmingDiscard(false);
    setGrants(current => applyGrantUpdate(current, item.code, nextVal));

    if (movedBetweenGroups && isGroupedView) {
      pendingPostRenderRef.current = { type: "slot", pos, scrollTop };
      announce(`${item.displayName} moved to ${nextVal ? "Granted" : "Not Granted"}`);
    } else {
      pendingPostRenderRef.current = { type: "slot", sameRowCode: item.code, pos, scrollTop };
      if (effectiveFilter !== "all") {
        announce(`${item.displayName} set to ${levels[nextVal]}`);
      }
    }
  }

  function handleRevertRow(item, buttonElement) {
    if (!canInteract) return;
    const prevVal = getGrantLevel(grants, item.code);
    const saved = item.savedLevel;
    if (prevVal === saved) return;

    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const pos = captureRowPosition(buttonElement);
    const movedBetweenGroups = !item.unknown && ((prevVal !== "") !== (saved !== ""));

    dismissUndoStrip();
    setConfirmingDiscard(false);
    setGrants(current => applyGrantUpdate(current, item.code, saved));

    if (movedBetweenGroups && isGroupedView) {
      pendingPostRenderRef.current = { type: "slot", pos, scrollTop };
      announce(`${item.displayName} reverted to ${levels[saved]} and moved to ${saved ? "Granted" : "Not Granted"}`);
    } else {
      pendingPostRenderRef.current = { type: "slot", sameRowCode: item.code, pos, scrollTop };
      announce(`${item.displayName} reverted to ${levels[saved]}`);
    }
  }

  function handleToggleGroup(section) {
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const nextCollapsed = new Set(collapsedGroups);
    const nowCollapsed = !nextCollapsed.has(section.key);
    if (nowCollapsed) {
      nextCollapsed.add(section.key);
      if (section.items.length > 0 && selectedCodes.size > 0) {
        setSelectedCodes(current => {
          const next = new Set(current);
          for (const item of section.items) next.delete(item.code);
          return next;
        });
      }
    } else {
      nextCollapsed.delete(section.key);
    }
    setCollapsedGroups(nextCollapsed);
    pendingPostRenderRef.current = { type: "group-toggle", key: section.key, scrollTop };
    announce(`${section.heading} ${nowCollapsed ? "collapsed" : "expanded"}`);
  }

  function handleExpandAll() {
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    setCollapsedGroups(current => {
      const next = new Set(current);
      for (const k of sectionInfo.activeGroupKeys) next.delete(k);
      return next;
    });
    pendingPostRenderRef.current = { type: "expand-btn", scrollTop };
    announce("All sections expanded");
  }

  function handleCollapseAll() {
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const hiddenCodes = new Set();
    for (const sec of sectionInfo.sections) {
      if (sec.collapsible) {
        for (const item of sec.items) hiddenCodes.add(item.code);
      }
    }
    setCollapsedGroups(current => {
      const next = new Set(current);
      for (const k of sectionInfo.activeGroupKeys) next.add(k);
      return next;
    });
    if (hiddenCodes.size > 0 && selectedCodes.size > 0) {
      setSelectedCodes(current => {
        const next = new Set(current);
        for (const code of hiddenCodes) next.delete(code);
        return next;
      });
    }
    pendingPostRenderRef.current = { type: "collapse-btn", scrollTop };
    announce("All sections collapsed");
  }

  function handleSearchChange(nextValue) {
    const prevQ = search.trim();
    const nextQ = nextValue.trim();

    if (!prevQ && nextQ) {
      preSearchCollapsedRef.current = new Set(collapsedGroups);
      setCollapsedGroups(new Set());
    } else if (prevQ && !nextQ && preSearchCollapsedRef.current !== null) {
      const restored = preSearchCollapsedRef.current;
      preSearchCollapsedRef.current = null;
      setCollapsedGroups(restored);
      setSelectedCodes(current => {
        if (current.size === 0) return current;
        const next = new Set(current);
        for (const sec of sectionInfo.sections) {
          if (sec.collapsible && restored.has(sec.key)) {
            for (const item of sec.items) next.delete(item.code);
          }
        }
        return next;
      });
    }
    setSearch(nextValue);
  }

  function handleClearSearch() {
    handleSearchChange("");
    searchInputRef.current?.focus?.({ preventScroll: true });
  }

  function handleToggleMaster(checked) {
    if (!canInteract) return;
    const next = new Set(visibleSelectedCodes);
    if (checked) {
      for (const item of sectionInfo.shownItems) next.add(item.code);
    } else {
      for (const item of sectionInfo.shownItems) next.delete(item.code);
    }
    setSelectedCodes(next);
    announce(`${next.size} request types selected`);
  }

  function handleToggleRowSelect(code, checked) {
    if (!canInteract) return;
    setSelectedCodes(current => {
      const next = new Set(current);
      if (checked) next.add(code);
      else next.delete(code);
      return next;
    });
  }

  function handleBulkApply(targetLevel) {
    if (!canInteract) return;
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const byCode = new Map(allItems.map(item => [item.code, item]));
    const selectedCountBefore = visibleSelectedCodes.size;

    const prevSnapshot = {};
    const nextGrants = { ...grants };
    let updated = 0;
    let skippedUnknown = 0;

    for (const code of visibleSelectedCodes) {
      const item = byCode.get(code);
      if (!item) continue;
      const prevVal = getGrantLevel(nextGrants, code);
      prevSnapshot[code] = prevVal;
      if (!item.availableLevels.includes(targetLevel)) {
        skippedUnknown += 1;
        continue;
      }
      if (prevVal !== targetLevel) {
        if (targetLevel) nextGrants[code] = targetLevel;
        else delete nextGrants[code];
        updated += 1;
      }
    }

    const label = levels[targetLevel];
    let msg = `Set ${updated} request ${updated === 1 ? "type" : "types"} to ${label}.`;
    if (skippedUnknown > 0) {
      msg = `Set ${updated} request ${updated === 1 ? "type" : "types"} to ${label} (${skippedUnknown} removed ${skippedUnknown === 1 ? "type" : "types"} unchanged).`;
    } else if (updated === 0) {
      msg = `All ${selectedCountBefore} selected request ${selectedCountBefore === 1 ? "type is" : "types are"} already set to ${label}.`;
    }

    setGrants(nextGrants);
    setSelectedCodes(new Set());
    setConfirmingDiscard(false);
    if (updated > 0) showUndoStrip(prevSnapshot, msg);
    else dismissUndoStrip();
    pendingPostRenderRef.current = { type: "master", scrollTop };
    announce(msg);
  }

  function handleUndo() {
    if (!undoState || !canInteract) return;
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const snapshot = undoState.snapshot;
    clearUndoTimer();
    undoHoverRef.current = false;
    undoFocusWithinRef.current = false;
    setUndoState(null);
    setGrants(current => {
      const next = { ...current };
      for (const code of Object.keys(snapshot)) {
        if (snapshot[code]) next[code] = snapshot[code];
        else delete next[code];
      }
      return next;
    });
    pendingPostRenderRef.current = { type: "list", scrollTop };
    announce("Bulk change undone");
  }

  function handleResetAll() {
    if (!canInteract) return;
    const scrollTop = listScrollRef.current?.scrollTop ?? 0;
    const prevSnapshot = {};
    const nextGrants = { ...grants };
    let count = 0;

    for (const item of allItems) {
      const curr = getGrantLevel(nextGrants, item.code);
      if (curr !== item.savedLevel) {
        prevSnapshot[item.code] = curr;
        if (item.savedLevel) nextGrants[item.code] = item.savedLevel;
        else delete nextGrants[item.code];
        count += 1;
      }
    }

    const msg = `Reset ${count} unsaved ${count === 1 ? "change" : "changes"}.`;
    setGrants(nextGrants);
    setConfirmingDiscard(false);
    showUndoStrip(prevSnapshot, msg);
    pendingPostRenderRef.current = { type: "undo-btn", scrollTop };
    announce(msg);
  }

  function requestClose() {
    if (busy) return;
    if (access.canManage && counts.dirtyTotal > 0 && !confirmingDiscard) {
      setConfirmingDiscard(true);
      setTimeout(() => keepEditingRef.current?.focus?.({ preventScroll: true }), 0);
      return;
    }
    onClose();
  }

  async function save(event) {
    event.preventDefault();
    if (!canSave || submitting.current) return;
    if (!auditNote.trim()) {
      setError("Enter an Audit Note before saving.");
      auditNoteRef.current?.focus?.({ preventScroll: true });
      return;
    }
    submitting.current = true;
    setBusy(true);
    setError("");
    try {
      await apiClient.patch(`${grantsPath}/${encodeURIComponent(role.code)}`, {
        grants,
        version: access.item.version,
        auditNote: auditNote.trim(),
      });
      onSaved(`Request type access updated for ${role.display_name}.`);
    } catch (failure) {
      if (failure?.response?.status === 409) {
        setConflict(true);
        setError("Request type access changed. Close and reopen this form to load the latest grants before saving.");
      } else {
        setError(apiError(failure));
      }
    } finally {
      submitting.current = false;
      setBusy(false);
    }
  }

  const totalCount = allItems.length;
  const matchingCount = visibleData.visibleAll.length;
  const shownCount = sectionInfo.shownItems.length;
  const collapsedHidden = matchingCount - shownCount;
  let showingText = `Showing ${shownCount} of ${totalCount}`;
  if (collapsedHidden > 0) {
    showingText = matchingCount < totalCount
      ? `Showing ${shownCount} of ${matchingCount} matching (${collapsedHidden} collapsed)`
      : `Showing ${shownCount} of ${totalCount} (${collapsedHidden} collapsed)`;
  }

  const selectedShownCount = visibleSelectedCodes.size;
  const hasGroups = sectionInfo.activeGroupKeys.length > 0;
  const allExpanded = hasGroups && sectionInfo.activeGroupKeys.every(k => !collapsedGroups.has(k));
  const allCollapsed = hasGroups && sectionInfo.activeGroupKeys.every(k => collapsedGroups.has(k));

  const deltaParts = [];
  if (counts.added > 0) deltaParts.push(`+${counts.added} added`);
  if (counts.upgraded > 0) deltaParts.push(`${counts.upgraded} upgraded`);
  if (counts.downgradedOrRevoked > 0) deltaParts.push(`-${counts.downgradedOrRevoked} reduced`);

  return (
    <dialog
      ref={dialogRef}
      className="rbac-dialog rta-dialog"
      aria-labelledby="request-type-access-title"
      aria-describedby={access.item ? "rta-legend" : undefined}
      onCancel={event => {
        event.preventDefault();
        requestClose();
      }}
    >
      <form
        className="rta-form"
        onSubmit={save}
        noValidate
        onKeyDown={event => {
          if (event.key === "Enter" && event.target.tagName === "INPUT") {
            event.preventDefault();
          }
        }}
      >
        <header className="rta-header">
          <div className="rta-header-main">
            <p className="admin-eyebrow">Request type access</p>
            <h2 id="request-type-access-title">Request types for {role.display_name}</h2>
            {access.item && (
              access.canManage ? (
                <>
                  <p id="rta-legend" className="rta-legend">
                    Read allows viewing cases of that request type. Read &amp; Write also allows reassigning open tasks when permitted by the workflow.
                  </p>
                  <details className="rta-mobile-legend">
                    <summary>What do Read and Read &amp; Write mean?</summary>
                    <p>Read allows viewing cases of that request type. Read &amp; Write also allows reassigning open tasks when permitted by the workflow.</p>
                  </details>
                </>
              ) : (
                <p id="rta-legend" className="rta-legend rta-legend--readonly">Only a superadmin can change request type access.</p>
              )
            )}
          </div>
          <div className="rta-header-right">
            {access.item && (
              <span className="rta-grant-summary">
                {`${counts.totalGranted} granted · ${counts.readCount} Read · ${counts.writeCount} R&W${counts.unknownGrantedCount > 0 ? ` (${counts.unknownGrantedCount} removed)` : ""}`}
              </span>
            )}
            {access.item && !access.canManage && <span className="rta-readonly-pill">Read-only</span>}
            <button type="button" className="rta-close" aria-label="Close form" disabled={busy} onClick={requestClose}>×</button>
          </div>
        </header>

        {loading && (
          <div className="rta-list-scroll rta-status-body">
            <p role="status" className="rta-status-msg">Loading request type access…</p>
          </div>
        )}

        {!loading && access.error && (
          <div className="rta-list-scroll rta-status-body">
            <div className="admin-error" role="alert">{access.error}</div>
          </div>
        )}

        {!loading && access.item && (
          <>
            {catalogue.error && (
              <div className="rta-banner-error">
                <div className="admin-error" role="alert">{catalogue.error}</div>
              </div>
            )}

            {hasCatalogue && (
              <>
                <div className="rta-toolbar">
                  <div className="rta-search-wrap">
                    <span className="rta-search-icon" aria-hidden="true">
                      <svg width="14" height="14" viewBox="0 0 20 20" fill="none">
                        <circle cx="9" cy="9" r="6.2" stroke="currentColor" strokeWidth="2" />
                        <path d="M13.8 13.8L17.5 17.5" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
                      </svg>
                    </span>
                    <input
                      ref={searchInputRef}
                      type="search"
                      className="rta-search-input"
                      autoComplete="off"
                      placeholder="Search by name or code…"
                      aria-label="Search request types by name or code"
                      value={search}
                      onKeyDown={event => {
                        if (event.key === "Enter") event.preventDefault();
                      }}
                      onChange={event => handleSearchChange(event.target.value)}
                    />
                    {search.length > 0 && (
                      <button type="button" className="rta-search-clear" aria-label="Clear search" onClick={handleClearSearch}>×</button>
                    )}
                  </div>

                  <div className="rta-filters" role="group" aria-label="Filter request types">
                    <button
                      type="button"
                      className="rta-filter-pill"
                      data-filter="all"
                      aria-pressed={effectiveFilter === "all"}
                      onClick={() => setFilter("all")}
                    >
                      All <span>{allItems.length}</span>
                    </button>
                    <button
                      type="button"
                      className="rta-filter-pill"
                      data-filter="granted"
                      aria-pressed={effectiveFilter === "granted"}
                      onClick={() => setFilter("granted")}
                    >
                      Granted <span>{counts.catalogueGrantedCount}</span>
                    </button>
                    <button
                      type="button"
                      className="rta-filter-pill"
                      data-filter="none"
                      aria-pressed={effectiveFilter === "none"}
                      onClick={() => setFilter("none")}
                    >
                      Not Granted <span>{counts.catalogueNoneCount}</span>
                    </button>
                    {access.canManage && (
                      <button
                        type="button"
                        className={`rta-filter-pill${counts.dirtyTotal > 0 ? " has-dirty" : ""}`}
                        data-filter="modified"
                        aria-pressed={effectiveFilter === "modified"}
                        onClick={() => {
                          setCollapsedGroups(current => {
                            const next = new Set(current);
                            next.delete("unknown");
                            return next;
                          });
                          setFilter("modified");
                        }}
                      >
                        {counts.dirtyTotal > 0 && <span className="rta-filter-dot" aria-hidden="true" />}
                        Modified <span>{counts.dirtyTotal}</span>
                      </button>
                    )}
                    {counts.unknownCount > 0 && (
                      <button
                        type="button"
                        className="rta-filter-pill"
                        data-filter="unknown"
                        aria-pressed={effectiveFilter === "unknown"}
                        onClick={() => {
                          setCollapsedGroups(current => {
                            const next = new Set(current);
                            next.delete("unknown");
                            return next;
                          });
                          setFilter("unknown");
                        }}
                      >
                        Unknown <span>{counts.unknownCount}</span>
                      </button>
                    )}
                  </div>

                  <select
                    className="rta-sort-select"
                    aria-label="Sort request types"
                    value={effectiveSort}
                    onChange={event => {
                      setSort(event.target.value);
                      if (listScrollRef.current) listScrollRef.current.scrollTop = 0;
                      const optionText = event.target.options[event.target.selectedIndex]?.textContent || "";
                      announce(`Sorted by ${optionText.replace(/^Sort:\s*/i, "")}`);
                    }}
                  >
                    <option value="granted-first">Sort: Granted first</option>
                    <option value="none-first">Sort: Not Granted first</option>
                    <option value="name-asc">Sort: Name (A–Z)</option>
                    <option value="name-desc">Sort: Name (Z–A)</option>
                    <option value="code-asc">Sort: Code (A–Z)</option>
                    {access.canManage && <option value="modified-first">Sort: Modified first</option>}
                  </select>
                </div>

                <div className={`rta-subbar${access.canManage && visibleSelectedCodes.size > 0 ? " is-bulk" : ""}`}>
                  <div className="rta-subbar-left">
                    {access.canManage ? (
                      <>
                        <label className="rta-master-check-label">
                          <input
                            ref={masterCheckRef}
                            type="checkbox"
                            className="rta-checkbox"
                            aria-label="Select all visible request types"
                            disabled={!canInteract || shownCount === 0}
                            checked={shownCount > 0 && selectedShownCount === shownCount}
                            onChange={event => handleToggleMaster(event.target.checked)}
                          />
                          <span>{visibleSelectedCodes.size > 0 ? `${visibleSelectedCodes.size} selected` : showingText}</span>
                        </label>
                        {visibleSelectedCodes.size > 0 && (
                          <button
                            type="button"
                            className="rta-bulk-clear"
                            onClick={() => {
                              setSelectedCodes(new Set());
                              masterCheckRef.current?.focus?.({ preventScroll: true });
                            }}
                          >
                            Clear
                          </button>
                        )}
                      </>
                    ) : (
                      <span className="rta-showing-text">{showingText}</span>
                    )}
                  </div>

                  {access.canManage && visibleSelectedCodes.size > 0 ? (
                    <div className="rta-bulk-actions">
                      <span className="rta-bulk-prefix">Set selected to:</span>
                      <button type="button" className="rta-bulk-btn" disabled={!canInteract} onClick={() => handleBulkApply("")}>None</button>
                      <button type="button" className="rta-bulk-btn rta-bulk-btn--read" disabled={!canInteract} onClick={() => handleBulkApply("READ")}>Read</button>
                      <button type="button" className="rta-bulk-btn rta-bulk-btn--write" disabled={!canInteract} onClick={() => handleBulkApply("WRITE")}>Read &amp; Write</button>
                    </div>
                  ) : (
                    <div className="rta-subbar-right-idle">
                      {hasGroups && (
                        <div className="rta-group-controls">
                          <button ref={expandAllRef} type="button" className="rta-subbar-btn" disabled={allExpanded} onClick={handleExpandAll}>Expand all</button>
                          <button ref={collapseAllRef} type="button" className="rta-subbar-btn" disabled={allCollapsed} onClick={handleCollapseAll}>Collapse all</button>
                        </div>
                      )}
                      <span className="rta-subbar-col-label">Permission</span>
                    </div>
                  )}
                </div>
              </>
            )}

            <div ref={listScrollRef} className="rta-list-scroll" tabIndex={-1}>
              {undoState && access.canManage && (
                <div
                  ref={undoStripRef}
                  className="rta-undo-strip"
                  role="status"
                  onMouseEnter={() => {
                    undoHoverRef.current = true;
                    clearUndoTimer();
                  }}
                  onMouseLeave={() => {
                    undoHoverRef.current = false;
                    scheduleUndoDismiss();
                  }}
                  onFocus={() => {
                    undoFocusWithinRef.current = true;
                    clearUndoTimer();
                  }}
                  onBlur={event => {
                    if (!event.currentTarget.contains(event.relatedTarget)) {
                      undoFocusWithinRef.current = false;
                      scheduleUndoDismiss();
                    }
                  }}
                >
                  <span>{undoState.message}</span>
                  <div className="rta-undo-actions">
                    <button ref={undoBtnRef} type="button" className="rta-undo-btn" disabled={!canInteract} onClick={handleUndo}>Undo</button>
                    <button
                      type="button"
                      className="rta-undo-dismiss"
                      aria-label="Dismiss undo banner"
                      onClick={() => dismissUndoStrip({ moveFocusIfInside: true })}
                    >
                      ×
                    </button>
                  </div>
                </div>
              )}

              {!hasCatalogue ? (
                sectionInfo.sections.map(sec => (
                  <ul key={sec.key} id={`rta-group-list-${sec.key}`} className="rta-list" aria-label={sec.label}>
                    {sec.items.map(item => {
                      const curr = getGrantLevel(grants, item.code);
                      return (
                        <li key={item.code} className="rta-row is-readonly" data-code={item.code}>
                          <div className="rta-row-info">
                            <span className="rta-row-name">{item.displayName}</span>
                            <code className="rta-row-code">{item.code}</code>
                          </div>
                          <fieldset className="rta-seg">
                            <legend className="sr-only">{`Permission for ${item.name} (${item.code})`}</legend>
                            {levelOptions.map(opt => (
                              <label
                                key={opt.value || "NONE"}
                                className="rta-seg-opt is-disabled"
                              >
                                  <input
                                    type="radio"
                                    className="sr-only"
                                    name={`rta-${item.code}`}
                                    value={opt.value}
                                    checked={curr === opt.value}
                                    disabled
                                    data-row-code={item.code}
                                    onChange={() => {}}
                                  />
                                  <span className="rta-seg-text" data-level={opt.levelKey}>{opt.label}</span>
                                </label>
                            ))}
                          </fieldset>
                        </li>
                      );
                    })}
                  </ul>
                ))
              ) : visibleData.visibleAll.length === 0 && !isGroupedView ? (
                <div className="rta-empty-state">
                  <p>
                    {search.trim()
                      ? `No request types match "${search.trim()}" in this view.`
                      : allItems.length === 0
                        ? "No request types are available."
                        : "No request types match the selected filter."}
                  </p>
                  {allItems.length > 0 && (
                    <button
                      type="button"
                      className="admin-button"
                      onClick={() => {
                        handleSearchChange("");
                        setFilter("all");
                        searchInputRef.current?.focus?.({ preventScroll: true });
                      }}
                    >
                      Show all request types
                    </button>
                  )}
                </div>
              ) : visibleData.visibleAll.length === 0 && isGroupedView && allItems.length === 0 ? (
                <p className="rta-empty-state">No request types are available.</p>
              ) : visibleData.visibleAll.length === 0 && search.trim() ? (
                <div className="rta-empty-state">
                  <p>{`No request types match "${search.trim()}" in this view.`}</p>
                  <button
                    type="button"
                    className="admin-button"
                    onClick={() => {
                      handleSearchChange("");
                      setFilter("all");
                      searchInputRef.current?.focus?.({ preventScroll: true });
                    }}
                  >
                    Show all request types
                  </button>
                </div>
              ) : (
                sectionInfo.sections.map(sec => {
                  const listId = `rta-group-list-${sec.key}`;
                  const collapsed = sec.collapsible && collapsedGroups.has(sec.key);
                  const dirtyInSection = sec.collapsible
                    ? sec.items.filter(item => getGrantLevel(grants, item.code) !== item.savedLevel).length
                    : 0;

                  return (
                    <div key={sec.key}>
                      {sec.collapsible && (
                        <button
                          type="button"
                          className={`rta-group-toggle${sec.unknown ? " rta-group-toggle--unknown" : ""}`}
                          data-group-toggle={sec.key}
                          aria-expanded={!collapsed}
                          aria-controls={listId}
                          onClick={() => handleToggleGroup(sec)}
                        >
                          <span className="rta-group-toggle-main">
                            <svg className="rta-chevron" viewBox="0 0 12 12" fill="none" aria-hidden="true">
                              <path d="M4 2.5L8 6L4 9.5" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round" />
                            </svg>
                            <span className="rta-group-toggle-label">{sec.heading}</span>
                          </span>
                          {collapsed && dirtyInSection > 0 && (
                            <span className="rta-group-edited">{`· ${dirtyInSection} edited`}</span>
                          )}
                        </button>
                      )}

                      <ul id={listId} className="rta-list" aria-label={sec.label} hidden={collapsed}>
                        {!collapsed && sec.items.map(item => {
                          const curr = getGrantLevel(grants, item.code);
                          const saved = item.savedLevel;
                          const dirty = curr !== saved;
                          const isUp = levelRank[curr] > levelRank[saved];
                          let rowClass = "rta-row";
                          if (!access.canManage) rowClass += " is-readonly";
                          if (item.unknown) rowClass += " is-unknown";
                          if (dirty) rowClass += isUp ? " is-dirty-add" : " is-dirty-revoke";

                          return (
                            <li key={item.code} className={rowClass} data-code={item.code}>
                              {access.canManage && (
                                <div className="rta-row-check">
                                  <input
                                    type="checkbox"
                                    className="rta-checkbox"
                                    checked={visibleSelectedCodes.has(item.code)}
                                    disabled={!canInteract}
                                    aria-label={`Select ${item.name} (${item.code})`}
                                    onChange={event => handleToggleRowSelect(item.code, event.target.checked)}
                                  />
                                </div>
                              )}

                              <div className="rta-row-info">
                                <span className="rta-row-name">{item.displayName}</span>
                                <code className="rta-row-code">{item.code}</code>
                                {item.unknown && <span className="rta-badge-unknown">Not in catalogue</span>}
                                {dirty && (
                                  <span className={`rta-badge-delta ${isUp ? "rta-badge-delta--up" : "rta-badge-delta--down"}`}>
                                    {`${shortLevels[saved]} → ${shortLevels[curr]}`}
                                  </span>
                                )}
                              </div>

                              <fieldset className="rta-seg">
                                <legend className="sr-only">{`Permission for ${item.name} (${item.code})`}</legend>
                                {levelOptions.map(opt => {
                                  const allowed = item.availableLevels.includes(opt.value);
                                  const disabled = !canInteract || !allowed;
                                  return (
                                    <label
                                      key={opt.value || "NONE"}
                                      className={`rta-seg-opt${disabled ? " is-disabled" : ""}${item.unknown && !allowed ? " is-unavailable" : ""}`}
                                      title={item.unknown && !allowed ? "Not available for removed request types" : undefined}
                                    >
                                      <input
                                        type="radio"
                                        className="sr-only"
                                        name={`rta-${item.code}`}
                                        value={opt.value}
                                        checked={curr === opt.value}
                                        disabled={disabled}
                                        data-row-code={item.code}
                                        onChange={event => handleRadioChange(item, opt.value, event.target)}
                                      />
                                      <span className="rta-seg-text" data-level={opt.levelKey}>{opt.label}</span>
                                    </label>
                                  );
                                })}
                              </fieldset>

                              {access.canManage && (
                                <div className="rta-revert-slot">
                                  {dirty && (
                                    <button
                                      type="button"
                                      className="rta-revert-btn"
                                      disabled={!canInteract}
                                      title={`Revert to ${levels[saved]}`}
                                      aria-label={`Revert ${item.displayName} to ${levels[saved]}`}
                                      onClick={event => handleRevertRow(item, event.currentTarget)}
                                    >
                                      ↺
                                    </button>
                                  )}
                                </div>
                              )}
                            </li>
                          );
                        })}
                      </ul>
                    </div>
                  );
                })
              )}
            </div>

            {access.canManage && (
              <div className="rta-audit-strip">
                {error && <div className="rta-inline-error" role="alert">{error}</div>}
                <div className="rta-audit-meta">
                  <label htmlFor="rta-audit-note" className="rta-audit-label">
                    Audit Note
                    <span className="rta-req-badge" aria-hidden="true">Required</span>
                  </label>
                  <span className={`rta-char-count${auditNote.length >= 450 ? " is-near-limit" : ""}`}>
                    {`${auditNote.length} / 500`}
                  </span>
                </div>
                <textarea
                  ref={auditNoteRef}
                  id="rta-audit-note"
                  className="rta-audit-textarea"
                  maxLength={500}
                  rows={2}
                  required
                  disabled={!canInteract}
                  aria-invalid={error && !auditNote.trim() ? "true" : undefined}
                  placeholder="Explain why these request type permissions are being updated…"
                  value={auditNote}
                  onChange={event => {
                    const val = event.target.value;
                    setAuditNote(val);
                    if (error && val.trim()) setError("");
                  }}
                />
              </div>
            )}
          </>
        )}

        <footer className="rta-footer">
          {confirmingDiscard ? (
            <div className="rta-discard-bar">
              <span className="rta-discard-msg">
                {`Discard ${counts.dirtyTotal} unsaved ${counts.dirtyTotal === 1 ? "change" : "changes"}?`}
              </span>
              <div className="rta-footer-right">
                <button
                  ref={keepEditingRef}
                  type="button"
                  className="admin-button"
                  onClick={() => setConfirmingDiscard(false)}
                >
                  Keep editing
                </button>
                <button type="button" className="admin-button rta-danger" onClick={onClose}>Discard &amp; close</button>
              </div>
            </div>
          ) : (
            <div className="rta-footer-default">
              <div className="rta-footer-left">
                {access.item && access.canManage && (
                  counts.dirtyTotal === 0 ? (
                    <span className="rta-clean-status">No unsaved changes</span>
                  ) : (
                    <>
                      <button
                        type="button"
                        className="rta-dirty-summary"
                        title="Filter to modified request types"
                        onClick={() => {
                          setCollapsedGroups(current => {
                            const next = new Set(current);
                            next.delete("unknown");
                            return next;
                          });
                          setFilter("modified");
                          announce("Showing modified request types");
                        }}
                      >
                        <span>{`${counts.dirtyTotal} unsaved ${counts.dirtyTotal === 1 ? "change" : "changes"}`}</span>
                        {deltaParts.length > 0 && (
                          <span className="rta-dirty-breakdown">{`(${deltaParts.join(" · ")})`}</span>
                        )}
                      </button>
                      <button type="button" className="rta-reset-btn" disabled={!canInteract} onClick={handleResetAll}>Reset all</button>
                    </>
                  )
                )}
              </div>
              <div className="rta-footer-right">
                <button type="button" className="admin-button" disabled={busy} onClick={requestClose}>
                  {access.canManage ? "Cancel" : "Close"}
                </button>
                {access.canManage && (
                  <button type="submit" className="admin-button admin-button--primary" disabled={!canSave} aria-busy={busy}>
                    {busy ? "Saving…" : counts.dirtyTotal > 0 ? `Save changes (${counts.dirtyTotal})` : "Save changes"}
                  </button>
                )}
              </div>
            </div>
          )}
        </footer>

        <div className="sr-only" aria-live="polite" aria-atomic="true">{announcement}</div>
      </form>
    </dialog>
  );
}
