"""Makes what an event camera and a 3D LiDAR measure small enough to send, without making it look like something else."""

from __future__ import annotations

import base64
import io
from typing import Any

# As in Metavision's frame generator with its default colours: a pixel that changed within the last 33 ms has the colour of
# its newest event, white for brighter and blue for darker.
EVENT_WINDOW_US = 33_000
EVENT_COLOURS = (30, 37, 52, 64, 126, 200, 255, 255, 255)
EVENT_PICTURE_SIZE = (640, 480)
MAX_CLOUD_POINTS = 8_000
# Centimetres in 16 bits reach 327 metres.
MAX_CLOUD_METRES = 320


class EventPicture:
    """Collects events, oldest first. A sensor with more pixels than the picture shows every second, third... row and column."""

    def __init__(self, width: int, height: int) -> None:
        import numpy

        self._numpy = numpy
        self._step = max(1, -(-width // EVENT_PICTURE_SIZE[0]), -(-height // EVENT_PICTURE_SIZE[1]))
        self._shape = (-(-height // self._step), -(-width // self._step))
        self._forget()

    def _forget(self) -> None:
        self._newest = self._numpy.full(self._shape, -EVENT_WINDOW_US - 1, dtype="i8")
        self._colour = self._numpy.zeros(self._shape, dtype="u1")
        self._now = 0

    def add(self, x: Any, y: Any, polarity: Any, microseconds: Any) -> None:
        if not len(x):
            return
        if microseconds[-1] < self._now:
            self._forget()  # The camera restarted, or its clock started again from zero.
        self._now = int(microseconds[-1])
        shown = (x % self._step == 0) & (y % self._step == 0)
        at = (y[shown] // self._step, x[shown] // self._step)
        # For a pixel that comes more than once, NumPy keeps the last value, which is the newest event.
        self._newest[at] = microseconds[shown]
        self._colour[at] = 1 + (polarity[shown] > 0)

    def png(self) -> str:
        from PIL import Image

        recent = self._newest >= self._now - EVENT_WINDOW_US
        picture = Image.fromarray(self._numpy.where(recent, self._colour, 0).astype("u1"))
        picture.putpalette(EVENT_COLOURS)
        file = io.BytesIO()
        picture.save(file, "PNG", bits=2, optimize=True)
        return base64.b64encode(file.getvalue()).decode("ascii")


def point_cloud(points: Any) -> str:
    """Packs rows of metres ahead, to the left and up. Of a scan with too many points it keeps an even random part."""
    import numpy

    points = numpy.asarray(points)[:, :3]
    points = points[(numpy.abs(points) < MAX_CLOUD_METRES).all(axis=1) & points.any(axis=1)]  # Also drops NaN and missing returns.
    if len(points) > MAX_CLOUD_POINTS:
        # Every eighth point would keep only some of the laser's rings.
        points = points[numpy.random.default_rng(0).choice(len(points), MAX_CLOUD_POINTS, replace=False)]
    return base64.b64encode((points * 100).round().astype("<i2").tobytes()).decode("ascii")
