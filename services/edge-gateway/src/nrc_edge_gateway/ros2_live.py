"""Read-only live bridge: ROS 2 topics in, NRC telemetry snapshots out.

The bridge only subscribes. A value is reported only while its topic delivers it; when a topic goes quiet
the value disappears from the snapshot instead of repeating the last reading.
"""

from __future__ import annotations

import base64
import http.client
import io
import json
import logging
import math
import ssl
import struct
import threading
import time
from collections import deque
from dataclasses import dataclass
from typing import Any, Callable, Iterable
from urllib.parse import quote, urlsplit

from .pictures import EventPicture, point_cloud

LOG = logging.getLogger("nrc-edge")

STALE_AFTER_SECONDS = 2.0
# Battery drivers commonly publish every few seconds.
BATTERY_STALE_AFTER_SECONDS = 30.0
MAX_LIDAR_POINTS = 180
MAX_EVENTS = 200
MAX_RADAR_POINTS = 200
# Two small pictures a second are enough to see what the robot sees, and fit through a phone connection.
CAMERA_INTERVAL_SECONDS = 0.5
CAMERA_SIZE = (480, 360)
CAMERA_QUALITY = 60
# option name -> name in the app; the main camera has none
CAMERAS = {"camera": None, "camera-left": "Left", "camera-right": "Right", "camera-rear": "Rear"}

# option name -> (ROS message type, what it feeds)
TOPICS = {
    "scan": ("sensor_msgs/msg/LaserScan", "LiDAR returns"),
    "lidar-cloud": ("sensor_msgs/msg/PointCloud2", "all points of a 3D LiDAR"),
    "radar": ("radar_msgs/msg/RadarScan", "radar returns with their speed"),
    "radar-cloud": ("sensor_msgs/msg/PointCloud2", "radar returns, for a radar that sends a point cloud"),
    "odom": ("nav_msgs/msg/Odometry", "position, heading and speed"),
    "imu": ("sensor_msgs/msg/Imu", "acceleration and turn rate"),
    "battery": ("sensor_msgs/msg/BatteryState", "battery charge"),
    "emergency-stop": ("std_msgs/msg/Bool", "emergency stop state"),
    "detections": ("vision_msgs/msg/Detection2DArray", "detected objects"),
    "camera": ("sensor_msgs/msg/CompressedImage", "camera picture"),
    **{source: ("sensor_msgs/msg/CompressedImage", f"{name.lower()} camera picture") for source, name in CAMERAS.items() if name},
    "event-detections": ("vision_msgs/msg/Detection2DArray", "objects detected with the event camera"),
    "camera-info": ("sensor_msgs/msg/CameraInfo", "camera geometry, for the direction of detections"),
    "events": ("event_camera_msgs/msg/EventPacket", "event camera"),
    "inference-latency-ms": ("std_msgs/msg/Float32", "model inference time in milliseconds"),
    "cpu-percent": ("std_msgs/msg/Float32", "robot CPU load in percent"),
    "snn": ("std_msgs/msg/String", "spiking layers as a JSON list"),
}


class Ros2LiveError(RuntimeError):
    """The live bridge cannot start."""


def _finite(value: Any, digits: int = 4) -> float | None:
    number = float(value)
    return round(number, digits) if math.isfinite(number) else None


def _percent(value: float) -> int:
    return round(min(max(value, 0.0), 100.0))


