"""Herramientas del laboratorio para compilar, consultar PostgreSQL y verificar la API."""
from __future__ import annotations

import argparse
import json
import math
import os
import shutil
import signal
import socket
import statistics
import subprocess
import tempfile
import time
from collections import Counter
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
CONFIG = json.loads((ROOT / "tools" / "project.json").read_text(encoding="utf-8"))
MAIN = f"devsenior.{CONFIG['database'].removeprefix('devsenior_')}.Main"
STATUSES = CONFIG["statuses"]
ENDPOINT = "/api/" + CONFIG["endpoint"]


def pg_env():
    defaults = {"PGHOST": "127.0.0.1", "PGPORT": str(CONFIG["db_port"]),
                "PGDATABASE": CONFIG["database"], "PGUSER": "devsenior",
                "PGPASSWORD": "devsenior_local", "PGCONNECT_TIMEOUT": "3"}
    return {**defaults, **os.environ}


def psql_command():
    psql = os.environ.get("DEV_PSQL") or shutil.which("psql")
    if psql:
        command = [psql]
    else:
        command = ["docker", "compose", "exec", "-T", "db", "psql",
                   "-U", "devsenior", "-d", CONFIG["database"]]
    return command + ["-X", "-q", "-A", "-t", "-v", "ON_ERROR_STOP=1"]


def psql(sql):
    try:
        result = subprocess.run(psql_command(), input=sql, text=True, encoding="utf-8",
                                capture_output=True, cwd=ROOT, env=pg_env(), timeout=20)
    except FileNotFoundError as error:
        raise RuntimeError("Instale psql o levante el servicio db con Docker Compose.") from error
    if result.returncode:
        raise RuntimeError(result.stderr.strip())
    return result.stdout.strip()


