"""Escribe run-status.json para un perfil JMeter."""

from __future__ import annotations

import json
import os
from pathlib import Path


def env_int(name: str, default: int = 0) -> int:
    return int(os.environ.get(name) or default)


def main() -> None:
    profile_dir = Path(os.environ["PROFILE_DIR"])
    status = {
        "users": env_int("USERS"),
        "jmeter_exit_code": env_int("JMETER_RC"),
        "validation_exit_code": env_int("VALIDATION_RC"),
        "expected_requests": env_int("EXPECTED_REQUESTS"),
        "started_at": os.environ.get("STARTED_AT", ""),
        "ended_at": os.environ.get("ENDED_AT", ""),
        "wall_duration_seconds": env_int("WALL_DURATION_SECONDS"),
    }
    profile_dir.mkdir(parents=True, exist_ok=True)
    (profile_dir / "run-status.json").write_text(
        json.dumps(status, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )


if __name__ == "__main__":
    main()
