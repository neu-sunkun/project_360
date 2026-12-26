import { createRoot } from "react-dom/client";
import AccessRights from "./AccessRights";
import GroupUsers from "./GroupUsers";
import { groupIdFromPath } from "./groupDirectory";
import definition from "../mfe.config.json";
import { createMfeLifecycle, contractVersion as version } from "./contracts";
import MfeBoundary from "./MfeBoundary";
import styles from "./styles";
import rbacStyles from "./rbacStyles";

export const contractVersion = version;
const lifecycle = createMfeLifecycle({
  createRoot,
  definition,
  render: props => (
    <div className="mfe-admin" data-mfe={definition.moduleKey}>
      <style>{styles + rbacStyles}</style>
      <MfeBoundary>{props.pathname.replace(/\/+$/, "") === definition.basePath
        ? <AccessRights {...props} />
        : groupIdFromPath(props.pathname)
          ? <GroupUsers {...props} groupId={groupIdFromPath(props.pathname)} />
          : <section className="admin-panel" role="alert"><h1>Group page unavailable</h1><p>This link does not identify an Entra group.</p><button type="button" className="admin-button" onClick={() => props.navigate(definition.basePath)}>Back to Access Rights</button></section>}
      </MfeBoundary>
    </div>
  ),
});
export function mount(container, props = {}) { lifecycle.mount(container, props); }
export function unmount(container) { lifecycle.unmount(container); }
