import React from "react";
import { afterEach, expect, test, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import PifReviewModule from "../src/PifReviewModule";

afterEach(cleanup);
const order = { id: "order-1", caseNumber: "PIF-TEST-1", status: "SUBMITTED", version: 1,
  trName: "Example TR", trEmail: "tr@example.com", subject: "Example order", clientNames: ["Example client"] };
function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
}
function client(items = [order]) {
  return {
    get: vi.fn(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: true } :
      path.endsWith("/ops-orders") ? items : path.includes("?") ? { items: [], totalElements: 0 } :
      { ...order, status: "CANCELLED", history: ["SENT_MANUALLY", "RETURN_NOTICE_MANUAL", "OPS_RETRY", "CANCELLED"]
        .map(eventType => ({ eventType, actor: "ops", details: { note: "Example note" } })) } })),
    post: vi.fn(async () => ({ data: { ...order, status: "SENT" } })),
  };
}
async function open(apiClient) {
  render(<PifReviewModule apiClient={apiClient} />);
  fireEvent.click(await screen.findByRole("button", { name: "Show PIF ops" }));
  return screen.findByRole("form", { name: "Ops decision for PIF-TEST-1" });
}

test("a caller without the PIF ops role is not offered the ops panel", async () => {
  const api = client();
  const original = api.get.getMockImplementation();
  api.get.mockImplementation(path => path.endsWith("/config") ? Promise.resolve({ data: { canOpsDecide: false } }) : original(path));
  render(<PifReviewModule apiClient={api} />);
  expect(await screen.findByText(/No PIF orders match/)).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Show PIF ops" })).toBeNull();
  expect(api.get).not.toHaveBeenCalledWith(expect.stringContaining("/ops-orders"), expect.anything());
});

function reviewClient(canDecide) {
  const waiting = { ...order, status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  return {
    get: vi.fn(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: false } :
      path.endsWith("/access") ? { canDecide } : path.includes("?") ? { items: [waiting], totalElements: 1 } : waiting })),
    post: vi.fn(), put: vi.fn(),
  };
}

test("the order's TR can submit it but nobody is offered Return", async () => {
  const api = reviewClient(true);
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  expect(await screen.findByRole("button", { name: "Submit" })).toBeTruthy();
  expect(api.get).toHaveBeenCalledWith("/pif-test/reviews/orders/order-1/access", expect.anything());
  expect(screen.queryByRole("button", { name: "Return" })).toBeNull();
  expect(screen.queryByLabelText(/Return note/)).toBeNull();
});

test.each(["PREVIEW_REQUIRED", "PREVIEW_OUTDATED"])("Submit requires a complete preview and %s requires a new preview", async code => {
  const api = reviewClient(true);
  const result = { emails: [{ subject: "Fixture preview" }], templateVersions: { "pif-client": 2 }, problems: [] };
  api.post.mockResolvedValueOnce({ data: result })
    .mockResolvedValueOnce({ data: { ...result, approvalToken: "incomplete", problems: [{ message: "Missing recipient" }] } })
    .mockResolvedValueOnce({ data: { ...result, approvalToken: "approved" } })
    .mockRejectedValueOnce({ response: { status: 409, data: { code, message: "A fresh preview is required" } } });
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));

  const preview = await screen.findByRole("button", { name: "Preview emails" });
  const submit = screen.getByRole("button", { name: "Submit" });
  fireEvent.click(preview);
  await screen.findByText("Fixture preview");
  expect(submit.disabled).toBe(true);
  fireEvent.click(preview);
  await screen.findByText(/Missing recipient/);
  expect(submit.disabled).toBe(true);
  fireEvent.click(preview);
  await waitFor(() => expect(submit.disabled).toBe(false));
  fireEvent.click(submit);
  await screen.findByText(/A fresh preview is required.*Preview the emails again/);
  expect(screen.queryByText("Fixture preview")).toBeNull();
  expect(submit.disabled).toBe(true);
});

