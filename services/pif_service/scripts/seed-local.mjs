#!/usr/bin/env node
// Seeds the local platform for the PIF workflow. Reruns keep the published workflow version.
// Needs the notification compose stack, the flowable-engine compose stack (with Workflow Service's
// EXTERNAL_TASK support and Case API's RETURNED status) and Node 18+.
//
//   node scripts/seed-local.mjs
//
// Environment (defaults): NOTIFICATION_URL (http://localhost:8082), WORKFLOW_SERVICE_URL (http://localhost:8080),
// CASE_API_URL (http://localhost:8081), PIF_DESK_ADDRESS (products-desk@example.com), RABBITMQ_MANAGEMENT_URL
// (http://localhost:15672), RABBITMQ_ADMIN_USER / RABBITMQ_ADMIN_PASSWORD (the local broker's admin user).
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const NOTIFICATION = process.env.NOTIFICATION_URL ?? "http://localhost:8082";
const WORKFLOW = process.env.WORKFLOW_SERVICE_URL ?? "http://localhost:8080";
const CASES = process.env.CASE_API_URL ?? "http://localhost:8081";
const DESK = process.env.PIF_DESK_ADDRESS ?? "products-desk@example.com";
const RABBIT_MGMT = process.env.RABBITMQ_MANAGEMENT_URL ?? "http://localhost:15672";
const RABBIT_USER = process.env.RABBITMQ_ADMIN_USER ?? "admin";
const RABBIT_PASSWORD = process.env.RABBITMQ_ADMIN_PASSWORD ?? "admin_local_only";
const ACTOR = { "X-Actor": "pif-local-seed" };
const WORKFLOW_KEY = "pif_order";
const BPMN = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "workflow", "pif-order.bpmn"), "utf8");

// Terms a client may see. Internal fields (side, reoffer and client price) and fee remarks are not in the data a
// client PIF is rendered with, so naming them in the client template makes it fail to render instead of leaking.
const TERMS = `Issuer: {{issuer}}
Product: {{product}}
Underlyings and initial spot reference prices:
{{#underlyings}}
- {{ticker}} {{name}}: {{spot}}
{{/underlyings}}
Currency: {{currency}}
Tenor: {{tenor}}
Strike: {{strike}}
Coupon p.a.: {{coupon}}
Knock-out: {{koType}} {{koLevel}}
Knock-in: {{kiType}} {{kiLevel}}
Observation frequency: {{observationFrequency}}
Initial price basis: {{initialPriceBasis}}
Issue price: {{issuePrice}}
Trade date: {{tradeDate}}
Strike date: {{strikeDate}}
Issue date: {{issueDate}}
Final valuation date: {{finalValuationDate}}
Maturity date: {{maturityDate}}`;

const TEMPLATES = {
  "pif.client-confirmation": {
    description: "PIF email to the client, sent when the order is submitted",
    subject: "Product information: {{product}} {{clientCurrency}} {{clientAmount}} ({{caseNumber}})",
    textBody: `Dear {{clientName}},

Please find below the terms of the structured product order placed for account {{accountNumber}}.

Amount: {{clientCurrency}} {{clientAmount}}
${TERMS}

Your trading representative is {{trName}} ({{trEmail}}).
Reference: {{caseNumber}}`,
  },
  "pif.order-desk": {
    description: "Internal order email to the Products Desk for credit approval and order placement",
    subject: "Order for credit approval: {{product}} {{currency}} {{size}}, {{clientNames}} ({{caseNumber}})",
    textBody: `{{side}} order from {{trName}} ({{trCode}}, {{trEmail}}), quoted size {{size}}, for:
{{#clients}}
- {{name}} (a/c {{accountNumber}}): {{currency}} {{amount}}
{{/clients}}

Quote ID: {{quoteId}}
${TERMS}
Effective date offset: {{effectiveDateOffset}}
Reoffer price: {{reofferPrice}}
Client price: {{clientPrice}}

Fee remarks (internal):
{{feeRemarks}}

Reference: {{caseNumber}} (order {{orderId}})`,
  },
  "pif.order-returned": {
    description: "Tells the TR an order email was returned by the verifier",
    subject: "Order returned: {{product}} for {{clientNames}} ({{caseNumber}})",
    textBody: `Dear {{trName}},

Your order for {{clientNames}} was returned without being sent.

Note from the verifier: {{note}}

Please send a corrected order to the order mailbox.
Reference: {{caseNumber}}`,
  },
};

