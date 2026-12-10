"""Registra perfil de capacidad fija y límites del pipeline de escala."""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
from typing import Any


def env_int(name: str, default: int = 0) -> int:
    return int(os.environ.get(name) or default)


def env_float(name: str, default: float = 0.0) -> float:
    return float(os.environ.get(name) or default)


def build_profile() -> dict[str, Any]:
    users_levels = [
        int(piece.strip())
        for piece in os.environ.get("USERS_LEVELS", "100,150,200,300").split(",")
        if piece.strip()
    ]
    return {
        "fixed_capacity": True,
        "sequential_profiles": True,
        "cloud_provider": "none",
        "uses_aws": False,
        "results_basis": "Límites de contenedores definidos en Docker Compose; machine_type es solo una referencia similar a AWS",
        "machine_provider": "Máquina local o runner de GitHub Actions; contenedores limitados por Docker Compose",
        "machine_type": os.environ.get("MACHINE_TYPE", "t3.medium"),
        "machine_type_is_reference": True,
        "no_autoscaling": True,
        "runner_label": os.environ.get("RUNNER_LABEL", ""),
        "machine": os.environ.get("RUNNER_NAME", ""),
        "os": os.environ.get("RUNNER_OS", ""),
        "arch": os.environ.get("RUNNER_ARCH", ""),
        "users_levels": users_levels,
        "loops": env_int("LOOPS", 10),
        "ramp_up_seconds": env_int("RAMP_UP_SECONDS", 60),
        "max_p95_ms": env_float("MAX_P95_MS", 300.0),
        "per_container_limits": {
            "jmeter": {
                "cpus": os.environ.get("JMETER_CPUS", ""),
                "memory": os.environ.get("JMETER_MEMORY", ""),
                "memory_swap": os.environ.get("JMETER_MEMORY_SWAP", ""),
                "pids_limit": os.environ.get("JMETER_PIDS_LIMIT", ""),
                "jvm_args": os.environ.get("JMETER_JVM_ARGS", ""),
            },
            "backend": {
                "cpus": os.environ.get("SUT_CPUS", ""),
                "memory": os.environ.get("SUT_MEMORY", ""),
                "memory_swap": os.environ.get("SUT_MEMORY_SWAP", ""),
                "mem_reservation": os.environ.get("SUT_MEM_RESERVATION", ""),
                "pids_limit": os.environ.get("SUT_PIDS_LIMIT", ""),
                "node_heap_mb": os.environ.get("SUT_NODE_HEAP_MB", ""),
            },
            "postgres": {
                "cpus": os.environ.get("POSTGRES_CPUS", ""),
                "memory": os.environ.get("POSTGRES_MEMORY", ""),
                "memory_swap": os.environ.get("POSTGRES_MEMORY_SWAP", ""),
                "mem_reservation": os.environ.get("POSTGRES_MEM_RESERVATION", ""),
                "pids_limit": os.environ.get("POSTGRES_PIDS_LIMIT", ""),
            },
        },
        "timeouts": {
            "per_profile_minutes": env_int("PROFILE_TIMEOUT_SECONDS", 900) / 60,
            "profile_timeout_seconds": env_int("PROFILE_TIMEOUT_SECONDS", 900),
            "job_timeout_minutes": os.environ.get("JOB_TIMEOUT_MINUTES", ""),
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(build_profile(), indent=2, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main()
