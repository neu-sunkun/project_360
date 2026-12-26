// Gold publication and the retained one-time operator import commands.
module.exports = function createGoldImporter({ Client, copyFrom, copyTo, Readable, pipeline, createHash, randomUUID,
  readFileSync, jobIdentity, readCheckpoint, publishCheckpoint, roles, localGoldReader, clientSettings, iamEnabled,
  GOLD_INDEXES, legacyPdpaSql }) {
  const validation = (code, text) => Object.assign(new Error(text), { code });
  // Publish the Silver event inputs separately from the existing GOLD fact contracts.
  // Keep only the fields needed to identify, classify and trace a SUBS8 event.
  const SUBS8 = {
    subs8_datepf: "cast(lbusdt as date) as lbusdt",
    subs8_cliadd: `clino, ingestion_date, dateup, timeup, catycd, corpcd,
      upper(coalesce(clinm1,'')) like 'CFD%' as source_cfd`,
    subs8_clichg: `clino, ingestion_date, dateup, timeup, chgcde, recno,
      case when trim(chgcde) in ('01','05','06','15','34','64') then oldfda end as oldfda,
      case when trim(chgcde) in ('01','05','06','15','34','64') then newfda end as newfda,
      case when trim(chgcde) in ('01','05','06','15','34') then chgdes end as chgdes,
      case when trim(chgcde)='15' then clinm1 end as clinm1`,
    subs8_clidel: "clino, ingestion_date, dateup, timeup",
  };
  const TABLES = {
    gold: ["dim_account", "dim_customer", "dim_dealer", "dim_account_marketinfo",
      "fact_client_add", "fact_client_change", "fact_client_delete", ...Object.keys(SUBS8)],
    pdpa: ["pdpa_clients", "pdpa_audit_log"],
  };
  // Each database's grantees (none for Gold; the PDPA writer), with this environment's DATABASE_ROLE_PREFIX (role-names.js).
  const ROLES = roles();
  function identifier(value) {
    if (!/^[a-z_][a-z0-9_]*$/.test(value)) throw new Error("Unsafe database identifier");
    return `"${value}"`;
  }
  function grantees(roles) { return roles.map(identifier).join(", "); }
  function literal(value) { return "'" + String(value).replaceAll("'", "''") + "'"; }
  function targetType(field) {
    const types = { 16: "boolean", 20: "bigint", 21: "smallint", 23: "integer", 25: "text", 700: "real", 701: "double precision", 1042: "text", 1043: "text", 1082: "date", 1114: "timestamp", 1184: "timestamptz", 1700: "numeric" };
    if (!types[field.dataTypeID]) throw new Error(`Unsupported source type OID ${field.dataTypeID}`);
    return types[field.dataTypeID];
  }
  function copyValue(value) {
    if (value == null) return "\\N";
    return String(value).replaceAll("\\", "\\\\").replaceAll("\t", "\\t").replaceAll("\n", "\\n").replaceAll("\r", "\\r").replaceAll("\b", "\\b").replaceAll("\f", "\\f").replaceAll("\v", "\\v");
  }
  function projection(fields) {
    return fields.map(field => [1114, 1184].includes(field.dataTypeID)
      ? `to_char(${identifier(field.name)}, 'YYYY-MM-DD HH24:MI:SS.US') as ${identifier(field.name)}` : identifier(field.name)).join(", ");
  }
  function fingerprint() {
    let xor = 0n, sum = 0n, rows = 0;
    const modulus = 1n << 256n;
    return {
      add(line) { const n = BigInt("0x" + createHash("sha256").update(line).digest("hex")); xor ^= n; sum = (sum + n) % modulus; rows++; },
      value() { return `${rows}:${xor.toString(16)}:${sum.toString(16)}`; },
    };
  }
  function adminUrl(database) {
    const configured = process.env.CLIENT_DATA_ADMIN_URL || process.env.MASTER_SEARCH_STORE_URL;
    if (!configured) throw new Error("CLIENT_DATA_ADMIN_URL or MASTER_SEARCH_STORE_URL is required");
    const url = new URL(configured); url.pathname = `/${database}`; return url.toString();
  }
  function admin(database) { return new Client(clientSettings(adminUrl(database), process.env, { application_name: "workbench-data-migration", options: "-c timezone=UTC" })); }
  function source() {
    if (!process.env.REDSHIFT_HOST || !process.env.REDSHIFT_PASSWORD) throw validation("GOLD_CONFIG_INVALID", "Redshift migration credentials are missing");
    return new Client({ host: process.env.REDSHIFT_HOST, port: Number(process.env.REDSHIFT_PORT || 5439), database: process.env.REDSHIFT_DATABASE,
      user: process.env.REDSHIFT_USERNAME, password: process.env.REDSHIFT_PASSWORD, connectionTimeoutMillis: 10000,
      ssl: process.env.REDSHIFT_SSL === "false" ? false : process.env.REDSHIFT_SSL_CA_FILE
        ? { ca: readFileSync(process.env.REDSHIFT_SSL_CA_FILE, "utf8"), rejectUnauthorized: true }
        : { rejectUnauthorized: false },
      // Preserve source microseconds, date-only values and exact numeric strings.
      types: { getTypeParser: () => value => value } });
  }

  async function setup() {
    const db = admin("postgres");
    await db.connect();
    try {
      const password = decodeURIComponent(new URL(adminUrl("postgres")).password);
      if (!password) throw new Error("A password-authenticated migration connection is required");
      for (const [name, roles] of Object.entries(ROLES)) {
        if (!(await db.query("select 1 from pg_database where datname=$1", [name])).rows.length) {
          await db.query(`create database ${identifier(name)}`);
        }
        await db.query(`revoke connect, temporary on database ${identifier(name)} from public`);
        for (const role of roles) {
          if (!(await db.query("select 1 from pg_roles where rolname=$1", [role])).rows.length) {
            await db.query(`create role ${identifier(role)} login password ${literal(password)} nosuperuser nocreatedb nocreaterole noinherit`);
          }
          await db.query(`grant connect on database ${identifier(name)} to ${identifier(role)}`);
        }
      }
      for (const role of ROLES.gold) await db.query(`alter role ${identifier(role)} set default_transaction_read_only = on`);
      console.log("Provisioned gold/pdpa databases and restricted runtime roles; credentials not displayed.");
    } finally { await db.end(); }
  }

  async function copyTable(src, dst, schema, table, stage) {
    const sourceTable = schema === "gold" && Object.hasOwn(SUBS8, table)
      ? `(select ${SUBS8[table]} from silver.${identifier(table)}) as silver_input`
      : `${identifier(schema)}.${identifier(table)}`;
    const stageTable = `${identifier(stage)}.${identifier(table)}`;
    const metadata = await src.query(`select * from ${sourceTable} limit 0`);
    const fields = metadata.fields;
    await dst.query(`create table ${stageTable} (${fields.map(field => `${identifier(field.name)} ${targetType(field)}`).join(", ")})`);
    const expected = Number((await src.query(`select count(*) as count from ${sourceTable}`)).rows[0].count);
    await src.query(`declare migration_cursor cursor for select ${projection(fields)} from ${sourceTable}`);
    let count = 0, lastLog = Date.now();
    const sourceHash = fingerprint();
    try {
      const input = Readable.from((async function* () {
        while (true) {
          const result = await src.query({ text: "fetch forward 5000 from migration_cursor", rowMode: "array", query_timeout: 120000 });
          if (!result.rows.length) break;
          const lines = result.rows.map(row => row.map(copyValue).join("\t") + "\n");
          for (const line of lines) sourceHash.add(line);
          count += result.rows.length;
          yield lines.join("");
          if (Date.now() - lastLog > 10000 || count === expected) {
            console.log(`${schema}.${table}: ${count}/${expected} rows copied`); lastLog = Date.now();
          }
        }
      })());
      await pipeline(input, dst.query(copyFrom(`copy ${stageTable} from stdin with (format text)`)));
    } finally { await src.query("close migration_cursor"); }
    if (count !== expected) throw validation("GOLD_ROW_COUNT_CHANGED", `Source row count changed for ${schema}.${table}; refusing publication`);
    const targetHash = fingerprint();
    const output = dst.query(copyTo(`copy (select ${projection(fields)} from ${stageTable}) to stdout with (format text)`));
    output.setEncoding("utf8");
    let pending = "";
    for await (const chunk of output) {
      pending += chunk;
      let index;
      while ((index = pending.indexOf("\n")) !== -1) { targetHash.add(pending.slice(0, index + 1)); pending = pending.slice(index + 1); }
    }
    if (pending || targetHash.value() !== sourceHash.value()) throw validation("GOLD_CHECKSUM_MISMATCH", `Full-data checksum mismatch for ${schema}.${table}`);
    console.log(`${schema}.${table}: verified ${count} rows and complete value checksum`);
    return { fields, count };
  }

  // Preserve upstream IDs; reject missing, ambiguous or inconsistent parent links.
  async function validateMarketAccountIds(db, schema) {
    const market = `${identifier(schema)}.${identifier("dim_account_marketinfo")}`;
    const invalid = await db.query(`
      select exists (
        select 1 from ${market} m
        left join gold.dim_account a on a.account_number = m.acctno
        group by m.ctid, m.account_id
        having count(*) <> 1 or count(a.account_id) <> 1
          or min(a.account_id) is distinct from m.account_id
      ) as invalid`);
    if (invalid.rows[0].invalid) {
      throw validation("GOLD_ACCOUNT_LINK_INVALID", "Market information requires exactly one matching gold account and consistent upstream account IDs; refusing publication");
    }
    console.log("gold.dim_account_marketinfo: upstream account-number/ID mapping verified without remapping");
  }

  async function indexes(db, database) {
    const definitions = database === "gold" ? GOLD_INDEXES : [
      ["pdpa_account_applicant", "pdpa_clients", "clino, applicantindex"],
      ["pdpa_identity", "pdpa_clients", "upper(trim(nric))"],
      ["audit_id", "pdpa_audit_log", "audit_id"], ["audit_operation", "pdpa_audit_log", "operation_id"],
      ["audit_action_date", "pdpa_audit_log", "action, occurred_at, audit_id"],
      ["audit_account", "pdpa_audit_log", "account_number, occurred_at"],
    ];
    const schema = database === "gold" ? "gold" : "cars";
    for (const [name, table, expression, unique] of definitions) await db.query(`create ${unique ? "unique " : ""}index if not exists ${identifier(name)} on ${identifier(schema)}.${identifier(table)} (${expression})`);
    for (const table of TABLES[database]) await db.query(`analyze ${identifier(schema)}.${identifier(table)}`);
  }

  async function migrate(database, readers = ROLES[database]) {
    const dst = admin(database), src = source();
    const schema = database === "gold" ? "gold" : "cars";
    const stage = `migration_${randomUUID().replaceAll("-", "")}`;
    let sourceConnected = false, targetConnected = false;
    let phase = "Connect to target database";
    try {
      await dst.connect();
      targetConnected = true;
      phase = "Prepare publication";
      if (!(await dst.query("select pg_try_advisory_lock(360,1) as locked")).rows[0].locked) throw validation("GOLD_PUBLICATION_BUSY", "Another data migration is running");
      await dst.query("begin");
      const job = database === "gold" ? jobIdentity() : null;
      if (job && await readCheckpoint(dst, job)) {
        await dst.query("rollback");
        console.log("gold: this Kubernetes Job already published; importer skipped");
        return;
      }
      await dst.query(`create schema if not exists ${identifier(schema)}`);
      await dst.query("create schema if not exists app_meta");
      await dst.query("create table if not exists app_meta.source_sync (source text primary key, completed_at timestamptz not null, row_counts jsonb not null)");
      if (database === 'gold' && process.env.RECOVERY_MISSED_AT) {
        const result=await dst.query(`SELECT 1 FROM app_meta.source_sync
          WHERE source='gold' AND completed_at=$1::timestamptz AND completed_at<$2::timestamptz`,
          [process.env.RECOVERY_GOLD_PUBLICATION,process.env.RECOVERY_MISSED_AT]);
        if (!result.rowCount) throw Object.assign(new Error('Recovery preview changed'),{code:'RECOVERY_PREVIEW_STALE'});
      }
      if (database === "pdpa" && (await dst.query("select 1 from app_meta.source_sync where source='pdpa'")).rows.length) {
        throw new Error("PDPA was already migrated. PostgreSQL owns subsequent writes; CARS reimport is forbidden.");
      }
      if (database === "pdpa") await dst.query(readFileSync(legacyPdpaSql, "utf8"));
      await dst.query(`create schema ${identifier(stage)}`);
      phase = "Connect to Redshift";
      await src.connect();
      sourceConnected = true;
      await src.query("begin");
      await src.query("set timezone to 'UTC'");
      const counts = {};
      for (const table of TABLES[database]) {
        phase = "Copy and validate source data";
        const { fields, count } = await copyTable(src, dst, schema, table, stage);
        if (database === "gold" && table === "dim_account_marketinfo") await validateMarketAccountIds(dst, stage);
        counts[table] = count;
        phase = "Write publication tables";
        const live = `${identifier(schema)}.${identifier(table)}`;
        const exists = (await dst.query("select to_regclass($1) as name", [`${schema}.${table}`])).rows[0].name;
        if (exists) {
          if (database === "pdpa" && Number((await dst.query(`select count(*) as count from ${live}`)).rows[0].count)) throw new Error("Refusing to overwrite existing local PDPA records");
          const names = fields.map(field => identifier(field.name)).join(", ");
          // MVCC-safe publication: no TRUNCATE/drop of live tables or export snapshots.
          await dst.query(`delete from ${live}`);
          await dst.query(`insert into ${live} (${names}) select ${names} from ${identifier(stage)}.${identifier(table)}`);
          await dst.query(`drop table ${identifier(stage)}.${identifier(table)}`);
        } else { await dst.query(`alter table ${identifier(stage)}.${identifier(table)} set schema ${identifier(schema)}`); }
      }
      if (database === "gold") {
        phase = "Validate Gold business date";
        // Same source snapshot and checksum-verified copy as the published tables.
        const day = await dst.query("select to_char(lbusdt,'YYYYMMDD') as dateup from gold.subs8_datepf");
        if (day.rowCount !== 1 || !day.rows[0].dateup) throw validation("GOLD_BUSINESS_DATE_INVALID", "SUBS8 DATEPF must contain one business date");
        counts.rws_subs8_contract = 1;
        for (const feed of ["subs8_cliadd", "subs8_clichg", "subs8_clidel"]) {
          const check = await dst.query(
            `select count(*)::int as rows from gold.${identifier(feed)} where btrim(dateup)=$1`, [day.rows[0].dateup]);
          counts[`rws_${feed}_day_rows`] = check.rows[0].rows;
        }
      }
      phase = "Commit source snapshot";
      await src.query("commit");
      phase = "Build database indexes";
      await indexes(dst, database);
      phase = "Record publication checkpoint";
      await dst.query(`drop schema ${identifier(stage)}`);
      await dst.query("insert into app_meta.source_sync values ($1,clock_timestamp(),$2::jsonb) on conflict(source) do update set completed_at=excluded.completed_at,row_counts=excluded.row_counts", [database, JSON.stringify(counts)]);
      await publishCheckpoint(dst, job);
      phase = "Grant reader access";
      await dst.query(`revoke all on schema ${identifier(schema)}, app_meta from public`);
      if (readers.length) {
        await dst.query(`grant usage on schema ${identifier(schema)}, app_meta to ${grantees(readers)}`);
        await dst.query(`grant select on all tables in schema ${identifier(schema)}, app_meta to ${grantees(readers)}`);
      }
      if (database === "pdpa") {
        await dst.query(`grant insert, update, delete on cars.pdpa_clients to ${grantees(ROLES.pdpa)}`);
        await dst.query(`grant insert on cars.pdpa_audit_log to ${grantees(ROLES.pdpa)}`);
      }
      phase = "Commit publication";
      await dst.query("commit");
      console.log(`${database}: migration published atomically; ${JSON.stringify(counts)}`);
    } catch (error) {
      if (targetConnected) await dst.query("rollback").catch(() => {});
      if (sourceConnected) await src.query("rollback").catch(() => {});
      error.diagnosticStage = phase;
      throw error;
    } finally { await src.end().catch(() => {}); await dst.end(); }
  }

  async function main() {
    const action = process.argv[2];
    if (!["--setup", "--gold", "--gold-local", "--pdpa"].includes(action)) {
      throw new Error("Use --setup, --gold, --gold-local or --pdpa");
    }
    if (action === "--setup") await setup();
    else if (action === "--gold-local") {
      if (iamEnabled()) throw new Error("local-target-required");
      await migrate("gold", [localGoldReader(process.env.CLIENT_DATA_ADMIN_URL)]);
    }
    else await migrate(action.slice(2));
  }
  return { main, identifier, targetType, copyValue, projection, fingerprint, validateMarketAccountIds };
};
