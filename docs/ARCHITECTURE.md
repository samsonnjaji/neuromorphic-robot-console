# NRC Architecture

This document describes the current Kotlin application and local platform API. The target multi-client architecture is documented in [PLATFORM_ARCHITECTURE.md](PLATFORM_ARCHITECTURE.md).

## Current application and core

```text
          ANDROID / DESKTOP / WEB CLIENTS
             Compose Multiplatform UI
                       |
             +---------v----------+
             |     composeApp     |
             | NrcConsole + UI    |
             | sim + API sources  |
             +---------+----------+
                       |
             +---------v----------+
             |      nrc-core      |
             | domain + replay    |
             | safety + metrics   |
             +-------------------+

       Local API (separate JVM process)
             Ktor REST + WebSocket
                       |
             +---------v----------+
             |   Platform API    |
             | experiment routes |
             | telemetry routes  |
             +---------+---------+
                       |
             +---------v----------+
             |    PostgreSQL     |
             | experiment meta   |
             +------------------+
```

`NrcConsole` holds all client behaviour and exposes one `ConsoleState`; the screens only draw it. Each platform supplies an `NrcPlatform`: where documents are stored and how files are opened and saved. Replay selects which frames are shown and never writes to the live source.

## Current application principles

1. **Simulation first:** screens and experiment workflows can be exercised without hardware.
2. **Transport independence:** UI and domain models do not depend on ROS 2 libraries.
3. **Shared Kotlin:** state, validation, models and evaluation logic are shared through `nrc-core`.
4. **Observable pipeline:** preserve timestamps, sequence numbers, sensor identity and source metadata.
5. **Evidence before claims:** clearly distinguish simulated estimates from measured sensor/model results.
6. **Safety separation:** UI guards are convenience controls; physical safety is enforced by the robot/controller.
7. **Deterministic replay:** recorded inputs are replayed in timestamp order for repeatable analysis.
8. **Bounded operation:** in-memory recording has an explicit frame cap to avoid unbounded memory growth.

## Current data flow

`DemoTelemetryEngine` in `composeApp` generates a 10 Hz `RobotTelemetry` stream and exposes it through `StateFlow`. The shared Compose UI observes the stream. When mission capture is enabled, snapshots are passed to `MissionRecorder` in `nrc-core`, which stores bounded `RecordedTelemetryFrame` entries with offsets relative to the start of capture. Missions are saved as versioned JSONL files (`MissionFile`), and replay only selects which frames the screens show.

`runRobustnessSweep` in `nrc-core` applies every `EnvironmentScenario` to a set of frames using `RobustnessEvaluator`. The evaluator creates a deterministic stressed copy of the telemetry, then compares sensor retention, event noise, detection confidence and inference latency. The stress coefficients are illustrative, not calibrated atmospheric or sensor-physics models, and the confidence values are not ground-truth accuracy metrics.

## Local API data flow

The Ktor API is a separate JVM process. It exposes experiment/run/recording routes, artifact upload coordination and a read-only telemetry ingest/stream path. When `NRC_DATABASE_URL` and database credentials are configured, the application creates a HikariCP connection pool, applies Flyway migrations V1–V3 and uses JDBC repositories for durable experiment, run, recording-session and artifact metadata. When no database URL is configured, it explicitly falls back to in-memory repositories for local development and tests.

Telemetry ingestion is validated by `TelemetryStreamGuard` for schema version, message type, robot identity, matching envelope/payload sequence and timestamp. Accepted snapshots are published through a bounded in-memory `TelemetryHub` to connected WebSocket subscribers. This live stream is not a durable recording store. Binary artifacts are uploaded directly to S3-compatible object storage using short-lived presigned URLs; PostgreSQL stores their metadata and verification state. The API reads completed objects to verify byte count and SHA-256 before allowing a download URL.

## Connection modes

Every client starts on the built-in simulator. In Settings it can instead watch one robot through a server (read-only), or relay the simulator through a server: `ApiTelemetrySource` then publishes each snapshot to `POST /api/v1/robots/{robotId}/telemetry` and shows what comes back on the WebSocket stream. On desktop, `NRC_API_BASE_URL` selects relay mode at launch.

Relay mode exercises the client, REST API and WebSocket path. It is not a real robot connection, and no mode enables actuation.

## Current code layout

- `core/nrc-core`: independent Kotlin Multiplatform domain models, telemetry validation, safety-envelope logic, mission recording, robustness evaluation, transport interfaces and core tests.
- `composeApp`: shared Compose screens, `NrcConsole`, simulator and API telemetry sources; desktop and web entry points.
- `androidApp`: Android-specific application shell that consumes `composeApp`.
- `services/platform-api`: Ktor service, experiment/run/recording/artifact repositories, S3-compatible object storage adapter, telemetry fan-out, Flyway migrations and API tests.
- `services/edge-gateway`: Python gateway for read-only MCAP import and ROS 2 capture.
- `deploy/server`: container image and Compose file for a shared server.
- `deploy/local`: local PostgreSQL + RustFS Compose configuration and PowerShell instructions.
- `docs/api`: OpenAPI 3.1 document and API reference.
- `schemas`: versioned JSON contracts and positive/negative fixtures.
- `scripts`: schema and OpenAPI validation utility.

## Not yet implemented

User accounts and tenant boundaries (the server has one shared access token), artifact upload from the clients and a Python inference runtime remain planned. See [PLATFORM_ARCHITECTURE.md](PLATFORM_ARCHITECTURE.md), [PLATFORM_ROADMAP.md](PLATFORM_ROADMAP.md) and [SESSION_HANDOFF.md](SESSION_HANDOFF.md).

The first edge gateway is read-only. Any future motion-command channel requires a separate safety architecture and independent validation.
