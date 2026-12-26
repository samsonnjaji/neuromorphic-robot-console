# Changelog

## 1.5.0

Update the server before the robots. An older server refuses the new event picture and LiDAR scan.

### Added

- **The event camera looks like an event camera.** NRC draws every event of the last 33 ms the way Metavision's frame generator does, white for brighter and blue for darker. Before, it showed 200 loose dots.
- **A 3D LiDAR shows its scan**, up to 8,000 points, seen from above and coloured by height, with `--lidar-cloud-topic`.
- `nrc-edge dataset` reads LiDAR scans with `--lidar`, and the event camera files of M3ED.

## 1.4.0

Update the server and the apps before you use the snow label or more cameras. Version 1.3.0 cannot read them.

### Added

- **More cameras.** Left, right and rear pictures appear under the main one, live and in replay.
- A label for **snow**.
- Radar that sends a ROS point cloud, with `--radar-cloud-topic`.
- `nrc-edge dataset` reads more cameras and K-Radar's radar point clouds, and matches K-Radar's sensors by its label files.

### Fixed

- The CARLA starter gave up too early on a slow computer, and showed a wrong event rate there. Its LiDAR no longer reports the roof of its own car as an obstacle, and its radar no longer reports the road.
- The CARLA starter could crash when it was stopped.
- Event rates in the millions are easy to read: 9.7M instead of 9694.6k.
- With large text, the label of a reading at the top could be cut off on some phones.

## 1.3.0

Update the server before the robots. An older server refuses the new camera and radar readings.

### Added

- **Field test.** Tap **Missed it** or **False alarm** during a recording. The conditions report counts mistakes per minute, and a one-page proof report says what was tested and what was not.
- **Camera picture** in the live view and in replay.
- **Two eyes.** Detections of a normal and an event camera side by side, each with its own mistakes.
- **Before and after.** Name the model version of a mission and see what got better or worse.
- **Radar** next to LiDAR, with what comes closer in its own color.
- **Black box.** `--black-box` on the robot saves the 30 seconds before an alert by itself.
- **Phone alerts** on Android while the app is in the background: low battery, emergency stop, connection lost.
- **Pair by QR code**, and encryption on the same Wi-Fi.
- **Datasets.** `nrc-edge dataset` turns DSEC, ACDC, K-Radar or your own pictures into missions and counts mistakes against labels.
- [Starters](starters/README.md) for Raspberry Pi, ESP32 and the CARLA simulator.
- A [test plan](docs/FIELD_TEST_PLAN.md) for a real robot and a drone, and the [store steps](docs/STORES.md).
- Pages for [privacy](https://nrc.sionaglobal.com/privacy/) and for opening a robot's QR code.
- The guide for connecting a robot is now a [web page](https://nrc.sionaglobal.com/guide/), and it also covers connecting through a server. **How to connect** opens it from the apps.

### Fixed

- Settings showed millions of missed frames for robots that number their messages from the clock, as the example in the guide did.
- With large text, labels are no longer cut off, and text buttons are easier to read in the light theme.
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
