import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import DailyProcessing from "./DailyProcessing";

afterEach(cleanup);

const endpoint = "/admin/daily-processing";
const snapshot = {
  environment: "Local", available: true, canTrigger: true, checkedAt: "2026-12-08T02:15:00Z",
  jobs: [
    { id: "gold", label: "Gold refresh", status: "succeeded", canRun: true, schedule: "Weekdays",
      runs: [{ id: "gold-1", startedAt: "2026-12-08T02:00:00Z", status: "succeeded", origin: "Scheduled" }] },
    { id: "pdpa", label: "PDPA processing", status: "failed", canRun: true, schedule: "After CDB",
      runs: [
        { id: "pdpa-1", startedAt: "2026-12-08T02:10:00Z", status: "failed", origin: "Scheduled" },
        { id: "pdpa-2", startedAt: "2026-12-07T02:10:00Z", status: "succeeded", origin: "Scheduled" },
      ] },
  ],
  freshness: [{ id: "pdpa", name: "Regulatory Services · PDPA", status: "behind", evidence: "Committed processing batch" }],
};

it("shows job history and diagnostics, then confirms one manual run", async () => {
  const api = {
    get: vi.fn(async (path: string) => ({ data: path === endpoint ? snapshot : { lines: ["SQLSTATE 42501"] } })),
    post: vi.fn(async () => ({ data: { status: "queued" } })),
  };
  render(<DailyProcessing apiClient={api}/>);
  const row = await screen.findByRole("row", { name: /PDPA processing/ });
  fireEvent.click(within(row).getByRole("button", { name: "View runs" }));
  const [firstLog, secondLog] = screen.getAllByRole("button", { name: "View log" });
  fireEvent.click(firstLog);
  const entry = await screen.findByText("SQLSTATE 42501");
  expect(entry.closest("tr")).toBe(firstLog.closest("tr")?.nextElementSibling);
  expect(entry.closest("tr")?.nextElementSibling).toBe(secondLog.closest("tr"));
  expect(api.get).toHaveBeenCalledWith(endpoint + "/jobs/pdpa/runs/pdpa-1/log", expect.any(Object));
  fireEvent.click(screen.getByRole("button", { name: "Hide log" }));
  expect(screen.queryByText("SQLSTATE 42501")).toBeNull();
  expect(screen.getByText("Behind")).toBeTruthy();
  fireEvent.click(within(row).getByRole("button", { name: "Run PDPA processing" }));
  expect(api.post).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Confirm run" }));
  expect(await screen.findByText(/PDPA processing was requested/)).toBeTruthy();
  expect(api.post).toHaveBeenCalledExactlyOnceWith(endpoint + "/jobs/pdpa/runs", {});
});

it("omits the manual action for an administrator with read access only", async () => {
  const api = { get: vi.fn(async () => ({ data: { ...snapshot, canTrigger: false } })), post: vi.fn() };
  render(<DailyProcessing apiClient={api}/>);
  await screen.findByRole("row", { name: /Gold refresh/ });
  expect(screen.queryByRole("button", { name: /Run Gold refresh/ })).toBeNull();
});

it("shows the failing stage, explanation and check beside its code", async () => {
  const diagnostics = { lines: ["Exit code 1", "Grant reader access failed (42704)."], entries: [
    { stage: "Grant reader access", code: "42704",
      description: "PostgreSQL could not find a required object.",
      nextStep: "Check that the reader roles exist in the target database." },
  ] };
  const api = { get: vi.fn(async (path: string) => ({ data: path === endpoint ? snapshot : diagnostics })) };
  render(<DailyProcessing apiClient={api}/>);
  const view = (await screen.findAllByRole("button", { name: "View log" }))[0];
  fireEvent.click(view);
  const row = view.closest("tr")?.nextElementSibling as HTMLElement;
  expect(await within(row).findByText("Grant reader access")).toBeTruthy();
  expect(within(row).getByText("42704")).toBeTruthy();
  expect(within(row).getByText("PostgreSQL could not find a required object.")).toBeTruthy();
  expect(within(row).getByText("Check that the reader roles exist in the target database.")).toBeTruthy();
  expect(within(row).getByText("Recorded messages")).toBeTruthy();
});

it("requires a recovery preview and submits only its version after confirmation", async () => {
  const path = endpoint + "/jobs/pdpa/runs/pdpa-1/recovery";
  const preview = { state: "ready", missedAt: "2026-12-07T02:10:00Z", laterSuccess: "2026-12-08T02:30:00Z",
    goldPublication: "2026-12-09T02:05:00Z", detail: "Only outstanding work is eligible.", version: "example-version" };
  const api = { get: vi.fn(async (url: string) => ({ data: url === path ? preview : snapshot })),
    post: vi.fn(async () => ({ data: { status: "queued" } })) };
  render(<DailyProcessing apiClient={api}/>);
  fireEvent.click(within(await screen.findByRole("row", { name: /PDPA processing/ })).getByRole("button", { name: "View runs" }));
  fireEvent.click(screen.getByRole("button", { name: "Recover missed processing" }));
  const panel = await screen.findByRole("region", { name: "Recovery preview" });
  expect(await within(panel).findByText("Later successful run")).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
  fireEvent.click(within(panel).getByRole("button", { name: "Confirm recovery" }));
  expect(await screen.findByText(/PDPA processing recovery was requested/)).toBeTruthy();
  expect(api.post).toHaveBeenCalledExactlyOnceWith(path, { version: "example-version" });
});
