"""Consolida ejecuciones JMeter por nivel de usuarios en JSON, CSV y Markdown."""

from __future__ import annotations

import argparse
import csv
import json
import math
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

PERF_PREFIX = "PERF_"
SETUP_PREFIXES = ("Setup_", "TearDown_")


def percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    k = (len(ordered) - 1) * (pct / 100.0)
    lower = math.floor(k)
    upper = math.ceil(k)
    if lower == upper:
        return ordered[int(k)]
    return ordered[lower] * (upper - k) + ordered[upper] * (k - lower)


def read_json(path: Path) -> dict[str, Any]:
    if not path.exists():
        return {}
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, OSError):
        return {}


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    if not path.exists():
        return []
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if not line.strip():
            continue
        try:
            value = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(value, dict):
            rows.append(value)
    return rows


def read_jtl(path: Path) -> list[dict[str, str]]:
    if not path.exists():
        return []
    with path.open("r", encoding="utf-8", errors="replace", newline="") as handle:
        return list(csv.DictReader(handle))


def is_success(row: dict[str, str]) -> bool:
    return row.get("success", "").strip().lower() == "true"


def response_code(row: dict[str, str]) -> int | None:
    raw = (row.get("responseCode") or "").strip()
    if not raw.isdigit():
        return None
    return int(raw)


def elapsed_ms(row: dict[str, str]) -> float:
    try:
        return float(row.get("elapsed") or 0)
    except ValueError:
        return 0.0


def timestamp_ms(row: dict[str, str]) -> int | None:
    raw = (row.get("timeStamp") or "").strip()
    if not raw.isdigit():
        return None
    return int(raw)


def int_field(row: dict[str, str], name: str) -> int:
    raw = (row.get(name) or "").strip()
    try:
        return int(float(raw))
    except ValueError:
        return 0


def percent_value(value: Any) -> float:
    if value is None:
        return 0.0
    if isinstance(value, (int, float)):
        return float(value)
    raw = str(value).strip().removesuffix("%").strip()
    try:
        return float(raw)
    except ValueError:
        return 0.0


def size_to_mb(value: Any) -> float:
    if value is None:
        return 0.0
    raw = str(value).strip()
    if not raw or raw == "--":
        return 0.0
    first = raw.split("/", 1)[0].strip()
    number = ""
    unit = ""
    for char in first:
        if char.isdigit() or char in {".", ","}:
            number += char
        elif char.isalpha():
            unit += char
        elif char.isspace():
            continue
    try:
        amount = float(number.replace(",", "."))
    except ValueError:
        return 0.0
    factors = {
        "b": 1 / (1024 * 1024),
        "kib": 1 / 1024,
        "kb": 1 / 1000,
        "mib": 1.0,
        "mb": 1.0,
        "gib": 1024.0,
        "gb": 1000.0,
        "tib": 1024.0 * 1024,
        "tb": 1_000_000.0,
    }
    return amount * factors.get(unit.lower() or "b", 1.0)


def _size_to_mb_raw(raw: str) -> float:
    number = ""
    unit = ""
    for char in raw:
        if char.isdigit() or char in {".", ","}:
            number += char
        elif char.isalpha():
            unit += char
    try:
        amount = float(number.replace(",", "."))
    except ValueError:
        return 0.0
    factors = {
        "b": 1 / (1024 * 1024),
        "kib": 1 / 1024,
        "kb": 1 / 1000,
        "mib": 1.0,
        "mb": 1.0,
        "gib": 1024.0,
        "gb": 1000.0,
        "tib": 1024.0 * 1024,
        "tb": 1_000_000.0,
    }
    return amount * factors.get(unit.lower() or "b", 1.0)


