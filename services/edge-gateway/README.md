# NRC edge gateway

Connects a robot to an NRC server, read-only. It streams live ROS 2 topics, captures them to MCAP, and uploads MCAP recordings with verified checksums. It never publishes to ROS 2 and never commands a robot.

## Stream a robot live

Run it on the robot, or on any Linux computer in the same ROS 2 network. The container brings ROS 2 Jazzy and everything else it needs. Build it from the repository root:

```bash
docker build -t nrc-edge -f deploy/edge/Dockerfile services/edge-gateway
```

```bash
export NRC_API_TOKEN=...   # the token of your NRC server
docker run -d --name nrc-edge --restart unless-stopped --network host --ipc host \
  -e NRC_API_TOKEN -e ROS_DOMAIN_ID nrc-edge live \
  --api-url https://nrc.example.org --robot-id rover-01 \
  --odom-topic /odom --scan-topic /scan --battery-topic /battery_state
```

To watch the robot from apps on the same Wi-Fi without a server, replace the `--api-url` line with `--nearby --robot-id rover-01` and leave out the token. The program shows a code to type in the app, and in a terminal also a QR code; `docker logs nrc-edge` shows the code again. See [Connect a robot](../../docs/CONNECT_A_ROBOT.md).

Name only the topics the robot has. Each option expects one message type:

| Option | Message type | Shows |
| --- | --- | --- |
| `--scan-topic` | `sensor_msgs/LaserScan` | LiDAR |
| `--odom-topic` | `nav_msgs/Odometry` | Path, heading, speed, turn rate |
| `--imu-topic` | `sensor_msgs/Imu` | Acceleration, and turn rate without odometry |
| `--battery-topic` | `sensor_msgs/BatteryState` | Battery |
| `--emergency-stop-topic` | `std_msgs/Bool` | Emergency stop state, true when stopped |
| `--camera-topic` | `sensor_msgs/CompressedImage` | Camera picture, twice a second |
| `--camera-left-topic`, `--camera-right-topic`, `--camera-rear-topic` | `sensor_msgs/CompressedImage` | More cameras, small under the main picture |
| `--detections-topic` | `vision_msgs/Detection2DArray` | Detected objects and confidence |
| `--camera-info-topic` | `sensor_msgs/CameraInfo` | Adds the direction of each detection |
| `--events-topic` | `event_camera_msgs/EventPacket` | Event camera picture, twice a second, and event rate |
| `--event-detections-topic` | `vision_msgs/Detection2DArray` | Detections of the event camera |
| `--lidar-cloud-topic` | `sensor_msgs/PointCloud2` | The scan of a 3D LiDAR, up to 8,000 points, twice a second |
| `--radar-topic` | `radar_msgs/RadarScan` | Radar points and their speed |
| `--radar-cloud-topic` | `sensor_msgs/PointCloud2` | The same, for a radar that sends a point cloud |
| `--inference-latency-ms-topic` | `std_msgs/Float32` | Model inference time in milliseconds |
| `--cpu-percent-topic` | `std_msgs/Float32` | CPU load |
| `--snn-topic` | `std_msgs/String` | Spiking layers, as JSON |

`--rate-hz` sets the snapshots per second (default 10). If the LiDAR is not mounted facing forward, set `--scan-yaw-degrees` to how far it is turned to the left.

The spiking-layer message is a JSON list:

```json
[{"layerName": "ALIF-1", "activeNeurons": 128, "neuronCount": 256, "spikesPerSecond": 640, "meanMembranePotentialMv": -61.2}]
```

Without the container, source ROS 2 first, install the package as described below, and add `ros-jazzy-vision-msgs`, `ros-jazzy-radar-msgs`, `ros-jazzy-event-camera-py` or Pillow (`[camera]`) if you use those topics.

## Black box

`--black-box FOLDER` saves the 30 seconds before an alert and the 10 seconds after it. It works with `live` and `nearby`, also when no app is watching.

## Datasets

`nrc-edge dataset` turns recorded pictures into a mission and can count a model's mistakes against labels. See [Test a model on datasets](../../docs/DATASETS.md).

## MCAP recordings

## Capabilities

- Validates MCAP header/footer magic and parses message/channel records.
- Indexes channel IDs, topic names, message encodings, schema names/encodings and channel metadata.
- Counts messages per channel and preserves first/last/min/max sequence values.
- Preserves recorder log timestamps and publisher/source timestamps separately, in nanoseconds.
- Counts zero publisher timestamps separately; it never substitutes a log timestamp for a missing publish timestamp.
- Computes a streaming SHA-256 digest without loading the recording into memory.
- Creates an NRC experiment run and MCAP recording session through the existing API.
- Uploads the original MCAP file and a JSON provenance manifest through the existing single-part or multipart artifact workflow.
- Waits for the API to verify both artifact sizes and SHA-256 checksums before completing the experiment run.

Message payload bytes are not decoded or rewritten. The original MCAP is retained as the authoritative recording artifact.

## Install

Python 3.12 or newer is required.

From the repository root:

```bash
python -m pip install -e services/edge-gateway
```

For tests:

```bash
python -m pip install -e "services/edge-gateway[test]"
python -m unittest discover -s services/edge-gateway/tests -v
```

## Inspect a recording

```bash
nrc-edge inspect ./recording.mcap
```

This validates the file and prints a summary containing the SHA-256 digest, channel/topic inventory, message counts and separate timestamp ranges. It does not contact the Platform API.

## Ingest a recording into NRC

