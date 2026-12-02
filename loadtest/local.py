#!/usr/bin/env python3
"""Manage only the isolated local k6 environment; never read the project's .env."""
import argparse
import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import secrets
import signal
import socket
import subprocess
import sys
import time
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parent.parent
RUNTIME = ROOT / "loadtest/.runtime"
BASE_URL = "http://127.0.0.1:18089"
MANAGEMENT_URL = "http://127.0.0.1:18090"
COMPOSE = ["docker", "compose", "-f", str(ROOT / "loadtest/compose.yaml")]
MARKER = "-Dbunch.loadtest.owner=289"


def clean_env():
    return {key: os.environ[key] for key in ("PATH", "HOME", "TMPDIR", "LANG", "DOCKER_HOST", "DOCKER_CONTEXT")
            if key in os.environ}


def private_file(path, contents):
    with path.open("w") as output:
        os.chmod(path, 0o600)
        output.write(contents)


def java_home():
    if sys.platform == "darwin":
        return subprocess.check_output(["/usr/libexec/java_home", "-v", "21"], text=True).strip()
    path = os.environ.get("JAVA_HOME")
    if not path:
        raise RuntimeError("Set JAVA_HOME to JDK 21")
    return path


def compose(*args, **kwargs):
    return subprocess.run(COMPOSE + list(args), env=clean_env(), check=True, **kwargs)


def require_local_docker():
    if os.environ.get("DOCKER_HOST") and not os.environ.get("DOCKER_CONTEXT"):
        endpoint = os.environ["DOCKER_HOST"]
    else:
        endpoint = subprocess.check_output(
            ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"],
            env=clean_env(), text=True).strip()
    if not endpoint.startswith("unix://"):
        raise RuntimeError("Local load tests require a Docker Unix socket; remote Docker is refused")


def sql(statement):
    return compose("exec", "-T", "postgres", "psql", "-X", "-v", "ON_ERROR_STOP=1",
                   "-U", "bunch_loadtest", "-d", "bunch_loadtest", "-Atc", statement,
                   capture_output=True, text=True).stdout.strip()


def owned_pid():
    path = RUNTIME / "app.pid"
    if not path.exists():
        return None
    try:
        pid = int(path.read_text())
    except ValueError as error:
        raise RuntimeError("Invalid load-test PID file; refusing to signal an unknown process") from error
    result = subprocess.run(["ps", "-p", str(pid), "-o", "command="], capture_output=True, text=True)
    if result.returncode:
        return None
    if MARKER not in result.stdout or str(ROOT / "build/libs/app.jar") not in result.stdout:
        raise RuntimeError("Recorded PID belongs to another process; refusing to signal it")
    return pid


def persist_process_pid(process):
    temporary = RUNTIME / "app.pid.tmp"
    try:
        private_file(temporary, str(process.pid))
        temporary.replace(RUNTIME / "app.pid")
    except BaseException:
        if process.poll() is None:
            try:
                os.killpg(process.pid, signal.SIGTERM)
            except ProcessLookupError:
                pass
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait(timeout=5)
        temporary.unlink(missing_ok=True)
        raise


def start():
    if owned_pid():
        raise RuntimeError("This load-test app is already running")
    for port in (18089, 18090):
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", port))
    try:
        start_app()
    except BaseException:
        try:
            stop()
        except (RuntimeError, OSError, subprocess.SubprocessError):
            print("Startup cleanup failed; inspect only the load-test project", file=sys.stderr)
        raise


def start_app():
    compose("up", "-d", "--wait")
    env = clean_env()
    env["JAVA_HOME"] = java_home()
    with (RUNTIME / "build.log").open("w") as output:
        subprocess.run([str(ROOT / "gradlew"), "bootJar", "--console=plain"], cwd=ROOT,
                       env=env, stdout=output, stderr=subprocess.STDOUT, check=True)
    secret_path = RUNTIME / "jwt-secret"
    if not secret_path.exists():
        private_file(secret_path, base64.b64encode(secrets.token_bytes(64)).decode())
    env.update({
        "SPRING_PROFILES_ACTIVE": "local",
        "SERVER_ADDRESS": "127.0.0.1", "SERVER_PORT": "18089",
        "MANAGEMENT_SERVER_ADDRESS": "127.0.0.1", "MANAGEMENT_SERVER_PORT": "18090",
        "DB_URL": "jdbc:postgresql://127.0.0.1:55489/bunch_loadtest",
        "DB_USERNAME": "bunch_loadtest", "DB_PASSWORD": "bunch_loadtest_local",
        "REDIS_HOST": "127.0.0.1", "REDIS_PORT": "56389",
        "JWT_SECRET": secret_path.read_text().strip(),
        "APPLE_CLIENT_ID": "loadtest-apple", "GOOGLE_CLIENT_ID": "loadtest-google",
        "KAKAO_NATIVE_APP_KEY": "loadtest-kakao",
        "TERMS_SERVICE_VERSION": "loadtest-v1", "TERMS_PRIVACY_VERSION": "loadtest-v1",
        "TERMS_AGE_VERSION": "loadtest-v1",
        "R2_ENDPOINT": "http://127.0.0.1:19099", "R2_BUCKET": "bunch-loadtest",
        "R2_ACCESS_KEY_ID": "loadtest-only", "R2_SECRET_ACCESS_KEY": "loadtest-only",
        "ASYNC_JOB_WORKER_ENABLED": "false",
        "SPRING_JPA_SHOW_SQL": "false",
    })
    with (RUNTIME / "app.log").open("a") as output:
        process = subprocess.Popen([str(Path(env["JAVA_HOME"]) / "bin/java"), MARKER,
                                    "-Xms256m", "-Xmx512m", "-jar", str(ROOT / "build/libs/app.jar")],
                                   cwd=ROOT, env=env, stdout=output, stderr=subprocess.STDOUT,
                                   start_new_session=True)
    persist_process_pid(process)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    for _ in range(120):
        if process.poll() is not None:
            raise RuntimeError("App exited; inspect ignored loadtest/.runtime/app.log locally")
        try:
            with opener.open(MANAGEMENT_URL + "/actuator/health", timeout=1) as response:
                if json.load(response).get("status") == "UP":
                    print("Load-test app ready at " + BASE_URL, flush=True)
                    return
        except (OSError, ValueError):
            pass
        time.sleep(1)
    raise RuntimeError("App startup timed out; inspect ignored app.log")


