"""Shows a Raspberry Pi robot in the NRC app: its camera picture and processor load. No ROS 2 and no server needed.

Start `nrc-edge nearby` first, then this file. Add your own sensors in read_sensors().
"""

import base64
import io
import os
import socket
import time
from pathlib import Path

from nrc_edge_gateway.ros2_live import TelemetryPublisher

ROBOT_ID = socket.gethostname()
SECONDS_BETWEEN_SNAPSHOTS = 0.5


def read_sensors() -> dict:
    """Add what your robot measures. Leave out what it does not measure; never send a made-up number."""
    return {
        "cpuLoadPercent": min(100, round(os.getloadavg()[0] / os.cpu_count() * 100)),
        # "batteryPercent": 80,
        # "linearVelocityMps": 0.2,
        # "lidar": [{"angleRadians": 0.0, "distanceMeters": 1.25}],  # an ultrasonic sensor that looks ahead
    }


def open_camera():
    try:
        from picamera2 import Picamera2

        camera = Picamera2()
        camera.configure(camera.create_still_configuration(main={"size": (480, 360)}))
        camera.start()
        return camera
    except (ImportError, IndexError, RuntimeError) as problem:
        print(f"No camera picture: {problem}")
        return None


def take_picture(camera) -> str:
    file = io.BytesIO()
    camera.capture_file(file, format="jpeg")
    return base64.b64encode(file.getvalue()).decode("ascii")


def main() -> None:
    code = Path("~/.nrc-edge-code").expanduser().read_text(encoding="ascii").strip()
    nrc = TelemetryPublisher("http://127.0.0.1:8791", ROBOT_ID, code)
    camera = open_camera()
    print(f"Sending as {ROBOT_ID}. Find it in the NRC app with Find robots on this Wi-Fi.", flush=True)
    # The number must keep rising, also after a restart, so it starts from the clock.
    sequence = time.time_ns() // 1000
    while True:
        sequence += 1
        snapshot = {"sequence": sequence, "timestampMs": time.time_ns() // 1_000_000, **read_sensors()}
        if camera:
            snapshot["cameraJpeg"] = take_picture(camera)
        try:
            nrc.publish(snapshot)
        except ConnectionError as problem:
            print(f"{problem}. Is `nrc-edge nearby` running?", flush=True)
        time.sleep(SECONDS_BETWEEN_SNAPSHOTS)


if __name__ == "__main__":
    main()
