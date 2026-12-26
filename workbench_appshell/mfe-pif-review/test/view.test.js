import test from "node:test";
import assert from "node:assert/strict";
import {
  accessPath, canDecide, decisionHint, editRequest, editState, errorMessage, intakePollState, intakeStatusPath,
  ordersPath, ownerPresentation, submitRequest,
} from "../src/view.js";

const detail = {
  id: "order-1",
  version: 7,
  fields: [
    { key: "currency", label: "Currency", value: "SGD", source: "MODEL", mandatory: true, internal: false },
    { key: "size", label: "Size", value: "100", source: "EDITED", mandatory: false, internal: false },
  ],
  clients: [{ accountNumber: "1001", name: "Tan Mei Ling", email: "tan@example.test", currency: "SGD", amount: 100, ownership: "OWN_TR", registered: true }],
};

test("order list path repeats statuses and keeps pagination in the scoped API prefix", () => {
  assert.equal(ordersPath(["AWAITING_VERIFICATION", "RETURNED"], 2, 25),
    "/pif-test/reviews/orders?status=AWAITING_VERIFICATION&status=RETURNED&page=2&size=25");
});

test("intake polling treats an order as ready even when extraction failed", () => {
  assert.equal(intakeStatusPath("mail 1"), "/pif-test/intake/emails/mail%201");
  assert.equal(intakePollState({ extractionStatus: "FAILED", orderId: "order-1" }), "READY");
  assert.equal(intakePollState({ extractionStatus: "FAILED" }, 1), "PENDING");
  assert.equal(intakePollState({ extractionStatus: "FAILED" }, 3), "FAILED");
  assert.equal(intakePollState({ outcome: "REJECTED" }), "REJECTED");
});

test("unresolved sender ownership is not presented as a confirmed TR", () => {
  assert.deepEqual(ownerPresentation({ trCode: null, trEmail: "sender@example.test" }), {
    heading: "Unassigned", detail: "Sender: sender@example.test", status: "Dealer ownership pending",
  });
  assert.deepEqual(ownerPresentation({ trCode: "D-1", trName: "Assigned reviewer", trEmail: "tr@example.test" }), {
    heading: "Assigned reviewer", detail: "<tr@example.test>", status: "Confirmed dealer ownership",
  });
});

test("detail editing preserves the Java request shape for fields and clients", () => {
  const state = editState(detail);
  state.fields.size = "125";
  state.clients[0].amount = "125.50";
  assert.deepEqual(editRequest(detail, state), {
    version: 7,
    fields: { currency: "SGD", size: "125" },
    clients: [{ accountNumber: "1001", currency: "SGD", amount: 125.5 }],
  });
});

test("only the order's TR may decide: the order's access says so and a refusal explains it", () => {
  assert.equal(accessPath("order 1"), "/pif-test/reviews/orders/order%201/access");
  assert.equal(canDecide({ canDecide: true }), true);
  assert.equal(canDecide({ canDecide: false }), false);
  assert.equal(canDecide(null), false);
  assert.match(decisionHint(), /server did not grant/i);
  const error = errorMessage({ response: { status: 403, data: { code: "NOT_ORDER_TR" } } });
  assert.equal(error.code, "NOT_ORDER_TR");
  assert.match(error.message, /server did not grant/i);
  const saved = errorMessage({ response: { status: 502, data: { code: "WORKFLOW_NOT_UPDATED", message: "Saved" } } });
  assert.match(saved.message, /press Submit again/i);
  assert.doesNotMatch(saved.message, /Return/);
});

test("Submit includes the saved order version and the latest preview approval", () => {
  const preview = { templateVersions: { "pif-client": 4, "pif-desk": 2 }, approvalToken: "preview-proof" };
  assert.deepEqual(submitRequest(detail, preview), {
    version: 7,
    templateVersions: { "pif-client": 4, "pif-desk": 2 },
    approvalToken: "preview-proof",
  });
});

test("VERSION_CONFLICT tells the reviewer to reload", () => {
  const error = errorMessage({ response: { status: 409, data: { code: "VERSION_CONFLICT", message: "The order version is stale" } } });
  assert.equal(error.code, "VERSION_CONFLICT");
  assert.match(error.message, /reload/i);
});
