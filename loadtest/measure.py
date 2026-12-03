#!/usr/bin/env python3
"""Run separate k6 stages and retain local summaries and read-only observations."""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import threading
import time
import urllib.request

from local import BASE_URL, MANAGEMENT_URL, ROOT, RUNTIME, COMPOSE, clean_env, owned_pid, require_local_docker


def now():
    return datetime.now(timezone.utc).isoformat()


def save(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2))
    path.chmod(0o600)


def duration(value):
    match = re.fullmatch(r"([1-9][0-9]*)(s|m)", value)
    if not match or not 1 <= int(match[1]) * (60 if match[2] == "m" else 1) <= 3600:
        raise argparse.ArgumentTypeError("duration must be 1s..3600s or equivalent minutes")
    return value


def rates(value):
    if not re.fullmatch(r"[1-9][0-9]*(,[1-9][0-9]*)*", value):
        raise argparse.ArgumentTypeError("rates must be comma-separated positive integers")
    parsed = [int(x) for x in value.split(",")]
    if any(x > 1000 for x in parsed) or len(parsed) != len(set(parsed)):
        raise argparse.ArgumentTypeError("rates must be distinct and at most 1000")
    return parsed


def stages(suite, requested_rates, requested_duration):
    if suite in ("all", "smoke"):
        yield "smoke", "smoke.js", {}, "30s"
    if suite in ("all", "baseline"):
        yield "warmup", "api-baseline.js", {"API": "feed", "RATE": "5"}, "30s"
        for api in ("bunches", "home", "photos", "feed"):
            for rate in requested_rates:
                yield f"{api}-{rate}", "api-baseline.js", {"API": api, "RATE": str(rate)}, requested_duration
    if suite in ("all", "flow"):
        for rate in requested_rates:
            yield f"flow-{rate}", "user-flow.js", {"RATE": str(rate)}, requested_duration
    if suite == "explore":
        for rate in (40, 80):
            yield f"mixed-{rate}", "mixed-read.js", {"RATE": str(rate)}, "60s"


def database_stats():
    query = "SELECT row_to_json(s) FROM (SELECT xact_commit,xact_rollback,blks_read,blks_hit," \
            "tup_returned,tup_fetched,tup_inserted,tup_updated,tup_deleted,deadlocks,temp_bytes " \
            "FROM pg_stat_database WHERE datname=current_database()) s"
    try:
        result = subprocess.run(COMPOSE + ["exec", "-T", "postgres", "psql", "-X", "-U", "bunch_loadtest",
                                          "-d", "bunch_loadtest", "-Atc", query],
                                env=clean_env(), capture_output=True, text=True, timeout=4, check=True)
        return json.loads(result.stdout)
    except InterruptedError:
        raise
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        return {"collection_error": type(error).__name__}


def observe(stop, path):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    prefixes = ("http_server_requests_", "jvm_memory_", "jvm_gc_", "hikaricp_", "process_cpu_", "system_cpu_")
    with path.open("w") as output:
        while not stop.is_set():
            started = time.monotonic()
            row = {"at": now(), "errors": []}
            try:
                with opener.open(MANAGEMENT_URL + "/actuator/prometheus", timeout=2) as response:
                    row["prometheus"] = [line for line in response.read().decode().splitlines()
                                         if line.startswith(prefixes)]
            except (OSError, ValueError) as error:
                row["errors"].append("prometheus:" + type(error).__name__)
            try:
                result = subprocess.run(["docker", "stats", "--no-stream", "--format", "{{json .}}",
                                         "bunch-loadtest-postgres-1", "bunch-loadtest-redis-1"],
                                        env=clean_env(), capture_output=True, text=True, timeout=4, check=True)
                row["docker"] = [json.loads(line) for line in result.stdout.splitlines() if line]
            except (OSError, ValueError, subprocess.SubprocessError) as error:
                row["errors"].append("docker:" + type(error).__name__)
            output.write(json.dumps(row) + "\n")
            output.flush()
            stop.wait(max(0.1, 5 - (time.monotonic() - started)))


def stop_process(process):
    if process is None or process.poll() is not None:
        return
    try:
        os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError:
        process.wait(timeout=5)
        return
    try:
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL)
        process.wait(timeout=5)


def observation_status(path, before, after):
    try:
        samples = [json.loads(line) for line in path.read_text().splitlines() if line]
        errors = sum(len(sample.get("errors", [])) for sample in samples)
        missing = sum(not sample.get("prometheus") or len(sample.get("docker", [])) != 2 for sample in samples)
        complete = bool(samples) and not errors and not missing
        complete = complete and "collection_error" not in before and "collection_error" not in after
        return {"complete": complete, "samples": len(samples), "collection_errors": errors,
                "missing_samples": missing}
    except (OSError, ValueError, TypeError):
        return {"complete": False, "collection_errors": 1}


