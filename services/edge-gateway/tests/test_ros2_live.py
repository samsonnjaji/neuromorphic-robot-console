from __future__ import annotations

import base64
import io
import json
import math
import struct
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from types import SimpleNamespace as Msg

from PIL import Image

from nrc_edge_gateway.cli import build_parser, main
from nrc_edge_gateway.ros2_live import (
    BATTERY_STALE_AFTER_SECONDS,
    MAX_LIDAR_POINTS,
    TelemetryPublisher,
    TelemetrySnapshot,
)


class Clock:
    now = 100.0

    def __call__(self) -> float:
        return self.now


def scan(ranges: list[float]) -> Msg:
    return Msg(ranges=ranges, range_min=0.1, range_max=10.0, angle_min=0.0, angle_increment=0.01)


def detection(score: float, x: float) -> Msg:
    weak = Msg(hypothesis=Msg(class_id="other", score=0.1))
    best = Msg(hypothesis=Msg(class_id="cone", score=score))
    return Msg(results=[weak, best], bbox=Msg(center=Msg(position=Msg(x=x))))


class SnapshotTests(unittest.TestCase):
    def setUp(self) -> None:
        self.clock = Clock()
        self.snapshot = TelemetrySnapshot(clock=self.clock)

    def payload(self) -> dict:
        return self.snapshot.payload(7, 1_000) or {}

    def test_only_delivered_values_are_reported(self) -> None:
        self.assertIsNone(self.snapshot.payload(1, 1))
        self.snapshot.update("battery", Msg(percentage=0.5))
        self.assertEqual({"sequence": 7, "timestampMs": 1_000, "batteryPercent": 50}, self.payload())

    def test_a_silent_topic_disappears_instead_of_repeating(self) -> None:
        self.snapshot.update("scan", scan([1.0]))
        self.snapshot.update("battery", Msg(percentage=0.5))
        self.snapshot.update("emergency-stop", Msg(data=True))
        self.clock.now += 3
        self.assertNotIn("lidar", self.payload())
        self.assertEqual(50, self.payload()["batteryPercent"])
        self.clock.now += BATTERY_STALE_AFTER_SECONDS
        self.assertNotIn("batteryPercent", self.payload())
        self.assertTrue(self.payload()["emergencyStop"])
        self.snapshot.forget("emergency-stop")
        self.assertIsNone(self.snapshot.payload(1, 1))

    def test_thinning_a_scan_keeps_the_nearest_obstacle(self) -> None:
        ranges = [5.0] * 1000
        ranges[503] = 0.4
        ranges[10] = math.inf
        ranges[11] = 0.01
        self.snapshot.update("scan", scan(ranges))
        points = self.payload()["lidar"]
        self.assertLessEqual(len(points), MAX_LIDAR_POINTS)
        nearest = min(points, key=lambda point: point["distanceMeters"])
        self.assertEqual({"angleRadians": 5.03, "distanceMeters": 0.4}, nearest)

    def test_a_radar_point_cloud_is_read(self) -> None:
        fields = [Msg(name=name, offset=offset, datatype=7) for name, offset in (("x", 0), ("y", 4), ("z", 8), ("velocity", 12), ("intensity", 16))]
        rows = [(3.0, 4.0, 0.0, -1.5, 5.0), (10.0, 0.0, 0.0, float("nan"), 9.0), (float("nan"), 0.0, 0.0, 0.0, 99.0)]
        data = b"".join(struct.pack("<5f", *row) for row in rows)
        cloud = Msg(fields=fields, data=data, height=1, width=3, point_step=20, row_step=60, is_bigendian=False)
        self.snapshot.update("radar-cloud", cloud)
        self.assertEqual(
            [{"angleRadians": 0.0, "distanceMeters": 10.0}, {"angleRadians": 0.9273, "distanceMeters": 5.0, "speedMps": -1.5}], self.payload()["radar"]
        )
        with self.assertLogs("nrc-edge", "WARNING"):
            self.snapshot.update("radar-cloud", Msg(fields=[], data=b"", height=0, width=0, point_step=20, row_step=0, is_bigendian=False))

    def test_radar_keeps_the_strongest_returns(self) -> None:
        returns = [Msg(range=5.0, azimuth=0.1, doppler_velocity=0.0, amplitude=1.0)] * 300
        returns[250] = Msg(range=12.3456, azimuth=-0.5, doppler_velocity=-3.111, amplitude=9.0)
        returns[251] = Msg(range=math.nan, azimuth=0.0, doppler_velocity=0.0, amplitude=8.0)
        returns[252] = Msg(range=7.0, azimuth=0.0, doppler_velocity=math.nan, amplitude=7.0)
        self.snapshot.update("radar", Msg(returns=returns))
        points = self.payload()["radar"]
        self.assertEqual(199, len(points))
        self.assertEqual({"angleRadians": -0.5, "distanceMeters": 12.346, "speedMps": -3.11}, points[0])
        self.assertEqual({"angleRadians": 0.0, "distanceMeters": 7.0}, points[1])

    def test_odometry_heading_and_unmeasured_battery(self) -> None:
        quarter_turn = Msg(x=0.0, y=0.0, z=math.sin(math.pi / 4), w=math.cos(math.pi / 4))
        self.snapshot.update(
            "odom",
            Msg(
                pose=Msg(pose=Msg(position=Msg(x=1.0, y=math.nan), orientation=quarter_turn)),
                twist=Msg(twist=Msg(linear=Msg(x=-0.2), angular=Msg(z=0.1))),
            ),
        )
        self.snapshot.update("battery", Msg(percentage=math.nan))
        payload = self.payload()
        self.assertAlmostEqual(math.pi / 2, payload["headingRadians"], places=3)
        self.assertEqual(-0.2, payload["linearVelocityMps"])
        self.assertNotIn("yMeters", payload)
        self.assertNotIn("batteryPercent", payload)

    def test_imu_marks_missing_measurements(self) -> None:
        vector = Msg(x=0.1, y=0.2, z=9.8)
        self.snapshot.update(
            "imu",
            Msg(
                angular_velocity=vector,
                angular_velocity_covariance=[0.0] * 9,
                linear_acceleration=vector,
                linear_acceleration_covariance=[-1.0] + [0.0] * 8,
            ),
        )
        self.assertEqual(9.8, self.payload()["angularVelocityRadS"])
        self.assertNotIn("imu", self.payload())

    def test_detections_get_a_direction_only_with_camera_geometry(self) -> None:
        self.snapshot.update("detections", Msg(detections=[detection(0.9, 420.0)]))
        self.assertEqual([{"label": "cone", "confidence": 0.9}], self.payload()["detections"])
        self.snapshot.update("camera-info", Msg(k=[100.0, 0, 320.0, 0, 100.0, 240.0, 0, 0, 1]))
        self.assertEqual(45.0, self.payload()["detections"][0]["bearingDegrees"])
        self.snapshot.update("detections", Msg(detections=[]))
        self.assertEqual([], self.payload()["detections"])

    def test_events_are_thinned_but_counted_in_full(self) -> None:
        try:
            import numpy
        except ImportError:
            self.skipTest("numpy is not installed")
        events = numpy.zeros(1000, dtype=[("x", "u2"), ("y", "u2"), ("p", "i1"), ("t", "i4")])
        events["x"], events["y"], events["p"], events["t"] = 320, 120, numpy.arange(1000) % 2 == 0, numpy.arange(1000)
        self.snapshot.event_decoder = Msg(decode=lambda _: None, get_cd_events=lambda: events)
        packet = Msg(width=640, height=480, events=b"encoded")
        self.snapshot.update("events", packet)
        self.clock.now += 0.5
        self.snapshot.update("events", packet)
        payload = self.payload()
        self.assertEqual(2000, payload["eventRateHz"])
        self.assertLessEqual(len(payload["events"]), 200)
        self.assertEqual({"x": 0.5, "y": 0.25, "polarity": 1}, payload["events"][0])
        self.assertIn("eventPicture", payload)
        self.assertNotIn("eventPicture", self.payload(), "a picture is sent once")

    def test_a_3d_lidar_keeps_height_and_follows_its_mounting(self) -> None:
        try:
            import numpy
        except ImportError:
            self.skipTest("numpy is not installed")
        self.snapshot = TelemetrySnapshot(scan_yaw_degrees=90, clock=self.clock)
        fields = [Msg(name=name, offset=offset, datatype=7) for name, offset in (("x", 0), ("y", 4), ("z", 8))]
        rows = [(3.0, 0.0, -1.5), (float("nan"), 1.0, 1.0), (0.0, 0.0, 0.0), (0.0, 2.0, 0.25)]
        data = b"".join(struct.pack("<4f", *row, 9.0) for row in rows)
        self.snapshot.update("lidar-cloud", Msg(fields=fields, data=data, height=2, width=2, point_step=16, row_step=32, is_bigendian=False))
        cloud = numpy.frombuffer(base64.b64decode(self.payload()["lidarCloud"]), "<i2").reshape(-1, 3)
        self.assertEqual([[0, 300, -150], [-200, 0, 25]], cloud.tolist())
        self.assertNotIn("lidarCloud", self.payload(), "a scan is sent once")

    def test_each_camera_picture_is_small_and_sent_once(self) -> None:
        def picture(colour: str) -> Msg:
            file = io.BytesIO()
            Image.new("RGB", (1920, 1080), colour).save(file, "JPEG")
            return Msg(data=file.getvalue())

        self.snapshot.update("camera", picture("red"))
        first = self.payload()["cameraJpeg"]
        with Image.open(io.BytesIO(base64.b64decode(first))) as sent:
            self.assertEqual((480, 270), sent.size)
        self.assertNotIn("cameraJpeg", self.payload(), "a picture is not repeated")
        self.clock.now += 0.1
        self.snapshot.update("camera", picture("blue"))
        self.assertNotIn("cameraJpeg", self.payload(), "pictures come at most twice a second")
        self.clock.now += 0.5
        with self.assertLogs("nrc-edge", "WARNING"):
            self.snapshot.update("camera", Msg(data=b"not a picture"))
        self.clock.now += 0.5
        self.snapshot.update("camera", picture("blue"))
        self.assertNotEqual(first, self.payload()["cameraJpeg"])

    def test_more_cameras_are_named_and_each_picture_is_sent_once(self) -> None:
        file = io.BytesIO()
        Image.new("RGB", (640, 480)).save(file, "JPEG")
        for source in ("camera", "camera-left", "camera-rear"):
            self.snapshot.update(source, Msg(data=file.getvalue()))
        payload = self.payload()
        self.assertIn("cameraJpeg", payload)
        self.assertEqual(["Left", "Rear"], [camera["name"] for camera in payload["otherCameras"]])
        self.assertNotIn("otherCameras", self.payload())
        self.clock.now += 0.6
        self.snapshot.update("camera-left", Msg(data=file.getvalue()))
        self.assertEqual(["Left"], [camera["name"] for camera in self.payload()["otherCameras"]])

    def test_the_event_camera_detector_is_reported_separately(self) -> None:
        self.snapshot.update("camera-info", Msg(k=[100.0, 0, 320.0, 0, 100.0, 240.0, 0, 0, 1]))
        self.snapshot.update("event-detections", Msg(detections=[detection(0.8, 420.0)]))
        self.assertEqual([{"label": "cone", "confidence": 0.8}], self.payload()["eventDetections"])
        self.assertNotIn("detections", self.payload())

    def test_malformed_spiking_layers_are_ignored(self) -> None:
        with self.assertLogs("nrc-edge", "WARNING"):
            self.snapshot.update("snn", Msg(data='[{"layerName": "a"}]'))
        self.assertIsNone(self.snapshot.payload(1, 1))


