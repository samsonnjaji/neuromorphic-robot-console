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
             | API telemetry      |
             +---------+----------+
                       |
             +---------v----------+
             |      nrc-core      |
             | domain + replay    |
             | alerts + metrics   |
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

1. **Real data only:** the apps show what robots send. A value that was not reported is shown as such, never filled in.
2. **Transport independence:** UI and domain models do not depend on ROS 2 libraries.
3. **Shared Kotlin:** state, validation, models and evaluation logic are shared through `nrc-core`.
4. **Observable pipeline:** preserve timestamps, sequence numbers, sensor identity and source metadata.
5. **Evidence before claims:** reports state how many missions and frames they were measured from, and that confidence is not accuracy.
6. **Safety separation:** NRC has no command path; physical safety belongs to the robot and its controller.
7. **Deterministic replay:** recorded inputs are replayed in timestamp order for repeatable analysis.
8. **Bounded operation:** in-memory recording has an explicit frame cap to avoid unbounded memory growth.

## Current data flow

On the robot, `nrc-edge live` subscribes to ROS 2 topics, keeps the newest reading of each, and posts snapshots to the API. `ApiTelemetrySource` in `composeApp` receives them from the WebSocket stream and exposes them through `StateFlow`; the screens observe the resulting `ConsoleState`. While a mission is recorded, snapshots go to `MissionRecorder` in `nrc-core`, which stores bounded frames with offsets from the start. Missions are saved as versioned JSONL files (`MissionFile`), on the device or in the browser's IndexedDB. Replay only selects which frames the screens show.

`measureCondition` in `nrc-core` summarises all missions that share an `EnvironmentScenario` label into one row of a `ConditionReport`. See [CONDITIONS.md](CONDITIONS.md).

## Local API data flow

The Ktor API is a separate JVM process. It exposes experiment/run/recording routes, artifact upload coordination and a read-only telemetry ingest/stream path. At startup the application creates a HikariCP connection pool, applies Flyway migrations  and uses JDBC repositories for durable experiment, run, recording-session and artifact metadata. It does not start without a database; in-memory repositories exist only for tests.

Telemetry ingestion is validated by `TelemetryStreamGuard` for schema version, message type, robot identity, matching envelope/payload sequence and timestamp. Accepted snapshots are published through a bounded in-memory `TelemetryHub` to connected WebSocket subscribers. This live stream is not a durable recording store. Binary artifacts are uploaded directly to S3-compatible object storage using short-lived presigned URLs; PostgreSQL stores their metadata and verification state. The API reads completed objects to verify byte count and SHA-256 before allowing a download URL.

## Connection

A client needs a server address and a robot ID, both set in Settings. The web client starts with the address it was loaded from. On desktop, `NRC_API_BASE_URL`, `NRC_ROBOT_ID` and `NRC_API_TOKEN` preset them. The connection is read-only.

## Current code layout

- `core/nrc-core`: independent Kotlin Multiplatform domain models, telemetry validation, alerts, mission recording and condition reports, with their tests.
- `composeApp`: shared Compose screens, `NrcConsole` and the API telemetry source; desktop and web entry points.
- `androidApp`: Android-specific application shell that consumes `composeApp`.
- `services/platform-api`: Ktor service, experiment/run/recording/artifact repositories, S3-compatible object storage adapter, telemetry fan-out, Flyway migrations and API tests.
- `services/edge-gateway`: Python gateway for live ROS 2 telemetry, ROS 2 capture and MCAP import, read-only.
- `deploy/edge`: container image of the gateway for a ROS 2 Jazzy robot.
- `deploy/server`: container image and Compose file for a shared server.
- `deploy/local`: local PostgreSQL + RustFS Compose configuration and PowerShell instructions.
- `docs/api`: OpenAPI 3.1 document and API reference.
- `schemas`: versioned JSON contracts and positive/negative fixtures.
- `scripts`: schema and OpenAPI validation utility.

## Not yet implemented

User accounts and tenant boundaries (the server has one shared access token), artifact upload from the clients and a Python inference runtime remain planned. See [PLATFORM_ARCHITECTURE.md](PLATFORM_ARCHITECTURE.md), [PLATFORM_ROADMAP.md](PLATFORM_ROADMAP.md) and [SESSION_HANDOFF.md](SESSION_HANDOFF.md).

Any future motion-command channel requires a separate safety architecture and independent validation.