def interrupted_by_term(_signum, _frame):
    raise InterruptedError("SIGTERM")


def run_stage(k6, folder, name, script, settings, stage_duration):
    summary = folder / (name + ".json")
    row = {"name": name, "script": script, "settings": settings, "duration": stage_duration,
           "started_at": now(), "summary_file": summary.name, "database_before": database_stats()}
    env = {key: os.environ[key] for key in ("PATH", "HOME", "TMPDIR", "LANG") if key in os.environ}
    env.update(settings)
    env.update({"BASE_URL": BASE_URL, "DURATION": stage_duration, "SUMMARY_PATH": str(summary)})
    command = [k6, "run", "--summary-trend-stats", "avg,min,med,max,p(95),p(99)",
               str(ROOT / "loadtest/k6" / script)]
    print(f"START {name}: {settings} {stage_duration}", flush=True)
    stop = threading.Event()
    observer = threading.Thread(target=observe, args=(stop, folder / (name + "-observations.jsonl")), daemon=True)
    observer.start()
    process = None
    try:
        seconds = int(stage_duration[:-1]) * (60 if stage_duration.endswith("m") else 1)
        with (folder / (name + ".log")).open("w") as output:
            process = subprocess.Popen(command, cwd=ROOT, env=env, stdout=output, stderr=subprocess.STDOUT,
                                       start_new_session=True)
            row["exit_code"] = process.wait(timeout=seconds + 90)
        row["k6_exit_code"] = row["exit_code"]
    except (KeyboardInterrupt, InterruptedError) as error:
        row.update(exit_code=130 if isinstance(error, KeyboardInterrupt) else 143, interrupted=True)
    except (OSError, subprocess.TimeoutExpired) as error:
        row.update(exit_code=1, execution_error=type(error).__name__)
    finally:
        stop_process(process)
        stop.set()
        observer.join(timeout=8)
    row["ended_at"] = now()
    row["database_after"] = database_stats()
    row["observability"] = observation_status(folder / (name + "-observations.jsonl"),
                                              row["database_before"], row["database_after"])
    if not row["observability"]["complete"] and row["exit_code"] == 0:
        row.update(exit_code=1, execution_error="observability_incomplete")
    try:
        metrics = json.loads(summary.read_text())["metrics"]
        row["aggregate"] = {key: metrics.get(key, {}).get("values", {}) for key in
                            ("http_reqs", "http_req_duration", "http_req_failed", "checks", "dropped_iterations")}
        if not row["aggregate"]["http_reqs"].get("count"):
            raise ValueError("no requests measured")
    except (OSError, ValueError, KeyError, TypeError) as error:
        row["summary_error"] = type(error).__name__
        if row["exit_code"] == 0:
            row["exit_code"] = 1
    print(f"END {name}: exit={row['exit_code']} " + json.dumps(row.get("aggregate", {})), flush=True)
    return row


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--suite", choices=("all", "smoke", "baseline", "flow", "explore"), default="all")
    parser.add_argument("--rates", type=rates, default=rates("5,10,20"))
    parser.add_argument("--duration", type=duration, default="120s")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,59}", args.output):
        parser.error("output must be a simple directory name, up to 60 characters")
    os.umask(0o077)
    require_local_docker()
    if not owned_pid() or not (RUNTIME / "fixtures.json").exists():
        parser.error("Run local.py start and seed/fixtures first")
    k6 = shutil.which(os.environ.get("K6_BIN", "k6"))
    if not k6:
        parser.error("k6 is required; set K6_BIN or PATH")
    folder = RUNTIME / args.output
    folder.mkdir(mode=0o700)  # Deliberately refuse to overwrite evidence.
    manifest = {"suite": args.suite, "started_at": now(), "status": "running", "runs": [],
                "source_commit": subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip(),
                "script_sha256": {p.name: hashlib.sha256(p.read_bytes()).hexdigest()
                                  for p in (ROOT / "loadtest/k6").glob("*.js")}}
    save(folder / "index.json", manifest)
    signal.signal(signal.SIGTERM, interrupted_by_term)
    try:
        for name, script, settings, stage_duration in stages(args.suite, args.rates, args.duration):
            row = run_stage(k6, folder, name, script, settings, stage_duration)
            manifest["runs"].append(row)
            save(folder / "index.json", manifest)
            if row["exit_code"] != 0:
                manifest.update(status="interrupted" if row.get("interrupted") else "failed", ended_at=now())
                save(folder / "index.json", manifest)
                return row["exit_code"] if row["exit_code"] > 0 else 1
    except (KeyboardInterrupt, InterruptedError) as error:
        manifest.update(status="interrupted", ended_at=now())
        save(folder / "index.json", manifest)
        return 130 if isinstance(error, KeyboardInterrupt) else 143
    manifest.update(status="passed", ended_at=now())
    save(folder / "index.json", manifest)
    return 0


if __name__ == "__main__":
    sys.exit(main())
