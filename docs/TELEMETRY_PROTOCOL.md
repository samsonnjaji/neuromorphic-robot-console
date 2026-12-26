# NRC telemetry protocol

A robot sends snapshots to `POST /api/v1/robots/{robotId}/telemetry`. Clients receive them from the WebSocket at `/api/v1/robots/{robotId}/stream`. The [JSON Schema](../schemas/telemetry-envelope.v1.schema.json) is the normative contract. The [edge gateway](EDGE_GATEWAY.md) produces these messages from ROS 2 topics, and any other program can do the same.

## Message

```json
{
  "schemaVersion": 1,
  "messageType": "telemetry.snapshot",
  "robotId": "rover-01",
  "sequence": 1842,
  "timestampUnixMs": 1794744000000,
  "payload": {
    "sequence": 1842,
    "timestampMs": 1794744000000,
    "linearVelocityMps": 0.33,
    "batteryPercent": 82
  }
}
```

- `sequence` must rise by one with every message of a robot, and must also be higher after the sender restarts. Start it from the clock, for example the time in microseconds, and add one for each message. The payload repeats it. Clients count skipped numbers as missed messages.
- `timestampUnixMs` is the time at the robot.

## Payload rules

- Only `sequence` and `timestampMs` are required.
- **Leave out a value the robot does not measure.** Never send a placeholder such as 0 or 100. Clients show a missing value as "Not reported".
- `detections: []` means that a detector is running and sees nothing. Leave the field out when there is no detector.
- `cameraJpeg` is a small JPEG picture in base64, up to 480 × 360. Send it only in the snapshot that has a new picture, about twice a second.
- `otherCameras` are new pictures of up to four more cameras, each with a `name` such as `Left`. The rules of `cameraJpeg` apply to each of them.
- `eventDetections` are the detections of the event camera, separate from `detections` of the normal camera.
- `eventPicture` is a PNG in base64, up to 640 × 480, with all events of about 33 ms. A pixel has the colour of its newest event, as Metavision draws it: `#FFFFFF` for brighter, `#407EC8` for darker, `#1E2534` for no event. A larger sensor shows every second, third or later row and column. Send each picture once. `events` stays a small sample for older apps.
- `lidarCloud` is one scan of a 3D LiDAR in base64. Each point is three signed 16-bit numbers, lowest byte first: centimetres ahead, to the left and up. Send each scan once, with up to 8,000 points. `lidar` keeps the nearest return of each direction.
- `radar` points have an angle, a distance and, if measured, a speed along the line of sight. A negative speed comes closer.
- Units are part of the field names. Angles are in radians unless the name says degrees. Positive LiDAR angles are to the left, as in ROS. A positive detection bearing is to the right.

## Validation

`TelemetryStreamGuard` rejects unsupported versions and message types, a robot ID that does not match the address, invalid timestamps, and repeated or older sequence numbers. The guard protects data integrity; access is controlled by the server's token.

Clients reconnect with growing delays, count missed sequence numbers, and mark a stream as stale when it stops.

A server before version 1.3.0 refuses `cameraJpeg`, `eventDetections` and `radar`, so update the server before the robot. A server up to version 1.3.0 refuses `otherCameras`. A server up to version 1.4.0 refuses `eventPicture` and `lidarCloud`.

## Commands

There is no command message. See the [safety model](SAFETY_MODEL.md) for what must exist first.