def build(temporary):
    temporary = Path(temporary)
    driver = os.environ.get("DEV_JDBC_JAR")
    if driver:
        driver = Path(driver).resolve(strict=True)
        classes = temporary / "classes"
        classes.mkdir()
        sources = sorted((ROOT / "src/main/java").rglob("*.java"))
        compiler = (["javac", "--release", "21"] if shutil.which("javac")
                    else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-source", "21", "-target", "21"])
        subprocess.run(compiler + ["--add-modules", "jdk.httpserver", "-encoding", "UTF-8",
                                   "-d", str(classes), *map(str, sources)], check=True, cwd=ROOT)
        shutil.copytree(ROOT / "src/main/resources", classes, dirs_exist_ok=True)
        return os.pathsep.join((str(classes), str(driver)))

    maven = shutil.which("mvn")
    if not maven:
        raise RuntimeError("Instale Maven y JDK 21 y verifique que mvn esté en PATH.")
    subprocess.run([maven, "-q", "-B", "-DskipTests", "package", "dependency:copy-dependencies"],
                   cwd=ROOT, check=True)
    return os.pathsep.join((str(ROOT / "target/classes"), str(ROOT / "target/dependency/*")))


def java_args(classpath):
    return ["java", "--add-modules", "jdk.httpserver", "-cp", classpath]


@dataclass(frozen=True)
class Response:
    status: int
    headers: object
    body: bytes

    def json(self):
        return json.loads(self.body)


@dataclass(frozen=True)
class Server:
    url: str
    pid: int
    log: Path

    def events(self):
        rows = self.log.read_text(encoding="utf-8", errors="replace").split("\n")[:-1]
        return [json.loads(row) for row in rows if row.startswith("{")]


def http(base, path, method="GET", timeout=8):
    request = Request(base.rstrip("/") + path, method=method)
    try:
        with urlopen(request, timeout=timeout) as response:
            return Response(response.status, response.headers, response.read())
    except HTTPError as error:
        with error:
            return Response(error.code, error.headers, error.read())


def wait_ready(base, process=None, seconds=12):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if process is not None and process.poll() is not None:
            raise RuntimeError(f"Java terminó con código {process.returncode}.")
        try:
            response = http(base, "/ready", timeout=3)
            if response.status == 200 and response.json() == {"status": "UP"}:
                return
        except (URLError, TimeoutError, ValueError):
            pass
        time.sleep(0.12)
    raise RuntimeError(f"/ready no respondió HTTP 200 en {seconds} segundos.")


@contextmanager
def running(mode=None, *, diagnostics=False, cache_ms=0, level="INFO"):
    with tempfile.TemporaryDirectory(prefix="devsenior-postgres-") as directory:
        temporary = Path(directory)
        classpath = build(temporary)
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            port = probe.getsockname()[1]
        env = dict(pg_env(), PORT=str(port), BIND_HOST="127.0.0.1", LOG_LEVEL=level,
                   APP_MODE=mode or CONFIG["default_mode"], LAB_DIAGNOSTICS=str(diagnostics).lower(),
                   CACHE_TTL_MS=str(cache_ms), APP_VERSION="notebook")
        log = temporary / "app.log"
        with log.open("wb") as output:
            process = subprocess.Popen(java_args(classpath) + [MAIN], cwd=ROOT, env=env,
                                       stdin=subprocess.DEVNULL, stdout=output, stderr=subprocess.STDOUT)
            server = Server(f"http://127.0.0.1:{port}", process.pid, log)
            try:
                try:
                    wait_ready(server.url, process)
                except RuntimeError as error:
                    raise RuntimeError(f"{error}\n{log.read_text(encoding='utf-8', errors='replace')}") from error
                yield server
            finally:
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def status_path(status):
    return ENDPOINT + "?status=" + status


def expected(status):
    if status not in STATUSES:
        raise ValueError("Estado ajeno al dominio del proyecto.")
    cfg = CONFIG
    # Los identificadores provienen de project.json y el estado se limita al catálogo anterior.
    return json.loads(psql(f"""
        SELECT COALESCE(json_agg(json_build_object(
            'id', a.id, '{cfg['json_code']}', a.{cfg['code']},
            '{cfg['label']}', b.name, '{cfg['json_value']}', a.{cfg['value']}
        ) ORDER BY a.id), '[]'::json)
        FROM {cfg['table']} a JOIN {cfg['relation']} b ON b.id = a.{cfg['fk']}
        WHERE a.status = '{status}';
    """))


def smoke(base, *, verify_database=False, production=False):
    health = http(base, "/health")
    assert health.status == 200 and health.json() == {"status": "UP"}, health
    ready = http(base, "/ready")
    assert ready.status == 200 and ready.json() == {"status": "UP"}, ready
    page = http(base, "/")
    assert page.status == 200 and "text/html" in page.headers["Content-Type"], page
    assert CONFIG["title"] in page.body.decode("utf-8")
    for status in STATUSES:
        listing = http(base, status_path(status))
        summary = http(base, "/api/summary?status=" + status)
        assert listing.status == summary.status == 200, status
        rows = listing.json()[CONFIG["endpoint"]]
        if verify_database:
            assert rows == expected(status), f"El HTTP y PostgreSQL difieren para {status}"
        assert summary.json() == {
            "count": len(rows), "total": sum(row[CONFIG["json_value"]] for row in rows),
        }, status
    invalid = http(base, ENDPOINT + "?status=OTHER")
    assert invalid.status == 400 and invalid.json()["error"] == "INVALID_STATUS"
    assert invalid.json()["requestId"] == invalid.headers.get("X-Request-ID")
    assert http(base, "/no-existe").status == 404
    unsupported = http(base, ENDPOINT, method="POST")
    assert unsupported.status == 405 and unsupported.headers.get("Allow") == "GET"
    if production:
        assert http(base, "/metrics").status == 404
    return {"frontend": "OK", "readiness": "UP", "contrato": "OK",
            "contraste_SQL": "OK" if verify_database else "omitido"}


def benchmark(base, *, samples=15, warmup=4):
    def measure():
        start = time.perf_counter_ns()
        result = http(base, status_path(STATUSES[0]))
        return result.status, (time.perf_counter_ns() - start) / 1_000_000

    for _ in range(warmup):
        assert measure()[0] == 200, "Error en el calentamiento."
    before = http(base, "/metrics").json()
    measurements = [measure() for _ in range(samples)]
    after = http(base, "/metrics").json()
    ordered = sorted(elapsed for _, elapsed in measurements)
    totals = {key: after[key] - before[key] for key in ("listingSql", "cacheHits", "cacheMisses") if key in after}
    return {"n": samples, "p50_ms": round(statistics.median(ordered), 3),
            "p95_ms": round(ordered[math.ceil(0.95 * samples) - 1], 3),
            "http": dict(Counter(status for status, _ in measurements)), **totals}


@contextmanager
def lock_table():
    # El ámbito de la transacción permite ensayar la recuperación sin modificar filas.
    table = CONFIG["table"]
    with tempfile.TemporaryFile() as log:
        process = subprocess.Popen(psql_command(), cwd=ROOT, env=pg_env(), text=True,
                                   stdin=subprocess.PIPE, stdout=log, stderr=log)
        try:
            process.stdin.write(f"BEGIN;\nLOCK TABLE {table} IN ACCESS EXCLUSIVE MODE;\n")
            process.stdin.flush()
            deadline = time.monotonic() + 7
            while time.monotonic() < deadline and process.poll() is None:
                acquired = psql(f"SELECT EXISTS(SELECT 1 FROM pg_locks "
                                f"WHERE relation='{table}'::regclass "
                                "AND mode='AccessExclusiveLock' AND granted);")
                if acquired == "t":
                    break
                time.sleep(0.09)
            else:
                log.seek(0)
                raise RuntimeError("La sesión SQL no adquirió el bloqueo: " + log.read().decode(errors="replace"))
            yield
        finally:
            if process.poll() is None:
                try:
                    process.communicate("ROLLBACK;\n", timeout=3)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.communicate()


def thread_dump(server):
    jcmd = shutil.which("jcmd")
    if jcmd:
        try:
            return subprocess.run([jcmd, str(server.pid), "Thread.print"], text=True, check=True,
                                  capture_output=True, timeout=1.1 if hasattr(signal, "SIGQUIT") else 5).stdout
        except subprocess.SubprocessError:
            if not hasattr(signal, "SIGQUIT"):
                raise
    if not hasattr(signal, "SIGQUIT"):
        raise FileNotFoundError("Instale JDK 21 para ejecutar jcmd.")
    offset = server.log.stat().st_size
    os.kill(server.pid, signal.SIGQUIT)
    deadline = time.monotonic() + 3
    while time.monotonic() < deadline:
        with server.log.open("rb") as output:
            output.seek(offset)
            chunk = output.read().decode("utf-8", errors="replace")
        start = chunk.find("Full thread dump")
        if start >= 0 and "JNI global refs" in chunk[start:]:
            return chunk[start:]
        time.sleep(0.03)
    raise TimeoutError("La JVM no escribió un volcado completo.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    run = commands.add_parser("run")
    run.add_argument("--mode", default=CONFIG["default_mode"])
    check = commands.add_parser("check")
    check.add_argument("--mode", default=CONFIG["default_mode"])
    remote = commands.add_parser("smoke")
    remote.add_argument("url")
    remote.add_argument("--production", action="store_true")
    remote.add_argument("--compare-postgres", action="store_true")
    args = parser.parse_args()
    if args.command == "run":
        with tempfile.TemporaryDirectory(prefix="devsenior-postgres-") as directory:
            subprocess.run(java_args(build(directory)) + [MAIN], cwd=ROOT, check=True,
                           env=dict(pg_env(), APP_MODE=args.mode))
    elif args.command == "check":
        with running(args.mode) as server:
            print(smoke(server.url, verify_database=True, production=True))
    else:
        wait_ready(args.url, seconds=25)
        print(smoke(args.url, verify_database=args.compare_postgres, production=args.production))


if __name__ == "__main__":
    main()
