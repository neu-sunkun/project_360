import test from "node:test";
import assert from "node:assert/strict";
import {
  errorMessage, FILTER_STATUSES, needsConfirmation, opsChoices, REVIEW_STATUSES, statusTone, opsDecisionPath, opsDecisionRequest, OPS_ORDERS_PATH, timedOutStep, validateOpsNote,
} from "../src/view.js";

test("ops reads its list and posts a decision inside the scoped review API", () => {
  assert.equal(OPS_ORDERS_PATH, "/pif-test/reviews/ops-orders");
  assert.equal(opsDecisionPath("order 1"), "/pif-test/reviews/orders/order%201/ops-decision");
  assert.deepEqual(opsDecisionRequest("MARK_HANDLED", "  Sent from the desk mailbox "),
    { outcome: "MARK_HANDLED", note: "Sent from the desk mailbox" });
});

test("each outcome says what it does for the step that timed out", () => {
  assert.equal(timedOutStep("SUBMITTED"), "send");
  assert.equal(timedOutStep("RETURNED"), "return notice");

  const send = Object.fromEntries(opsChoices("SUBMITTED").map(choice => [choice.outcome, choice]));
  assert.deepEqual(Object.keys(send), ["RETRY", "MARK_HANDLED", "CANCEL"]);
  assert.match(send.RETRY.description, /send the PIF and order emails again/i);
  assert.match(send.MARK_HANDLED.description, /emails were sent by hand/i);
  assert.match(send.CANCEL.description, /ends the order and its case/i);

  const notice = Object.fromEntries(opsChoices("RETURNED").map(choice => [choice.outcome, choice]));
  assert.match(notice.RETRY.description, /tell the TR again/i);
  assert.match(notice.MARK_HANDLED.description, /TR was told by hand/i);
  assert.match(notice.CANCEL.description, /ends the order and its case/i);
});

test("an ops decision needs a note within the backend's limit, and only Cancel asks to confirm", () => {
  assert.match(validateOpsNote("  "), /note is required/i);
  assert.match(validateOpsNote("x".repeat(2001)), /2000/);
  assert.equal(validateOpsNote("Broker was down"), null);
  assert.equal(needsConfirmation("CANCEL"), true);
  assert.equal(needsConfirmation("RETRY"), false);
  assert.equal(needsConfirmation("MARK_HANDLED"), false);
});

test("ops errors keep the server's words and say what to do next", () => {
  const notAllowed = errorMessage({ response: { status: 403, data: { code: "OPS_NOT_ALLOWED" } } }, "ops");
  assert.equal(notAllowed.code, "OPS_NOT_ALLOWED");
  assert.match(notAllowed.message, /only PIF ops may/i);

  const notWaiting = errorMessage({ response: { status: 409, data: { code: "ORDER_NOT_WAITING_ON_OPS",
    message: "The order is SENT; only a submitted or returned order can time out" } } }, "ops");
  assert.match(notWaiting.message, /The order is SENT/);
  assert.match(notWaiting.message, /refresh the list/i);

  const noNote = errorMessage({ response: { status: 400, data: { code: "OPS_NOTE_REQUIRED", message: "Say why, in a note" } } }, "ops");
  assert.match(noNote.message, /Say why, in a note/);

  const saved = errorMessage({ response: { status: 502, data: { code: "WORKFLOW_NOT_UPDATED",
    message: "The decision is saved but the workflow could not be updated; send the same request again" } } }, "ops");
  assert.match(saved.message, /send the same decision again/i);
  assert.doesNotMatch(saved.message, /Submit\/Return/);
});

test("a cancelled order is badged as ended and can be found with the status filter", () => {
  assert.equal(statusTone("CANCELLED"), "error");
  assert.deepEqual(FILTER_STATUSES, ["AWAITING_VERIFICATION", "RETURNED", "CANCELLED"]);
  assert.deepEqual(REVIEW_STATUSES, ["AWAITING_VERIFICATION", "RETURNED"]);
});
