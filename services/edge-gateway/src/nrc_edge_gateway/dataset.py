"""Turns a folder of recorded pictures, such as one sequence of DSEC, ACDC or K-Radar, into an NRC mission.

With the results of a model and the labels of the dataset it also counts the model's mistakes, so a model can be
compared across conditions before a robot exists. Labels are never written as if the robot had detected them.
"""

from __future__ import annotations

import base64
import io
import json
import math
import secrets
import time
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from .ros2_live import CAMERA_QUALITY, CAMERA_SIZE, MAX_EVENTS

PICTURES = {".png", ".jpg", ".jpeg"}
# The app holds a whole mission in memory.
MAX_PICTURES = 1_800
# The usual overlap at which a detection counts as the labelled object.
MIN_OVERLAP = 0.5
DSEC_CLASSES = ("pedestrian", "rider", "car", "bus", "truck", "bicycle", "motorcycle", "train")

Box = tuple[str, float, tuple[float, float, float, float]]


@dataclass(frozen=True)
class DatasetOptions:
    folder: Path
    output: Path
    condition: str
    name: str
    pictures_per_second: float = 10.0
    timestamps: Path | None = None
    events: Path | None = None
    detections: Path | None = None
    labels: Path | None = None
    model: str | None = None
    confidence: float = 0.5


def convert(options: DatasetOptions) -> dict[str, Any]:
    """Writes the mission and returns its header."""
    pictures = sorted(path for path in options.folder.iterdir() if path.suffix.lower() in PICTURES)
    if not pictures:
        raise ValueError(f"{options.folder} holds no .png or .jpg pictures; name the folder of one camera of one sequence")
    if len(pictures) > MAX_PICTURES:
        raise ValueError(f"{len(pictures)} pictures are too many for one mission; copy up to {MAX_PICTURES} to a folder of their own")
    if options.labels and not options.detections:
        raise ValueError("--labels needs --detections, the results of the model that is tested")
    times = _times(options, len(pictures))
    found = _coco_results(options.detections, options.labels, pictures) if options.detections else None
    truth = _truth(options.labels, pictures, times) if options.labels else None
    events = _DsecEvents(options.events) if options.events else None
    if truth is not None and (unlabelled := sum(path.name not in truth for path in pictures)):
        # Counting their time but not their mistakes would make the model look better than it is.
        raise ValueError(f"{unlabelled} of {len(pictures)} pictures have no labels; leave them out of the folder")

    created = time.time_ns() // 1_000_000
    frames, marks = [], []
    for index, path in enumerate(pictures):
        offset = (times[index] - times[0]) // 1000
        picture = _picture(path)
        telemetry: dict[str, Any] = {"sequence": index, "timestampMs": offset, "cameraJpeg": picture}
        if found is not None:
            boxes = [box for box in found.get(path.name, []) if box[1] >= options.confidence]
            telemetry["detections"] = [{"label": label, "confidence": round(min(max(score, 0), 1), 3)} for label, score, _ in boxes]
            if truth is not None:
                missed, false_alarms = mistakes(boxes, truth[path.name])
                marks += [{"offsetMs": offset, "kind": "MISSED"}] * missed + [{"offsetMs": offset, "kind": "FALSE_ALARM"}] * false_alarms
        if events is not None:
            following = times[index + 1] if index + 1 < len(times) else times[index] + 50_000
            telemetry |= events.between(times[index], following)
        frames.append({"offsetMs": offset, "telemetry": telemetry})

    header: dict[str, Any] = {
        "format": "nrc-mission", "version": 1, "id": f"ds-{created:x}-{secrets.token_hex(2)}", "name": options.name,
        "createdAtUnixMs": created, "robotId": "dataset", "sourceType": "PLATFORM_STREAM",
        "source": f"Recorded pictures from {options.folder.name}", "frameCount": len(frames),
        "durationMs": frames[-1]["offsetMs"], "condition": options.condition,
    }
    if options.model:
        header["model"] = options.model
    if truth is not None:
        header |= {"marks": marks, "checkedWithLabels": True}
    with options.output.open("x", encoding="utf-8") as file:
        for line in (header, *frames):
            file.write(json.dumps(line, separators=(",", ":")) + "\n")
    return header


def mistakes(found: list[Box], truth: list[Box]) -> tuple[int, int]:
    """Counts labelled objects that nothing matched and detections that match nothing. The most confident are matched first."""
    left = list(truth)
    false_alarms = 0
    for label, _, box in sorted(found, key=lambda item: -item[1]):
        best = max((item for item in left if item[0] == label), key=lambda item: _overlap(box, item[2]), default=None)
        if best is not None and _overlap(box, best[2]) >= MIN_OVERLAP:
            left.remove(best)
        else:
            false_alarms += 1
    return len(left), false_alarms


def _overlap(a: tuple[float, ...], b: tuple[float, ...]) -> float:
    width = min(a[0] + a[2], b[0] + b[2]) - max(a[0], b[0])
    height = min(a[1] + a[3], b[1] + b[3]) - max(a[1], b[1])
    if width <= 0 or height <= 0:
        return 0.0
    shared = width * height
    return shared / (a[2] * a[3] + b[2] * b[3] - shared)