class TelemetrySnapshot:
    """Holds the newest reading of each topic and assembles the NRC payload. Safe to use from two threads."""

    def __init__(self, scan_yaw_degrees: float = 0.0, clock: Callable[[], float] = time.monotonic) -> None:
        self._scan_yaw = math.radians(scan_yaw_degrees)
        self._clock = clock
        self._lock = threading.Lock()
        self._values: dict[str, tuple[float, Any]] = {}
        self._event_counts: deque[tuple[float, int]] = deque()
        self.event_decoder: Any = None
        self._event_picture: tuple[tuple[int, int], EventPicture] | None = None
        self._event_png: str | None = None
        self._due: dict[str, float] = {}
        self._sent: dict[str, Any] = {}

    def update(self, source: str, message: Any) -> None:
        """Converts one ROS message. A message that cannot be used is dropped, never guessed at."""
        value = self._picture(source, message) if source in CAMERAS else getattr(self, "_from_" + source.replace("-", "_"))(message)
        if value is None:
            return
        with self._lock:
            now = self._clock()
            self._values[source] = (now, value)
            if source == "events":
                self._event_counts.append((now, value["count"]))

    def forget(self, source: str) -> None:
        with self._lock:
            self._values.pop(source, None)

    def payload(self, sequence: int, timestamp_ms: int) -> dict[str, Any] | None:
        """Returns the current snapshot, or None when no topic is delivering anything."""
        with self._lock:
            now = self._clock()
            fresh = {
                source: value
                for source, (at, value) in self._values.items()
                # Camera geometry does not change, and a stop state holds until its publisher leaves.
                if source in ("camera-info", "emergency-stop")
                or now - at <= (BATTERY_STALE_AFTER_SECONDS if source == "battery" else STALE_AFTER_SECONDS)
            }
            while self._event_counts and now - self._event_counts[0][0] > 1.0:
                self._event_counts.popleft()
            event_rate = sum(count for _, count in self._event_counts)
            # Each picture is sent once, so faster snapshots and recordings stay small.
            pictures = {source: fresh[source] for source in (*CAMERAS, "lidar-cloud") if source in fresh}
            if "events" in fresh:
                pictures["events"] = fresh["events"]["picture"]
            new_pictures = {source: picture for source, picture in pictures.items() if picture is not self._sent.get(source)}
            self._sent = pictures

        if not fresh.keys() - {"camera-info"}:
            return None
        imu = fresh.get("imu", {})
        odometry = fresh.get("odom", {})
        payload: dict[str, Any] = {
            "sequence": sequence,
            "timestampMs": timestamp_ms,
            **odometry,
            "batteryPercent": fresh.get("battery"),
            "emergencyStop": fresh.get("emergency-stop"),
            "inferenceLatencyMs": fresh.get("inference-latency-ms"),
            "cpuLoadPercent": fresh.get("cpu-percent"),
            "eventRateHz": event_rate if "events" in fresh else None,
            "imu": imu.get("reading"),
            "lidar": fresh.get("scan"),
            "lidarCloud": new_pictures.pop("lidar-cloud", None),
            "radar": fresh.get("radar", fresh.get("radar-cloud")),
            "events": fresh["events"]["samples"] if "events" in fresh else None,
            "eventPicture": new_pictures.pop("events", None),
            "snnLayers": fresh.get("snn"),
            "detections": self._detections(fresh, "detections"),
            "eventDetections": self._detections(fresh, "event-detections"),
            "cameraJpeg": new_pictures.pop("camera", None),
            "otherCameras": [{"name": CAMERAS[source], "jpeg": picture} for source, picture in new_pictures.items()] or None,
        }
        if payload.get("angularVelocityRadS") is None:
            payload["angularVelocityRadS"] = imu.get("turn_rate")
        return {key: value for key, value in payload.items() if value is not None}

    @staticmethod
    def _detections(fresh: dict[str, Any], source: str) -> list[dict[str, Any]] | None:
        found = fresh.get(source)
        if found is None:
            return None
        # The geometry is that of the normal camera, so it says nothing about the event camera.
        camera = fresh.get("camera-info") if source == "detections" else None
        result = []
        for label, confidence, pixel_x in found:
            detection: dict[str, Any] = {"label": label, "confidence": confidence}
            if camera is not None:
                focal, center = camera
                detection["bearingDegrees"] = round(math.degrees(math.atan2(pixel_x - center, focal)), 1)
            result.append(detection)
        return result

    def _from_scan(self, message: Any) -> list[dict[str, float]] | None:
        ranges = message.ranges
        if not len(ranges):
            return None
        # Each direction keeps its nearest return, so thinning a dense scan never hides an obstacle.
        width = max(1, math.ceil(len(ranges) / MAX_LIDAR_POINTS))
        points = []
        for start in range(0, len(ranges), width):
            nearest = min(
                (
                    (float(distance), start + offset)
                    for offset, distance in enumerate(ranges[start : start + width])
                    if math.isfinite(distance) and message.range_min <= distance <= message.range_max
                ),
                default=None,
            )
            if nearest is not None:
                angle = message.angle_min + nearest[1] * message.angle_increment + self._scan_yaw
                points.append({"angleRadians": round(angle, 4), "distanceMeters": round(nearest[0], 3)})
        return points

    def _from_lidar_cloud(self, message: Any) -> str | None:
        if not self._is_due("lidar-cloud"):
            return None
        import numpy

        offsets = {field.name: field.offset for field in message.fields if field.datatype == 7}  # FLOAT32, as every LiDAR driver sends
        if not {"x", "y", "z"} <= offsets.keys():
            LOG.warning("ignored a LiDAR point cloud without x, y and z")
            return None
        kind = (">" if message.is_bigendian else "<") + "f4"
        axes = [
            numpy.ndarray((message.height, message.width), kind, bytes(message.data), offsets[axis], (message.row_step, message.point_step)).ravel()
            for axis in "xyz"
        ]
        x, y, z = axes
        turn, side = math.cos(self._scan_yaw), math.sin(self._scan_yaw)
        return point_cloud(numpy.stack([x * turn - y * side, x * side + y * turn, z], axis=1))

    @staticmethod
    def _from_radar(message: Any) -> list[dict[str, float]]:
        # The strongest returns matter most when there are too many to send.
        strongest = sorted(message.returns, key=lambda point: -point.amplitude)[:MAX_RADAR_POINTS]
        points = []
        for point in strongest:
            distance, angle, speed = _finite(point.range, 3), _finite(point.azimuth), _finite(point.doppler_velocity, 2)
            if distance is None or angle is None or distance < 0:
                continue
            points.append({"angleRadians": angle, "distanceMeters": distance} | ({} if speed is None else {"speedMps": speed}))
        return points

    @staticmethod
    def _from_radar_cloud(message: Any) -> list[dict[str, float]] | None:
        fields = {field.name: field for field in message.fields if field.datatype in (7, 8)}  # FLOAT32 and FLOAT64

        def reader(*names: str) -> Callable[[int], float] | None:
            field = next((fields[name] for name in names if name in fields), None)
            if field is None:
                return None
            number = struct.Struct((">" if message.is_bigendian else "<") + ("f" if field.datatype == 7 else "d"))
            return lambda start: number.unpack_from(data, start + field.offset)[0]

        data = bytes(message.data)
        x, y = reader("x"), reader("y")
        # Drivers do not agree on these names.
        speed, strength = reader("velocity", "doppler", "doppler_velocity", "v"), reader("intensity", "power", "snr", "rcs")
        if x is None or y is None:
            LOG.warning("ignored a radar point cloud without x and y")
            return None
        starts = [row * message.row_step + column * message.point_step for row in range(message.height) for column in range(message.width)]
        starts = [start for start in starts if math.isfinite(x(start)) and math.isfinite(y(start))]
        starts.sort(key=lambda start: -strength(start) if strength else math.hypot(x(start), y(start)))
        points = []
        for start in starts[:MAX_RADAR_POINTS]:
            point = {"angleRadians": round(math.atan2(y(start), x(start)), 4), "distanceMeters": round(math.hypot(x(start), y(start)), 3)}
            moving = _finite(speed(start), 2) if speed else None
            points.append(point if moving is None else point | {"speedMps": moving})
        return points

    @staticmethod
    def _from_odom(message: Any) -> dict[str, float]:
        position, q = message.pose.pose.position, message.pose.pose.orientation
        twist = message.twist.twist
        heading = math.atan2(2 * (q.w * q.z + q.x * q.y), 1 - 2 * (q.y * q.y + q.z * q.z))
        values = {
            "xMeters": _finite(position.x),
            "yMeters": _finite(position.y),
            "headingRadians": _finite(heading),
            "linearVelocityMps": _finite(twist.linear.x),
            "angularVelocityRadS": _finite(twist.angular.z),
        }
        return {key: value for key, value in values.items() if value is not None}

    @staticmethod
    def _from_imu(message: Any) -> dict[str, Any]:
        # ROS marks a measurement the IMU does not have with -1 in the first covariance element.
        turn_rate = None if message.angular_velocity_covariance[0] == -1 else _finite(message.angular_velocity.z)
        reading = None
        if message.linear_acceleration_covariance[0] != -1 and turn_rate is not None:
            a = message.linear_acceleration
            axes = [_finite(axis) for axis in (a.x, a.y, a.z)]
            if None not in axes:
                reading = dict(zip(("accelerationX", "accelerationY", "accelerationZ"), axes), angularVelocityZ=turn_rate)
        return {"turn_rate": turn_rate, "reading": reading}

    @staticmethod
    def _from_battery(message: Any) -> int | None:
        # BatteryState defines 0 to 1 and NaN when unmeasured; some drivers send 0 to 100.
        charge = float(message.percentage)
        if not math.isfinite(charge) or charge < 0:
            return None
        return _percent(charge * 100 if charge <= 1 else charge)

    @staticmethod
    def _from_emergency_stop(message: Any) -> bool:
        return bool(message.data)

    @staticmethod
    def _from_inference_latency_ms(message: Any) -> float | None:
        value = _finite(message.data, 2)
        return value if value is not None and value >= 0 else None

    @staticmethod
    def _from_cpu_percent(message: Any) -> int | None:
        value = _finite(message.data)
        return None if value is None else _percent(value)

    @staticmethod
    def _from_camera_info(message: Any) -> tuple[float, float] | None:
        focal, center = float(message.k[0]), float(message.k[2])
        return (focal, center) if focal > 0 else None

    @staticmethod
    def _from_detections(message: Any) -> list[tuple[str, float, float]]:
        found = []
        for detection in message.detections:
            best = max(detection.results, key=lambda result: result.hypothesis.score, default=None)
            if best is not None and math.isfinite(best.hypothesis.score):
                confidence = round(min(max(float(best.hypothesis.score), 0.0), 1.0), 3)
                found.append((str(best.hypothesis.class_id), confidence, float(detection.bbox.center.position.x)))
        return found

    _from_event_detections = _from_detections

    def _is_due(self, source: str) -> bool:
        now = self._clock()
        if now < self._due.get(source, -math.inf):
            return False
        self._due[source] = now + CAMERA_INTERVAL_SECONDS
        return True

    def _picture(self, source: str, message: Any) -> str | None:
        if not self._is_due(source):
            return None
        from PIL import Image

        try:
            with Image.open(io.BytesIO(bytes(message.data))) as image:
                image.draft("RGB", CAMERA_SIZE)
                picture = image.convert("RGB")
        except (OSError, ValueError, Image.DecompressionBombError) as failure:
            LOG.warning("ignored a camera picture that cannot be read: %s", failure)
            return None
        picture.thumbnail(CAMERA_SIZE)
        small = io.BytesIO()
        picture.save(small, "JPEG", quality=CAMERA_QUALITY)
        return base64.b64encode(small.getvalue()).decode("ascii")

    def _from_events(self, message: Any) -> dict[str, Any] | None:
        width, height = message.width, message.height
        if not width or not height:
            return None
        # The packets are compressed by the camera driver; ROS supplies the matching decoder.
        self.event_decoder.decode(message)
        events = self.event_decoder.get_cd_events()
        if self._event_picture is None or self._event_picture[0] != (width, height):
            self._event_picture = (width, height), EventPicture(width, height)
        self._event_picture[1].add(*(events[field] for field in "xypt"))
        if self._is_due("events"):
            self._event_png = self._event_picture[1].png()
        step = max(1, math.ceil(len(events) / MAX_EVENTS))
        samples = [
            {
                "x": round(int(event["x"]) / width, 3),
                "y": round(int(event["y"]) / height, 3),
                "polarity": 1 if event["p"] else -1,
            }
            for event in events[::step]
        ]
        return {"count": len(events), "samples": samples, "picture": self._event_png}

    @staticmethod
    def _from_snn(message: Any) -> list[dict[str, Any]] | None:
        try:
            return [
                {
                    "layerName": str(layer["layerName"]),
                    "activeNeurons": int(layer["activeNeurons"]),
                    "neuronCount": int(layer["neuronCount"]),
                    "spikesPerSecond": float(layer["spikesPerSecond"]),
                    "meanMembranePotentialMv": float(layer["meanMembranePotentialMv"]),
                }
                for layer in json.loads(message.data)
            ]
        except (ValueError, KeyError, TypeError) as failure:
            LOG.warning("ignored a malformed spiking-layer message: %r", failure)
            return None


