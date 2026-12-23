# NRC session handoff

**Last updated:** 2026-12-23, version 1.0.0 is published and the 1.1.0 redesign is on branch `feat/premium-ui`. The remote repository is the source of truth: check `main`, open pull requests and the latest CI run first. What changed is in the [changelog](../CHANGELOG.md), how to publish in [RELEASING.md](RELEASING.md), and older history in Git.

## 1. Product direction and agreed architecture

NRC is a cross-platform robotics evaluation, observability and evidence platform for autonomous perception under adverse conditions. It is not intended to replace ROS 2, robot firmware, Foxglove, CARLA, Isaac Sim or specialist ML frameworks.

Agreed target:
- Kotlin Multiplatform `nrc-core`: canonical domain models, experiment definitions, telemetry validation, replay, metrics and scenario evaluation.
- Android, desktop and web clients from one Compose codebase.
- Ktor/Kotlin JVM Platform API: identity, device registry, experiment metadata, reports and live telemetry.
- PostgreSQL for metadata; S3-compatible object storage for large recordings and artifacts.
- Separate read-only ROS 2 and MCAP edge gateway.
- Separate Python inference workers for conventional detectors and SNNs.
- Local laboratory, hybrid and cloud-managed deployment modes.

No remote robot actuation in the initial release. Any later control plane needs a separate safety design, controller-side limits, watchdog, fail-safe and physical E-stop.

## 2. Next steps

1. Stream one physical robot with `nrc-edge live`, and record it in at least two conditions.
2. Run the Android app on a physical phone.
3. Add user accounts and per-device credentials.
4. Add labelled ground truth, then an inference worker that compares a conventional detector with a spiking network.

## 3. On the development PC

- Docker runs in Ubuntu WSL. PostgreSQL uses host port 5435 because Windows already uses 5432.
- Preserve the existing PostgreSQL and object-store volumes. Never run `docker compose down -v`.
- `services/edge-gateway` needs Python 3.12, so run its tests in WSL.

## 4. Working rules

- Inspect current source before editing; do not guess repository contents.
- Prefer small, reviewable commits with one responsibility each.
- Run and inspect CI after each meaningful code change.
- Production uses real data only. Do not add simulators, demo modes or invented values to the product; test doubles belong in test code.
- Keep Android, desktop and web builds green.
- Keep raw sensor recordings out of relational tables and unbounded WebSocket payloads; use object storage for binary artifacts.
- Leave out what was not measured.
- Do not enable remote actuation.
- Update this handoff and roadmap before finishing a substantial work session.
- Do not commit or push without explicit user approval.
