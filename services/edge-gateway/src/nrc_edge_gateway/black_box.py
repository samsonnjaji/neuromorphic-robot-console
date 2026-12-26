"""Keeps the last seconds of telemetry in memory and saves them by itself when an alert starts.

The files are NRC missions, so the app replays them like any other recording. A file is written the moment the alert
starts, because the robot may not survive what comes next, and completed with the seconds after it.
"""

from __future__ import annotations

import json
import logging
import os
import re
import secrets
import threading
import time
from collections import deque
from pathlib import Path
from typing import Any, Callable

LOG = logging.getLogger("nrc-edge")

SECONDS_BEFORE = 30.0
SECONDS_AFTER = 10.0
MAX_FILES = 20
SUFFIX = ".nrc.jsonl"
RECORDING_ID = re.compile(r"bb-[0-9a-f]{1,16}-[0-9a-f]{4}")

# The app's critical alerts (TelemetryAlerts.kt) plus a very close obstacle.
BATTERY_CRITICAL_PERCENT = 10
LATENCY_CRITICAL_MS = 50
OBSTACLE_METERS = 0.4


def alerts(payload: dict[str, Any]) -> set[str]:
    found = set()
    if payload.get("emergencyStop") is True:
        found.add("Emergency stop")
    battery, latency = payload.get("batteryPercent"), payload.get("inferenceLatencyMs")
    if battery is not None and battery <= BATTERY_CRITICAL_PERCENT:
        found.add("Battery critical")
    if latency is not None and latency >= LATENCY_CRITICAL_MS:
        found.add("Inference very slow")
    if any(point["distanceMeters"] < OBSTACLE_METERS for point in payload.get("lidar") or ()):
        found.add("Obstacle close")
    return found


class _Robot:
    def __init__(self) -> None:
        self.recent: deque[tuple[float, dict[str, Any]]] = deque()
        # When each alert was last seen, so one that flickers is one alert.
        self.seen: dict[str, float] = {}
        self.open: dict[str, Any] | None = None
        self.frames: list[tuple[float, dict[str, Any]]] = []
        self.until = 0.0


class BlackBox:
    def __init__(self, folder: Path, clock: Callable[[], float] = time.monotonic) -> None:
        self.folder = folder.expanduser()
        self.folder.mkdir(parents=True, exist_ok=True)
        self._clock = clock
        self._lock = threading.Lock()
        self._robots: dict[str, _Robot] = {}

    def add(self, robot_id: str, payload: dict[str, Any]) -> None:
        """Never raises: a full disk or an odd value must not stop the live stream."""
        try:
            with self._lock:
                self._add(robot_id, payload)
        except (OSError, TypeError, KeyError, ValueError) as failure:
            LOG.warning("the black box could not save: %s", failure)

    def _add(self, robot_id: str, payload: dict[str, Any]) -> None:
        now = self._clock()
        robot = self._robots.setdefault(robot_id, _Robot())
        robot.recent.append((now, payload))
        while now - robot.recent[0][0] > SECONDS_BEFORE:
            robot.recent.popleft()
        active = alerts(payload)
        started = sorted(alert for alert in active if now - robot.seen.get(alert, float("-inf")) > SECONDS_AFTER)
        robot.seen.update(dict.fromkeys(active, now))
        if robot.open is not None:
            robot.frames.append((now, payload))
            if now >= robot.until:
                self._finish(robot)
        elif started:
            created = time.time_ns() // 1_000_000
            robot.open = {
                "format": "nrc-mission", "version": 1, "id": f"bb-{created:x}-{secrets.token_hex(2)}",
                "name": f"Black box, {started[0].lower()}", "createdAtUnixMs": created, "robotId": robot_id,
                "sourceType": "PLATFORM_STREAM", "source": "Saved by the robot when the alert started",
            }
            robot.frames = list(robot.recent)
            robot.until = now + SECONDS_AFTER
            self._write(robot)
            self._forget_old()
            LOG.info("black box: %s, saving the last %d seconds", started[0].lower(), round(now - robot.frames[0][0]))

    def close(self) -> None:
        with self._lock:
            for robot in self._robots.values():
                if robot.open is not None:
                    self._finish(robot)

    def recordings(self) -> list[dict[str, Any]]:
        """The header of every saved file, newest first."""
        headers = []
        for path in sorted(self.folder.glob("bb-*" + SUFFIX), reverse=True):
            try:
                with path.open(encoding="utf-8") as file:
                    headers.append(json.loads(file.readline()))
            except (OSError, ValueError):
                continue
        return headers

    def read(self, recording_id: str) -> bytes | None:
        if not RECORDING_ID.fullmatch(recording_id):
            return None
        try:
            return (self.folder / (recording_id + SUFFIX)).read_bytes()
        except FileNotFoundError:
            return None

    def _finish(self, robot: _Robot) -> None:
        try:
            self._write(robot)
        finally:
            robot.open, robot.frames = None, []

    def _write(self, robot: _Robot) -> None:
        first = robot.frames[0][0]
        lines = [{"offsetMs": round((at - first) * 1000), "telemetry": payload} for at, payload in robot.frames]
        header = robot.open | {"frameCount": len(lines), "durationMs": lines[-1]["offsetMs"]}
        target = self.folder / (header["id"] + SUFFIX)
        partial = target.with_suffix(".part")
        with partial.open("w", encoding="utf-8") as file:
            for line in (header, *lines):
                file.write(json.dumps(line, separators=(",", ":")) + "\n")
            file.flush()
            os.fsync(file.fileno())
        partial.replace(target)

    def _forget_old(self) -> None:
        for path in sorted(self.folder.glob("bb-*" + SUFFIX), reverse=True)[MAX_FILES:]:
            path.unlink(missing_ok=True)