def _times(options: DatasetOptions, count: int) -> list[int]:
    """Microseconds for each picture."""
    if options.timestamps is None:
        if not 0.1 <= options.pictures_per_second <= 60:
            raise ValueError("--pictures-per-second must be between 0.1 and 60")
        return [round(index * 1_000_000 / options.pictures_per_second) for index in range(count)]
    times = [int(line) for line in options.timestamps.read_text(encoding="utf-8").split()]
    if len(times) != count:
        raise ValueError(f"{options.timestamps.name} has {len(times)} times for {count} pictures")
    if times != sorted(times):
        raise ValueError(f"{options.timestamps.name} is not in order")
    return times


def _picture(path: Path) -> str:
    from PIL import Image

    with Image.open(path) as image:
        small = image.convert("RGB")
    small.thumbnail(CAMERA_SIZE)
    file = io.BytesIO()
    small.save(file, "JPEG", quality=CAMERA_QUALITY)
    return base64.b64encode(file.getvalue()).decode("ascii")


def _coco(path: Path) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except ValueError as failure:
        raise ValueError(f"{path.name} is not valid JSON") from failure


def _names(document: dict[str, Any]) -> tuple[dict[Any, str], dict[Any, str]]:
    try:
        images = {image["id"]: Path(image["file_name"]).name for image in document["images"]}
        return images, {category["id"]: category["name"] for category in document["categories"]}
    except (KeyError, TypeError) as failure:
        raise ValueError("the labels are not in COCO format") from failure


def _coco_results(path: Path, labels: Path | None, pictures: list[Path]) -> dict[str, list[Box]]:
    """COCO results: a list of {image_id or file_name, category_id or category, score, bbox}."""
    images, categories = _names(_coco(labels)) if labels and labels.suffix == ".json" else ({}, dict(enumerate(DSEC_CLASSES)))
    known = {picture.name for picture in pictures}
    result: dict[str, list[Box]] = defaultdict(list)
    for item in _coco(path):
        name = Path(item["file_name"]).name if "file_name" in item else images.get(item.get("image_id"))
        label = item.get("category") or categories.get(item.get("category_id"))
        if name is None or label is None:
            raise ValueError(f"{path.name}: a result names neither its picture nor its class; add file_name and category")
        if name in known:
            result[name].append((label, float(item["score"]), tuple(map(float, item["bbox"]))))
    if not result:
        raise ValueError(f"{path.name} has no results for these pictures")
    return result


def _truth(path: Path, pictures: list[Path], times: list[int]) -> dict[str, list[Box]]:
    """Every labelled picture, also those without an object in them."""
    if path.suffix == ".json":
        document = _coco(path)
        images, categories = _names(document)
        result: dict[str, list[Box]] = {name: [] for name in images.values()}
        for item in document["annotations"]:
            if not item.get("iscrowd"):
                result[images[item["image_id"]]].append((categories[item["category_id"]], 1.0, tuple(map(float, item["bbox"]))))
        return result
    import numpy

    # DSEC-Detection: one row per object with the time of its picture in microseconds. Never load pickled objects.
    tracks = numpy.load(path, allow_pickle=False)
    by_time = dict(zip(times, (picture.name for picture in pictures)))
    result = {picture.name: [] for picture in pictures}
    matched = 0
    for row in tracks:
        if (name := by_time.get(int(row["t"]))) is not None:
            matched += 1
            box = tuple(float(row[key]) for key in ("x", "y", "w", "h"))
            result[name].append((DSEC_CLASSES[int(row["class_id"])], 1.0, box))
    if not matched:
        raise ValueError("the labels match none of the picture times; give the dataset's file with --timestamps")
    return result


class _DsecEvents:
    """Reads the events around one picture without loading the whole file."""

    def __init__(self, path: Path) -> None:
        import h5py
        import hdf5plugin  # noqa: F401  (registers the compression DSEC uses)

        self._file = h5py.File(path, "r")
        self._offset = int(self._file["t_offset"][()])
        self._index = self._file["ms_to_idx"]
        self._width, self._height = 640, 480

    def between(self, start_us: int, end_us: int) -> dict[str, Any]:
        first = (start_us - self._offset) // 1000
        last = math.ceil((end_us - self._offset) / 1000)
        if last <= 0 or first >= len(self._index) - 1:
            return {}
        begin, end = int(self._index[max(first, 0)]), int(self._index[min(last, len(self._index) - 1)])
        count = end - begin
        step = max(1, math.ceil(count / MAX_EVENTS))
        events = self._file["events"]
        x, y, p = (events[key][begin:end:step] for key in "xyp")
        return {
            "eventRateHz": round(count * 1_000_000 / max(end_us - start_us, 1)),
            "events": [
                {"x": round(int(a) / self._width, 3), "y": round(int(b) / self._height, 3), "polarity": 1 if c else -1} for a, b, c in zip(x, y, p)
            ],
        }
