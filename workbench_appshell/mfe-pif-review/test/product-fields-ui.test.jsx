import React from "react";
import { afterEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import PifReviewModule from "../src/PifReviewModule";

afterEach(cleanup);

// pif-service's product catalog (ProductCatalog), as the review config and each model client carry it.
const codes = ["FCN", "SDFCN", "SDAC", "ACCU", "DECU", "BEN", "ELN", "PUT", "CALL", "TWINWIN", "PHOENIX", "DIGITAL", "DRAN"];
const field = (key, label) => ({ key, label, description: label, allowed: key === "structureType" ? codes : [] });
const productField = field("structureType", "Product");
const clientIdField = field("clientId", "Client ID");
const products = [
  { code: "FCN", name: "Fixed Coupon Note", fields: [productField, field("sharesOrNotional", "Notional"),
    field("couponRate", "Coupon % p.a."), clientIdField] },
  { code: "ACCU", name: "Accumulator", fields: [productField,
    field("sharesOrNotional", "No. of shares per day before leverage"), field("leverageFactor", "Leverage Factor"),
    clientIdField] },
  { code: "PUT", name: "Put Option", fields: [productField, field("sharesOrNotional", "Notional / no. of contracts"),
    field("clientPrice", "Client Price %"), clientIdField] },
];
const fieldsOf = code => products.find(product => product.code === code).fields;

const fcnValues = { structureType: "FCN", sharesOrNotional: "USD 150,000", couponRate: "16.57% p.a.",
  leverageFactor: null, clientPrice: null, clientId: "1000123" };
const accuValues = { structureType: "ACCU", sharesOrNotional: "2", couponRate: null, leverageFactor: "2",
  clientPrice: null, clientId: "1000456" };
const order = { id: "order-1", caseNumber: "PIF-TEST-1", status: "AWAITING_VERIFICATION", version: 3,
  trName: "Example TR", trCode: "TR101", trEmail: "tr@example.com", subject: "Example order", clientNames: ["A", "B"] };
const modelClient = (key, values) => ({ clientKey: key, values, originalValues: values, missing: [],
  sources: Object.fromEntries(Object.keys(values).map(k => [k, "MODEL"])), fields: fieldsOf(values.structureType) });
const detail = { ...order, fields: [], underlyings: [], history: [], flags: [],
  modelFields: [productField, field("sharesOrNotional", "Notional"), field("couponRate", "Coupon % p.a."),
    field("leverageFactor", "Leverage Factor"), clientIdField],
  clients: [
    { accountNumber: "1000123", name: "Lim Wei Jie", email: "lim@example.com", ownership: "OWN_TR", registered: true },
    { accountNumber: "1000456", name: "Tan Mei Ling", email: "tan@example.com", ownership: "OWN_TR", registered: true },
  ],
  modelClients: [modelClient("client-0", fcnValues), modelClient("client-1", accuValues)] };

function api() {
  return {
    get: vi.fn(async path => ({ data: path.endsWith("/config") ? { canOpsDecide: false, products } :
      path.endsWith("/access") ? { canDecide: true } :
      path.includes("?") ? { items: [order], totalElements: 1 } : detail })),
    post: vi.fn(),
    put: vi.fn(async () => ({ data: detail })),
  };
}

async function openOrder(client = api()) {
  render(<PifReviewModule apiClient={client} />);
  fireEvent.click(await screen.findByRole("button", { name: "PIF-TEST-1" }));
  return client;
}

test("each client shows its own product's fields under the product's labels", async () => {
  await openOrder();

  const fcn = await screen.findByRole("group", { name: "Lim Wei Jie" });
  const accumulator = screen.getByRole("group", { name: "Tan Mei Ling" });
  expect(within(fcn).getByLabelText("Notional").value).toBe("USD 150,000");
  expect(within(fcn).getByLabelText("Coupon % p.a.")).toBeTruthy();
  expect(within(fcn).queryByLabelText("Leverage Factor")).toBeNull();
  expect(within(accumulator).getByLabelText("No. of shares per day before leverage").value).toBe("2");
  expect(within(accumulator).getByLabelText("Leverage Factor").value).toBe("2");
  expect(within(accumulator).queryByLabelText("Coupon % p.a.")).toBeNull();
});

test("changing a client's product shows that product's fields at once", async () => {
  await openOrder();
  const accumulator = await screen.findByRole("group", { name: "Tan Mei Ling" });

  const product = within(accumulator).getByLabelText("Product");
  expect(product.tagName).toBe("SELECT");
  fireEvent.change(product, { target: { value: "PUT" } });

  expect(within(accumulator).getByLabelText("Notional / no. of contracts").value).toBe("2");
  expect(within(accumulator).getByLabelText("Client Price %").value).toBe("");
  expect(within(accumulator).queryByLabelText("Leverage Factor")).toBeNull();
  // The other client keeps its own product.
  expect(within(screen.getByRole("group", { name: "Lim Wei Jie" })).getByLabelText("Coupon % p.a.")).toBeTruthy();
});

test("saving sends the client's new product and its values, keeping the other values", async () => {
  const client = await openOrder();
  const accumulator = await screen.findByRole("group", { name: "Tan Mei Ling" });

  fireEvent.change(within(accumulator).getByLabelText("Product"), { target: { value: "PUT" } });
  fireEvent.change(within(accumulator).getByLabelText("Client Price %"), { target: { value: "11.14%" } });
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

  await waitFor(() => expect(client.put).toHaveBeenCalled());
  const [, body] = client.put.mock.calls[0];
  expect(body.modelClients[1]).toEqual({ clientKey: "client-1", values: {
    structureType: "PUT", sharesOrNotional: "2", couponRate: null, leverageFactor: "2", clientPrice: "11.14%",
    clientId: "1000456" } });
  expect(body.modelClients[0].values).toEqual(fcnValues);
});