async function call(method, url, body) {
  const response = await fetch(url, {
    method,
    headers: { ...ACTOR, ...(body === undefined ? {} : { "Content-Type": "application/json" }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) {
    const error = new Error(`${method} ${url} -> ${response.status} ${text}`);
    error.status = response.status;
    throw error;
  }
  return text ? JSON.parse(text) : null;
}

async function seedNotifications() {
  await call("PUT", `${NOTIFICATION}/api/v1/recipient-groups/pif.products-desk`, {
    description: "Products Desk: receives PIF order emails for credit approval and placement",
    members: [{ email: DESK, name: "Products Desk" }],
  });
  console.log(`recipient group pif.products-desk -> ${DESK}`);
  const existing = new Set((await call("GET", `${NOTIFICATION}/api/v1/templates`)).map((t) => t.key));
  for (const [key, template] of Object.entries(TEMPLATES)) {
    if (existing.has(key)) {
      console.log(`template ${key} exists; kept (create a new version in Email Templates to change it)`);
      continue;
    }
    await call("POST", `${NOTIFICATION}/api/v1/templates/${key}/versions`, template);
    console.log(`template ${key} created`);
  }
}

// Workflow Service compiles EXTERNAL_TASK at publication. Publishing before it supports EXTERNAL_TASK would deploy
// a pif_order whose send step does nothing, so check for the exchange that support declares first.
async function requireExternalTaskSupport() {
  const url = `${RABBIT_MGMT}/api/exchanges/%2F/workflow.tasks`;
  const auth = Buffer.from(`${RABBIT_USER}:${RABBIT_PASSWORD}`).toString("base64");
  const response = await fetch(url, { headers: { Authorization: `Basic ${auth}` } });
  if (response.status === 404) {
    throw new Error("RabbitMQ has no workflow.tasks exchange: this Workflow Service does not support EXTERNAL_TASK "
      + "yet (or MESSAGING_ENABLED is off). Not publishing pif_order.");
  }
  if (!response.ok) throw new Error(`GET ${url} -> ${response.status} ${await response.text()}`);
}

async function seedWorkflow() {
  await requireExternalTaskSupport();
  const definitions = await call("GET", `${WORKFLOW}/api/v1/workflow-definitions`);
  let definition = definitions.find((d) => d.key === WORKFLOW_KEY);
  if (!definition) {
    definition = (await call("POST", `${WORKFLOW}/api/v1/workflow-definitions`, {
      name: "PIF order",
      key: WORKFLOW_KEY,
      workflowType: "MAIN",
      description: "PIF order: verify the extracted order, then send the PIF and order emails, or return it",
    })).definition;
    console.log(`workflow ${WORKFLOW_KEY} created`);
  }
  if (definition.latestPublishedVersion) {
    console.log(`workflow ${WORKFLOW_KEY} v${definition.latestPublishedVersion} already published; kept without comparing BPMN`);
    return;
  }
  let draft;
  try {
    draft = await call("GET", `${WORKFLOW}/api/v1/workflow-definitions/${definition.id}/draft`);
  } catch (error) {
    if (error.status !== 404) throw error;
    draft = await call("POST", `${WORKFLOW}/api/v1/workflow-definitions/${definition.id}/drafts`);
  }
  await call("PUT", `${WORKFLOW}/api/v1/workflow-definitions/${definition.id}/draft`,
    { bpmnXml: BPMN, lockVersion: draft.lockVersion });
  const validation = await call("POST", `${WORKFLOW}/api/v1/workflow-definitions/${definition.id}/validate`);
  if (validation && validation.valid === false) {
    throw new Error(`PIF workflow is not valid: ${JSON.stringify(validation.issues)}`);
  }
  const version = await call("POST", `${WORKFLOW}/api/v1/workflow-definitions/${definition.id}/publish`);
  console.log(`workflow ${WORKFLOW_KEY} published as v${version.version}`);
}

async function seedRequestType() {
  const types = await call("GET", `${CASES}/api/v1/request-types`);
  if (types.some((t) => t.code === "PIF_ORDER")) {
    console.log("request type PIF_ORDER exists");
    return;
  }
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Singapore" });
  await call("POST", `${CASES}/api/v1/request-types`, {
    code: "PIF_ORDER",
    name: "PIF order",
    description: "Structured product order emailed by a TR to the order mailbox",
    workflowDefinitionKey: WORKFLOW_KEY,
    prefix: "PIF",
    effectiveFrom: today,
    changeReason: "Local PIF seed",
    payloadFields: ["pifOrderId", "verifier", "trCode", "trName", "trEmail", "pifNotificationTo",
      "pifNotificationRecipientName", "isEAM"],
  });
  console.log("request type PIF_ORDER created (prefix PIF)");
}

try {
  await seedNotifications();
  await seedWorkflow();
  await seedRequestType();
  console.log("PIF local seed complete");
} catch (error) {
  console.error(error.message);
  process.exit(1);
}
