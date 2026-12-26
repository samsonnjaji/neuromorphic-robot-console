"""Shows a car in the CARLA simulator in the NRC app, in the weather you choose: camera, event camera, LiDAR and radar.

Start CARLA and `nrc-edge nearby` first, then for example:  python nrc_carla.py --condition FOG
The readings come from a simulator. Say so in every report you make from them.
"""

from __future__ import annotations

import argparse
import base64
import io
import math
import threading
import time
from pathlib import Path

import carla
import numpy
from PIL import Image

from nrc_edge_gateway.pictures import EventPicture, point_cloud
from nrc_edge_gateway.ros2_live import MAX_EVENTS, MAX_LIDAR_POINTS, MAX_RADAR_POINTS, TelemetryPublisher

# No dust: CARLA 0.9.16 accepts dust_storm, but its city looked the same as in clear weather. It has no snow.
WEATHER = {
    "CLEAR": dict(sun_altitude_angle=60, cloudiness=10),
    "HEAVY_RAIN": dict(sun_altitude_angle=40, cloudiness=100, precipitation=100, precipitation_deposits=90, wetness=100, wind_intensity=60),
    "FOG": dict(sun_altitude_angle=40, cloudiness=80, fog_density=75, fog_distance=5),
    "LOW_LIGHT": dict(sun_altitude_angle=-15, cloudiness=20),
}
SIZE = (480, 270)
HEIGHT = 2.0  # of the sensors above the road, in metres
FRONT = 1.5  # of the sensors before the middle of the car, in metres
ROAD = 0.4 - HEIGHT


