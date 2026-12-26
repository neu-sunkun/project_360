import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { Link, MemoryRouter, Outlet, Route, Routes, useNavigate } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import ModulePage from "./ModulePage";

const { load, invalidate } = vi.hoisted(() => ({ load: vi.fn(), invalidate: vi.fn() }));
vi.mock("../modules/remoteLoader", () => ({ createRemoteLoader: () => ({ load, invalidate }) }));
vi.mock("../../flowable/workflow-platform/src/WorkbenchWorkflowRoutes", () => ({ default: () => null }));

const modules = [
  { key: "cases", path: "/workflow/cases", label: "Workbench", shadow: true },
  { key: "delegation", path: "/my/availability", label: "Availability", shadow: true },
  { key: "client-360", path: "/clients/360", label: "Client 360", shadow: false },
  { key: "master-search", path: "/clients/master-search", label: "Master Search", shadow: false },
  { key: "inhouse-systems", path: "/clients/inhouse-systems", label: "Regulatory Services", shadow: false },
  { key: "cdb", path: "/clients/inhouse-systems/cdb", label: "CDB", shadow: false },
].map(module => ({ ...module, type: "federated", manifestUrl: `/ui/${module.key}/manifest.json` }));
const context = { modules, apiClient: {}, roles: ["sup"] };

function remote(moduleKey: string) {
  const definition = modules.find(module => module.key === moduleKey)!;
  return {
    mount: vi.fn((container: HTMLElement, props: { pathname: string }) => {
      // Shadow roots cannot be detached by unmount: light-DOM children rendered
      // into this same element afterwards exist in the DOM but are not displayed.
      const surface = definition.shadow ? container.shadowRoot ?? container.attachShadow({ mode: "open" }) : container;
      const heading = document.createElement("h1");
      heading.textContent = definition.label;
      heading.dataset.path = props.pathname;
      surface.replaceChildren(heading);
    }),
    unmount: vi.fn((container: HTMLElement) => (container.shadowRoot ?? container).replaceChildren()),
  };
}

function Shell() {
  const navigate = useNavigate();
  return <>
    <nav aria-label="Test navigation">
      {modules.map(module => <Link key={module.key} to={module.path}>{module.label}</Link>)}
      <Link to="/clients/360/account-details/101">Account details</Link>
      <button onClick={() => navigate(-1)}>Back</button>
    </nav>
    <Outlet context={context} />
  </>;
}

function open(path: string) {
  return render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route element={<Shell />}><Route path="*" element={<ModulePage />} /></Route>
  </Routes></MemoryRouter>);
}

function host(view: ReturnType<typeof render>, key: string) {
  return view.container.querySelector(`[data-module="${key}"] > div:last-child`) as HTMLElement;
}

beforeEach(() => {
  load.mockReset();
  invalidate.mockReset();
  load.mockImplementation(async (_url: string, { moduleKey }: { moduleKey: string }) => remote(moduleKey));
});
afterEach(cleanup);

for (const target of modules.filter(module => !module.shadow)) {
  it(`opens ${target.label} from Cases on the first click with a fresh host`, async () => {
    const view = open("/workflow/cases");
    await waitFor(() => expect(host(view, "cases").shadowRoot?.textContent).toBe("Workbench"));
    const oldHost = host(view, "cases");
    fireEvent.click(screen.getByRole("link", { name: target.label, exact: true }));
    expect(await screen.findByRole("heading", { name: target.label })).toBeInTheDocument();
    expect(host(view, target.key)).not.toBe(oldHost);
    expect(host(view, target.key).shadowRoot).toBeNull();
    expect(oldHost.isConnected).toBe(false);
    expect(oldHost.shadowRoot?.childNodes.length).toBe(0);
    expect(view.container.querySelector(`[data-module="${target.key}"]`)).toHaveAttribute("aria-busy", "false");
  });

  it(`opens ${target.label} directly without a prior shadow surface`, async () => {
    const view = open(target.path);
    expect(await screen.findByRole("heading", { name: target.label })).toBeInTheDocument();
    expect(host(view, target.key).shadowRoot).toBeNull();
  });
}

it("also isolates a client module from Delegation's shadow root", async () => {
  const view = open("/my/availability");
  await waitFor(() => expect(host(view, "delegation").shadowRoot?.textContent).toBe("Availability"));
  const oldHost = host(view, "delegation");
  fireEvent.click(screen.getByRole("link", { name: "Client 360", exact: true }));
  await screen.findByRole("heading", { name: "Client 360" });
  expect(host(view, "client-360")).not.toBe(oldHost);
  expect(host(view, "client-360").shadowRoot).toBeNull();
});

it("preserves same-module account routes and Back navigation across shadow modules", async () => {
  const view = open("/clients/360");
  await screen.findByRole("heading", { name: "Client 360" });
  const clientHost = host(view, "client-360");
  fireEvent.click(screen.getByRole("link", { name: "Account details" }));
  await waitFor(() => expect(screen.getByRole("heading", { name: "Client 360" })).toHaveAttribute("data-path", "/clients/360/account-details/101"));
  expect(host(view, "client-360")).toBe(clientHost);
  fireEvent.click(screen.getByRole("link", { name: "Workbench", exact: true }));
  await waitFor(() => expect(host(view, "cases").shadowRoot?.textContent).toBe("Workbench"));
  fireEvent.click(screen.getByRole("button", { name: "Back" }));
  await waitFor(() => expect(screen.getByRole("heading", { name: "Client 360" })).toHaveAttribute("data-path", "/clients/360/account-details/101"));
  expect(host(view, "client-360").shadowRoot).toBeNull();
});

it("does not mount a late previous module into the new module's host", async () => {
  const stale = remote("cases");
  let resolvePrevious!: (value: typeof stale) => void;
  load.mockImplementationOnce(() => new Promise(resolve => { resolvePrevious = resolve; }));
  const view = open("/workflow/cases");
  fireEvent.click(screen.getByRole("link", { name: "Master Search", exact: true }));
  await screen.findByRole("heading", { name: "Master Search" });
  resolvePrevious(stale);
  await waitFor(() => expect(host(view, "master-search")).not.toBeNull());
  expect(stale.mount).not.toHaveBeenCalled();
  expect(host(view, "master-search").shadowRoot).toBeNull();
});
