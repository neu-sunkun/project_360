// Pure review-screen helpers. Keeping request construction and error wording here makes the
// contract easy to exercise without a browser and prevents the JSX from inventing API shapes.
export const REVIEW_STATUSES = ["AWAITING_VERIFICATION", "RETURNED"];
export const FILTER_STATUSES = [...REVIEW_STATUSES, "CANCELLED"];

export function ordersPath(statuses = REVIEW_STATUSES, page = 0, size = 25) {
  const query = new URLSearchParams();
  for (const status of statuses || []) if (status) query.append("status", status);
  query.set("page", String(page));
  query.set("size", String(size));
  return "/pif-test/reviews/orders?" + query.toString();
}

export function detailPath(id) {
  return "/pif-test/reviews/orders/" + encodeURIComponent(id);
}

export function actionPath(id, action) {
  return `${detailPath(id)}/${action}`;
}

// Dev testing: sample .eml/.msg uploads go through pif-service's normal intake.
export const INTAKE_PATH = "/pif-test/intake/emails";
export const INTAKE_POLL_INTERVAL_MS = 2000;
export const INTAKE_POLL_MAX_ATTEMPTS = 30;
export const INTAKE_FAILURE_GRACE_ATTEMPTS = 3;

export function intakeStatusPath(id) {
  return `${INTAKE_PATH}/${encodeURIComponent(id)}`;
}

export function intakePollState(status, failedAttempts = 0, failureGraceAttempts = INTAKE_FAILURE_GRACE_ATTEMPTS) {
  // The order is authoritative: extraction can be marked FAILED while an empty draft is
  // still reviewable, and unresolved ownership intentionally has no case number.
  if (status?.orderId) return "READY";
  if (status?.outcome === "REJECTED") return "REJECTED";
  if (status?.extractionStatus === "FAILED" && failedAttempts >= failureGraceAttempts) return "FAILED";
  return "PENDING";
}

export function uploadOutcome(name, result) {
  if (result?.outcome === "ACCEPTED") {
    return { name, ok: true, text: `${name}: accepted. Extraction is processing; an authorized uploader may edit the review draft in dev, but this does not confirm dealer ownership.` };
  }
  const reason = [result?.rejectionCode, result?.rejectionReason].filter(Boolean).join(": ");
  return { name, ok: false, text: `${name}: rejected${reason ? ", " + reason : ""}` };
}

/** Whether the server granted this caller edit access; ownership and Submit remain server-controlled. */
export function accessPath(id) {
  return actionPath(id, "access");
}

// PIF ops: orders whose send or return notice the workflow stopped waiting for after an hour.
export const OPS_ORDERS_PATH = "/pif-test/reviews/ops-orders";

export function opsDecisionPath(id) {
  return actionPath(id, "ops-decision");
}

/** A submitted order timed out at the send; a returned one at the notice telling the TR. */
export function timedOutStep(status) {
  return status === "RETURNED" ? "return notice" : "send";
}

export function opsChoices(status) {
  const notice = status === "RETURNED";
  return [
    { outcome: "RETRY", label: "Retry",
      description: notice ? "Tell the TR again: the workflow repeats the return notice." :
        "Send the PIF and order emails again: the workflow repeats the send." },
    { outcome: "MARK_HANDLED", label: "Mark handled",
      description: notice ? "The TR was told by hand. The order stays returned until the TR corrects it." :
        "The emails were sent by hand. The order is marked sent and its case completes." },
    { outcome: "CANCEL", label: "Cancel order",
      description: "Ends the order and its case. This cannot be undone." },
  ];
}

export const OPS_NOTE_MAX = 2000;

export function validateOpsNote(note, maxLength = OPS_NOTE_MAX) {
  const value = typeof note === "string" ? note : "";
  if (!value.trim()) return "A note is required: say why.";
  if (value.length > maxLength) return `The note must be ${maxLength} characters or fewer.`;
  return null;
}

/** Cancelling ends the order and its case, so it is confirmed before it is sent. */
export function needsConfirmation(outcome) {
  return outcome === "CANCEL";
}

export function opsDecisionRequest(outcome, note) {
  return { outcome, note: (note || "").trim() };
}

/** {@code access} is the order's access response; anything but an explicit yes is read-only. */
export function canDecide(access) {
  return access?.canDecide === true;
}

export function decisionHint() {
  return "This order is read-only because the server did not grant your review access.";
}

export function draftAccessHint() {
  return "Only the authorized uploader may edit this review draft in dev; dealer ownership is still unresolved, so Submit remains blocked.";
}

export function ownerPresentation(order) {
  if (order?.trCode) {
    return {
      heading: order.trName || "Assigned TR",
      detail: order.trEmail ? `<${order.trEmail}>` : "",
      status: "Confirmed dealer ownership",
    };
  }
  return {
    heading: "Unassigned",
    detail: order?.trEmail ? `Sender: ${order.trEmail}` : "Sender email unavailable",
    status: "Dealer ownership pending",
  };
}