class Readings:
    """The newest reading of every sensor. CARLA calls from its own threads."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._values: dict = {}
        self._events_at: float | None = None
        self._event_picture: EventPicture | None = None
        self._radar_started = False
        self.car_size = (0.0, 0.0)  # Half its length and half its width.

    def set(self, **values) -> None:
        with self._lock:
            self._values |= values

    def take(self) -> dict:
        with self._lock:
            values = dict(self._values)
            for picture in ("cameraJpeg", "eventPicture", "lidarCloud"):
                self._values.pop(picture, None)  # Each picture is sent once.
        return values

    def camera(self, image) -> None:
        pixels = numpy.frombuffer(image.raw_data, dtype=numpy.uint8).reshape(image.height, image.width, 4)
        file = io.BytesIO()
        Image.fromarray(pixels[:, :, 2::-1]).save(file, "JPEG", quality=60)  # CARLA sends blue, green, red, alpha.
        self.set(cameraJpeg=base64.b64encode(file.getvalue()).decode("ascii"))

    def events(self, packet) -> None:
        events = numpy.frombuffer(packet.raw_data, dtype=[("x", "u2"), ("y", "u2"), ("t", "i8"), ("pol", "?")])
        some = events[:: max(1, math.ceil(len(events) / MAX_EVENTS))]
        self._event_picture = self._event_picture or EventPicture(packet.width, packet.height)
        self._event_picture.add(events["x"], events["y"], events["pol"], events["t"] // 1000)  # CARLA counts nanoseconds.
        # A slow computer simulates longer steps, so the time between two packets is measured.
        seconds = packet.timestamp - self._events_at if self._events_at is not None else 0
        self._events_at = packet.timestamp
        self.set(
            **({"eventRateHz": round(len(events) / seconds)} if seconds > 0 else {}),
            eventPicture=self._event_picture.png(),
            events=[{"x": round(int(e["x"]) / packet.width, 3), "y": round(int(e["y"]) / packet.height, 3), "polarity": 1 if e["pol"] else -1} for e in some],
        )

    def lidar(self, scan) -> None:
        points = numpy.frombuffer(scan.raw_data, dtype=numpy.float32).reshape(-1, 4)
        own = (abs(points[:, 0] + FRONT) < self.car_size[0] + 0.2) & (abs(points[:, 1]) < self.car_size[1] + 0.2)
        points = points[~own]  # The LiDAR also sees the roof it stands on.
        cloud = point_cloud(points[:, :3] * (1, -1, 1))
        points = points[points[:, 2] > ROAD]  # The road itself is not an obstacle.
        # CARLA's y points right, NRC's angles grow to the left.
        angles, distances = numpy.arctan2(-points[:, 1], points[:, 0]), numpy.hypot(points[:, 0], points[:, 1])
        sectors = ((angles + math.pi) / (2 * math.pi) * MAX_LIDAR_POINTS).astype(int).clip(0, MAX_LIDAR_POINTS - 1)
        nearest = {}
        for sector, angle, distance in zip(sectors, angles, distances):
            if sector not in nearest or distance < nearest[sector][1]:
                nearest[sector] = (float(angle), float(distance))
        self.set(lidarCloud=cloud, lidar=[{"angleRadians": round(a, 4), "distanceMeters": round(d, 3)} for a, d in nearest.values()])

    def radar(self, scan) -> None:
        # CARLA takes speeds from the last position, which the first scan does not have yet.
        started, self._radar_started = self._radar_started, True
        if not started:
            return
        above = (point for point in scan if point.depth * math.sin(point.altitude) > ROAD)
        found = sorted(above, key=lambda point: point.depth)[:MAX_RADAR_POINTS]
        self.set(radar=[{"angleRadians": round(-p.azimuth, 4), "distanceMeters": round(p.depth, 2), "speedMps": round(p.velocity, 2)} for p in found])


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--condition", choices=WEATHER, default="CLEAR")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=2000)
    parser.add_argument("--robot-id", default="carla-car")
    arguments = parser.parse_args()

    code = Path("~/.nrc-edge-code").expanduser().read_text(encoding="ascii").strip()
    nrc = TelemetryPublisher("http://127.0.0.1:8791", arguments.robot_id, code)
    client = carla.Client(arguments.host, arguments.port)
    client.set_timeout(20)
    world = client.get_world()
    client.set_timeout(120)  # A slow computer needs this long for the weather and the first car.
    weather = carla.WeatherParameters()
    for name, value in WEATHER[arguments.condition].items():
        setattr(weather, name, float(value))
    world.set_weather(weather)

    readings, actors = Readings(), []
    library = world.get_blueprint_library()
    front = carla.Transform(carla.Location(x=FRONT, z=HEIGHT))
    size = {"image_size_x": SIZE[0], "image_size_y": SIZE[1]}
    try:
        car = None
        for place in world.get_map().get_spawn_points():
            car = world.try_spawn_actor(library.filter("vehicle.*")[0], place)
            if car is not None:
                break
        if car is None:
            raise SystemExit("There is no free place for a car on this map.")
        actors.append(car)
        half = car.bounding_box.extent
        readings.car_size = (half.x, half.y)
        car.set_autopilot(True)
        for kind, settings, listener in (
            ("sensor.camera.rgb", size | {"sensor_tick": 0.5}, readings.camera),
            ("sensor.camera.dvs", size | {"sensor_tick": 0.1}, readings.events),
            ("sensor.lidar.ray_cast", {"sensor_tick": 0.1, "rotation_frequency": 10, "range": 50}, readings.lidar),
            ("sensor.other.radar", {"sensor_tick": 0.1, "range": 100}, readings.radar),
        ):
            blueprint = library.find(kind)
            for name, value in settings.items():
                blueprint.set_attribute(name, str(value))
            sensor = world.spawn_actor(blueprint, front, attach_to=car)
            actors.append(sensor)
            sensor.listen(listener)
        print(f"Driving in {arguments.condition}. Record in the NRC app and label the mission with the same condition. Ctrl+C stops.", flush=True)
        if world.wait_for_tick(120).delta_seconds > 0.1:
            print("CARLA is too slow on this computer: under 10 steps per second. The car drives slower than it should, and radar speeds are too low.", flush=True)
        # The number must keep rising, also after a restart, so it starts from the clock.
        sequence = time.time_ns() // 1000
        while True:
            sequence += 1
            place, speed = car.get_transform(), car.get_velocity()
            nrc.publish(
                {
                    "sequence": sequence, "timestampMs": time.time_ns() // 1_000_000,
                    "xMeters": round(place.location.x, 2), "yMeters": round(-place.location.y, 2),
                    "headingRadians": round(-math.radians(place.rotation.yaw), 4),
                    "linearVelocityMps": round(math.hypot(speed.x, speed.y), 2), **readings.take(),
                }
            )
            time.sleep(0.1)
    except KeyboardInterrupt:
        pass
    finally:
        if actors:
            actors[0].set_autopilot(False)  # It would steer a car that is gone, and CARLA would crash.
        for actor in reversed(actors):
            if hasattr(actor, "stop"):
                actor.stop()
            actor.destroy()
        nrc.close()


if __name__ == "__main__":
    main()
