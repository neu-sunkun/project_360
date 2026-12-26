// Aggregate preview for the latest DATEPF day. Both database connections are read-only.
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const { parse } = require("dotenv");
const { Client } = require("pg");

const profileType = { INDIVIDUAL: "INDIVIDUAL", JOINT: "JOINT", CORPORATION: "CORPORATE" };
const accountCategory = `(case
  when a.account_number is null or a.account_number like '%COMM%' or a.account_number like '%COLL%' then null
  when upper(trim(a.customer_category_code)) = 'INDIVIDUAL' then 'INDIVIDUAL'
  when upper(trim(a.customer_category_code)) = 'JOINT ACCOUNT' then 'JOINT'
  when upper(trim(a.customer_category_code)) = 'OTHERS'
       and a.account_number in ('0069997', '0069999', '0189628', '1063966', '3122749') then null
  when upper(trim(a.customer_category_code)) in
       ('OTHERS', 'KLSE MEMBER', 'BROKER (NON SGX MEMBER)', 'NOMINEES', 'CORPORATION', 'TRUSTEE', 'MEMBER OF SGX')
       then 'CORPORATION'
end)`;
const projection = `a.account_id, a.account_number, ${accountCategory} AS account_category, a.account_status,
  a.special_indicator_1, a.special_indicator_2,
  array[c1.id_number,c2.id_number,c3.id_number] AS ids,
  num_nonnulls(a.customer_id,a.joint_account_customer_id_linkage_1,a.joint_account_customer_id_linkage_2) AS member_count`;
const customers = `LEFT JOIN gold.dim_customer c1 ON c1.customer_id=a.customer_id
  LEFT JOIN gold.dim_customer c2 ON c2.customer_id=a.joint_account_customer_id_linkage_1
  LEFT JOIN gold.dim_customer c3 ON c3.customer_id=a.joint_account_customer_id_linkage_2`;

function identities(account) {
  return account.ids.filter(value => value !== null).map(value => value.trim());
}

