"""Run CDB operations tests in a temporary PostgreSQL container."""

import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time
import uuid


SERVICE = Path(__file__).resolve().parents[1]
REFERENCE_TABLES = {
    "access_type", "account_group_type", "account_type", "appointment_type",
    "country", "fund_source_type", "relationship_type", "risk_tag", "risk_type",
    "risk_type_scope", "shareholding_type", "third_party_type", "trustee_type",
    "vulnerable_business_type",
}


def read_fixture(path):
    text = path.read_text(encoding="utf-8-sig")
    if re.search(r"(?im)^(?:CREATE (?:FOREIGN TABLE|SERVER|USER MAPPING)\b|\\(?:c|connect|i|ir|include|!)(?:\s|$))", text):
        raise ValueError(f"{path} must contain local fixture definitions only")
    # Support dumps produced by psql versions that add restrict/unrestrict commands.
    return re.sub(r"(?m)^\\(?:un)?restrict .*$", "", text)


def run_suite(args):
    schema = read_fixture(args.schema)
    gold = read_fixture(args.gold_schema)
    references = read_fixture(args.references)
    if re.search(r"(?im)^(?:COPY |INSERT INTO )", schema + "\n" + gold):
        raise ValueError("The CDB and Gold schema files must be schema-only")
    copies = re.findall(r"(?im)^COPY\s+(\S+)", references)
    if not copies or set(copies) - {f"ref.{name}" for name in REFERENCE_TABLES}:
        raise ValueError("Expected a data-only dump of the CDB reference catalogues")

    suffix = uuid.uuid4().hex[:12]
    container = "cdb-coverage-" + suffix
    database = "cdb_ops_test_" + suffix
    owner_password = secrets.token_hex(24)
    reader_password = secrets.token_hex(24)
    writer_password = secrets.token_hex(24)
    container_id = subprocess.check_output(
        ["docker", "run", "--rm", "-d", "--name", container, "-p", "127.0.0.1::5432",
         "-e", "POSTGRES_USER=fixture", "-e", "POSTGRES_PASSWORD=" + owner_password,
         args.postgres_image, "-c", "cluster_name=" + container],
        text=True,
    ).strip()
    if not re.fullmatch(r"[a-f0-9]{64}", container_id):
        raise RuntimeError("Docker did not return the disposable container ID")

    def psql(sql, target=database):
        subprocess.run(
            ["docker", "exec", "-i", container_id, "psql", "-X", "-q", "-U", "fixture",
             "-d", target, "-v", "ON_ERROR_STOP=1", "-f", "-"],
            input=sql, encoding="utf-8", stdout=subprocess.DEVNULL, check=True,
        )

    try:
        mapping = subprocess.check_output(
            ["docker", "port", container_id, "5432/tcp"], text=True
        ).strip()
        match = re.fullmatch(r"127\.0\.0\.1:(\d+)", mapping)
        if not match:
            raise RuntimeError("Unexpected fixture PostgreSQL port mapping")
        for _ in range(30):
            identity = subprocess.run(
                ["docker", "exec", "-e", "PGPASSWORD=" + owner_password, container_id, "psql",
                 "-X", "-qAt", "-h", "127.0.0.1", "-U", "fixture", "-d", "postgres",
                 "-c", "show cluster_name"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
            )
            if identity.returncode == 0 and identity.stdout.strip() == container:
                break
            time.sleep(1)
        else:
            raise RuntimeError("Disposable PostgreSQL did not start")

        psql(f"""
            CREATE ROLE cdb_reader LOGIN PASSWORD '{reader_password}';
            CREATE ROLE cdb_writer LOGIN PASSWORD '{writer_password}';
            CREATE DATABASE {database};
            REVOKE CONNECT ON DATABASE postgres,template1,{database} FROM PUBLIC;
            GRANT CONNECT ON DATABASE {database} TO cdb_reader,cdb_writer;
        """, "postgres")
        psql(gold)
        psql(schema)
        operation = str(uuid.uuid4())
        psql(f"""
            BEGIN;
            SELECT set_config('cdb.operation_id','{operation}',true);
            INSERT INTO audit.operation(operation_id,operation_kind,actor_subject,actor_provider,database_principal,reason)
            VALUES('{operation}','MIGRATION','synthetic-fixture','TEST',session_user,'Fixture reference catalogues');
            {references}
            COMMIT;
        """)
        psql("""
            INSERT INTO app_meta.schema_migration(version,description,script_checksum,applied_by)
            VALUES ('012','Operations guards installed in fixture schema',repeat('0',64),session_user);
        """)
        psql((SERVICE / "src/test/resources/operations-fixture.sql").read_text(encoding="utf-8"))

        env = os.environ.copy()
        for name in ("CDB_LIVE_READ_TEST", "CDB_UI_FIXTURE"):
            env.pop(name, None)
        address = f"127.0.0.1:{match[1]}/{database}"
        env.update(
            CDB_OPERATIONS_TEST="true",
            CDB_DATABASE_URL=f"postgresql://cdb_reader:{reader_password}@{address}",
            CDB_WRITER_DATABASE_URL=f"postgresql://cdb_writer:{writer_password}@{address}",
        )
        if args.maven:
            maven = [args.maven]
        elif os.name == "nt":
            maven = [str(SERVICE / "mvnw.cmd")]
        else:
            maven = ["sh", str(SERVICE / "mvnw")]
        return subprocess.call(
            [*maven, *args.maven_arg, "test"], cwd=SERVICE, env=env
        )
    finally:
        subprocess.run(["docker", "stop", container_id], stdout=subprocess.DEVNULL, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--schema", type=Path, required=True, help="CDB schema-only dump with operations guards")
    parser.add_argument("--gold-schema", type=Path, required=True, help="Local table definitions for the Gold contract")
    parser.add_argument("--references", type=Path, required=True, help="Allowlisted ref table data-only dump")
    parser.add_argument("--postgres-image", default="postgres:15-alpine")
    parser.add_argument("--maven", help="Path to Maven when not using the service wrapper")
    parser.add_argument("--maven-arg", action="append", default=[])
    return run_suite(parser.parse_args())


if __name__ == "__main__":
    sys.exit(main())
