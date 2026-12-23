# Changelog

## Unreleased

### Added

- The guide for connecting a robot is now a [web page](https://nrc.sionaglobal.com/guide/), and it also covers connecting through a server. **How to connect** opens it from the apps.

### Fixed

- `nrc-edge` could not upload recordings to a server behind Cloudflare, which refuses the default name of Python's web client.
- Opening the web app on Cloudflare during an update could leave a browser on "Loading NRC" for good.

## 1.2.0

### Added

- **Robots on the same Wi-Fi.** The Android and desktop apps find robots that run `nrc-edge live --nearby` or `nrc-edge nearby`, and watch them after you type the robot's code. No server or internet is needed. The web app cannot search a network, so it points to the apps.
- A guide for [connecting a robot](docs/CONNECT_A_ROBOT.md), with and without ROS 2.
- Setup for a free server on Render with a Supabase database, and for the web app on Cloudflare.

### Changed

- NRC now has its own license: anyone may use it, but only with a visible acknowledgement. Versions up to 1.1.1 stay under the MIT License.
- The apps accept plain `http://` for private network addresses, such as `http://192.168.1.7:8791`. Every other address still needs `https://`.

### Fixed

- After a server update behind a CDN such as Cloudflare, the web app could ask for files that no longer exist. Caches now check for a new version each time.

## 1.1.1

### Fixed

- On an Android phone in light mode, the clock and battery icons are readable on the dark theme, and the app no longer flashes white when it opens.
- A server behind a TLS proxy or tunnel now sends plain `http://` visitors to `https://`, so an access token is never typed on an unencrypted page.
- The server compresses the web app and lets browsers keep it, so it opens much faster over a slow connection.

## 1.1.0

A new look for every screen, on phone, tablet and desktop.

### Changed

- Dark is now the default theme, for control rooms. Light and automatic remain in Settings. A theme you already chose is kept.
- Phones and tablets get a floating bar with the screens and one Record button. Settings moved to the top right.
- Live opens with speed, nearest obstacle and battery. Detections also appear on a bearing scale under the event camera, the LiDAR view labels its distances, and CPU and battery are dials.
- Missions are a compact list: the condition is a menu, and export and delete are under More.
- Orange marks the main action and measured shares. Red still means only a stop or a fault.
- Text is set in Ubuntu Sans, included in the app. Layouts hold at large text sizes.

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
