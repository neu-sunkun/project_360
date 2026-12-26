import React from "react";
import { afterEach, expect, test, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import PifReviewModule from "../src/PifReviewModule";

afterEach(cleanup);

// The batch test's fields, as pif-service returns them in modelFields (ModelFields.FIELDS).
const modelFields = [
  ["structureType", "Structure Type"], ["underlyingAssets", "Underlying Asset(s)"],
  ["sharesOrNotional", "Number of Shares / Notional"], ["initialSpotReferencePrice", "Initial Spot Reference Price"],
  ["strikeLevel", "Strike Level"], ["tenor", "Tenor"], ["couponRate", "Coupon Rate"], ["clientId", "Client ID"],
].map(([key, label]) => ({ key, label, description: label, allowed: [] }));
const values = {
  structureType: "FCN", underlyingAssets: "FUTU US", sharesOrNotional: "USD 150,000",
  initialSpotReferencePrice: "142.30", strikeLevel: "80.00%", tenor: "6", couponRate: null, clientId: "1000123",
};
const order = { id: "order-1", caseNumber: "PIF-TEST-1", status: "AWAITING_VERIFICATION", version: 3,
  trName: "Example TR", trCode: "TR101", trEmail: "tr@example.com", subject: "Example order", clientNames: ["Example client"] };
const detail = { ...order, fields: [], modelFields, underlyings: [], history: [],
  clients: [{ accountNumber: "1000123", name: "Example client", email: "client@example.com", currency: null,
    amount: 150000, ownership: "OWN_TR", registered: true }],
  modelClients: [{ clientKey: "client-0", values, originalValues: values, missing: ["couponRate"],
    sources: Object.fromEntries(Object.keys(values).map(key => [key, "MODEL"])) }],
  flags: [{ code: "MISSING_FIELD", field: "couponRate", message: "Example client: Coupon Rate is required", blocking: true }] };

function api() {
  return {
    get: vi.fn(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: false } :
      path.endsWith("/access") ? { canDecide: true } :
      path.includes("?") ? { items: [order], totalElements: 1 } : detail })),
    post: vi.fn(),
    put: vi.fn(async () => ({ data: detail })),
  };
}

test("a batch-extraction order shows the batch test's fields per client and no catalog fields", async () => {
  render(<PifReviewModule apiClient={api()} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));

  for (const field of modelFields) expect(await screen.findByLabelText(field.label)).toBeTruthy();
  expect(screen.getByLabelText("Structure Type").value).toBe("FCN");
  expect(screen.getByLabelText("Coupon Rate").value).toBe("");
  expect(screen.queryByLabelText(/^Issuer/)).toBeNull();
  expect(screen.queryByLabelText(/^Currency/)).toBeNull();
  expect(screen.queryByLabelText("Account number")).toBeNull();
  expect(screen.queryByLabelText("Amount")).toBeNull();
  expect(screen.queryByRole("button", { name: "Add client" })).toBeNull();
});

test("saving a batch-extraction order sends only each client's batch values", async () => {
  const client = api();
  render(<PifReviewModule apiClient={client} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));

  fireEvent.change(await screen.findByLabelText("Coupon Rate"), { target: { value: "10.00% p.a." } });
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

  await waitFor(() => expect(client.put).toHaveBeenCalled());
  const [path, body] = client.put.mock.calls[0];
  expect(path).toBe("/pif-test/reviews/orders/order-1/fields");
  expect(body).toEqual({ version: 3, modelClients: [{ clientKey: "client-0",
    values: { ...values, couponRate: "10.00% p.a." } }] });
});

test("preview uses the saved batch order and discards an in-flight preview when editing resumes", async () => {
  const client = api();
  let resolvePreview;
  client.post.mockImplementation(() => new Promise(resolve => { resolvePreview = resolve; }));
  const savedValues = { ...values, couponRate: "10.00% p.a." };
  client.put.mockResolvedValue({ data: { ...detail, version: 4, flags: [], modelClients: [
    { ...detail.modelClients[0], values: savedValues, missing: [] },
  ] } });
  render(<PifReviewModule apiClient={client} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));

  const coupon = await screen.findByLabelText("Coupon Rate");
  const preview = await screen.findByRole("button", { name: "Preview emails" });
  fireEvent.click(preview);
  expect(client.post).toHaveBeenLastCalledWith("/pif-test/reviews/orders/order-1/preview", {}, expect.anything());
  fireEvent.change(coupon, { target: { value: savedValues.couponRate } });
  expect(preview.disabled).toBe(true);
  expect(client.post.mock.calls[0][2].signal.aborted).toBe(true);
  await act(async () => resolvePreview({ data: { approvalToken: "stale-preview",
    emails: [{ subject: "Stale preview subject" }], templateVersions: {}, problems: [] } }));
  expect(screen.queryByText("Stale preview subject")).toBeNull();
  expect(screen.getByRole("button", { name: "Submit" }).disabled).toBe(true);

  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
  await waitFor(() => expect(preview.disabled).toBe(false));
  fireEvent.click(preview);
  await act(async () => resolvePreview({ data: { approvalToken: "saved-preview",
    emails: [{ subject: "Saved preview subject" }], templateVersions: { "pif-client": 2 }, problems: [] } }));
  expect(screen.getByText("Saved preview subject")).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Submit" }));
  expect(client.post).toHaveBeenLastCalledWith("/pif-test/reviews/orders/order-1/submit", {
    version: 4, templateVersions: { "pif-client": 2 }, approvalToken: "saved-preview",
  }, expect.anything());
});