test("failed re-preview clears prior approval and a saved decision can retry with its original approval", async () => {
  const api = reviewClient(true);
  const previewResult = { emails: [{ subject: "Fixture preview" }], templateVersions: {}, approvalToken: "approved" };
  api.post.mockResolvedValueOnce({ data: previewResult })
    .mockRejectedValueOnce(new Error("Preview unavailable"))
    .mockResolvedValueOnce({ data: previewResult })
    .mockRejectedValueOnce({ response: { status: 502, data: { code: "WORKFLOW_NOT_UPDATED", message: "Decision saved" } } })
    .mockResolvedValueOnce({ data: { ...order, history: [] } });
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));

  const preview = await screen.findByRole("button", { name: "Preview emails" });
  const submit = screen.getByRole("button", { name: "Submit" });
  fireEvent.click(preview);
  await waitFor(() => expect(submit.disabled).toBe(false));
  fireEvent.click(preview);
  await screen.findByText("Preview unavailable");
  expect(screen.queryByText("Fixture preview")).toBeNull();
  expect(submit.disabled).toBe(true);
  fireEvent.click(preview);
  await waitFor(() => expect(submit.disabled).toBe(false));
  fireEvent.click(submit);
  await screen.findByText(/Decision saved.*Press Submit again/);
  expect(submit.disabled).toBe(false);
  fireEvent.click(submit);
  await screen.findByText("Decision submitted.");
  expect(api.post.mock.calls.slice(-2).map(([, body]) => body)).toEqual([
    { version: 1, templateVersions: {}, approvalToken: "approved" },
    { version: 1, templateVersions: {}, approvalToken: "approved" },
  ]);
});

