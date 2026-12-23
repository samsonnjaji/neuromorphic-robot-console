# NRC — Neuromorphic Robotics Console

**NRC is a multi-platform evaluation and evidence platform for autonomous perception under adverse conditions.**

It connects sensor observability, event-based perception, neuromorphic benchmarking, controlled environmental stress testing and reproducible experiment analysis.

![NRC live view](docs/images/live.png)

## Get started

You need JDK 17. No robot, server or account is needed: the built-in simulator runs offline.

```powershell
.\gradlew.bat :composeApp:run
```

| Client | Command |
| --- | --- |
| Desktop | `gradlew :composeApp:run` |
| Desktop installer for this system | `gradlew :composeApp:packageDistributionForCurrentOS` |
| Android (needs Android SDK 37) | `gradlew :androidApp:assembleDebug` |
| Web, served by the API | `gradlew :platform-api:installDist`, then see [Run an NRC server](deploy/server/README.md) |

## What it does

- **Live:** event camera, LiDAR with the driven path, spiking-network activity, readings with 30 seconds of history, and alerts.
- **Conditions:** preview rain, fog, low light and dust on the current frame, then compare every condition over the same live or recorded frames and export the report.
- **Missions:** record telemetry to the device, replay it with seek and speed control, and exchange missions as files or CSV.
- **Experiments:** publish comparisons to a shared server and review past runs.
- **Server:** experiment, run and recording lifecycle in PostgreSQL, checksum-verified uploads to S3-compatible storage, telemetry ingestion and WebSocket streams, protected by an access token.
- **Edge gateway:** inspects and uploads MCAP recordings and captures an explicit list of ROS 2 topics, read-only.

Android, desktop and web share one Kotlin codebase, including the interface.

## Limits you should know

- Condition profiles are **illustrative synthetic perturbations**. They are not calibrated weather physics, measured model accuracy or a safety certification.
- NRC runs no perception models itself. It shows the results a robot or the simulator reports.
- The ROS 2 gateway records topics to files. It does not decode them into the live view yet. Any program can publish live telemetry through the [API](docs/api/README.md).
- Everyone with the server's access token has full access. There are no user accounts or roles yet.
- Live telemetry fan-out is in memory, so run one API instance.
- ROS 2 capture has been tested with a simulated recorder, not yet with real sensors.

## Architecture and engineering plan

- [Platform architecture](docs/PLATFORM_ARCHITECTURE.md)
- [Platform implementation roadmap](docs/PLATFORM_ROADMAP.md)
- [Session handoff / next-chat context](docs/SESSION_HANDOFF.md)
- [Current application architecture](docs/ARCHITECTURE.md)
- [Platform API reference](docs/api/README.md)
- [Local PostgreSQL, RustFS object storage and desktop/API testing](deploy/local/README.md)
- [ADR-001: Multi-client platform](docs/ADR/ADR-001-platform-boundaries.md)
- [ADR-002: Versioned data contracts](docs/ADR/ADR-002-data-contracts.md)
- [Product specification](docs/PRODUCT_SPEC.md)
- [Environment Robustness Lab](docs/ROBUSTNESS_LAB.md)
- [Edge Gateway](docs/EDGE_GATEWAY.md)
- [Run an NRC server](deploy/server/README.md)
- [Releasing](docs/RELEASING.md)
- [Changelog](CHANGELOG.md)
- [Market positioning](docs/MARKET_POSITIONING.md)
- [Social impact and business model](docs/IMPACT_AND_BUSINESS_MODEL.md)
- [Start guide](START_HERE.md)

## Versioned contracts

- [Telemetry envelope v1](schemas/telemetry-envelope.v1.schema.json)
- [Experiment manifest v1](schemas/experiment-manifest.v1.schema.json)
- [Edge recording manifest v1 — historical](schemas/edge-recording-manifest.v1.schema.json)
- [Edge recording manifest v2 — current](schemas/edge-recording-manifest.v2.schema.json)
- [Sensor observation envelope v1](schemas/sensor-observation-envelope.v1.schema.json)
- [OpenAPI 3.1](docs/api/openapi.json)

## Safety

NRC is not a safety-rated controller. The emergency stop and speed control act only on the built-in simulator. NRC is read-only towards robots: physical robot commands remain disabled until a separate safety architecture, independent controller-side limits, authentication, watchdogs and hardware emergency-stop requirements are implemented and independently tested.
