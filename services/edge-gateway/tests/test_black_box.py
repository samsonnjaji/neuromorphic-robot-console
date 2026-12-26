from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from nrc_edge_gateway import black_box
from nrc_edge_gateway.black_box import BlackBox


class BlackBoxTests(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.now = 1000.0
        self.box = BlackBox(self.folder, clock=lambda: self.now)

    def run_for(self, seconds: int, **values: object) -> None:
        for _ in range(seconds):
            self.now += 1
            self.box.add("rover-01", {"sequence": int(self.now), "timestampMs": int(self.now * 1000), **values})

    def lines(self) -> list[dict]:
        (header,) = self.box.recordings()
        return [json.loads(line) for line in self.box.read(header["id"]).splitlines()]

    def test_an_alert_saves_the_seconds_before_and_after_it(self) -> None:
        self.run_for(100, batteryPercent=80)
        self.assertEqual([], self.box.recordings())
        self.run_for(1, emergencyStop=True)
        header, *frames = self.lines()
        self.assertEqual("Black box, emergency stop", header["name"])
        self.assertEqual((31, 30_000), (len(frames), frames[-1]["offsetMs"]), "saved at once, in case the robot dies")
        self.run_for(30, emergencyStop=True)
        header, *frames = self.lines()
        self.assertEqual((41, 40_000, 41), (len(frames), header["durationMs"], header["frameCount"]))

    def test_a_lasting_or_flickering_alert_is_saved_once(self) -> None:
        for _ in range(20):
            self.run_for(2, lidar=[{"angleRadians": 0, "distanceMeters": 0.2}])
            self.run_for(2, lidar=[{"angleRadians": 0, "distanceMeters": 2.0}])
        self.assertEqual(1, len(self.box.recordings()))
        self.run_for(12)
        self.run_for(1, batteryPercent=9)
        self.assertEqual(2, len(self.box.recordings()))

    def test_a_shutdown_keeps_what_came_after_the_alert(self) -> None:
        self.run_for(1, emergencyStop=True)
        self.run_for(3)
        self.box.close()
        self.assertEqual(4, self.lines()[0]["frameCount"])

    def test_old_files_go_first_and_names_from_the_network_are_checked(self) -> None:
        for number in range(black_box.MAX_FILES + 5):
            (self.folder / f"bb-{number:011x}-aaaa.nrc.jsonl").write_text("{}\n", encoding="utf-8")
        (self.folder / "mine.txt").write_text("keep", encoding="utf-8")
        self.run_for(1, emergencyStop=True)
        names = sorted(path.name for path in self.folder.iterdir())
        self.assertEqual(black_box.MAX_FILES + 1, len(names))
        self.assertIn("mine.txt", names)
        self.assertNotIn("bb-00000000000-aaaa.nrc.jsonl", names)
        self.assertIsNone(self.box.read("../mine"))

    def test_a_failing_disk_never_stops_the_stream(self) -> None:
        self.box.folder = self.folder / "missing"
        with self.assertLogs("nrc-edge", "WARNING"):
            self.run_for(1, emergencyStop=True)


if __name__ == "__main__":
    unittest.main()
