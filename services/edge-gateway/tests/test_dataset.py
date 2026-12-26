from __future__ import annotations

import base64
import io
import json
import tempfile
import unittest
from pathlib import Path

from PIL import Image

from nrc_edge_gateway.cli import main
from nrc_edge_gateway.dataset import mistakes

CAR = ("car", 1.0, (0.0, 0.0, 100.0, 100.0))


class DatasetTests(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.pictures = self.root / "fog_sequence"
        self.pictures.mkdir()
        for number in range(3):
            Image.new("RGB", (1920, 1080), (number * 80, 90, 90)).save(self.pictures / f"{number:06}.png")
        self.output = self.root / "mission.nrc.jsonl"

    def run_command(self, *extra: str) -> int:
        return main(["dataset", str(self.pictures), "--condition", "FOG", "--output", str(self.output), *extra])

    def write(self, name: str, content: object) -> str:
        path = self.root / name
        path.write_text(content if isinstance(content, str) else json.dumps(content), encoding="utf-8")
        return str(path)

    def mission(self) -> tuple[dict, list[dict]]:
        header, *frames = map(json.loads, self.output.read_text(encoding="utf-8").splitlines())
        return header, frames

    def test_matching_counts_each_object_once_and_needs_the_right_class(self) -> None:
        self.assertEqual((0, 0), mistakes([("car", 0.9, (10, 0, 100, 100))], [CAR]))
        self.assertEqual((0, 1), mistakes([("car", 0.9, (0, 0, 100, 100)), ("car", 0.8, (5, 0, 100, 100))], [CAR]))
        self.assertEqual((1, 1), mistakes([("bus", 0.9, (0, 0, 100, 100))], [CAR]))
        self.assertEqual((1, 1), mistakes([("car", 0.9, (60, 0, 100, 100))], [CAR]))
        self.assertEqual((1, 0), mistakes([], [CAR]))

    def test_pictures_alone_make_a_mission_that_claims_no_check(self) -> None:
        self.assertEqual(0, self.run_command("--pictures-per-second", "2"))
        header, frames = self.mission()
        self.assertEqual(("FOG", 3, 1000), (header["condition"], header["frameCount"], header["durationMs"]))
        self.assertNotIn("marks", header)
        self.assertNotIn("detections", frames[0]["telemetry"])
        self.assertEqual(2, self.run_command(), "an existing file is never overwritten")

    def test_a_model_is_counted_against_coco_labels(self) -> None:
        labels = self.write("labels.json", {
            "images": [{"id": 7, "file_name": "fog/000000.png"}, {"id": 8, "file_name": "fog/000001.png"}, {"id": 9, "file_name": "fog/000002.png"}],
            "categories": [{"id": 3, "name": "car"}],
            "annotations": [{"image_id": 7, "category_id": 3, "bbox": [0, 0, 100, 100]}, {"image_id": 8, "category_id": 3, "bbox": [0, 0, 100, 100]}],
        })  # fmt: skip
        results = self.write("results.json", [
            {"image_id": 7, "category_id": 3, "score": 0.9, "bbox": [0, 0, 100, 100]},
            {"image_id": 7, "category_id": 3, "score": 0.2, "bbox": [500, 0, 100, 100]},
            {"image_id": 8, "category_id": 3, "score": 0.8, "bbox": [500, 0, 100, 100]},
        ])  # fmt: skip
        self.assertEqual(0, self.run_command("--detections", results, "--labels", labels, "--model", "yolo 1"))
        header, frames = self.mission()
        self.assertEqual([{"offsetMs": 100, "kind": "MISSED"}, {"offsetMs": 100, "kind": "FALSE_ALARM"}], header["marks"])
        self.assertEqual(("yolo 1", True), (header["model"], header["checkedWithLabels"]))
        self.assertEqual([1, 1, 0], [len(frame["telemetry"]["detections"]) for frame in frames])

    def test_dsec_labels_and_events_are_matched_by_time(self) -> None:
        try:
            import h5py
            import hdf5plugin  # noqa: F401
            import numpy
        except ImportError:
            self.skipTest("h5py, hdf5plugin and numpy are not installed")
        start = 49_599_300_523
        times = self.write("timestamps.txt", "\n".join(str(start + number * 50_000) for number in range(3)))
        fields = [("t", "<u8"), ("x", "<f8"), ("y", "<f8"), ("h", "<f8"), ("w", "<f8"), ("class_id", "u1"), ("class_confidence", "<f8"), ("track_id", "<u8")]
        numpy.save(self.root / "tracks.npy", numpy.array([(start + 50_000, 0, 0, 50, 100, 2, 1, 1)], dtype=fields))
        with h5py.File(self.root / "events.h5", "w") as file:
            count = 150_000  # one event each microsecond
            file["t_offset"] = start
            file["ms_to_idx"] = numpy.arange(151) * 1000
            file["events/t"] = numpy.arange(count, dtype="u4")
            file["events/x"] = numpy.full(count, 320, "u2")
            file["events/y"] = numpy.full(count, 120, "u2")
            file["events/p"] = (numpy.arange(count) >= 50_000).astype("u1")
        results = self.write("results.json", [{"file_name": "000001.png", "category": "car", "score": 0.9, "bbox": [0, 0, 100, 50]}])
        self.assertEqual(0, self.run_command(
            "--timestamps", times, "--events", str(self.root / "events.h5"), "--labels", str(self.root / "tracks.npy"), "--detections", results,
        ))  # fmt: skip
        header, frames = self.mission()
        self.assertEqual([], header["marks"], "the one car was found")
        self.assertEqual([1_000_000] * 3, [frame["telemetry"]["eventRateHz"] for frame in frames])
        self.assertEqual({"x": 0.5, "y": 0.25, "polarity": -1}, frames[0]["telemetry"]["events"][-1])
        self.assertEqual(1, frames[1]["telemetry"]["events"][0]["polarity"])
        self.assertNotIn("eventPicture", frames[0]["telemetry"], "no event came before the first picture")
        with Image.open(io.BytesIO(base64.b64decode(frames[1]["telemetry"]["eventPicture"]))) as picture:
            self.assertEqual(((640, 480), (64, 126, 200), (30, 37, 52)), (picture.size, *(picture.convert("RGB").getpixel(at) for at in ((320, 120), (0, 0)))))

    def test_kradar_sensors_are_matched_by_the_label_files(self) -> None:
        try:
            import numpy
        except ImportError:
            self.skipTest("numpy is not installed")
        left, radar, labels = (self.root / name for name in ("cam-left", "radar", "info_label"))
        for folder in (left, radar, labels):
            folder.mkdir()
        for number in (4, 5):
            Image.new("RGB", (640, 480)).save(left / f"cam-left_{number:05}.png")
            numpy.save(radar / f"sprdr_{number + 30:05}.npy", numpy.array([[3.0, 4.0, 0.0, 2.0], [10.0, 0.0, 0.0, number]]))
            # Camera file 9 does not exist, so the second frame is left out.
            camera = {4: 1, 5: 9}[number]
            (labels / f"{number}.txt").write_text(
                f"* idx(tesseract_os2-64_cam-front_os1-128_cam-lrr)={number + 30:05}_00001_{camera:05}_00001_{number:05}, timestamp=100.{number}\n", encoding="utf-8")
        self.assertEqual(0, self.run_command("--other-camera", f"Left={left}", "--radar", str(radar), "--frames", str(labels)))
        _, frames = self.mission()
        self.assertEqual(1, len(frames))
        telemetry = frames[0]["telemetry"]
        self.assertEqual([{"angleRadians": 0.0, "distanceMeters": 10.0}, {"angleRadians": 0.9273, "distanceMeters": 5.0}], telemetry["radar"])
        self.assertEqual(["Left"], [camera["name"] for camera in telemetry["otherCameras"]])
        self.output.unlink()
        self.assertEqual(2, self.run_command("--other-camera", f"Left={left}"), "three pictures, two of the left camera")
        self.assertEqual(2, self.run_command("--other-camera", "Left"))

    def test_unusable_input_is_explained(self) -> None:
        self.assertEqual(2, self.run_command("--labels", self.write("labels.json", {})))
        self.assertEqual(2, self.run_command("--timestamps", self.write("t.txt", "1 2")))
        self.assertEqual(2, self.run_command("--detections", self.write("r.json", [{"image_id": 1, "score": 1, "bbox": [0, 0, 1, 1]}])))
        partly = {"images": [{"id": 1, "file_name": "000000.png"}], "categories": [{"id": 1, "name": "car"}], "annotations": []}
        results = self.write("r.json", [{"image_id": 1, "category_id": 1, "score": 1, "bbox": [0, 0, 1, 1]}])
        self.assertEqual(2, self.run_command("--detections", results, "--labels", self.write("labels.json", partly)))
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
