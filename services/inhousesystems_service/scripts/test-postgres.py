"""Run Inhouse Systems coverage tests in a disposable PostgreSQL container."""

import argparse
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET


SERVICE = Path(__file__).resolve().parents[1]
SUREFIRE = SERVICE / "target/surefire-reports"
POSTGRES_TESTS = (
    "com.workbench.PdpaPostgresTest",
    "com.workbench.pdpa.ConsentOutboxPostgresTest",
    "com.workbench.RwsPostgresTest",
    "com.workbench.RwsReportPostgresTest",
)
JACOCO = SERVICE / "target/site/jacoco/jacoco.xml"


def run_tests(args, url):
    if args.maven:
        maven = [args.maven]
    elif os.name == "nt":
        maven = [str(SERVICE / "mvnw.cmd")]
    else:
        maven = ["sh", str(SERVICE / "mvnw")]

    reports = [SUREFIRE / f"TEST-{test}.xml" for test in POSTGRES_TESTS]
    prior = {path: path.stat().st_mtime_ns if path.exists() else None
             for path in (*reports, JACOCO)}
    env = dict(os.environ, JAVA_TEST_DATABASE_URL=url)
    result = subprocess.run(
        [*maven, *args.maven_arg, "-Djacoco.append=false", "test"],
        cwd=SERVICE, env=env,
    )
    if result.returncode:
        return result.returncode

    for path, before in prior.items():
        if not path.is_file() or path.stat().st_mtime_ns == before:
            raise RuntimeError(f"This run did not generate {path.relative_to(SERVICE)}")
    for path in reports:
        suite = ET.parse(path).getroot()
        if int(suite.attrib["tests"]) == 0 or any(
            int(suite.attrib.get(key, 0)) for key in ("skipped", "failures", "errors")
        ):
            raise RuntimeError(f"Expected all tests in {suite.attrib['name']} to pass")
    print(f"All four PostgreSQL suites passed. JaCoCo XML: {JACOCO}")
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--postgres-image", default="postgres:15-alpine")
    parser.add_argument("--maven", help="Path to Maven when not using the service wrapper")
    parser.add_argument("--maven-arg", action="append", default=[])
    args = parser.parse_args()

    name = "inhousesystems-coverage-" + uuid.uuid4().hex[:12]
    password = secrets.token_hex(24)
    container = subprocess.check_output(
        ["docker", "run", "--rm", "-d", "--name", name, "-p", "127.0.0.1::5432",
         "-e", "POSTGRES_USER=fixture", "-e", "POSTGRES_PASSWORD=" + password,
         args.postgres_image, "-c", "cluster_name=" + name],
        text=True,
    ).strip()
    if not re.fullmatch(r"[a-f0-9]{64}", container):
        raise RuntimeError("Docker did not return the disposable container ID")

    try:
        port_mapping = subprocess.check_output(
            ["docker", "port", container, "5432/tcp"], text=True
        ).strip()
        match = re.fullmatch(r"127\.0\.0\.1:(\d+)", port_mapping)
        if not match:
            raise RuntimeError("Unexpected fixture PostgreSQL port mapping")

        for _ in range(30):
            ready = subprocess.run(
                ["docker", "exec", "-e", "PGPASSWORD=" + password, container, "psql",
                 "-X", "-qAt", "-h", "127.0.0.1", "-U", "fixture", "-d", "postgres",
                 "-c", "show cluster_name"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
            )
            if ready.returncode == 0 and ready.stdout.strip() == name:
                break
            time.sleep(1)
        else:
            raise RuntimeError("Disposable PostgreSQL did not start")

        return run_tests(args, f"postgresql://fixture:{password}@127.0.0.1:{match[1]}/postgres")
    finally:
        subprocess.run(["docker", "stop", container], stdout=subprocess.DEVNULL, check=True)


if __name__ == "__main__":
    sys.exit(main())