def envelope_for(robot_id: str, payload: dict[str, Any]) -> dict[str, Any]:
    return {
        "schemaVersion": 1,
        "messageType": "telemetry.snapshot",
        "robotId": robot_id,
        "sequence": payload["sequence"],
        "timestampUnixMs": payload["timestampMs"],
        "payload": payload,
    }


class TelemetryPublisher:
    """Posts snapshots over one reused connection and reconnects after a failure."""

    def __init__(self, api_url: str, robot_id: str, token: str | None, timeout_seconds: float = 5.0) -> None:
        parsed = urlsplit(api_url.rstrip("/"))
        if parsed.scheme not in {"http", "https"} or not parsed.hostname:
            raise ValueError("NRC API URL must be an absolute http or https URL")
        self._parsed = parsed
        self._timeout = timeout_seconds
        self._robot_id = robot_id
        self._path = f"{parsed.path}/api/v1/robots/{quote(robot_id, safe='')}/telemetry"
        self._headers = {"Content-Type": "application/json"}
        if token:
            self._headers["Authorization"] = f"Bearer {token}"
        self._connection: http.client.HTTPConnection | None = None

    def publish(self, payload: dict[str, Any]) -> None:
        body = json.dumps(envelope_for(self._robot_id, payload), separators=(",", ":"), allow_nan=False).encode()
        try:
            if self._connection is None:
                self._connection = self._connect()
            self._connection.request("POST", self._path, body, self._headers)
            response = self._connection.getresponse()
            details = response.read(1000).decode("utf-8", errors="replace")
        except (OSError, http.client.HTTPException) as failure:
            self.close()
            raise ConnectionError(f"could not reach the NRC server: {failure}") from failure
        if response.status in (401, 403):
            raise PermissionError(f"the NRC server refused access: {details}")
        if not 200 <= response.status < 300:
            raise ConnectionError(f"the NRC server answered HTTP {response.status}: {details}")

    def close(self) -> None:
        if self._connection is not None:
            self._connection.close()
            self._connection = None

    def _connect(self) -> http.client.HTTPConnection:
        host, port = self._parsed.hostname, self._parsed.port
        if self._parsed.scheme == "https":
            return http.client.HTTPSConnection(host, port, timeout=self._timeout, context=ssl.create_default_context())
        return http.client.HTTPConnection(host, port, timeout=self._timeout)


