# Changelog

## 1.0.0

The first release: one console for Android, desktop and the web, with a server that all three can share.

### Added

- **Web client.** The same console runs in a browser and is served by the Platform API.
- **Saved missions.** Recordings are stored on the device in a versioned file format, with replay, seek, speed control, a summary, and export and import. Interrupted files keep every complete frame.
- **Condition comparison.** Runs all environment profiles over live or recorded frames, counts the detections that stay above a chosen confidence, and exports Markdown or JSON.
- **Server connection in the app.** Watch any robot through the API from Android, desktop or web, publish comparisons, and browse shared experiments.
- **Alerts** for emergency stop, battery, slow inference, CPU load and close obstacles.
- **Access token** for the API. The server refuses to start on a public address without one.
- Structured errors, request IDs, request logs, a readiness check, a body size limit and a robot list in the API.
- Read-only ROS 2 topic capture to MCAP in the edge gateway.
- Installers for Windows, macOS and Linux, an Android release build, a server container and a release pipeline.

### Changed

- New interface with light and dark themes and layouts for phone, tablet and desktop.
- The simulator now models one scene, so LiDAR, camera events and detections agree with each other.
- Reports name their real source. Data from a server is no longer labelled as simulator data.

### Fixed

- Replaying a mission released an active emergency stop in the simulator.
- A robot that had gone silent could appear online, because the server sends its last snapshot to every new viewer.