def summarize_resources(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    grouped: dict[str, list[dict[str, Any]]] = defaultdict(list)
    for row in rows:
        name = str(row.get("Name") or row.get("name") or "unknown")
        grouped[name].append(row)

    summaries: list[dict[str, Any]] = []
    for name, samples in sorted(grouped.items()):
        cpu = [percent_value(row.get("CPUPerc") or row.get("cpu_pct")) for row in samples]
        mem = [percent_value(row.get("MemPerc") or row.get("mem_pct")) for row in samples]
        pids = [int_field({"value": str(row.get("PIDs") or row.get("pids") or 0)}, "value") for row in samples]

        mem_usage_mb: list[float] = []
        mem_limit_mb: list[float] = []
        for row in samples:
            mem_usage = row.get("MemUsage") or row.get("mem_usage") or ""
            if isinstance(mem_usage, str) and "/" in mem_usage:
                usage_raw, limit_raw = mem_usage.split("/", 1)
                mem_usage_mb.append(_size_to_mb_raw(usage_raw.strip()))
                mem_limit_mb.append(_size_to_mb_raw(limit_raw.strip()))
            elif mem_usage:
                mem_usage_mb.append(size_to_mb(mem_usage))
            if row.get("mem_usage_mb") is not None:
                mem_usage_mb.append(float(row["mem_usage_mb"]))
            if row.get("mem_limit_mb") is not None:
                mem_limit_mb.append(float(row["mem_limit_mb"]))

        summaries.append(
            {
                "container": name,
                "samples": len(samples),
                "cpu_pct_avg": round(sum(cpu) / len(cpu), 2) if cpu else 0.0,
                "cpu_pct_max": round(max(cpu), 2) if cpu else 0.0,
                "mem_pct_avg": round(sum(mem) / len(mem), 2) if mem else 0.0,
                "mem_pct_max": round(max(mem), 2) if mem else 0.0,
                "mem_usage_mb_max": round(max(mem_usage_mb), 2) if mem_usage_mb else 0.0,
                "mem_limit_mb": round(max(mem_limit_mb), 2) if mem_limit_mb else 0.0,
                "pids_max": max(pids) if pids else 0,
            }
        )
    return summaries


def summarize_profile(
    users: int,
    profile_dir: Path,
    max_p95_ms: float,
) -> dict[str, Any]:
    jtl_path = profile_dir / "results.jtl"
    rows = read_jtl(jtl_path)
    perf_rows = [row for row in rows if row.get("label", "").startswith(PERF_PREFIX)]
    setup_teardown_rows = [row for row in rows if row.get("label", "").startswith(SETUP_PREFIXES)]

    latencies = [elapsed_ms(row) for row in perf_rows]
    failed = [row for row in perf_rows if not is_success(row)]
    codes = [response_code(row) for row in perf_rows]
    known_codes = [code for code in codes if code is not None]
    http_4xx = [row for row in perf_rows if (code := response_code(row)) is not None and 400 <= code < 500]
    http_5xx = [row for row in perf_rows if (code := response_code(row)) is not None and 500 <= code < 600]
    connection_errors = [
        row
        for row in perf_rows
        if (code := response_code(row)) is None or code <= 0
    ]
    other_failed = max(0, len(failed) - len(http_4xx) - len(http_5xx) - len(connection_errors))

    timestamps = [value for row in perf_rows if (value := timestamp_ms(row)) is not None]
    if timestamps:
        start_ms = min(timestamps)
        # JMeter timestamps mark start; elapsed adds sample duration.
        end_ms = max(
            (timestamp_ms(row) or 0) + int(elapsed_ms(row))
            for row in perf_rows
            if timestamp_ms(row) is not None
        )
        duration_seconds = max(0.001, (end_ms - start_ms) / 1000.0)
    else:
        duration_seconds = 0.0

    total_requests = len(perf_rows)
    failed_count = len(failed)
    p95_ms = round(percentile(latencies, 95.0), 2)
    total_latency = sum(latencies)
    status = read_json(profile_dir / "run-status.json")
    performance = read_json(profile_dir / "performance-summary.json")
    resources = summarize_resources(read_jsonl(profile_dir / "resources.jsonl"))

    per_label: list[dict[str, Any]] = []
    label_groups: dict[str, list[dict[str, str]]] = defaultdict(list)
    for row in perf_rows:
        label_groups[row.get("label", "")].append(row)
    for label, label_rows in sorted(label_groups.items()):
        label_latencies = [elapsed_ms(row) for row in label_rows]
        label_failed = sum(1 for row in label_rows if not is_success(row))
        per_label.append(
            {
                "label": label,
                "requests": len(label_rows),
                "failed": label_failed,
                "failed_pct": round(100.0 * label_failed / len(label_rows), 2) if label_rows else 0.0,
                "latency_avg_ms": round(sum(label_latencies) / len(label_latencies), 2) if label_latencies else 0.0,
                "latency_p50_ms": round(percentile(label_latencies, 50.0), 2),
                "latency_p95_ms": round(percentile(label_latencies, 95.0), 2),
                "latency_p99_ms": round(percentile(label_latencies, 99.0), 2),
                "latency_max_ms": round(max(label_latencies), 2) if label_latencies else 0.0,
            }
        )

    resource_cpu_max = max((item["cpu_pct_max"] for item in resources), default=0.0)
    resource_mem_max = max((item["mem_pct_max"] for item in resources), default=0.0)
    resource_pids_max = max((item["pids_max"] for item in resources), default=0)
    setup_teardown_failed = sum(1 for row in setup_teardown_rows if not is_success(row))
    complete = total_requests > 0 and jtl_path.exists()

    return {
        "users": users,
        "profile_dir": str(profile_dir),
        "jtl": str(jtl_path),
        "html_report": str(profile_dir / "html-report" / "index.html"),
        "total_requests": total_requests,
        "failed_requests": failed_count,
        "failed_pct": round(100.0 * failed_count / total_requests, 2) if total_requests else 100.0,
        "http_4xx_count": len(http_4xx),
        "http_5xx_count": len(http_5xx),
        "connection_errors": len(connection_errors),
        "other_failed": other_failed,
        "setup_teardown_failed": setup_teardown_failed,
        "latency_avg_ms": round(total_latency / total_requests, 2) if total_requests else 0.0,
        "latency_p50_ms": round(percentile(latencies, 50.0), 2),
        "latency_p95_ms": p95_ms,
        "latency_p99_ms": round(percentile(latencies, 99.0), 2),
        "latency_max_ms": round(max(latencies), 2) if latencies else 0.0,
        "duration_seconds": round(duration_seconds, 2),
        "throughput_rps": round(total_requests / duration_seconds, 2) if duration_seconds else 0.0,
        "requests_per_user": round(total_requests / users, 2) if users else 0.0,
        "max_threads_seen": max((int_field(row, "allThreads") for row in perf_rows), default=0),
        "max_group_threads_seen": max((int_field(row, "grpThreads") for row in perf_rows), default=0),
        "known_response_codes": len(known_codes),
        "sla": {
            "max_p95_ms": max_p95_ms,
            "p95_within_sla": p95_ms < max_p95_ms if total_requests else False,
            "no_failed_requests": failed_count == 0 and setup_teardown_failed == 0,
            "no_http_5xx": len(http_5xx) == 0,
            "validator_exit_code": status.get("validation_exit_code"),
            "validator_passed": performance.get("passed", False),
            "jmeter_exit_code": status.get("jmeter_exit_code"),
        },
        "passed": bool(performance.get("passed", False)) if performance else False,
        "jmeter_exit_code": status.get("jmeter_exit_code"),
        "validation_exit_code": status.get("validation_exit_code"),
        "per_label": per_label,
        "resources": resources,
        "resource_cpu_max_pct": round(resource_cpu_max, 2),
        "resource_memory_max_pct": round(resource_mem_max, 2),
        "resource_pids_max": resource_pids_max,
        "complete": complete,
        "error": "" if total_requests else "No se registraron muestras PERF_*.",
    }


def render_markdown(summary: dict[str, Any]) -> str:
    lines = [
        "# Reporte JMeter — carga creciente con contenedores limitados",
        "",
        f"Generado: `{summary['generated_at']}`",
        "",
        "Los resultados se obtienen de los límites de CPU y memoria definidos en Docker Compose. **No se ejecuta sobre AWS**: corre en el runner de GitHub Actions con contenedores limitados. Cada perfil usa el mismo backend, PostgreSQL, límites y datos sintéticos, y se ejecuta de forma secuencial.",
        "",
        "## Límites aplicados",
        "",
    ]
    capacity = summary.get("capacity", {})
    if capacity:
        lines.extend(["```json", json.dumps(capacity, indent=2, ensure_ascii=False), "```", ""])
    else:
        lines.extend(["No se recibió `capacity-profile.json`.", ""])

    lines.extend(
        [
            "## Resultados por nivel",
            "",
            "| Usuarios | Requests | Fallidas % | p50 ms | p95 ms | p99 ms | Max ms | req/s | CPU máx % | RAM máx % | SLA p95 |",
            "|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|",
        ]
    )
    for item in summary["profiles"]:
        lines.append(
            "| {users} | {total_requests} | {failed_pct} | {latency_p50_ms} | {latency_p95_ms} | {latency_p99_ms} | {latency_max_ms} | {throughput_rps} | {resource_cpu_max_pct} | {resource_memory_max_pct} | {sla_status} |".format(
                sla_status="OK" if item["sla"]["p95_within_sla"] else "NO",
                **item,
            )
        )

    lines.extend(["", "## Detalle por endpoint", ""])
    for item in summary["profiles"]:
        lines.extend(
            [
                f"### {item['users']} usuarios",
                "",
                f"- Total: **{item['total_requests']}**; fallidas: **{item['failed_requests']}**; HTTP 4xx: **{item['http_4xx_count']}**; HTTP 5xx: **{item['http_5xx_count']}**; errores de conexión: **{item['connection_errors']}**.",
                f"- Setup/teardown fallidos: **{item['setup_teardown_failed']}**.",
                f"- Duración medida: **{item['duration_seconds']} s**; throughput: **{item['throughput_rps']} req/s**.",
                f"- Evidencia JTL: `{item['jtl']}`; HTML: `{item['html_report']}`.",
                "",
                "| Endpoint | Requests | Fallidas % | p50 | p95 | p99 | Max |",
                "|---|---:|---:|---:|---:|---:|---:|",
            ]
        )
        for endpoint in item["per_label"]:
            lines.append(
                "| {label} | {requests} | {failed_pct} | {latency_p50_ms} | {latency_p95_ms} | {latency_p99_ms} | {latency_max_ms} |".format(
                    **endpoint
                )
            )
        if not item["per_label"]:
            lines.append("| Sin muestras | 0 | 100 | 0 | 0 | 0 | 0 |")
        lines.append("")

        lines.extend(
            [
                "**Recursos máximos por contenedor**",
                "",
                "| Contenedor | CPU máx % | RAM máx % | RAM usada máx MB | RAM límite MB | PIDs máx |",
                "|---|---:|---:|---:|---:|---:|",
            ]
        )
        for resource in item["resources"]:
            lines.append(
                "| {container} | {cpu_pct_max} | {mem_pct_max} | {mem_usage_mb_max} | {mem_limit_mb} | {pids_max} |".format(
                    **resource
                )
            )
        if not item["resources"]:
            lines.append("| Sin muestras Docker | 0 | 0 | 0 | 0 | 0 |")
        lines.append("")

    lines.extend(
        [
            "## Cómo documentar",
            "",
            "1. No concluyas capacidad solo porque no aparezca un error: revisa p95/p99, cola, CPU, RAM, PIDs, conexiones PostgreSQL, errores 4xx/5xx y punto donde p95 empeora.",
            "2. Compara siempre perfiles con el mismo commit, datos, rampa, `loops`, límites Docker, runner y duración.",
            "3. El primer perfil problemático no prueba saturación por sí solo; repite con rampa más larga y duración estable para distinguir warm-up de límite real.",
            "4. `SLA p95` usa solo el umbral de p95; `passed` de validación incluye total de requests, errores y setup/teardown.",
            "",
        ]
    )
    return "\n".join(lines)


def write_csv(path: Path, profiles: list[dict[str, Any]]) -> None:
    fields = [
        "users",
        "total_requests",
        "failed_requests",
        "failed_pct",
        "http_4xx_count",
        "http_5xx_count",
        "connection_errors",
        "setup_teardown_failed",
        "latency_avg_ms",
        "latency_p50_ms",
        "latency_p95_ms",
        "latency_p99_ms",
        "latency_max_ms",
        "duration_seconds",
        "throughput_rps",
        "max_threads_seen",
        "resource_cpu_max_pct",
        "resource_memory_max_pct",
        "resource_pids_max",
        "passed",
    ]
    with path.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        for item in profiles:
            writer.writerow({field: item.get(field, "") for field in fields})


def parse_users(raw: str) -> list[int]:
    users: list[int] = []
    for piece in raw.replace(";", ",").split(","):
        piece = piece.strip()
        if not piece:
            continue
        value = int(piece)
        if value < 1:
            raise ValueError("Los niveles de usuarios deben ser positivos.")
        users.append(value)
    return users or [100, 150, 200, 300]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profiles-dir", default="pruebas-jmeter/output/scaling/profiles")
    parser.add_argument("--output-dir", default="pruebas-jmeter/output/scaling")
    parser.add_argument("--users", default="100,150,200,300", help="Lista separada por comas.")
    parser.add_argument("--max-p95-ms", type=float, default=300.0)
    args = parser.parse_args()

    profiles_dir = Path(args.profiles_dir)
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    users_levels = parse_users(args.users)
    profiles = [
        summarize_profile(users, profiles_dir / f"profile-{users}", args.max_p95_ms)
        for users in users_levels
    ]

    output_dir_for_capacity = output_dir
    capacity = read_json(output_dir_for_capacity / "capacity-profile.json")
    if not capacity:
        capacity = read_json(output_dir_for_capacity / "host-capacity.json")

    summary = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "fixed_capacity": True,
        "users_levels": users_levels,
        "profiles_dir": str(profiles_dir),
        "capacity": capacity,
        "profiles": profiles,
    }

    (output_dir / "scaling-summary.json").write_text(
        json.dumps(summary, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )
    (output_dir / "scaling-summary.md").write_text(render_markdown(summary), encoding="utf-8")
    write_csv(output_dir / "scaling-summary.csv", profiles)

    print(json.dumps({"profiles": len(profiles), "output_dir": str(output_dir)}, indent=2))


if __name__ == "__main__":
    main()
