# NRC — Neuromorphic Robotics Console

**NRC is a multi-platform evaluation and evidence platform for autonomous perception under adverse conditions.**

It streams a robot's sensors and perception results live, records missions, and measures how weather and light change what the robot perceives, from real recordings.

![NRC live view, shown with test data](docs/images/live.png)

## Get started

**A robot on the same Wi-Fi.** No server and no internet needed.

1. Install the app from the [releases page](https://github.com/samsonnjaji/neuromorphic-robot-console/releases/latest).
2. Start the NRC program on the robot: `nrc-edge live --nearby` with its ROS 2 topics, or `nrc-edge nearby` without ROS 2.
3. In the app, choose **Find robots on this Wi-Fi**, choose the robot and type the code it shows. On Android you can scan its QR code instead.

**A robot anywhere.** The robot sends to [your own NRC server](deploy/render/README.md), and you open the server's address in a browser or enter it in the app.

The [connection guide](https://nrc.sionaglobal.com/guide/) has the steps and commands for both.

To build the apps yourself you need JDK 17:

| App | Command |
| --- | --- |
| Desktop | `gradlew :composeApp:run` |
| Desktop installer for this system | `gradlew :composeApp:packageDistributionForCurrentOS` |
| Android (needs Android SDK 37) | `gradlew :androidApp:assembleDebug` |
| Server with the web app | `gradlew :platform-api:installDist` |

## What it does

- **Field test:** tap **Missed it** or **False alarm** while you walk beside the robot, and get a one-page proof report with real counts.
- **Live:** camera picture, event camera, LiDAR and radar with the driven path, spiking-network activity, detections, readings with 30 seconds of history, and alerts, on the phone also in the background. A value the robot does not report is shown as not reported.
- **Missions:** record telemetry to the device, replay it with seek and speed control, and exchange missions as files or CSV. The robot's black box saves the 30 seconds before a failure by itself.
- **Conditions:** label missions as clear, rain, snow, fog, low light or dust, then compare counted mistakes, detections, confidence, LiDAR returns, event rate and inference time. Compare two versions of a model, or a normal with an event camera.
- **Datasets:** turn DSEC, ACDC or K-Radar pictures into missions and count mistakes against their labels.
- **Starters:** Raspberry Pi, ESP32 and the CARLA simulator, without ROS 2.
- **Experiments:** publish comparisons to a shared server and review past runs.
- **Server:** experiment, run and recording lifecycle in PostgreSQL, checksum-verified uploads to S3-compatible storage, telemetry ingestion and WebSocket streams, protected by an access token.
- **Edge gateway:** streams ROS 2 topics live to a server or to apps on the same Wi-Fi, captures them to MCAP, and uploads recordings. Read-only.

Android, desktop and web share one Kotlin codebase, including the interface.

## Limits you should know

- NRC runs no perception models itself. It shows the results a robot reports.
- Detection confidence is the model's own score, not accuracy against ground truth.
- The gateway has been tested with real ROS 2 Jazzy messages and topics, not yet with a physical robot or sensor.
- NRC finds only robots that run its program, over Wi-Fi or a wired network. It cannot detect other devices and does not use Bluetooth.
- A direct connection on the same Wi-Fi needs the robot's code but is not encrypted. Use it on a network you trust.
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
- [Connect a robot](https://nrc.sionaglobal.com/guide/)
- [Edge Gateway](docs/EDGE_GATEWAY.md)
- [Starters for Raspberry Pi, ESP32 and CARLA](starters/README.md)
- [Test a model on datasets and in a simulator](docs/DATASETS.md)
- [Plan for testing on a real robot and a drone](docs/FIELD_TEST_PLAN.md)
- [Google Play and App Store](docs/STORES.md)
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
