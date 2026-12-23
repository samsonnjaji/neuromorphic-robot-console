# Changelog

## 1.0.0

The first release: one console for Android, desktop and the web, with a server that all three can share.

### Added

- **Web client.** The same console runs in a browser and is served by the Platform API.
- **Saved missions.** Recordings are stored on the device in a versioned file format, with replay, seek, speed control, a summary, and export and import. Interrupted files keep every complete frame.
- **Live ROS 2 streaming.** `nrc-edge live` turns ROS 2 topics into live telemetry: LiDAR, odometry, IMU, battery, emergency stop, detections, event camera, inference time, CPU load and spiking layers. Read-only.
- **Condition comparison.** Label recorded missions with their weather or light and compare what the robot really perceived. Exports Markdown or JSON.
- **Server connection in the app.** Watch any robot through the API from Android, desktop or web, publish comparisons, and browse shared experiments.
- **Alerts** for emergency stop, battery, slow inference, CPU load and close obstacles.
- **Access token** for the API. The server refuses to start on a public address without one.
- Structured errors, request IDs, request logs, a readiness check, a body size limit and a robot list in the API.
- Read-only ROS 2 topic capture to MCAP in the edge gateway.
- Installers for Windows, macOS and Linux, an Android release build, a server container and a release pipeline.

### Changed

- New interface with light and dark themes and layouts for phone, tablet and desktop.
- Telemetry values are optional. A robot sends only what it measures, and the apps show the rest as not reported.
- The server requires PostgreSQL. It no longer falls back to memory, which lost every record on restart.
- The web client stores missions in IndexedDB, which holds far more than the 5 MB of the old storage.

### Removed

- The built-in simulator, its drive and emergency-stop controls, the relay mode, and the synthetic weather profiles. NRC now shows only data that robots send.

### Fixed

- A robot that had gone silent could appear online, because the server sends its last snapshot to every new viewer.
