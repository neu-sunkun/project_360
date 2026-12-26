export function emptyRow(section) {
  return { id: crypto.randomUUID(), isNew: true, values: {}, original: {}, effective: {}, sources: {}, modes: {}, idNumber: "", goldCustomerId: null, manualIdentity: false, label: section.label };
}
export function prepareRows(model, creating) {
  return Object.fromEntries(model.sections.map(section => [section.key, section.rows.length
    ? section.rows.map(row => ({ ...row, original: { ...row.values }, values: { ...row.values }, modes: {}, isNew: false }))
    : creating && section.root ? [{ id: null, isNew: false, values: {}, original: {}, effective: {}, sources: {}, modes: {} }] : []]));
}
export function activeSections(model, creating, daKind) {
  return model.sections.filter(section => {
    if (model.type !== "da-sub") return true;
    const corporate = daKind === "CORPORATE";
    return corporate ? !section.key.startsWith("individual_") : ["account", "individual_applicant", "individual_risk_assessment", "individual_tax_risk_assessment"].includes(section.key);
  });
}
export function commandBody({ model, rows, creating, daKind, numberParts, goldAccountId, auditNote, commandId }) {
  const changes = [], profile = {};
  for (const section of activeSections(model, creating, daKind)) for (const row of rows[section.key] || []) {
    if (row.deleted) { if (!row.isNew) changes.push({ entity: section.key, id: row.id, action: "remove" }); continue; }
    const values = {}, overrides = {}, useGold = [];
    for (const field of section.fields) {
      const name = field.name, group = field.staticGroup;
      if (group) {
        if (row.modes[group] === "manual") overrides[name] = Object.hasOwn(row.values,name) ? row.values[name] : row.effective[name] ?? null;
        if (row.modes[group] === "gold" && !useGold.includes(group)) useGold.push(group);
      } else if (Object.hasOwn(row.values,name) && (row.isNew || row.values[name] !== row.original[name])) values[name] = row.values[name];
    }
    if (creating && section.root) {
      Object.assign(profile,values);
      if (Object.keys(overrides).length || useGold.length) changes.push({ entity:section.key, id:null, action:"update", values:{}, overrides, useGold });
      continue;
    }
    if (!row.isNew && !Object.keys(values).length && !Object.keys(overrides).length && !useGold.length) continue;
    const change = { entity:section.key, id:row.id, action:row.isNew?"add":"update", values, overrides, useGold };
    if (row.isNew && section.person) {
      if (row.goldCustomerId) change.goldCustomerId = row.goldCustomerId;
      else change.idNumber = row.idNumber;
    }
    changes.push(change);
  }
  const result={commandId,auditNote,changes};
  if (creating) {
    result.profile=profile;
    if(model.type === "da-sub") Object.assign(result,{daKind,numberParts});
    else result.goldAccountId=goldAccountId;
  } else result.version=model.version;
  return result;
}
