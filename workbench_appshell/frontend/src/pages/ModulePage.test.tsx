import { cleanup, render, screen } from "@testing-library/react";
import { MemoryRouter, Outlet, Route, Routes } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import ModulePage from "./ModulePage";

vi.mock("../modules/FederatedModule", () => ({
  default: ({ moduleKey, pathname, fullHeight }: { moduleKey: string; pathname: string; fullHeight: boolean }) =>
    <div data-testid="remote-screen" data-path={pathname} data-full-height={String(fullHeight)}>{moduleKey}</div>,
}));
vi.mock("../../flowable/workflow-platform/src/WorkbenchWorkflowRoutes", () => ({
  default: () => <div data-testid="workflow-screen">Workflow screen</div>,
}));

afterEach(cleanup);

function open(path: string, modules: object[]) {
  render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/" element={<Outlet context={{ apiClient: {}, roles: ["sup"], modules }} />}>
      <Route path="*" element={<ModulePage />} />
    </Route>
  </Routes></MemoryRouter>);
}

it("shows a themed coming-soon page for each generic module type without developer instructions", () => {
  for (const type of ["internal", "workflow", "microservice"]) {
    open("/planned", [{ key: "planned", path: "/planned", label: "Client Requests", type }]);
    expect(screen.getByRole("heading", { name: "Client Requests" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Feature Coming Soon" })).toBeInTheDocument();
    expect(screen.getByText("This module is planned for a future release.")).toBeInTheDocument();
    expect(screen.getByText("Thank you for your patience.")).toBeInTheDocument();
    expect(screen.queryByText(/modules\.json|independently-deployed remote/)).not.toBeInTheDocument();
    cleanup();
  }
});

it("keeps real federated screens and longest-route matching unchanged", () => {
  open("/clients/360/account-details/101", [
    { key: "clients", path: "/clients", label: "Clients", type: "internal" },
    { key: "client-360", path: "/clients/360", label: "Client 360", type: "federated" },
  ]);
  expect(screen.getByTestId("remote-screen")).toHaveTextContent("client-360");
  expect(screen.queryByText("Feature Coming Soon")).not.toBeInTheDocument();
});

it("keeps implemented local Workflow and Email pages unchanged", async () => {
  for (const path of ["/workflow/workflows", "/workflow/email-templates"]) {
    open(path, [{ key: "local-workflow", path, type: "local", appId: "workflow-platform" }]);
    expect(await screen.findByTestId("workflow-screen")).toBeInTheDocument();
    expect(screen.queryByTestId("remote-screen")).not.toBeInTheDocument();
    expect(screen.queryByText("Feature Coming Soon")).not.toBeInTheDocument();
    cleanup();
  }
});

it("preserves the Cases remote's query, hash and full-height workspace", () => {
  open("/workflow/cases/7?tab=history#event", [{ key: "cases", path: "/workflow/cases", type: "federated" }]);
  expect(screen.getByTestId("remote-screen")).toHaveAttribute("data-path", "/workflow/cases/7?tab=history#event");
  expect(screen.getByTestId("remote-screen")).toHaveAttribute("data-full-height", "true");
});

it("preserves PIF Review MFE navigation and sizing", () => {
  open("/orders/pif-review", [{ key: "pif-review", path: "/orders/pif-review", type: "federated" }]);
  expect(screen.getByTestId("remote-screen")).toHaveAttribute("data-path", "/orders/pif-review");
  expect(screen.getByTestId("remote-screen")).toHaveAttribute("data-full-height", "false");
});

it("does not misrepresent an unregistered route as a planned feature", () => {
  open("/unknown", []);
  expect(screen.getByText("No module is registered for this path.")).toBeInTheDocument();
  expect(screen.queryByText("Feature Coming Soon")).not.toBeInTheDocument();
});

it("keeps Process Execution accessible by module links when it is hidden from navigation", async () => {
  open("/workflow/processes/process-7", [{
    key: "admin-processes",
    path: "/workflow/processes",
    type: "local",
    appId: "workflow-platform",
    showInNavigation: false,
  }]);
  expect(await screen.findByTestId("workflow-screen")).toBeInTheDocument();
});
