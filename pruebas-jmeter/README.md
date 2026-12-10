# Pruebas de Rendimiento Automatizadas — Cuidarte+ (Apache JMeter)

Este directorio contiene la suite modular de pruebas de rendimiento de la API REST de
**Cuidarte+**. La ejecución oficial es una **prueba de carga creciente con contenedores
limitados por Docker Compose**, integrada automáticamente en el pipeline de GitHub
Actions. No se ejecuta sobre AWS ni se crea infraestructura: los nombres `t3.small` y
`t3.medium` son solo referencias similares.

Los perfiles son `100`, `150`, `200` y `300` usuarios. Se ejecutan en dos grupos
secuenciales:

- `jmeter-scale-100-150`: 100 y 150 usuarios.
- `jmeter-scale-200-300`: 200 y 300 usuarios.

Los dos grupos corren automáticamente en cada *pull request* que modifica el backend,
las pruebas JMeter, el archivo Compose o el pipeline, después de SonarQube y Selenium.
No se usan botones manuales ni GitHub CLI.

---

## 1. Arquitectura y Estructura de Archivos

La suite usa **Python 3.12** y la librería estándar (`xml.etree.ElementTree`,
`urllib.request`, `csv`, `json`, `math`). Los módulos principales son:

```text
pruebas-jmeter/
├── __init__.py
├── openapi_discovery.py          # Resuelve prefijos desde /openapi.json
├── rut_generator.py              # RUT chileno válido para datos sintéticos
├── jmx_builder.py                # Construye el plan JMeter 5.6.3
├── scenarios.py                  # Escenario de carga concurrente
├── result_validator.py           # Valida JTL, errores y percentiles
├── generate_plan.py              # CLI que genera el .jmx
├── validate_report.py            # CLI de validación
├── scaling_report.py             # Reporte consolidado MD/CSV/JSON
├── capacity_profile.py           # Registra límites y capacidad de referencia
├── host_capacity.py              # Detecta CPU/RAM del runner
├── docker_stats_collector.py     # Muestrea CPU/RAM/PIDs de los contenedores
├── profile_status.py             # Escribe run-status.json por perfil
├── docker-compose.scale.yml      # Límites de CPU, RAM, swap y PIDs
└── output/                       # Artefactos temporales (ignorado por Git)
```

---

## 2. Flujo del Plan de Pruebas (`ConcurrentUsersScenario`)

El plan generado configura `TestPlan.serialize_threadgroups = true` para que la
preparación, la carga y la limpieza sean estrictamente secuenciales.

### Fase 0: `00_Setup_Auth_And_Isolated_Data` (`SetupThreadGroup`)

1. **Autenticación (`POST /autenticacion/login`):** inicia sesión con `admin` y
   `medico`, extrae los JWT (`$.token`) y los guarda como propiedades globales
   (`jwt_admin`, `jwt_medico`).
2. **Creación de paciente aislado (`POST /pacientes/`):** genera un RUT válido
   aleatorio y guarda su `id` en `paciente_test_id`.

### Fase 1: `01_Load_Concurrent_Users` (`ThreadGroup`)

- **Configuración:** `users=N`, `loops=L`, `ramp_time=R`. Cada iteración ejecuta dos
  `GET`, por lo que el total de muestras `PERF_*` es:

  ```text
  expected_requests = N × L × 2
  ```

- **Endpoints evaluados:**
  - `GET /tipo-examen/` (`PERF_GET_TipoExamen_List`).
  - `GET /pacientes/${__P(paciente_test_id)}` (`PERF_GET_Paciente_ById`).
- **Concurrencia:** todos los hilos comparten el mismo paciente; la prueba mide
  concurrencia sobre la misma lectura, no N pacientes independientes.
- **Transporte:** `KeepAlive` habilitado y `httpclient4.retrycount=0` para no ocultar
  reintentos.

### Fase 2: `99_TearDown_Cleanup_Isolated_Data` (`PostThreadGroup`)

- **Limpieza (`DELETE /pacientes/${__P(paciente_test_id)}`):** elimina el paciente
  temporal con el token de `admin`.

---

## 3. Perfiles, Límites y Criterios

Los perfiles usan `loops=10`, `ramp_up_seconds=60`, p95 de referencia `300 ms` y
ejecución diagnóstica (`enforce_sla=false`). Los límites por contenedor son:

| Contenedor | CPUs | RAM | RAM+swap | PIDs | Extra |
| :--- | ---: | ---: | ---: | ---: | :--- |
| JMeter | 2 | 1g | 1g | 512 | JVM `-Xms256m -Xmx512m` |
| Backend | 2 | 1g | 1g | 512 | Node heap 512 MB |
| PostgreSQL | 1 | 1g | 1g | 512 | Sin swap adicional |