export function hasBlockingValidation(flags) {
  return Array.isArray(flags) && flags.some(flag => flag?.blocking === true);
}

/** The batch test's fields when the order is a batch extraction (pif-service modelFields); empty otherwise. */
export function batchFields(detail) {
  return Array.isArray(detail?.modelFields) ? detail.modelFields : [];
}

/**
 * The fields a batch client shows, for the product currently chosen in its values: that product's fields from the
 * review config's catalog (so a product change redraws at once), else the client's own fields from the order, else
 * the order's fields (an older pif-service without per-product fields).
 */
export function clientFields(detail, index, values, products) {
  const code = String(values?.structureType ?? "").trim().toUpperCase();
  const product = (products || []).find(candidate => candidate.code === code);
  if (product) return product.fields;
  const own = detail?.modelClients?.[index]?.fields;
  return Array.isArray(own) && own.length ? own : batchFields(detail);
}

function batchClients(detail) {
  const fields = batchFields(detail);
  if (!fields.length) return [];
  return (detail?.modelClients || []).map(client => {
    // Every value the client has, so switching product and back never loses one.
    const keys = new Set([...fields, ...(client.fields || [])].map(field => field.key));
    Object.keys(client.values || {}).forEach(key => keys.add(key));
    return { clientKey: client.clientKey,
      values: Object.fromEntries([...keys].map(key => [key, client.values?.[key] ?? ""])) };
  });
}

export function editState(detail) {
  return {
    modelClients: batchClients(detail),
    fields: Object.fromEntries((detail?.fields || []).map(field => [field.key, field.value ?? ""])),
    clients: (detail?.clients || []).map(client => ({
      accountNumber: client.accountNumber || "",
      currency: client.currency || "",
      amount: client.amount == null ? "" : String(client.amount),
    })),
  };
}

function clientsForRequest(clients = []) {
  return clients.map(client => ({
    accountNumber: client.accountNumber,
    currency: client.currency || null,
    amount: client.amount === "" || client.amount == null ? null : Number(client.amount),
  }));
}

export function editRequest(detail, state) {
  // A batch-extraction order is edited only through its per-client batch values; catalog fields and the client
  // list are omitted, so they stay as they are.
  if (batchFields(detail).length) {
    return { version: detail.version, modelClients: (state?.modelClients || []).map(client => ({
      clientKey: client.clientKey,
      values: Object.fromEntries(Object.entries(client.values).map(([key, value]) => [key, value === "" ? null : value])),
    })) };
  }
  return { version: detail.version, fields: { ...(state?.fields || {}) }, clients: clientsForRequest(state?.clients) };
}

export function submitRequest(detail, preview) {
  return { version: detail.version, templateVersions: { ...preview.templateVersions }, approvalToken: preview.approvalToken };
}

/** {@code context} "ops" words the next step for a PIF ops decision rather than the TR's Submit. */
export function errorMessage(error, context = "review") {
  const status = error?.response?.status;
  const data = error?.response?.data;
  const code = data && typeof data === "object" ? data.code || "" : "";
  const details = data && typeof data === "object" && Array.isArray(data.details) ? data.details : [];
  let message = data && typeof data === "object" ? data.message || data.error : "";
  if (!message && status === 404) message = "PIF Review (test) is unavailable.";
  if (!message && code === "OPS_NOT_ALLOWED") message = "Only PIF ops may decide timed-out orders.";
  if (!message && code === "NOT_ORDER_TR") message = decisionHint();
  if (!message && status === 403) message = "You are not allowed to review PIF orders.";
  if (!message && status === 409) message = "The order changed while you were reviewing it.";
  if (!message && status) message = `The request failed (HTTP ${status}).`;
  if (!message) message = error?.message || "The request failed.";
  if (code === "VERSION_CONFLICT" && !/reload/i.test(message)) message += " Reload the order before trying again.";
  if (["PREVIEW_REQUIRED", "PREVIEW_OUTDATED"].includes(code) && !/preview (the emails )?again/i.test(message)) {
    message += " Preview the emails again before submitting.";
  }
  if (code === "WORKFLOW_NOT_UPDATED" && context === "ops") message += " The decision is saved: send the same decision again.";
  else if (code === "WORKFLOW_NOT_UPDATED" && !/submit again/i.test(message)) message += " Press Submit again.";
  if (code === "ORDER_NOT_WAITING_ON_OPS") message += " Refresh the list: the order may have been decided already.";
  return { code: code || (status ? `HTTP ${status}` : ""), message, details };
}

export function isCancelled(error) {
  return error?.name === "AbortError" || error?.code === "ERR_CANCELED";
}

export function formatTime(value) {
  if (!value) return "–";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "–";
  return date.toLocaleString("en-SG", { timeZone: "Asia/Singapore", day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: false });
}

export function statusTone(status) {
  if (status === "CANCELLED") return "error";
  if (status === "SUBMITTED" || status === "SENT") return "ok";
  if (status === "RETURNED") return "warn";
  if (status === "AWAITING_VERIFICATION") return "info";
  return "muted";
}