function identityKey(account) {
  const ids = identities(account);
  const required = account.account_category === "JOINT" ? account.member_count : 1;
  if (account.account_category === "JOINT" && required < 2) return null;
  if (ids.length !== required || new Set(ids).size !== ids.length ||
      ids.some(value => !value || /[*#•]|MASKED|REDACT/i.test(value) ||
        /^(0|N\/?A|NIL|NONE|UNKNOWN|NULL|NOT AVAILABLE|NOT APPLICABLE)$/i.test(value))) return null;
  return JSON.stringify(ids.sort());
}

async function open(url, database) {
  const target = new URL(url);
  if (!["localhost", "127.0.0.1", "[::1]"].includes(target.hostname) || target.pathname !== "/gold") {
    throw new Error("Preview requires the local GOLD connection configuration");
  }
  target.pathname = `/${database}`;
  const db = new Client({ connectionString: target.toString(), connectionTimeoutMillis: 10000,
    statement_timeout: 90000, options: "-c default_transaction_read_only=on" });
  await db.connect();
  return db;
}

async function main() {
  const config = parse(readFileSync(join(__dirname, "../../.env.gold-refresh.local")));
  const gold = await open(config.CLIENT_DATA_ADMIN_URL, "gold");
  let cdb;
  try {
    cdb = await open(config.CLIENT_DATA_ADMIN_URL, "cdb");
    for (const db of [gold, cdb]) await db.query("BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY");
    const { rows: [publication] } = await gold.query(`
      SELECT r.run_id,r.subs8_lbusdt::text AS business_date,r.projection_version,
             previous.projection_version = r.projection_version AS has_indicator_baseline
      FROM gold_changes.runs r LEFT JOIN gold_changes.runs previous ON previous.run_id=r.previous_run_id
      ORDER BY r.run_id DESC LIMIT 1`);
    if (!publication?.business_date) throw new Error("GOLD publication has no DATEPF business date");
    const expected = process.argv[2];
    if (expected && expected !== publication.business_date) {
      throw new Error("Requested day differs from the current GOLD DATEPF business date");
    }
    const { rows: events } = await gold.query(`
      WITH src AS (
        SELECT clino,'add' AS lane FROM gold.subs8_cliadd WHERE dateup=replace($1,'-','')
        UNION ALL SELECT clino,CASE WHEN trim(chgcde)='64' THEN 'code64' ELSE 'change' END
          FROM gold.subs8_clichg WHERE dateup=replace($1,'-','')
        UNION ALL SELECT clino,'delete' FROM gold.subs8_clidel WHERE dateup=replace($1,'-','')
      ) SELECT CASE WHEN trunc(clino)=clino AND clino BETWEEN 1 AND 9999999
                    THEN lpad(clino::bigint::text,7,'0') END AS number,lane,count(*)::int AS events
        FROM src GROUP BY 1,2`, [publication.business_date]);
    const byNumber = new Map();
    const eventCounts = { add: 0, change: 0, code64: 0, delete: 0 };
    let invalidEventNumbers = 0;
    for (const event of events) {
      eventCounts[event.lane] += event.events;
      if (!event.number) { invalidEventNumbers += event.events; continue; }
      if (!byNumber.has(event.number)) byNumber.set(event.number, new Set());
      byNumber.get(event.number).add(event.lane);
    }
    const { rows: accounts } = await gold.query(`
      WITH indicator_changes AS (
        SELECT account_id FROM gold_changes.field_deltas
        WHERE run_id=$2 AND field_name='special_indicator_2' AND change_kind='CHANGED'
      )
      SELECT ${projection}, i.account_id IS NOT NULL AS indicator_changed,
             ${accountCategory}='INDIVIDUAL' AND a.date_account_open=$3::date AS opened
      FROM gold.dim_account a LEFT JOIN indicator_changes i USING(account_id) ${customers}
      WHERE a.account_number=ANY($1::text[]) OR i.account_id IS NOT NULL
         OR a.account_number IN (
           SELECT a.account_number FROM gold.dim_account a
           WHERE ${accountCategory}='INDIVIDUAL' AND date_account_open=$3::date
         )`,
      [[...byNumber.keys()], publication.run_id, publication.business_date]);
    const goldByNumber = new Map();
    for (const account of accounts) {
      const matches = goldByNumber.get(account.account_number) ?? [];
      matches.push(account);
      goldByNumber.set(account.account_number, matches);
    }
    const { rows: registered } = await cdb.query(`
      SELECT s.gold_account_id,s.account_number,s.record_status,s.account_type_code,
             coalesce(i.account_id,j.account_id,c.account_id) IS NOT NULL AS has_profile,
             coalesce(i.is_high_aml_risk,j.is_high_aml_risk,c.is_high_aml_risk) AS aml,
             coalesce(i.is_high_tax_aml_risk,j.is_high_tax_aml_risk,c.is_high_tax_aml_risk) AS tax
      FROM shared.account s
      LEFT JOIN individual.account_profile i USING(account_id)
      LEFT JOIN joint.account_profile j USING(account_id)
      LEFT JOIN corporate.account_profile c USING(account_id)`);
    const local = new Map(registered.map(row => [row.gold_account_id, row]));
    const localNumbers = new Set(registered.map(row => row.account_number));
    const supportedAccounts = accounts.filter(account => profileType[account.account_category]);
    const { rows: classified } = await cdb.query(`
      SELECT source.account_id, risk.hold_reason,
             EXISTS(SELECT 1 FROM ref.risk_type t WHERE t.risk_type_id=ANY(risk.risk_types) AND t.risk_area='AML') AS aml,
             EXISTS(SELECT 1 FROM ref.risk_type t WHERE t.risk_type_id=ANY(risk.risk_types) AND t.risk_area='TAX') AS tax
      FROM unnest($1::integer[], $2::text[], $3::text[], $4::text[])
        AS source(account_id, domain, indicator_1, indicator_2)
      CROSS JOIN LATERAL cdb_daily.classify_risk(source.domain,source.indicator_1,source.indicator_2) risk`,
      [supportedAccounts.map(account => account.account_id),
        supportedAccounts.map(account => profileType[account.account_category].toLowerCase()),
        supportedAccounts.map(account => account.special_indicator_1),
        supportedAccounts.map(account => account.special_indicator_2)]);
    const classifications = new Map(classified.map(row => [row.account_id, row.hold_reason ? null : row]));
    const report = { ...publication, eventCounts, invalidEventNumbers, unmatchedEventAccounts: 0,
      ambiguousEventAccounts: 0, existingRegistryLookupWithoutGold: 0, directIndividual: 0, directJoint: 0,
      corporateManualOnly: 0, relatedIndividual: 0, relatedJoint: 0, heldIncompleteIdentity: 0,
      heldRegistryStatusOrTypeConflict: 0, riskCandidates: 0, heldAmbiguousRiskCodes: 0,
      wouldChangeAmlFlag: 0, wouldChangeTaxFlag: 0, unchangedRiskFlags: 0, closureReview: 0,
      heldDeleteWithNonclosedGold: 0, specind2Observed: accounts.filter(account => account.indicator_changed).length };
    for (const [number, lanes] of byNumber) {
      const matches = goldByNumber.get(number) ?? [];
      if (matches.length > 1) report.ambiguousEventAccounts++;
      if (matches.length === 0) {
        report.unmatchedEventAccounts++;
        if (localNumbers.has(number) && lanes.has("delete")) report.existingRegistryLookupWithoutGold++;
      }
    }
    const direct = new Set();
    const jointSeeds = new Set();
    const individualSeeds = new Set();
    for (const account of accounts) {
      const number = account.account_number;
      if (!number || goldByNumber.get(number).length !== 1) continue;
      const lanes = byNumber.get(number) ?? new Set();
      const stored = local.get(account.account_id);
      const type = profileType[account.account_category];
      if (lanes.has("delete")) {
        if (stored?.record_status === "ACTIVE" && stored.has_profile) {
          if (account.account_status === "CLOSED") report.closureReview++;
          else report.heldDeleteWithNonclosedGold++;
        }
        continue;
      }
      if (!type || account.account_status === "CLOSED" || !account.account_status) continue;
      const hasRiskEvent = lanes.has("code64") || account.indicator_changed;
      const risk = classifications.get(account.account_id);
      if (stored?.has_profile && stored.record_status === "ACTIVE" && hasRiskEvent) {
        report.riskCandidates++;
        if (!risk) report.heldAmbiguousRiskCodes++;
        else {
          if (stored.aml !== risk.aml) report.wouldChangeAmlFlag++;
          if (stored.tax !== risk.tax) report.wouldChangeTaxFlag++;
          if (stored.aml === risk.aml && stored.tax === risk.tax) report.unchangedRiskFlags++;
        }
      }
      const newEvent = lanes.has("add") || lanes.has("change") || hasRiskEvent || account.opened;
      if (type === "CORPORATE") {
        if (!stored?.has_profile && newEvent) report.corporateManualOnly++;
        continue;
      }
      const qualifyingIndividual = type === "INDIVIDUAL" && (account.opened || hasRiskEvent) && (risk?.aml || risk?.tax);
      const qualifyingJoint = type === "JOINT" && (lanes.has("add") || lanes.has("change") || lanes.has("code64"));
      if (!qualifyingIndividual && !qualifyingJoint) continue;
      const key = identityKey(account);
      if (!key) { report.heldIncompleteIdentity++; continue; }
      if (stored && (stored.record_status !== "ACTIVE" || stored.account_type_code !== type)) {
        report.heldRegistryStatusOrTypeConflict++;
        continue;
      }
      if (!stored?.has_profile) {
        direct.add(account.account_id);
        report[type === "JOINT" ? "directJoint" : "directIndividual"]++;
      }
      if (type === "JOINT" && (lanes.has("add") || lanes.has("code64"))) jointSeeds.add(key);
      if (qualifyingIndividual) individualSeeds.add(key);
    }
    const ids = [...new Set([...jointSeeds, ...individualSeeds].flatMap(key => JSON.parse(key)))];
    if (ids.length) {
      const { rows: related } = await gold.query(`
        WITH candidates AS (
          SELECT customer_id FROM gold.dim_customer
          WHERE regexp_replace(id_number,'^[[:space:]]+|[[:space:]]+$','','g')=ANY($1::text[])
        )
        SELECT ${projection} FROM gold.dim_account a ${customers}
        WHERE ${accountCategory} IN ('INDIVIDUAL','JOINT') AND a.account_status<>'CLOSED'
          AND a.customer_id IN (SELECT customer_id FROM candidates)
          AND a.account_number IS NOT NULL
          AND (SELECT count(*) FROM gold.dim_account same WHERE same.account_number=a.account_number)=1`, [ids]);
      for (const account of related) {
        const stored = local.get(account.account_id);
        if (stored?.has_profile || direct.has(account.account_id) || byNumber.get(account.account_number)?.has("delete")) continue;
        const type = profileType[account.account_category];
        if (stored && (stored.record_status !== "ACTIVE" || stored.account_type_code !== type)) continue;
        const key = identityKey(account);
        if (type === "JOINT" && jointSeeds.has(key)) report.relatedJoint++;
        if (type === "INDIVIDUAL" && individualSeeds.has(key)) report.relatedIndividual++;
      }
    }
    console.log(JSON.stringify(report, null, 2));
    for (const db of [gold, cdb]) await db.query("ROLLBACK");
  } finally {
    await Promise.allSettled([gold.end(), cdb?.end()]);
  }
}

main().catch(error => {
  console.error(error.code ? `Preview failed (${error.code})` : error.message);
  process.exitCode = 1;
});