La suma es de aproximadamente 3 GB y debe caber en la memoria del runner. La memoria
y el swap igualados evitan swap adicional. Los resultados dependen de estos límites,
no de una instancia AWS. El campo `machine_type` se guarda solo como referencia.

El validador filtra las muestras `PERF_*`, excluye `Setup_*` y `TearDown_*`, y revisa:

| Métrica | Criterio |
| :--- | :--- |
| Total de solicitudes | `users × loops × 2` |
| p95 | `< 300 ms` (referencia) |
| HTTP 5xx | `0` |
| Solicitudes fallidas | `0` |
| Errores de conexión | `0` |
| Setup/teardown | Sin fallos |

---

## 4. Integración Automática en el Pipeline

El workflow `.github/workflows/ci-pipeline.yml` invoca el workflow reutilizable
`.github/workflows/jmeter-scale-runner.yml` dos veces:

| Job del pipeline | Perfiles | Reporte |
| :--- | :--- | :--- |
| `jmeter-scale-100-150` | 100 y 150 | `reporte-jmeter-100-150` |
| `jmeter-scale-200-300` | 200 y 300 | `reporte-jmeter-200-300` |

- **Secuencia:** el segundo job espera al primero mediante `needs`; además se usa el
  grupo `jmeter-scale-fixed-capacity` para no solapar ejecuciones.
- **Red interna:** JMeter usa `alpine/jmeter:5.6.3` en `cuidarteplus-network` y apunta
  a `http://cuidarteplus-backend-ev:4000`.
- **Credenciales:** se desactiva el guardado de cabeceras en el `.jtl`
  (`jmeter.save.saveservice.requestHeaders=false` y `responseHeaders=false`) para no
  exponer los JWT.
- **Reportes:** cada job publica los artifacts `reporte-jmeter-100-150-<commit>` y
  `reporte-jmeter-200-300-<commit>` con:
  - `html-report/` (dashboard de JMeter).
  - `scaling-summary.md` (reporte legible).
  - `scaling-summary.csv` y `scaling-summary.json` (datos del reporte).
  - `performance-summary.json` (resumen por perfil).
  - `.jtl`, logs, `run-status.json`, `resources.jsonl`, `.jmx` y capacidad como
    respaldo técnico.
- **Resumen del PR:** el job `Resumen Consolidado` descarga los reportes y muestra una
  tabla con usuarios, solicitudes, fallidas, 4xx/5xx, p50/p95/p99, throughput, CPU/RAM
  y estado. No se inventan resultados: si los perfiles no se ejecutaron, se muestran
  como pendientes o sin reporte.

---

## 5. Ejecución Local (Opcional)

Para reproducir sin AWS y con los mismos límites de Compose:

```bash
export COMPOSE_PROJECT_NAME=cuidarteplus-jmeter-scale
export POSTGRES_USER=postgres
export POSTGRES_PASSWORD=postgres
export POSTGRES_DB=cuidarteplus_scale
export PORT_POSTGRES=15443
export PORT_BACKEND=4445
export PORT_FRONTEND=3334
export JWT_SECRET=local-jmeter-secret
export HOST_OPENAPI_URL=http://localhost:4445/openapi.json

docker compose \
  -f docker-compose.yml \
  -f pruebas-jmeter/docker-compose.scale.yml \
  up -d --build cuidarteplus-backend-ev

mkdir -p pruebas-jmeter/output/scaling/profiles/profile-100
python3 pruebas-jmeter/generate_plan.py \
  --openapi-url "$HOST_OPENAPI_URL" \
  --output pruebas-jmeter/output/scaling/profiles/profile-100/cuidarteplus-scale-100.jmx \
  --users 100 --loops 10 --ramp-up-seconds 60

docker run --rm \
  --name jmeter-scale-100 \
  --network cuidarteplus-network \
  --cpus=2 --memory=1g --memory-swap=1g --pids-limit=512 \
  --env JVM_ARGS="-Xms256m -Xmx512m" \
  -v "$(pwd)/pruebas-jmeter/output/scaling/profiles/profile-100:/results" \
  --entrypoint jmeter \
  alpine/jmeter:5.6.3 \
  -n -t /results/cuidarteplus-scale-100.jmx \
  -l /results/results.jtl -e -o /results/html-report \
  -Japi_protocol=http -Japi_host=cuidarteplus-backend-ev -Japi_port=4000 \
  -Jadmin_user=admin -Jadmin_pass=admin \
  -Jmedico_user=medico -Jmedico_pass=medico \
  -Jhttpclient4.retrycount=0
```

Después se puede generar el reporte con `scaling_report.py` y limpiar con
`docker compose down -v`. La ejecución oficial es la del pipeline, no la manual.
