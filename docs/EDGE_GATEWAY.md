# NRC edge gateway

`services/edge-gateway` is the read-only link between a robot and an NRC server. It has three jobs:

- **Live:** `nrc-edge live` subscribes to the ROS 2 topics you name and streams compact snapshots to the server.
- **Recordings:** `nrc-edge ros2-capture` records named topics to MCAP, and `nrc-edge ingest` uploads an MCAP file with a provenance manifest and verified checksums.
- **Datasets:** `nrc-edge dataset` turns recorded pictures into a mission for the app ([how](DATASETS.md)).

See the [usage guide](../services/edge-gateway/README.md) for commands and topic types, and the [recording manifest schema](../schemas/edge-recording-manifest.v2.schema.json).

## Live data policy

- A snapshot contains only what topics are delivering. When a topic is silent for 2 seconds (30 for the battery), its values are left out rather than repeated.
- Readings ROS marks as unavailable, such as NaN battery charge or an IMU covariance of -1, are left out.
- Dense LiDAR scans are reduced to 180 directions. Each keeps its nearest return, so an obstacle is never hidden.
- Up to 200 camera events are drawn per snapshot, but the event rate counts all of them.
- If the server is unreachable, snapshots are dropped and streaming resumes when it returns. Record with `ros2-capture` when every sample matters.

## Same Wi-Fi

`--nearby` and `nrc-edge nearby` answer apps on the network on port 8791. The gateway makes its own certificate once, in `~/.nrc-edge-identity.pem`, and proves with the pairing code that the certificate is its own. The app accepts only that certificate, so another device cannot pretend to be the robot. Nobody can vouch for a robot on a private network, and this replaces that. Apps before 1.3.0 still connect without encryption, and so do the ESP32 starter and other own code that uses `http://`.

## Black box

With `--black-box FOLDER` the gateway keeps the last 30 seconds in memory. When an alert starts, it writes them to a mission file at once and adds the next 10 seconds. It keeps the newest 20 files.

## Recording provenance

The gateway never infers that a file came from a physical sensor. `dataOrigin` is supplied by the operator and defaults to `UNKNOWN`. Files that carry a synthetic marker cannot be labelled as physical or dataset recordings; this prevents mistakes and is not cryptographic proof of origin.

MCAP `publish_time` and `log_time` stay separate, in nanoseconds. A zero publish time is counted as unavailable and never replaced with the recorder's time.

## Sensor observations

Single-topic data uses the separate [sensor observation envelope](../schemas/sensor-observation-envelope.v1.schema.json). High-bandwidth raw payloads stay in the MCAP file.