def jwt(secret, member_id, sid, token_type):
    def encode(value):
        raw = json.dumps(value, separators=(",", ":")).encode()
        return base64.urlsafe_b64encode(raw).rstrip(b"=")
    now = int(time.time())
    claims = {"sub": str(member_id), "jti": str(uuid.uuid4()), "sid": sid,
              "tokenType": token_type, "iat": now, "exp": now + 86400}
    if token_type == "access":
        claims["role"] = "ROLE_USER"
    unsigned = encode({"alg": "HS512", "typ": "JWT"}) + b"." + encode(claims)
    signature = hmac.new(secret, unsigned, hashlib.sha512).digest()
    return (unsigned + b"." + base64.urlsafe_b64encode(signature).rstrip(b"=")).decode()


def fixtures():
    if not owned_pid():
        raise RuntimeError("Start this load-test app before preparing fixtures")
    expected = [(n, (n - 1) // 5 + 1) for n in range(1, 21)]
    rows = sql("SELECT m.id, bm.bunch_id FROM members m JOIN bunch_memberships bm ON bm.member_id=m.id "
               "WHERE m.signup_status='COMPLETED' AND m.account_status='ACTIVE' AND bm.status='ACTIVE' "
               "ORDER BY m.id")
    actual = [tuple(map(int, row.split("|"))) for row in rows.splitlines()]
    if actual != expected:
        raise RuntimeError("Expected seeded 20 completed members with matching memberships")
    secret = base64.b64decode((RUNTIME / "jwt-secret").read_text())
    accounts = []
    for member_id, bunch_id in expected:
        sid = str(uuid.uuid4())
        refresh = jwt(secret, member_id, sid, "refresh")
        digest = hashlib.sha256(refresh.encode()).hexdigest()
        # redis-cli reads the value from stdin: tokens and session material never appear in argv/stdout.
        compose("exec", "-T", "redis", "redis-cli", "-x", "SET", "session:" + sid,
                input=f"{member_id}:{digest}", capture_output=True, text=True)
        compose("exec", "-T", "redis", "redis-cli", "EXPIRE", "session:" + sid, "86400",
                capture_output=True, text=True)
        accounts.append({"memberId": member_id, "bunchId": bunch_id,
                         "accessToken": jwt(secret, member_id, sid, "access")})
    private_file(RUNTIME / "fixtures.json", json.dumps(accounts))
    print("Prepared 20 local JWT + Redis session fixtures (24h TTL); values not printed", flush=True)


def seed():
    if not owned_pid():
        raise RuntimeError("Start this load-test app before seeding")
    with (ROOT / "loadtest/seed.sql").open() as source:
        compose("exec", "-T", "postgres", "psql", "-X", "-v", "ON_ERROR_STOP=1",
                "-U", "bunch_loadtest", "-d", "bunch_loadtest", stdin=source,
                stdout=subprocess.DEVNULL)
    fixtures()


def stop():
    try:
        pid = owned_pid()
    except RuntimeError:
        compose("stop")
        raise
    if pid:
        os.kill(pid, signal.SIGTERM)
        for _ in range(30):
            if not owned_pid():
                break
            time.sleep(1)
        else:
            raise RuntimeError("App has not stopped; leaving Compose running for diagnosis")
    (RUNTIME / "app.pid").unlink(missing_ok=True)
    compose("stop")
    print("Stopped only load-test services; data and local evidence retained")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("start", "seed", "fixtures", "stop"))
    args = parser.parse_args()
    os.umask(0o077)
    RUNTIME.mkdir(mode=0o700, parents=True, exist_ok=True)
    os.chmod(RUNTIME, 0o700)
    try:
        require_local_docker()
        {"start": start, "seed": seed, "fixtures": fixtures, "stop": stop}[args.command]()
    except (RuntimeError, OSError, subprocess.CalledProcessError) as error:
        # subprocess exceptions may include argv; our argv never includes raw JWT/credentials.
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
