# NRC Session Handoff

**Last updated:** 2026-11-15  
**Repository:** https://github.com/samsonnjaji/neuromorphic-robot-console  
**Active branch:** `main`  
**HEAD commit:** `954500f7ad1b5a1a028b78b6dae37367c3b4c983`
**Last verified implementation commit:** `65fbb6194a9dc03e8bebc09172aabee4dafab142`
**Implementation CI:** [Run 20 — success](https://github.com/samsonnjaji/neuromorphic-robot-console/actions/runs/43696350093)
**Latest documentation commit on main:** `954500f7ad1b5a1a028b78b6dae37367c3b4c983`
**Local Cursor smoke test:** **PASSED** on Windows host + Ubuntu WSL Docker (2026-11-15).

## 1. Instruction for the next session

Continue in this repository. Do not restart architecture design. Read this file, then `docs/PLATFORM_ROADMAP.md` and `deploy/local/README.md`.

Local smoke testing of PostgreSQL, Platform API, desktop API relay and Android `assembleDebug` is complete. The next engineering milestone is **experiment/recording infrastructure with S3-compatible object storage and upload coordination**, then authentication/device identity. Do not enable remote actuation.

## 2. Product direction and agreed architecture

NRC is a cross-platform robotics evaluation, observability and evidence platform for autonomous perception under adverse conditions. It is not intended to replace ROS 2, robot firmware, Foxglove, CARLA, Isaac Sim or specialist ML frameworks.

Agreed target:
- Kotlin Multiplatform `nrc-core`: canonical domain models, experiment definitions, telemetry validation, replay, metrics and scenario evaluation.
- Android and desktop Compose clients.
- Ktor/Kotlin JVM Platform API: identity, device registry, experiment metadata, reports and live telemetry.
- PostgreSQL for metadata; S3-compatible object storage for large recordings and artifacts.
- Separate read-only ROS 2/MCAP/ROS bag edge gateway.
- Separate Python inference workers for conventional detectors and SNNs.
- Web client using the same versioned API.
- Local laboratory, hybrid and cloud-managed deployment modes.

No remote robot actuation in the initial release. Any later control plane needs a separate safety design, controller-side limits, watchdog, fail-safe and physical E-stop.

## 3. Work already committed

### Shared core
- Independent `core/nrc-core` Kotlin Multiplatform module.
- Moved telemetry/domain models, stream guard, safety envelope, mission recording, robustness evaluator and related tests out of the Compose application module.
- Core has no Compose, database, network-client or ROS 2 dependency.
- Stream guard rejects envelope/payload sequence mismatches.

### Data contracts
- Versioned telemetry envelope and experiment manifest JSON Schemas.
- Positive and negative JSON fixtures.
- `scripts/validate_schemas.py`.
- OpenAPI 3.1 document in `docs/api/openapi.json`, with external reference to the telemetry envelope schema.
- CI validates JSON schemas, fixtures, OpenAPI paths and referenced local schemas.

### Platform API MVP
- Ktor service in `services/platform-api`.
- Health endpoint.
- Experiment create/list/read endpoints.
- Telemetry POST ingestion and WebSocket stream endpoint.
- Typed validation, stream sequence guard and structured errors.
- In-memory repository for tests/no-database local development.
- PostgreSQL JDBC repository using HikariCP.
- Flyway migration for experiment metadata.
- Docker Compose PostgreSQL service in `deploy/local/compose.yaml`.
- PowerShell local startup and smoke-test guide in `deploy/local/README.md`.
- PostgreSQL persistence integration test, wired to CI PostgreSQL service.

### Desktop API relay
- Common `NrcTelemetrySource` interface.
- Existing simulator implements the interface and remains the default mode.
- Desktop-only `ApiRelayTelemetrySource` uses Ktor CIO client.
- With `NRC_API_BASE_URL` configured, desktop publishes synthetic simulator telemetry to the API and consumes the same telemetry from the WebSocket.
- API relay dashboard is explicitly labelled `API RELAY · SYNTHETIC` and read-only.
- Android remains in standalone simulator mode.
- Local PowerShell instructions are in `deploy/local/README.md`.

### Build and local developer experience
- Official Gradle 9.7.0 wrapper scripts and wrapper JAR.
- Gradle distribution SHA-256 pinned in `gradle-wrapper.properties`.
- Wrapper JAR SHA-256 checked in CI against Gradle's published checksum.
- `.env` and `.env.*` ignored; `.env.example` retained.
- Docker Compose configuration validated in CI.
- Local commands use `.\gradlew.bat` in PowerShell.

### CI
- Run 20, commit `65fbb61`, passed the full workflow using the checked-in Gradle wrapper.
- Run 21, documentation commit `a4f2b30`, passed the same full workflow.
- HEAD documentation commit `954500f` records the local-test handoff instruction.

## 4. Local verification results (2026-11-15)

Environment:
- Windows 11 host, JDK Temurin 17.0.21, Gradle wrapper 9.7.0.
- Android SDK present at `%LOCALAPPDATA%\Android\Sdk` (platforms 34–37).
- Docker engine runs in **Ubuntu 24.04 WSL2** (`docker` 29.0.2, Compose v2.40.3). Windows `PATH` does not expose `docker.exe`; use `wsl` for Compose.
- Native Ubuntu PostgreSQL 18 already binds `127.0.0.1:5432`, so NRC Postgres was started on **`127.0.0.1:5435`** (temporary compose override; repo `compose.yaml` unchanged).
- Existing non-NRC containers were left running. No `docker compose down -v`.

Build/tests:
- `:nrc-core:jvmTest` — PASS
- `:composeApp:jvmTest` — NO-SOURCE (task exists)
- `:composeApp:compileKotlinJvm` — PASS
- `:platform-api:test` — PASS
- `:androidApp:assembleDebug` — PASS

Backend:
- `GET /api/v1/health` → `status=ok`, `service=nrc-platform-api`, `apiVersion=v1`
- Experiment create/list/get succeeded.
- Persistence verified across API restart for experiment `4ff639a0-6dce-4640-b7a3-53e57d05711c` (row present in `nrc_experiments`).

Desktop API relay:
- Launched with `NRC_API_BASE_URL=http://127.0.0.1:8080`, `NRC_ROBOT_ID=nrc-desktop-relay`.
- UI status: `API RELAY · SYNTHETIC ONLINE`, read-only workspace label.
- Live event camera, LiDAR, perception/detections, SNN layer activity and IMU panels observed.
- Independent WebSocket subscriber received sequenced frames with events, lidar, imu and `snnLayers` from robot `nrc-desktop-relay` (synthetic).

### Services left running after verification
- `nrc-postgres` (WSL Docker): healthy, `127.0.0.1:5435->5432/tcp`
- Platform API (`:platform-api:run`): listening on `127.0.0.1:8080`
- Desktop Compose client (`:composeApp:run`): window title `NRC - Neuromorphic Robotics Console`

These are local development processes only. Stop them when finished; do not expose them beyond loopback.

## 5. Current limitations — do not misrepresent

- No authentication or device credential flow.
- API is a local MVP and binds to `127.0.0.1` by default.
- PostgreSQL stores experiment metadata only.
- Telemetry WebSocket fan-out is in memory, not durable.
- No S3-compatible object storage or recording upload.
- Desktop API relay mode uses synthetic telemetry; no real robot is connected.
- Android API integration is not implemented; Android currently uses simulator mode.
- No web client, ROS 2 gateway or Python inference runtime yet.
- Robustness Lab profiles are deterministic synthetic perturbations, not calibrated weather physics or measured model accuracy.
- NRC is not a safety-rated robot controller.
- On this workstation, default Compose port 5432 conflicts with native Postgres; use host port 5435 and `jdbc:postgresql://127.0.0.1:5435/nrc`.

## 6. Immediate next tasks

1. Implement recording metadata + S3-compatible object storage upload coordination (local MinIO in Compose is acceptable).
2. Persist experiment/recording linkage and bounded mission-export artifacts without stuffing raw streams into PostgreSQL.
3. Add authentication and per-device credentials before any non-localhost exposure.
4. After storage/auth: Android API client, then ROS 2/MCAP edge gateway, then Python inference worker and conventional-vs-SNN benchmark path.
5. Keep synthetic vs measured labelling strict in UI and reports.

## 7. Local testing instructions

Follow `deploy/local/README.md` for the universal defaults (`127.0.0.1:5432`).

On this Windows workstation:
- Run Docker Compose through Ubuntu WSL when `docker` is missing from the Windows `PATH`.
- Native PostgreSQL 18 already owns `127.0.0.1:5432`, so use a temporary Compose mapping to `127.0.0.1:5435` and set `NRC_DATABASE_URL=jdbc:postgresql://127.0.0.1:5435/nrc`.
- Keep credentials aligned with `.env.example` / the documented local-only password; never commit a real secret.

```powershell
$env:NRC_DATABASE_URL = "jdbc:postgresql://127.0.0.1:5435/nrc"
$env:NRC_DATABASE_USER = "nrc"
$env:NRC_DATABASE_PASSWORD = "nrc_local_dev_only"
$env:NRC_API_HOST = "127.0.0.1"
$env:NRC_API_PORT = "8080"
.\gradlew.bat :platform-api:run
```

```powershell
$env:NRC_API_BASE_URL = "http://127.0.0.1:8080"
$env:NRC_ROBOT_ID = "nrc-desktop-relay"
.\gradlew.bat :composeApp:run
```

Expected dashboard status: `API RELAY · SYNTHETIC ONLINE`.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :androidApp:assembleDebug
```

## 8. Key files

- `docs/PLATFORM_ARCHITECTURE.md` — target and current architecture.
- `docs/PLATFORM_ROADMAP.md` — milestones and completion state.
- `docs/SESSION_HANDOFF.md` — this file; next-chat continuity.
- `docs/ARCHITECTURE.md` — current implementation details.
- `docs/api/openapi.json` — versioned REST and WebSocket API reference.
- `docs/ADR/ADR-001-platform-boundaries.md` — platform boundaries.
- `docs/ADR/ADR-002-data-contracts.md` — versioned data contracts.
- `schemas/` — wire schemas and fixtures.
- `services/platform-api/` — backend.
- `deploy/local/README.md` — local PostgreSQL/API/desktop run instructions.
- `gradle/wrapper/` — pinned Gradle wrapper and checksums.

## 9. Working rules

- Inspect current source before editing; do not guess repository contents.
- Prefer small, reviewable commits with one responsibility each.
- Run and inspect CI after each meaningful code change.
- Preserve the current simulator and existing app behavior.
- Keep Android and desktop builds green.
- Keep raw sensor recordings out of relational tables and unbounded WebSocket payloads.
- Keep synthetic, estimated and measured data clearly distinguished.
- Do not enable remote actuation.
- Update this handoff and roadmap before finishing a substantial work session.
- Do not commit or push without explicit user approval.
