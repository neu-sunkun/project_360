import React from "react";
import { afterEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import PifReviewModule from "../src/PifReviewModule";
import SampleUpload from "../src/SampleUpload";
import { createScopedApiClient } from "../src/contracts.js";
import definition from "../mfe.config.json";

const clients = [];
afterEach(() => {
  cleanup();
  clients.splice(0).forEach(client => client.dispose());
});

function client() {
  return {
    get: vi.fn(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: false } :
      path.includes("/intake/emails/") ? { outcome: "ACCEPTED", extractionStatus: "DONE", orderId: "order-1" } :
      { items: [], totalElements: 0 } })),
    post: vi.fn(),
    put: vi.fn(),
  };
}
const file = name => new File(["synthetic"], name, { type: "" });

test("testers upload sample .eml/.msg files one at a time and see each file's outcome", async () => {
  const api = client();
  api.post
    .mockResolvedValueOnce({ data: { inboundEmailId: 1, outcome: "ACCEPTED" } })
    .mockResolvedValueOnce({ data: { inboundEmailId: 2, outcome: "REJECTED", rejectionCode: "SENDER_NOT_AUTHENTICATED",
      rejectionReason: "Exchange did not authenticate the sender" } })
    .mockRejectedValueOnce({ response: { status: 400, data: { code: "MSG_HEADERS_MISSING",
      message: "The .msg kept no internet headers, so its sender cannot be checked; upload the .eml instead" } } });
  const scoped = createScopedApiClient(api, definition.apiPrefixes);
  clients.push(scoped);
  render(<PifReviewModule apiClient={scoped.apiClient} />);
  const files = [file("a.eml"), file("b.msg"), file("c.msg")];

  fireEvent.change(await screen.findByLabelText("Upload sample emails (.eml or .msg)"), { target: { files } });

  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(3));
  files.forEach((sample, index) => expect(api.post.mock.calls[index])
    .toEqual(["/pif-test/intake/emails", sample, {
      headers: { "Content-Type": "application/octet-stream" }, signal: expect.any(AbortSignal),
    }]));
  expect(await screen.findByText("a.eml: order draft is ready for review. Ownership status is shown in the review."))
    .toBeTruthy();
  expect(screen.getByText("b.msg: rejected, SENDER_NOT_AUTHENTICATED: Exchange did not authenticate the sender"))
    .toBeTruthy();
  expect(await screen.findByText(/c\.msg: MSG_HEADERS_MISSING: The \.msg kept no internet headers/)).toBeTruthy();
  await waitFor(() => expect(api.get.mock.calls.filter(([path]) => path.includes("/orders?")).length).toBeGreaterThan(1));
});

test("an abort-ignoring old upload cannot append to a newer upload generation", async () => {
  const api = client();
  const onOrderReady = vi.fn();
  let resolveOld;
  api.post.mockImplementation((_path, file) => file.name === "old.eml"
    ? new Promise(resolve => { resolveOld = resolve; })
    : Promise.resolve({ data: { outcome: "REJECTED", rejectionCode: "NEW_REJECTED", rejectionReason: "new upload" } }));
  render(<SampleUpload apiClient={api} onOrderReady={onOrderReady} />);
  const input = await screen.findByLabelText("Upload sample emails (.eml or .msg)");
  fireEvent.change(input, { target: { files: [file("old.eml")] } });
  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(1));
  fireEvent.change(input, { target: { files: [file("new.eml")] } });
  resolveOld({ data: { outcome: "ACCEPTED", inboundEmailId: 99 } });
  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(2));
  expect(screen.queryByText(/old\.eml/)).toBeNull();
  expect(await screen.findByText("new.eml: rejected, NEW_REJECTED: new upload")).toBeTruthy();
  expect(onOrderReady).not.toHaveBeenCalled();
});

test("unmount prevents a late upload response from updating the old screen", async () => {
  const api = client();
  const onOrderReady = vi.fn();
  let resolvePost;
  api.post.mockImplementation(() => new Promise(resolve => { resolvePost = resolve; }));
  const view = render(<SampleUpload apiClient={api} onOrderReady={onOrderReady} />);
  const input = await screen.findByLabelText("Upload sample emails (.eml or .msg)");
  fireEvent.change(input, { target: { files: [file("late.eml")] } });
  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(1));
  view.unmount();
  resolvePost({ data: { outcome: "ACCEPTED", inboundEmailId: 44 } });
  await Promise.resolve();
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(onOrderReady).not.toHaveBeenCalled();
});

test("failed intake status exposes a same-id status retry", async () => {
  const api = client();
  api.post.mockResolvedValue({ data: { outcome: "ACCEPTED", inboundEmailId: 42 } });
  api.get.mockImplementation(async path => path.endsWith("/config") ? { data: { canOpsDecide: false } } :
    path.includes("/intake/emails/") ? { data: { outcome: "ACCEPTED", extractionStatus: "FAILED" } } :
    { items: [], totalElements: 0 });
  render(<PifReviewModule apiClient={api} />);
  fireEvent.change(await screen.findByLabelText("Upload sample emails (.eml or .msg)"), { target: { files: [file("failed.eml")] } });
  const retry = await screen.findByRole("button", { name: "Retry status" }, { timeout: 10000 });
  const before = api.get.mock.calls.filter(([path]) => path.includes("/intake/emails/" )).length;
  fireEvent.click(retry);
  await waitFor(() => expect(api.get.mock.calls.filter(([path]) => path.includes("/intake/emails/" )).length).toBeGreaterThan(before), { timeout: 10000 });
});
