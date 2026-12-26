// Contract v1 entry. The UAM Portal arrives prebuilt in vendor/uam.js (see
// vendor/uam.source.json); importing it defines <uam-customer-portal>.
import { PORTAL_TAG } from "../vendor/uam.js";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts.js";
import { createPortalRoot } from "./portalRoot.js";

export const contractVersion = version;
const lifecycle = createMfeLifecycle({
  definition,
  createRoot: container => createPortalRoot(container, { tagName: PORTAL_TAG }),
  render: props => props,
});

export function mount(container, props = {}) { lifecycle.mount(container, props); }
export function unmount(container) { lifecycle.unmount(container); }
