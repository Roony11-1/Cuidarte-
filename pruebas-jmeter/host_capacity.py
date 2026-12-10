"""Registra capacidad del runner y límites aplicados para reproducir pruebas."""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
from typing import Any


def read_text(path: str) -> str:
    try:
        return Path(path).read_text(encoding="utf-8").strip()
    except OSError:
        return ""


def meminfo() -> dict[str, int]:
    result: dict[str, int] = {}
    for line in read_text("/proc/meminfo").splitlines():
        if ":" not in line:
            continue
        key, rest = line.split(":", 1)
        value = rest.strip().split(" ", 1)[0]
        try:
            result[key] = int(value)  # /proc/meminfo reports KiB.
        except ValueError:
            continue
    return result


def cgroup_memory_limit_bytes() -> int | None:
    v2 = read_text("/sys/fs/cgroup/memory.max")
    if v2 and v2 != "max":
        try:
            return int(v2)
        except ValueError:
            pass
    v1 = read_text("/sys/fs/cgroup/memory/memory.limit_in_bytes")
    if v1:
        try:
            value = int(v1)
            # cgroup v1 uses a very large sentinel for "unlimited".
            if value < 1 << 60:
                return value
        except ValueError:
            pass
    return None


def cgroup_cpu_quota() -> float | None:
    v2 = read_text("/sys/fs/cgroup/cpu.max")
    if v2:
        pieces = v2.split()
        if len(pieces) >= 2 and pieces[0] != "max":
            try:
                quota = int(pieces[0])
                period = int(pieces[1])
                if period > 0:
                    return quota / period
            except ValueError:
                pass
    quota_raw = read_text("/sys/fs/cgroup/cpu/cpu.cfs_quota_us")
    period_raw = read_text("/sys/fs/cgroup/cpu/cpu.cfs_period_us")
    if quota_raw and period_raw:
        try:
            quota = int(quota_raw)
            period = int(period_raw)
            if quota > 0 and period > 0:
                return quota / period
        except ValueError:
            pass
    return None


def host_capacity() -> dict[str, Any]:
    memory = meminfo()
    mem_total_mb = round(memory.get("MemTotal", 0) / 1024, 2)
    mem_available_mb = round(memory.get("MemAvailable", 0) / 1024, 2)
    cgroup_limit = cgroup_memory_limit_bytes()
    return {
        "cpu_count_os": os.cpu_count(),
        "cpu_quota_cpus_cgroup": cgroup_cpu_quota(),
        "memory_total_mb_host": mem_total_mb,
        "memory_available_mb_host": mem_available_mb,
        "memory_limit_mb_cgroup": round(cgroup_limit / (1024 * 1024), 2) if cgroup_limit else None,
        "platform": os.name,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True)
    parser.add_argument("--capacity-profile", help="JSON opcional con límites aplicados; se fusiona en la salida.")
    args = parser.parse_args()

    result = {"host": host_capacity(), "fixed_capacity": True}
    if args.capacity_profile:
        profile_path = Path(args.capacity_profile)
        if profile_path.exists():
            result["applied_limits"] = json.loads(profile_path.read_text(encoding="utf-8"))

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")
    print(json.dumps(result, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