test("anyone but the order's TR sees it read-only and is told why", async () => {
  render(<PifReviewModule apiClient={reviewClient(false)} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  expect(await screen.findByText(/authorized uploader may edit this review draft/i)).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Submit" })).toBeNull();
});

test("page-zero Refresh performs a new orders read", async () => {
  const api = reviewClient(true);
  render(<PifReviewModule apiClient={api} />);
  await screen.findByText("PIF-TEST-1");
  const before = api.get.mock.calls.filter(([path]) => path.includes("/orders?")).length;
  fireEvent.click(screen.getByRole("button", { name: "Refresh" }));
  await waitFor(() => expect(api.get.mock.calls.filter(([path]) => path.includes("/orders?")).length).toBe(before + 1));
});

test("a late action response for order A cannot overwrite selected order B", async () => {
  const first = { ...order, id: "order-1", caseNumber: "PIF-TEST-1", status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  const second = { ...order, id: "order-2", caseNumber: "PIF-TEST-2", status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  let resolvePreview;
  const api = {
    get: vi.fn(async path => {
      if (path.endsWith("/config")) return { data: { canOpsDecide: false } };
      if (path.endsWith("/access")) return { data: { canDecide: true } };
      if (path.includes("?")) return { data: { items: [first, second], totalElements: 2 } };
      return { data: path.endsWith("order-2") ? second : first };
    }),
    post: vi.fn(() => new Promise(resolve => { resolvePreview = resolve; })),
    put: vi.fn(),
  };
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  fireEvent.click(await screen.findByRole("button", { name: "Preview emails" }));
  fireEvent.click(screen.getByRole("button", { name: "PIF-TEST-2" }));
  resolvePreview({ data: { emails: [{ subject: "Late preview of order A" }], approvalToken: "stale" } });
  expect(await screen.findByText(/ID order-2/)).toBeTruthy();
  expect(screen.queryByText("Late preview of order A")).toBeNull();
  expect(screen.getByRole("button", { name: "Submit" }).disabled).toBe(true);
});

test("late detail and access responses for A cannot overwrite selected order B", async () => {
  const first = { ...order, id: "order-1", caseNumber: "PIF-TEST-1", status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  const second = { ...order, id: "order-2", caseNumber: "PIF-TEST-2", status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  const aDetail = deferred();
  const aAccess = deferred();
  const bDetail = deferred();
  const bAccess = deferred();
  const api = {
    get: vi.fn(path => {
      if (path.endsWith("/config")) return Promise.resolve({ data: { canOpsDecide: false } });
      if (path.includes("?")) return Promise.resolve({ data: { items: [first, second], totalElements: 2 } });
      if (path.endsWith("/access")) return path.includes("order-1") ? aAccess.promise : bAccess.promise;
      return path.endsWith("order-1") ? aDetail.promise : bDetail.promise;
    }),
    post: vi.fn(),
    put: vi.fn(),
  };
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  fireEvent.click(screen.getByRole("button", { name: "PIF-TEST-2" }));
  await act(async () => {
    bDetail.resolve({ data: second });
    bAccess.resolve({ data: { canDecide: false } });
  });
  expect(await screen.findByText(/ID order-2/)).toBeTruthy();
  expect(await screen.findByText(/authorized uploader may edit this review draft/i)).toBeTruthy();
  await act(async () => {
    aDetail.resolve({ data: { ...first, fields: [{ key: "stale", value: "ignored" }] } });
    aAccess.reject({ response: { status: 503, data: { code: "STALE_ACCESS", message: "stale access error" } } });
  });
  expect(screen.getByText(/ID order-2/)).toBeTruthy();
  expect(screen.queryByText("STALE_ACCESS")).toBeNull();
  expect(screen.queryByRole("button", { name: "Preview emails" })).toBeNull();
});

test("same-ID retry ignores the prior access response", async () => {
  const waiting = { ...order, status: "AWAITING_VERIFICATION", trCode: null, fields: [], clients: [], flags: [], history: [] };
  const firstDetail = deferred();
  const firstAccess = deferred();
  const retryDetail = deferred();
  const retryAccess = deferred();
  let detailCalls = 0;
  let accessCalls = 0;
  const api = {
    get: vi.fn(path => {
      if (path.endsWith("/config")) return Promise.resolve({ data: { canOpsDecide: false } });
      if (path.includes("?")) return Promise.resolve({ data: { items: [waiting], totalElements: 1 } });
      if (path.endsWith("/access")) return ++accessCalls === 1 ? firstAccess.promise : retryAccess.promise;
      return ++detailCalls === 1 ? firstDetail.promise : retryDetail.promise;
    }),
    post: vi.fn(),
    put: vi.fn(),
  };
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  firstDetail.reject({ response: { status: 503, data: { code: "STALE_DETAIL", message: "stale detail error" } } });
  expect(await screen.findByText(/Order could not be loaded/)).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Retry" }));
  await act(async () => {
    retryDetail.resolve({ data: waiting });
    retryAccess.resolve({ data: { canDecide: false } });
  });
  expect(await screen.findByText(/ID order-1/)).toBeTruthy();
  await act(async () => { firstAccess.resolve({ data: { canDecide: true } }); });
  expect(screen.queryByRole("button", { name: "Preview emails" })).toBeNull();
  expect(screen.queryByText("STALE_DETAIL")).toBeNull();
});

test("detail and access responses after unmount do not update the module", async () => {
  const detail = deferred();
  const access = deferred();
  const api = {
    get: vi.fn(path => path.endsWith("/config") ? Promise.resolve({ data: { canOpsDecide: false } }) :
      path.includes("?") ? Promise.resolve({ data: { items: [order], totalElements: 1 } }) :
      path.endsWith("/access") ? access.promise : detail.promise),
    post: vi.fn(),
    put: vi.fn(),
  };
  const view = render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  view.unmount();
  await act(async () => {
    detail.resolve({ data: order });
    access.resolve({ data: { canDecide: true } });
  });
});

test("a late config response after unmount does not update the module", async () => {
  const config = deferred();
  const api = {
    get: vi.fn(path => path.endsWith("/config") ? config.promise : Promise.resolve({ data: { items: [], totalElements: 0 } })),
    post: vi.fn(),
    put: vi.fn(),
  };
  const view = render(<PifReviewModule apiClient={api} />);
  view.unmount();
  await act(async () => { config.resolve({ data: { canOpsDecide: false } }); });
});

test("an ignored-abort old list response cannot replace a newer list", async () => {
  const oldList = deferred();
  const newList = deferred();
  let listCalls = 0;
  const oldOrder = { ...order, id: "order-1", caseNumber: "PIF-TEST-1" };
  const newOrder = { ...order, id: "order-2", caseNumber: "PIF-TEST-2" };
  const api = {
    get: vi.fn(path => {
      if (path.endsWith("/config")) return Promise.resolve({ data: { canOpsDecide: false } });
      if (path.includes("?")) return ++listCalls === 1 ? oldList.promise : newList.promise;
      return Promise.resolve(order);
    }),
    post: vi.fn(),
    put: vi.fn(),
  };
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("checkbox", { name: "CANCELLED" }));
  await waitFor(() => expect(listCalls).toBe(2));
  await act(async () => { newList.resolve({ data: { items: [newOrder], totalElements: 1 } }); });
  expect(await screen.findByRole("button", { name: "PIF-TEST-2" })).toBeTruthy();
  await act(async () => { oldList.resolve({ data: { items: [oldOrder], totalElements: 1 } }); });
  expect(screen.queryByRole("button", { name: "PIF-TEST-1" })).toBeNull();
  expect(screen.getByRole("button", { name: "PIF-TEST-2" })).toBeTruthy();
});

test("a canceled action-triggered list refresh settles instead of staying loading", async () => {
  const waiting = { ...order, status: "AWAITING_VERIFICATION", fields: [], clients: [], flags: [], history: [] };
  const api = reviewClient(true);
  let listCalls = 0;
  api.put.mockResolvedValue({ data: waiting });
  api.get.mockImplementation(async path => {
    if (path.endsWith("/config")) return { data: { canOpsDecide: false } };
    if (path.includes("?")) {
      listCalls += 1;
      if (listCalls > 1) throw { name: "AbortError", code: "ERR_CANCELED" };
      return { data: { items: [waiting], totalElements: 1 } };
    }
    return path.endsWith("/access") ? { data: { canDecide: true } } : { data: waiting };
  });
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  fireEvent.click(await screen.findByRole("button", { name: "Save changes" }));
  await waitFor(() => expect(listCalls).toBe(2));
  await waitFor(() => expect(screen.queryByText("Loading orders…")).toBeNull());
  expect(screen.getByRole("button", { name: "PIF-TEST-1" })).toBeTruthy();
});

test("Refresh from a later page requests page zero and ignores stale page results", async () => {
  const firstPage = { ...order, id: "order-1", caseNumber: "PIF-TEST-1" };
  const laterPage = { ...order, id: "order-2", caseNumber: "PIF-TEST-2" };
  const api = reviewClient(true);
  api.get.mockImplementation(async path => {
    if (path.endsWith("/config")) return { data: { canOpsDecide: false } };
    if (path.includes("page=1")) return { data: { items: [laterPage], totalElements: 50, page: 1, size: 25 } };
    if (path.includes("?")) return { data: { items: [firstPage], totalElements: 50, page: 0, size: 25 } };
    return firstPage;
  });
  render(<PifReviewModule apiClient={api} />);
  await screen.findByRole("button", { name: "PIF-TEST-1" });
  fireEvent.click(screen.getByRole("button", { name: "Next" }));
  await screen.findByRole("button", { name: "PIF-TEST-2" });
  fireEvent.click(screen.getByRole("button", { name: "Refresh" }));
  await waitFor(() => expect(screen.getByRole("button", { name: "PIF-TEST-1" })).toBeTruthy());
  expect(screen.getByText(/Page 1/)).toBeTruthy();
  expect(api.get.mock.calls.some(([path]) => path.includes("page=0"))).toBe(true);
});

test("access failure offers retry and then allows the authorized uploader to edit", async () => {
  const api = reviewClient(true);
  let accessCalls = 0;
  api.get.mockImplementation(async path => {
    if (path.endsWith("/config")) return { data: { canOpsDecide: false } };
    if (path.endsWith("/access")) {
      accessCalls += 1;
      if (accessCalls === 1) throw { response: { status: 503, data: { code: "ACCESS_UNAVAILABLE", message: "Access unavailable" } } };
      return { data: { canDecide: true } };
    }
    return path.includes("?") ? { data: { items: [{ ...order, status: "AWAITING_VERIFICATION", trCode: null }], totalElements: 1 } } :
      { data: { ...order, status: "AWAITING_VERIFICATION", trCode: null, fields: [], clients: [], flags: [], history: [] } };
  });
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  expect(await screen.findByText("Access unavailable")).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Retry" }));
  expect(await screen.findByRole("button", { name: "Preview emails" })).toBeTruthy();
  expect(screen.getAllByText("Unassigned").length).toBeGreaterThan(0);
  expect(screen.getAllByText("Dealer ownership pending").length).toBeGreaterThan(0);
  expect(accessCalls).toBe(2);
});

test("unresolved ownership flag is visible and keeps Submit blocked", async () => {
  const api = reviewClient(true);
  const unresolved = { ...order, status: "AWAITING_VERIFICATION", trCode: null, fields: [], clients: [],
    flags: [{ code: "SENDER_OWNERSHIP_UNRESOLVED", blocking: true, message: "Dealer ownership is unresolved" }],
    canSubmit: false, history: [] };
  api.get.mockImplementation(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: false } :
    path.endsWith("/access") ? { canDecide: true } : path.includes("?") ? { items: [unresolved], totalElements: 1 } : unresolved }));
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  expect(await screen.findByText("SENDER_OWNERSHIP_UNRESOLVED")).toBeTruthy();
  const submit = await screen.findByRole("button", { name: "Submit" });
  expect(submit.disabled).toBe(true);
  expect(screen.getByText("Submit is blocked by the validation flags above.")).toBeTruthy();
});

test("ops shows both timeout steps and describes what manual handling does", async () => {
  const api = client([order, { ...order, id: "order-2", caseNumber: "PIF-TEST-2", status: "RETURNED" }]);
  await open(api);
  expect(await screen.findByText("Timed-out step: send")).toBeTruthy();
  expect(screen.getByText("Timed-out step: return notice")).toBeTruthy();
  expect(screen.getByText(/emails were sent by hand/)).toBeTruthy();
  expect(screen.getByText(/TR was told by hand/)).toBeTruthy();
});

test.each(["Retry", "Mark handled"])("%s sends a required note then refreshes the ops list", async choice => {
  const api = client();
  const form = await open(api);
  fireEvent.click(within(form).getByLabelText(choice));
  fireEvent.submit(form);
  expect(await within(form).findByRole("alert")).toHaveProperty("textContent", expect.stringMatching(/note is required/i));
  expect(api.post).not.toHaveBeenCalled();
  fireEvent.change(within(form).getByLabelText(/Decision note/), { target: { value: "  Handled at the desk  " } });
  api.get.mockImplementation(async path => ({ data: path.endsWith("/ops-orders") ? [] : { items: [] } }));
  fireEvent.submit(form);
  await waitFor(() => expect(api.post).toHaveBeenCalledWith("/pif-test/reviews/orders/order-1/ops-decision",
    { outcome: choice === "Retry" ? "RETRY" : "MARK_HANDLED", note: "Handled at the desk" }));
  expect(await screen.findByText("No orders are waiting on PIF ops.")).toBeTruthy();
});

test("Cancel requires explicit confirmation and can be abandoned", async () => {
  const api = client();
  const form = await open(api);
  fireEvent.click(within(form).getByLabelText("Cancel order"));
  fireEvent.change(within(form).getByLabelText(/Decision note/), { target: { value: "Order withdrawn" } });
  fireEvent.submit(form);
  let dialog = await screen.findByRole("alertdialog");
  expect(api.post).not.toHaveBeenCalled();
  fireEvent.click(within(dialog).getByRole("button", { name: "Keep order" }));
  expect(screen.queryByRole("alertdialog")).toBeNull();
  fireEvent.submit(form);
  dialog = await screen.findByRole("alertdialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Confirm cancellation" }));
  await waitFor(() => expect(api.post).toHaveBeenCalledWith(expect.any(String), { outcome: "CANCEL", note: "Order withdrawn" }));
});