@dataclass(frozen=True)
class Ros2LiveOptions:
    topics: dict[str, str]
    rate_hz: float = 10.0
    scan_yaw_degrees: float = 0.0


def validate_live_options(options: Ros2LiveOptions) -> None:
    if not options.topics or set(options.topics) == {"camera-info"}:
        raise ValueError("choose at least one topic that carries telemetry, such as --odom-topic /odom")
    if not 0.2 <= options.rate_hz <= 30:
        raise ValueError("--rate-hz must be between 0.2 and 30")


def _load_message_types(sources: Iterable[str]) -> dict[str, Any]:
    try:
        from rosidl_runtime_py.utilities import get_message
    except ImportError as failure:
        raise Ros2LiveError(
            "ROS 2 for Python was not found; source the ROS 2 setup file, for example /opt/ros/jazzy/setup.bash"
        ) from failure
    types = {}
    for source in sources:
        name = TOPICS[source][0]
        try:
            types[source] = get_message(name)
        except (ImportError, AttributeError, ValueError) as failure:
            package = name.split("/", 1)[0].replace("_", "-")
            raise Ros2LiveError(f"{name} is not installed; install ros-$ROS_DISTRO-{package}") from failure
    return types


def run_live(options: Ros2LiveOptions, publisher: Any, observe: Callable[[dict[str, Any]], None] = lambda _: None) -> None:
    """Streams to a TelemetryPublisher or NearbyServer until interrupted; `observe` sees every snapshot, also while offline.

    Raises PermissionError when the server refuses the token."""
    validate_live_options(options)
    types = _load_message_types(options.topics)
    import rclpy
    from rclpy.event_handler import SubscriptionEventCallbacks
    from rclpy.executors import ExternalShutdownException, SingleThreadedExecutor
    from rclpy.qos import DurabilityPolicy, QoSProfile, ReliabilityPolicy

    snapshot = TelemetrySnapshot(options.scan_yaw_degrees)
    if "events" in options.topics:
        try:
            from event_camera_py import Decoder
        except ImportError as failure:
            raise Ros2LiveError("event_camera_py is not installed; install ros-$ROS_DISTRO-event-camera-py") from failure
        snapshot.event_decoder = Decoder()
    if (CAMERAS.keys() | {"events"}) & options.topics.keys():
        try:
            import PIL.Image  # noqa: F401
        except ImportError as failure:
            raise Ros2LiveError("Pillow is not installed; install python3-pil to send pictures") from failure
    # Best effort and depth 1 accept every publisher and always deliver the newest reading.
    newest = QoSProfile(depth=1, reliability=ReliabilityPolicy.BEST_EFFORT)
    # Every event packet counts towards the event rate, so they queue instead of replacing each other.
    every_packet = QoSProfile(depth=200, reliability=ReliabilityPolicy.BEST_EFFORT)
    latched = QoSProfile(depth=1, reliability=ReliabilityPolicy.RELIABLE, durability=DurabilityPolicy.TRANSIENT_LOCAL)

    rclpy.init()
    node = rclpy.create_node("nrc_edge_live", enable_rosout=False, start_parameter_services=False)
    for source, topic in options.topics.items():
        def receive(message: Any, source: str = source) -> None:
            snapshot.update(source, message)

        node.create_subscription(types[source], topic, receive, every_packet if source == "events" else newest)
        if source in ("emergency-stop", "camera-info"):
            # These are often published once and latched, which only a matching subscription receives.
            # The first subscription covers other publishers, so a mismatch here is normal and not worth a warning.
            quiet = SubscriptionEventCallbacks(use_default_callbacks=False)
            node.create_subscription(types[source], topic, receive, latched, event_callbacks=quiet)
        LOG.info("listening to %s (%s) for %s", topic, TOPICS[source][0], TOPICS[source][1])

    executor = SingleThreadedExecutor()
    executor.add_node(node)

    def spin() -> None:
        try:
            executor.spin()
        except ExternalShutdownException:
            pass

    spinner = threading.Thread(target=spin, daemon=True)
    spinner.start()
    # The server rejects sequences below the last one it saw, so a restarted bridge must continue upwards.
    sequence = time.time_ns() // 1_000
    failing = waiting = False
    try:
        next_tick = time.monotonic()
        while rclpy.ok() and spinner.is_alive():
            next_tick = max(next_tick + 1 / options.rate_hz, time.monotonic())
            time.sleep(max(0.0, next_tick - time.monotonic()))
            stop_topic = options.topics.get("emergency-stop")
            if stop_topic and node.count_publishers(stop_topic) == 0:
                snapshot.forget("emergency-stop")
            sequence += 1
            payload = snapshot.payload(sequence, time.time_ns() // 1_000_000)
            if payload is None:
                if not waiting:
                    LOG.warning("no topic is delivering messages; sending nothing until one does")
                waiting = True
                continue
            if waiting:
                LOG.info("topics are delivering messages")
                waiting = False
            observe(payload)
            try:
                publisher.publish(payload)
                if failing:
                    LOG.info("connection to the NRC server restored")
                failing = False
            except ConnectionError as failure:
                if not failing:
                    LOG.warning("%s; retrying", failure)
                failing = True
                time.sleep(1.0)
    except KeyboardInterrupt:
        pass
    finally:
        publisher.close()
        executor.shutdown(timeout_sec=2)
        rclpy.try_shutdown()
        spinner.join(timeout=2)
