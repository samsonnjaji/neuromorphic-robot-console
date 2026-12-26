# NRC Platform Implementation Roadmap

This roadmap sequences platform work so that every phase produces a usable, testable increment. Competition success is not a dependency for continuing the product.

## After 1.2.0 — what makes NRC different

**Aim:** NRC answers one question better than any other tool: *can this robot still see when conditions get bad, and can you prove it?*

Watching a ROS 2 robot from a phone is no longer special; several apps do it ([comparison](MARKET_POSITIONING.md#phone-apps-for-ros-2)). Ticked items are in 1.5.0. The order is the plan, and user interviews can change it.

### Step 1 — Trust the basics

- [ ] Test with one physical robot and one physical phone. The [test plan](FIELD_TEST_PLAN.md) lists parts, costs and steps.
- [x] Encrypt the connection on the same Wi-Fi, and pair by scanning a QR code.
- [x] Show the robot's camera picture live and in replay.
- [x] Alert the phone while the app is in the background: low battery, emergency stop, connection lost.
- [ ] Publish on Google Play. The [texts and answers](STORES.md) are ready; the account is the owner's step.

**Done when:** a new user watches their own robot within ten minutes, without help.

### Step 2 — Prove what the robot sees

- [x] **Field test mode.** Walk beside the robot and tap **Missed it** or **False alarm** when it gets something wrong. The taps are saved on the mission timeline, so NRC can count real mistakes instead of showing only the model's own confidence.
- [x] **Black box.** The robot program keeps the last 30 seconds in memory and saves them by itself when an alert starts, so the moment before a failure is never lost.
- [x] **Two eyes.** Show a normal camera and an event camera side by side on the same moment, with the mistakes of each one counted.
- [x] **Before and after.** Name the model version of each mission and see what got better or worse in each condition.
- [ ] **Proof report.** One page to share: conditions tested, minutes recorded, mistakes counted, model version, and what was not tested. It is evidence, not a safety certificate.
- [x] **Radar** next to LiDAR in the live view.
- [x] **Datasets and simulator.** Turn DSEC, ACDC or K-Radar sequences into missions and count mistakes against their labels, or watch a CARLA car live ([how](DATASETS.md)).
- [x] Run the comparison on real DSEC drives, and drive in CARLA ([what was tested](DATASETS.md#what-was-tested)).
- [ ] Count mistakes against real DSEC labels, try K-Radar's pictures and radar, and run CARLA at normal speed.
- [x] A label for snow, radar point clouds, and left, right and rear cameras.
- [x] The event camera drawn as Metavision draws it, and the whole scan of a 3D LiDAR.

**Done when:** a team finds a mistake in the field, fixes its model, and shows with NRC that the fix works.

### Step 3 — Reach more people

- [x] Starter kits for robots without ROS 2, such as Raspberry Pi and ESP32 projects, for students and makers.
- [ ] iPhone app ([what it takes](STORES.md#iphone)).
- [ ] Ask about a recording in plain words. Each answer links to the moment it came from. Other tools already have assistants, so this waits until NRC has field test data worth asking about.

### Not planned

- **Driving the robot.** Other apps do this, and NRC stays read-only by design (see the safety gate below).
- **Managing large fleets.** InOrbit and Formant already serve this.
- **A 3D view like RViz.** VizMini2, Foxglove and Rerun already do this well.

## Phase 0 — Platform foundation

**Goal:** agree on boundaries before adding services.

- [x] Document multi-client platform architecture.
- [x] Record architecture decisions for platform boundaries and data contracts.
- [x] Define initial telemetry and experiment JSON schemas.
- [x] Add positive and negative schema fixtures and CI validation.
- [x] Add an OpenAPI 3.1 document for implemented REST endpoints and a WebSocket extension.
- [x] Agree the core module extraction plan.

**Exit criteria:** the team can explain which component owns each responsibility and how every component exchanges data.

## Phase 1 — Extract NRC Core

**Goal:** isolate the intelligence and experiment logic from presentation.

- [x] Create `core/nrc-core` as an independent Kotlin Multiplatform module.
- [x] Move domain models, telemetry validation, mission recording and evaluation into core.
- [x] Keep Compose screens in the client module.
- [x] Keep the core independent of Compose UI, network clients, databases and ROS 2 libraries.
- [x] Keep KMP JVM tests and Android application build green.

**Exit criteria:** core tests run without UI, network, database or robot dependencies. Passed in CI at commit `d98a28d`.

## Phase 2 — Local Platform API

**Goal:** make the applications clients of a real backend.

- [x] Create a Ktor service with `GET /api/v1/health`.
- [x] Add experiment create/read/list endpoints.
- [x] Add telemetry ingestion and WebSocket fan-out.
- [x] Add typed request validation and structured errors.
- [x] Add PostgreSQL experiment metadata repository and Flyway migration.
- [x] Add local Docker Compose PostgreSQL service.
- [x] Add API endpoint tests and PostgreSQL persistence integration test.
- [x] Add OpenAPI 3.1 route reference and external schema checks.
- [x] Add the Gradle 9.7.0 wrapper and verify its JAR checksum.
- [x] Add PowerShell startup instructions and validate Docker Compose configuration in CI.
- [x] Add persistent experiment-run lifecycle and validated state transitions (PR #13; GitHub Actions Run 26 passed).
- [x] Add recording-session metadata lifecycle and PostgreSQL persistence (PR #13; GitHub Actions Run 26 passed).
- [x] Add artifact registry, S3-compatible object storage and recording upload coordination.
- [x] Add presigned single-part and multipart uploads with server-side size/SHA-256 verification.
- [x] Add local RustFS Compose service and CI integration tests.
- [x] Add expiry tracking and background cleanup for abandoned pending/failed uploads, including multipart abort and retryable object deletion.
- [ ] Add retention policies and quota-based lifecycle management for verified artifacts.
- [x] Add a shared access token, required before the API can listen beyond loopback (1.0.0).
- [ ] Add user accounts and per-device credentials.
- [x] Connect Android to the API through the shared client (1.0.0). A run on a physical phone is still open.

**Experiment/recording lifecycle verification:** PR #13 was merged into main at `1c6dad8629a9d4df5029e3695c6a7fc9d533306b`; [GitHub Actions Run 25](https://github.com/samsonnjaji/neuromorphic-robot-console/actions/runs/43707369909) and [PR validation Run 26](https://github.com/samsonnjaji/neuromorphic-robot-console/actions/runs/43707445882) passed.

**Artifact storage verification:** PR #14 was squash-merged into `main` at `3300de07779bc8c06329eeae97ee5c5ea8bca3ef`. Its push and pull-request CI passed the complete Kotlin, PostgreSQL, RustFS single/multipart upload, SHA-256 verification and Android build workflow; GitGuardian checks passed.

**Artifact cleanup verification:** PR #15 adds Flyway V4 expiry/cleanup metadata, tracked presigned URL expiry, a periodic worker, multipart abort, idempotent object deletion and retry of failed cleanup. [Push CI Run 66](https://github.com/samsonnjaji/neuromorphic-robot-console/actions/runs/43713949230) and [PR CI Run 67](https://github.com/samsonnjaji/neuromorphic-robot-console/actions/runs/43713953804) passed the full workflow, including Kotlin/API tests, PostgreSQL migration/persistence/cleanup tests, RustFS integration, schema/Compose validation and Android debug build. GitGuardian checks passed.

**Exit criteria:** storage and cleanup pass CI and the local V4 smoke test. Then proceed to the read-only ROS 2/MCAP edge gateway and one real sensor recording; verified-object retention remains a separate future milestone.

## Phase 3 — Edge and real data

**Goal:** connect real robotics data without enabling control.

- [x] Implement offline MCAP framing validation and channel/topic/schema indexing (merged PR #16; CI Run #116 passed).
- [x] Preserve MCAP publish and log timestamps separately in nanoseconds, with channel message counts and sequence ranges.
- [x] Generate a versioned provenance manifest with explicit data origin and recorded-ingestion mode; upload the original MCAP plus manifest through the verified artifact workflow.
- [x] Upload an MCAP file through the gateway, API and object storage end to end (1.0.0).
- [x] Add a separate bounded sensor-observation v1 contract and API/WebSocket fan-out; preserve source clock domain and do not synthesize missing snapshot fields.
- [x] Capture an explicit allowlist of ROS 2 topics to MCAP, read-only (PR #19).
- [x] Decode selected ROS 2 message types into live telemetry (1.0.0).
- [x] Reconnect after a server failure and drop stale readings (1.0.0).
- [x] Find and watch a robot on the same Wi-Fi without a server (1.2.0).
- [ ] Report dropped messages and transform sensor frames (TF).
- [ ] Stream one physical robot.
- [ ] Support ROS bag import and validate one real sensor recording end-to-end.

**Exit criteria:** a real recording can be ingested, inspected and replayed with traceable provenance. Offline MCAP ingestion is an initial increment; it does not complete the live ROS 2 integration milestone.

## Phase 4 — Inference and scientific validation

**Goal:** make the robustness workflow scientifically meaningful.

- [ ] Add a Python inference worker interface.
- [ ] Run a conventional detector and an SNN on identical input data.
- [ ] Use labelled data for precision, recall, mAP or task-appropriate metrics.
- [ ] Measure latency, memory and power when supported.
- [x] Compare conditions from labelled real recordings and export the report (1.0.0).
- [ ] Export experiment reports with dataset/model/configuration/commit provenance.

**Exit criteria:** at least one documented baseline comparison is reproducible and clearly separates measured values from estimates.

## Phase 5 — Web client and collaboration

**Goal:** enable browser-based team workflows.

- [x] Build web client against the same versioned API (1.0.0).
- [x] Add experiment registry and report review (1.0.0).
- [ ] Add team collaboration.
- [ ] Add identity, roles and organisation isolation.
- [ ] Add audit events and access controls.

**Exit criteria:** web, desktop and Android use the same experiment and device records.

## Phase 6 — Hybrid and cloud deployment

**Goal:** support labs and commercial customers with different data constraints.

- [x] Package the server with a Dockerfile and Compose file (1.0.0).
- [ ] Add backups, observability and operational monitoring.
- [ ] Support customer-controlled storage and local-only deployments.
- [ ] Add tenant provisioning, quotas and subscription entitlements only after customer validation.

**Exit criteria:** a documented deployment can be installed, upgraded, backed up and restored.

## Safety gate — physical control

Remote actuation is not part of the initial platform. Any future command channel requires a separate threat model, authenticated command protocol, robot-side limits, watchdog, fail-safe behavior, physical emergency-stop circuit and independent safety testing.

## Product validation alongside engineering

- Interview at least five potential research or industry users.
- Recruit two pilot teams before building broad enterprise features.
- Measure experiment reproduction time, scenario coverage, usability and willingness to pay.
- Report measured outcomes only, with the number of missions behind them.
