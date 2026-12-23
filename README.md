# NRC — Neuromorphic Robotics Console

**NRC is a multi-platform evaluation and evidence platform for autonomous perception under adverse conditions.**

It streams a robot's sensors and perception results live, records missions, and measures how weather and light change what the robot perceives, from real recordings.

![NRC live view, shown with test data](docs/images/live.png)

## Get started

1. **Start a server.** It serves the web app too: [Run an NRC server](deploy/server/README.md), or [use free hosting](deploy/render/README.md).
2. **Connect a robot.** On a ROS 2 robot, run the read-only gateway with the topics you have:

   ```bash
   export NRC_API_TOKEN=...   # the token of your server
   nrc-edge live --api-url https://nrc.example.org --robot-id rover-01 \
     --odom-topic /odom --scan-topic /scan --battery-topic /battery_state
   ```

   See the [gateway guide](services/edge-gateway/README.md). Any other program can publish through the [API](docs/api/README.md).
3. **Open the app** in a browser at the server's address, or run the desktop or Android app and enter the address in Settings.

Ready-made apps are on the [releases page](https://github.com/samsonnjaji/neuromorphic-robot-console/releases). To build them yourself you need JDK 17:

| App | Command |
| --- | --- |
| Desktop | `gradlew :composeApp:run` |
| Desktop installer for this system | `gradlew :composeApp:packageDistributionForCurrentOS` |
| Android (needs Android SDK 37) | `gradlew :androidApp:assembleDebug` |
| Server with the web app | `gradlew :platform-api:installDist` |

## What it does

- **Live:** event camera, LiDAR with the driven path, spiking-network activity, detections, readings with 30 seconds of history, and alerts. A value the robot does not report is shown as not reported.
- **Missions:** record telemetry to the device, replay it with seek and speed control, and exchange missions as files or CSV.
- **Conditions:** label missions as clear, rain, fog, low light or dust, then compare measured detections, confidence, LiDAR returns, event rate and inference time.
- **Experiments:** publish comparisons to a shared server and review past runs.
- **Server:** experiment, run and recording lifecycle in PostgreSQL, checksum-verified uploads to S3-compatible storage, telemetry ingestion and WebSocket streams, protected by an access token.
- **Edge gateway:** streams ROS 2 topics live, captures them to MCAP, and uploads recordings. Read-only.

Android, desktop and web share one Kotlin codebase, including the interface.

## Limits you should know

- NRC runs no perception models itself. It shows the results a robot reports.
- Detection confidence is the model's own score, not accuracy against ground truth.
- The gateway has been tested with real ROS 2 Jazzy messages and topics, not yet with a physical robot or sensor.
- Everyone with the server's access token has full access. There are no user accounts or roles yet.
- Live telemetry fan-out is in memory, so run one API instance.

## Architecture and engineering plan

- [Platform architecture](docs/PLATFORM_ARCHITECTURE.md)
- [Platform implementation roadmap](docs/PLATFORM_ROADMAP.md)
- [Handoff for the next working session](docs/SESSION_HANDOFF.md)
- [Current application architecture](docs/ARCHITECTURE.md)
- [Platform API reference](docs/api/README.md)
- [Local development with PostgreSQL and RustFS](deploy/local/README.md)
- [ADR-001: Multi-client platform](docs/ADR/ADR-001-platform-boundaries.md)
- [ADR-002: Versioned data contracts](docs/ADR/ADR-002-data-contracts.md)
- [Product specification](docs/PRODUCT_SPEC.md)
- [Condition comparison](docs/CONDITIONS.md)
- [Telemetry protocol](docs/TELEMETRY_PROTOCOL.md)
- [Safety model](docs/SAFETY_MODEL.md)
- [Edge Gateway](docs/EDGE_GATEWAY.md)
- [Run an NRC server](deploy/server/README.md)
- [Releasing](docs/RELEASING.md)
- [Changelog](CHANGELOG.md)
- [Market positioning](docs/MARKET_POSITIONING.md)
- [Social impact and business model](docs/IMPACT_AND_BUSINESS_MODEL.md)
- [Start guide](START_HERE.md)

## Versioned contracts

- [Telemetry envelope v1](schemas/telemetry-envelope.v1.schema.json)
- [Edge recording manifest v1 — historical](schemas/edge-recording-manifest.v1.schema.json)
- [Edge recording manifest v2 — current](schemas/edge-recording-manifest.v2.schema.json)
- [Sensor observation envelope v1](schemas/sensor-observation-envelope.v1.schema.json)
- [OpenAPI 3.1](docs/api/openapi.json)

## Safety

NRC is not a safety-rated controller and never sends commands to a robot. Every robot needs its own speed limits, watchdogs and a hardware emergency stop that do not depend on NRC. See the [safety model](docs/SAFETY_MODEL.md).

## License

You may use NRC only if you visibly credit it. The [license](LICENSE) gives the exact text to show. Versions 1.0.0 to 1.1.1 were published under the MIT License.
