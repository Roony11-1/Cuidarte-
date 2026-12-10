"""Muestrea `docker stats` durante una ejecución y escribe JSON Lines."""

from __future__ import annotations

import argparse
import json
import signal
import subprocess
import sys
import threading
import time
from datetime import datetime, timezone
from pathlib import Path

stop_event = threading.Event()


def request_stop(_signum: int, _frame: object) -> None:
    stop_event.set()


def collect_sample(containers: set[str]) -> list[dict[str, object]]:
    command = [
        "docker",
        "stats",
        "--no-stream",
        "--format",
        "{{json .}}",
    ]
    result = subprocess.run(
        command,
        check=True,
        capture_output=True,
        text=True,
        timeout=15,
    )
    samples: list[dict[str, object]] = []
    timestamp = datetime.now(timezone.utc).isoformat()
    for line in result.stdout.splitlines():
        if not line.strip():
            continue
        try:
            sample = json.loads(line)
        except json.JSONDecodeError:
            print(f"No se pudo interpretar docker stats: {line}", file=sys.stderr)
            continue
        if not isinstance(sample, dict):
            continue
        name = str(sample.get("Name") or sample.get("name") or "")
        if containers and name not in containers:
            continue
        sample["_timestamp"] = timestamp
        samples.append(sample)
    return samples


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True)
    parser.add_argument("--interval-seconds", type=float, default=1.0)
    parser.add_argument("--duration-seconds", type=float, default=0.0, help="0 = hasta recibir SIGTERM/SIGINT.")
    parser.add_argument("--containers", default="", help="Lista separada por comas; vacío = todos.")
    args = parser.parse_args()

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    containers = {name.strip() for name in args.containers.split(",") if name.strip()}
    started = time.monotonic()

    signal.signal(signal.SIGTERM, request_stop)
    signal.signal(signal.SIGINT, request_stop)

    with output.open("w", encoding="utf-8") as handle:
        while not stop_event.is_set():
            try:
                samples = collect_sample(containers)
                for sample in samples:
                    handle.write(json.dumps(sample, ensure_ascii=False) + "\n")
                handle.flush()
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired, OSError) as exc:
                print(f"No se pudo muestrear Docker: {exc}", file=sys.stderr)

            if args.duration_seconds > 0 and time.monotonic() - started >= args.duration_seconds:
                break
            stop_event.wait(max(0.1, args.interval_seconds))


if __name__ == "__main__":
    main()
