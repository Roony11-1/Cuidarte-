import argparse
import json
import os
from pathlib import Path

from openapi_discovery import OpenApiRouteResolver
from scenarios import ConcurrentUsersScenario


def positive_int(value: str) -> int:
    parsed = int(value)
    if parsed < 1:
        raise argparse.ArgumentTypeError("Debe ser un entero positivo.")
    return parsed


def nonnegative_int(value: str) -> int:
    parsed = int(value)
    if parsed < 0:
        raise argparse.ArgumentTypeError("Debe ser un entero no negativo.")
    return parsed


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Genera el plan .jmx dinámico para JMeter.")
    parser.add_argument(
        "--openapi-url",
        default=os.environ.get("HOST_OPENAPI_URL", "http://localhost:4445/openapi.json"),
        help="URL del endpoint openapi.json del backend activo.")

    parser.add_argument(
        "--output",
        default="pruebas-jmeter/output/cuidarteplus-scale.jmx",
        help="Ruta de salida del archivo .jmx generado.")

    parser.add_argument(
        "--users",
        "--threads",
        dest="users",
        type=positive_int,
        default=1,
        help="Usuarios concurrentes (hilos JMeter). Ejemplos: 100, 150, 200, 300.")

    parser.add_argument(
        "--loops",
        type=positive_int,
        default=10,
        help="Iteraciones por usuario. Cada iteración ejecuta dos GET.")

    parser.add_argument(
        "--ramp-up-seconds",
        type=nonnegative_int,
        default=1,
        help="Segundos para iniciar todos los usuarios.")

    return parser.parse_args()


def main() -> None:
    args = parse_args()
    resolver = OpenApiRouteResolver(openapi_url=args.openapi_url)
    prefixes = resolver.resolve()

    scenario = ConcurrentUsersScenario(prefixes=prefixes)
    generated_path = scenario.build_to_file(
        Path(args.output),
        users=args.users,
        loops=args.loops,
        ramp_time=args.ramp_up_seconds,
    )

    print("Prefijos OpenAPI resueltos:", json.dumps(prefixes.to_dict()))
    print(
        "Perfil:",
        json.dumps(
            {
                "users": args.users,
                "loops": args.loops,
                "ramp_up_seconds": args.ramp_up_seconds,
                "expected_perf_requests": args.users * args.loops * 2,
            }
        ),
    )
    print(f"Plan JMeter generado en: {generated_path}")


if __name__ == "__main__":
    main()