test("a saved decision failure preserves the exact request for retry", async () => {
  const api = client();
  api.post.mockRejectedValueOnce({ response: { status: 502, data: { code: "WORKFLOW_NOT_UPDATED", message: "Workflow unavailable" } } });
  const form = await open(api);
  fireEvent.click(within(form).getByLabelText("Mark handled"));
  const note = within(form).getByLabelText(/Decision note/);
  fireEvent.change(note, { target: { value: "Sent by hand" } });
  fireEvent.submit(form);
  expect(await within(form).findByRole("alert")).toHaveProperty("textContent", expect.stringMatching(/send the same decision again/i));
  expect(note.disabled).toBe(true);
  expect(within(form).getByLabelText("Retry").matches(":disabled")).toBe(true);
  fireEvent.click(within(form).getByRole("button", { name: "Send same decision again" }));
  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(2));
  expect(api.post.mock.calls[1]).toEqual(api.post.mock.calls[0]);
});

test.each([[403, "OPS_NOT_ALLOWED", "Only PIF ops members may decide"],
  [400, "OPS_NOTE_REQUIRED", "Say why in a note"],
  [409, "ORDER_NOT_WAITING_ON_OPS", "This order no longer waits on ops"]])(
  "ops displays the server's %s error without losing the note", async (status, code, message) => {
    const api = client();
    api.post.mockRejectedValue({ response: { status, data: { code, message } } });
    const form = await open(api);
    const note = within(form).getByLabelText(/Decision note/);
    fireEvent.change(note, { target: { value: "Broker unavailable" } });
    fireEvent.submit(form);
    expect(await within(form).findByRole("alert")).toHaveProperty("textContent", expect.stringContaining(message));
    expect(note.value).toBe("Broker unavailable");
  });