Start the local NRC PostgreSQL and RustFS services and Platform API using [the local development guide](../../deploy/local/README.md). The API must be reachable on loopback and configured with both PostgreSQL and S3-compatible object storage.

```bash
nrc-edge ingest ./recording.mcap \
  --api-url http://127.0.0.1:8080 \
  --robot-id lab-robot-01 \
  --source-id lab-session-2026-11-16 \
  --scenario HEAVY_RAIN \
  --data-origin PHYSICAL_SENSOR
```

If `--experiment-id` is omitted, the gateway creates an experiment with model identity `not-evaluated`, because this workflow imports a recording and does not run perception inference. Supply an existing `--experiment-id` to attach the recording to an existing experiment. The selected scenario must be one of the NRC API's existing values: `CLEAR`, `HEAVY_RAIN`, `FOG`, `LOW_LIGHT` or `DUST_SMOKE`. When attaching to an existing experiment with `--experiment-id`, omit `--scenario`; the existing experiment owns its scenario. `--data-origin` accepts `PHYSICAL_SENSOR`, `SIMULATED`, `DATASET` or `UNKNOWN` and defaults to `UNKNOWN`.

The gateway creates a run, transitions it to `RUNNING`, creates and finalizes an MCAP recording session, uploads the original file and manifest, then marks the run `COMPLETED`. If an upload fails, it attempts to mark the run `FAILED`; the original error is returned to the caller.

## Capture ROS 2 topics to MCAP

The read-only capture command uses the ROS 2 rosbag2 recorder and its MCAP storage plugin. Install the plugin for the sourced ROS distribution, then run inside the ROS 2 environment:

```bash
sudo apt install ros-jazzy-rosbag2-storage-mcap
source /opt/ros/jazzy/setup.bash
nrc-edge ros2-capture \
  --topics /imu/data /scan /odom \
  --output ./bags/mission-001 \
  --duration-seconds 30 \
  --api-url http://127.0.0.1:8080 \
  --robot-id lab-robot-01 \
  --source-id mission-001 \
  --scenario HEAVY_RAIN \
  --data-origin PHYSICAL_SENSOR
```

The output directory must not already exist. The command records only the explicit topic allowlist; it does not use `--all`, publish commands or actuate the robot. If no duration is supplied, press Ctrl+C to stop and finalize the bag. The default rosbag2 cache is 64 MiB per buffer; rosbag2 double buffering may use up to twice that amount. Use `--max-cache-size-bytes 0` for direct-to-disk writes, or provide `--qos-profile-overrides-path` for topic-specific QoS. With `--use-sim-time`, recording waits for the first `/clock` message.

After recording stops, NRC finds the generated MCAP file(s) and ingests them through the existing API/artifact workflow. If ingestion fails because the API is unavailable, the local MCAP files remain in the output directory and can be imported later with `nrc-edge ingest`. 

## Provenance and timestamps

The current contract is [edge-recording-manifest.v2.schema.json](../../schemas/edge-recording-manifest.v2.schema.json). The v1 schema remains unchanged for historical compatibility.

- MCAP `publish_time` is retained as the source/publisher timestamp.
- MCAP `log_time` is retained as the recorder timestamp.
- Both are represented as Unix nanoseconds; they are not converted to milliseconds.
- A publish timestamp of zero is counted as unavailable and is not replaced.
- Channel metadata, including producer-supplied frame/unit hints, is retained as strings.
- The gateway's `recordedAtUnixMs` is the time the manifest was generated; it is not a sensor timestamp.
- `dataOrigin` is an explicit caller-supplied label: `PHYSICAL_SENSOR`, `SIMULATED`, `DATASET` or `UNKNOWN`. It is never inferred from the MCAP profile. Known synthetic markers block accidental `PHYSICAL_SENSOR` or `DATASET` relabelling; this is an accidental-misclassification guard, not cryptographic origin attestation.
- `ingestionMode` is `RECORDED`, describing the MCAP ingestion path rather than claiming the source was physical.

This version indexes MCAP metadata only. Frame IDs or units embedded inside serialized message payloads are not decoded. They remain in the untouched original MCAP.

## Upload behavior

The gateway follows the API's artifact upload plan:

- `SINGLE_PUT`: streams the file to the presigned upload URL.
- `MULTIPART`: requests one presigned URL per part, streams each bounded part, retains each returned ETag and submits the ordered ETag list.
- Both artifacts are finalized only when the API returns status `VERIFIED`.

The client uses bounded 1 MiB reads while sending each part. It does not print or persist presigned URLs. Presigned URLs are bearer credentials and must remain private.

## Security and safety boundary

- Pass the server's access token through `NRC_API_TOKEN`, never on the command line. Use `https://` for any server that is not on this machine.
- Use only trusted local recordings and a trusted API endpoint.
- The gateway is read-only. There are no ROS 2 publishers, motion commands, motor-control interfaces or robot actuation paths.
- Synthetic, dataset and physical-sensor origins must remain distinguishable. The manifest separates caller-supplied `dataOrigin` from the fixed `ingestionMode: RECORDED`, and explicitly records that inference was not executed.
- A successful import proves file parsing and artifact integrity, not sensor calibration, model accuracy or robot safety.

## Sensor observation contract

The separate [Sensor Observation Envelope v1](../../schemas/sensor-observation-envelope.v1.schema.json) describes one topic observation without padding the existing aggregated RobotTelemetry snapshot. Large raw payloads stay in the MCAP artifact.