class PublisherTests(unittest.TestCase):
    def test_reuses_one_connection_and_reports_a_refused_token(self) -> None:
        received: list[tuple[str, str | None, dict, int]] = []

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_POST(self) -> None:
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                token = self.headers["Authorization"]
                received.append((self.path, token, body, self.client_address[1]))
                self.send_response(202 if token == "Bearer good" else 401)
                self.send_header("Content-Length", "2")
                self.end_headers()
                self.wfile.write(b"{}")

            def log_message(self, *_: object) -> None:
                pass

        server = HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        url = f"http://127.0.0.1:{server.server_port}"
        try:
            good = TelemetryPublisher(url, "rover 1", "good")
            for sequence in (1, 2):
                good.publish({"sequence": sequence, "timestampMs": 5})
            good.close()
            bad = TelemetryPublisher(url, "rover 1", "bad")
            with self.assertRaises(PermissionError):
                bad.publish({"sequence": 1, "timestampMs": 5})
            bad.close()
        finally:
            server.shutdown()
            server.server_close()
        path, _, body, port = received[0]
        self.assertEqual("/api/v1/robots/rover%201/telemetry", path)
        self.assertEqual((1, 5), (body["sequence"], body["timestampUnixMs"]))
        self.assertEqual(port, received[1][3], "both snapshots must use one connection")
        with self.assertRaises(ConnectionError):
            TelemetryPublisher(url, "rover 1", None, timeout_seconds=1).publish({"sequence": 1, "timestampMs": 5})


class CommandTests(unittest.TestCase):
    def test_live_needs_a_telemetry_topic(self) -> None:
        arguments = build_parser().parse_args(["live", "--robot-id", "r", "--emergency-stop-topic", "/stop"])
        self.assertEqual("/stop", arguments.emergency_stop_topic)
        self.assertEqual(2, main(["live", "--robot-id", "r", "--camera-info-topic", "/camera_info"]))


if __name__ == "__main__":
    unittest.main()
