#!/usr/bin/env node
// Drops a synthetic TR order email into the local Mailpit order mailbox, for pif-service to pick up.
//
//   node scripts/send-test-order.mjs            # a complete order from a registered TR
//   node scripts/send-test-order.mjs missing    # the same order without the coupon (flagged on review)
//   node scripts/send-test-order.mjs stranger   # from an unregistered sender (set aside)
//
// Environment (defaults): MAILPIT_URL (http://localhost:8025), PIF_MAILBOX_ADDRESS (pif-orders@example.com).
const MAILPIT = process.env.MAILPIT_URL ?? "http://localhost:8025";
const MAILBOX = process.env.PIF_MAILBOX_ADDRESS ?? "pif-orders@example.com";
const variant = process.argv[2] ?? "complete";

const quote = [
  "IB reoffer: 99.5000%",
  "Client Price: 100.00%",
  "Tenor: 6 Months",
  "Product Name: Autocallable Fixed Coupon Note",
  "Underlying 1: FUTU US Futu Holdings Limited - ADR",
  "Underlying 2: GOOGL US Alphabet Inc (Class A)",
  "Size: USD 150,000",
  "Issuer: SocGen",
  "Strike: 80.00%",
  "Issue Price: 100.00%",
  ...(variant === "missing" ? [] : ["Coupon %: 16.57%"]),
  "Knock Out Barrier Type: Period End",
  "Knock Out Barrier Level: 100.00%",
  "Knock In Barrier Type: European",
  "Knock In Barrier Level: 60.00%",
  "Observation Frequency (m): 1M",
].join("\n");

const from = variant === "stranger"
  ? { Email: "marcus.tan.sg@gmail.com", Name: "Marcus Tan" }
  : { Email: "marcus.tan@example.com", Name: "Marcus Tan" };

const response = await fetch(`${MAILPIT}/api/v1/send`, {
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({
    From: from,
    To: [{ Email: MAILBOX, Name: "PIF order mailbox" }],
    Subject: "Order: FCN for Lim Wei Jie",
    Text: `Hi team,\n\nPlease place the below for my client Lim Wei Jie, a/c 1000123, USD 150,000.\n\n${quote}\n`,
  }),
});
if (!response.ok) {
  console.error(`Mailpit refused the message: ${response.status} ${await response.text()}`);
  process.exit(1);
}
console.log(`Sent a ${variant} order from ${from.Email} to ${MAILBOX}`);
