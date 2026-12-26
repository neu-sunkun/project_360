import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter, Outlet, useLocation, useNavigate } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { WorkbenchRoutes } from "./App";

vi.mock("./auth/KeycloakContext", () => ({ useKeycloakAuth: vi.fn() }));
vi.mock("./pages/WorkbenchLayout", () => ({
  default: () => <section aria-label="Workbench shell"><Outlet context={{
    apiClient: {}, roles: ["sup"], modules: [
      { key: "cases", label: "Workbench", path: "/workflow/cases", type: "federated", manifestUrl: "/ui/cases/manifest.json" },
      { key: "pif-review", label: "PIF Review", path: "/orders/pif-review", type: "federated", manifestUrl: "/modules/pif-review/manifest.json" },
    ],
  }} /></section>,
}));
vi.mock("./modules/FederatedModule", () => ({
  default: ({ moduleKey }: { moduleKey: string }) => <h1>{moduleKey === "cases" ? "Cases module" : "PIF Review module"}</h1>,
}));

function LocationControls() {
  const location = useLocation();
  const navigate = useNavigate();
  return <><output aria-label="Current route">{location.pathname + location.search + location.hash}</output>
    <button type="button" onClick={() => navigate(-1)}>Back</button></>;
}
function open(entries: string[]) {
  render(<MemoryRouter initialEntries={entries} initialIndex={entries.length - 1}>
    <LocationControls /><WorkbenchRoutes apiClient={{}} authAdapter={{}} />
  </MemoryRouter>);
}
afterEach(cleanup);

it("opens Cases inside the existing shell at the authenticated home entry", () => {
  open(["/"]);
  expect(screen.getByRole("heading", { name: "Cases module" })).toBeInTheDocument();
  expect(screen.getByRole("region", { name: "Workbench shell" })).toBeInTheDocument();
  expect(screen.getByLabelText("Current route")).toHaveTextContent("/workflow/cases");
});

it("preserves a direct case URL including query and hash", () => {
  open(["/workflow/cases/42?tab=history#approval"]);
  expect(screen.getByRole("heading", { name: "Cases module" })).toBeInTheDocument();
  expect(screen.getByLabelText("Current route")).toHaveTextContent("/workflow/cases/42?tab=history#approval");
});

it("preserves direct links to another module", () => {
  open(["/orders/pif-review?view=pending#details"]);
  expect(screen.getByRole("heading", { name: "PIF Review module" })).toBeInTheDocument();
  expect(screen.getByLabelText("Current route")).toHaveTextContent("/orders/pif-review?view=pending#details");
});

it("replaces the home entry so Back does not loop through the redirect", () => {
  open(["/orders/pif-review", "/"]);
  expect(screen.getByRole("heading", { name: "Cases module" })).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Back" }));
  expect(screen.getByRole("heading", { name: "PIF Review module" })).toBeInTheDocument();
  expect(screen.getByLabelText("Current route")).toHaveTextContent("/orders/pif-review");
});
