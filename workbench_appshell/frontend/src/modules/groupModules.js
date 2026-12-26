/**
 * Groups the flat module list (already role-filtered + ordered by the
 * backend) into sections by their 'group' field, preserving the order
 * groups first appear in. An empty-string group renders with no title
 * (used for top-level items like "Workbench" that sit above any section).
 */
export function groupModules(modules) {
  const order = [];
  const byGroup = new Map();

  modules.forEach((m) => {
    if (m.showInNavigation === false) return;
    const g = m.group || "";
    if (!byGroup.has(g)) {
      byGroup.set(g, []);
      order.push(g);
    }
    byGroup.get(g).push(m);
  });

  return order.map((title) => ({ title, items: byGroup.get(title) }));
}