test("ops distinguishes a failed list from an empty list and supports refresh", async () => {
  const api = client();
  const original = api.get.getMockImplementation();
  api.get.mockImplementation(path => path.endsWith("/ops-orders") ? Promise.reject({ response: { status: 503, data: { message: "Workflow unavailable" } } }) : original(path));
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByRole("button", { name: "Show PIF ops" }));
  expect(await screen.findByText("Workflow unavailable")).toBeTruthy();
  expect(screen.queryByText("No orders are waiting on PIF ops.")).toBeNull();
  api.get.mockImplementation(async () => ({ data: [] }));
  fireEvent.click(screen.getByRole("button", { name: "Refresh PIF ops" }));
  expect(await screen.findByText("No orders are waiting on PIF ops.")).toBeTruthy();
});

test("cancelled orders are selectable in the filter and show ops audit entries", async () => {
  const api = client();
  const original = api.get.getMockImplementation();
  api.get.mockImplementation(path => path.includes("?") ? Promise.resolve({ data: { items: [{ ...order, status: "CANCELLED" }], totalElements: 1 } }) : original(path));
  render(<PifReviewModule apiClient={api} />);
  fireEvent.click(await screen.findByLabelText("CANCELLED"));
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  for (const event of ["SENT_MANUALLY", "RETURN_NOTICE_MANUAL", "OPS_RETRY"]) expect(await screen.findByText(event)).toBeTruthy();
  expect(screen.getByRole("heading", { name: "Audit history" })).toBeTruthy();
});
