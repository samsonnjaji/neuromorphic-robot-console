"""Runs the starters without their hardware: `python -m unittest starters/test_starters.py` from the repository root."""

from __future__ import annotations

import base64
import importlib.util
import io
import json
import math
import os
import subprocess
import sys
import time
import types
import unittest
import urllib.request
from pathlib import Path

import numpy
from PIL import Image

STARTERS = Path(__file__).parent


class CarlaTests(unittest.TestCase):
    """Only the conversions. The connection to CARLA needs a computer with a strong graphics card."""

    def setUp(self) -> None:
        try:
            import carla  # noqa: F401
        except ImportError:
            sys.modules["carla"] = types.ModuleType("carla")
        spec = importlib.util.spec_from_file_location("nrc_carla", STARTERS / "carla/nrc_carla.py")
        self.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.module)
        self.readings = self.module.Readings()

    def test_carla_knows_every_weather_setting(self) -> None:
        weather = getattr(sys.modules["carla"], "WeatherParameters", None)
        if weather is None:
            self.skipTest("carla is not installed")
        for condition, settings in self.module.WEATHER.items():
            for name in settings:
                self.assertTrue(hasattr(weather(), name), f"{condition}: {name}")

    def test_the_picture_keeps_its_colours_and_is_sent_once(self) -> None:
        pixels = numpy.zeros((270, 480, 4), dtype=numpy.uint8)
        pixels[:, :, 2] = 255  # red, in CARLA's order
        self.readings.camera(types.SimpleNamespace(raw_data=pixels.tobytes(), height=270, width=480))
        with Image.open(io.BytesIO(base64.b64decode(self.readings.take()["cameraJpeg"]))) as image:
            red, green, blue = image.getpixel((200, 100))
        self.assertTrue(red > 240 and green < 15 and blue < 15, (red, green, blue))
        self.assertNotIn("cameraJpeg", self.readings.take())

    def test_left_is_left_and_the_road_is_no_obstacle(self) -> None:
        points = numpy.array([[0, 5, 0, 1], [3, 0, 0, 1], [1, 0, -2, 1]], dtype=numpy.float32)
        self.readings.lidar(types.SimpleNamespace(raw_data=points.tobytes()))
        found = sorted((round(p["angleRadians"], 2), p["distanceMeters"]) for p in self.readings.take()["lidar"])
        self.assertEqual([(-round(math.pi / 2, 2), 5.0), (0.0, 3.0)], [(a + 0.0, d) for a, d in found])
        self.readings.lidar(types.SimpleNamespace(raw_data=points.tobytes()))
        cloud = numpy.frombuffer(base64.b64decode(self.readings.take()["lidarCloud"]), "<i2").reshape(-1, 3)
        self.assertEqual([[0, -500, 0], [300, 0, 0], [100, 0, -200]], cloud.tolist(), "the road belongs to the scan")
        seen = [types.SimpleNamespace(azimuth=0.3, altitude=altitude, depth=20.0, velocity=-4.0) for altitude in (0.0, -0.2)]
        self.readings.radar(seen)
        self.assertNotIn("radar", self.readings.take())
        self.readings.radar(seen)
        self.assertEqual([{"angleRadians": -0.3, "distanceMeters": 20.0, "speedMps": -4.0}], self.readings.take()["radar"])

    def test_the_lidar_ignores_its_own_car(self) -> None:
        self.readings.car_size = (2.0, 1.0)
        self.readings.lidar(types.SimpleNamespace(raw_data=numpy.array([(-1.0, 0.5, -0.5, 1), (-6.0, 0, 0, 1)], dtype=numpy.float32).tobytes()))
        self.assertEqual([6.0], [p["distanceMeters"] for p in self.readings.take()["lidar"]])

    def test_events_are_scaled(self) -> None:
        packet = numpy.array([(240, 135, 1, True)] * 1000, dtype=[("x", "u2"), ("y", "u2"), ("t", "i8"), ("pol", "?")])
        for seconds in (5.0, 5.5):
            self.readings.events(types.SimpleNamespace(raw_data=packet.tobytes(), width=480, height=270, timestamp=seconds))
        values = self.readings.take()
        with Image.open(io.BytesIO(base64.b64decode(values["eventPicture"]))) as picture:
            self.assertEqual([(1, (255, 255, 255)), (480 * 270 - 1, (30, 37, 52))], sorted(picture.convert("RGB").getcolors()))
        self.assertEqual((2_000, 200, {"x": 0.5, "y": 0.5, "polarity": 1}), (values["eventRateHz"], len(values["events"]), values["events"][0]))


@unittest.skipUnless(hasattr(os, "getloadavg"), "a Raspberry Pi runs Linux")
class RaspberryPiTests(unittest.TestCase):
    def test_it_appears_without_a_camera(self) -> None:
        hub = subprocess.Popen([sys.executable, "-m", "nrc_edge_gateway", "nearby"], stdout=subprocess.PIPE, text=True)
        self.addCleanup(hub.wait)
        self.addCleanup(hub.terminate)
        code = hub.stdout.readline().split()[-1]
        self.addCleanup(hub.stdout.close)
        robot = subprocess.Popen([sys.executable, str(STARTERS / "raspberry-pi/nrc_pi.py")], stdout=subprocess.DEVNULL)
        self.addCleanup(robot.wait)
        self.addCleanup(robot.terminate)
        request = urllib.request.Request("http://127.0.0.1:8791/api/v1/robots", headers={"Authorization": f"Bearer {code}"})
        for _ in range(40):
            time.sleep(0.25)
            with urllib.request.urlopen(request, timeout=5) as answer:
                if robots := json.load(answer):
                    return self.assertGreater(robots[0]["lastSequence"], 1_700_000_000_000_000)
        self.fail("the Raspberry Pi starter sent nothing")


if __name__ == "__main__":
    unittest.main()
