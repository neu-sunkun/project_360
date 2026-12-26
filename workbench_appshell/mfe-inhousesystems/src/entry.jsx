import { createRoot } from "react-dom/client";
import InhouseSystems from "./InhouseSystems";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts";
import MfeBoundary from "./MfeBoundary";

// Package-local runtime: independently built; shell capabilities arrive as props.
export const contractVersion = version;
const lifecycle = createMfeLifecycle({
  createRoot,
  definition,
  render: props => (
    <div className="mfe-inhousesystems" data-mfe={definition.moduleKey} style={{ minWidth: 0 }}>
      
      <MfeBoundary><InhouseSystems {...props} /></MfeBoundary>
    </div>
  ),
});

export function mount(container, props = {}) { lifecycle.mount(container, props); }
export function unmount(container) { lifecycle.unmount(container); }
