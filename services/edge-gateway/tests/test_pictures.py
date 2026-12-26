from __future__ import annotations

import base64
import io
import unittest

try:
    import numpy
    from PIL import Image

    from nrc_edge_gateway.pictures import MAX_CLOUD_POINTS, EventPicture, point_cloud
except ImportError:
    numpy = None

DARK, BLUE, WHITE = (30, 37, 52), (64, 126, 200), (255, 255, 255)


@unittest.skipIf(numpy is None, "numpy and Pillow are not installed")
class PicturesTests(unittest.TestCase):
    def pixels(self, picture: EventPicture, *at: tuple[int, int]) -> list[tuple[int, int, int]]:
        with Image.open(io.BytesIO(base64.b64decode(picture.png()))) as image:
            colours = image.convert("RGB")
            return [colours.getpixel(place) for place in at]

    def add(self, picture: EventPicture, *events: tuple[int, int, int, int]) -> None:
        picture.add(*numpy.array(events).T)

    def test_the_newest_event_colours_a_pixel_and_old_events_leave(self) -> None:
        picture = EventPicture(640, 480)
        self.add(picture, (1, 0, 1, 0), (4, 0, 1, 1), (2, 0, 1, 10_000), (2, 0, 0, 20_000), (3, 0, 0, 20_000), (3, 0, 1, 33_001))
        self.assertEqual([DARK, DARK, BLUE, WHITE, WHITE], self.pixels(picture, (0, 0), (1, 0), (2, 0), (3, 0), (4, 0)))
        self.add(picture, (5, 5, 1, 60_000))
        self.assertEqual([DARK, WHITE, WHITE], self.pixels(picture, (2, 0), (3, 0), (5, 5)))

    def test_a_camera_clock_that_starts_again_clears_the_picture(self) -> None:
        picture = EventPicture(640, 480)
        self.add(picture, (1, 0, 1, 2_000_000_000))
        self.add(picture, (2, 0, 1, 5))
        self.assertEqual([DARK, WHITE], self.pixels(picture, (1, 0), (2, 0)))

    def test_a_larger_sensor_keeps_its_shape(self) -> None:
        picture = EventPicture(1280, 720)
        self.add(picture, (1278, 718, 1, 1), (1279, 719, 0, 2))
        with Image.open(io.BytesIO(base64.b64decode(picture.png()))) as image:
            self.assertEqual((640, 360), image.size)
        self.assertEqual([WHITE], self.pixels(picture, (639, 359)))

    def test_a_dense_scan_is_thinned_evenly(self) -> None:
        rings = numpy.repeat(numpy.arange(1, 65), 2_000)
        cloud = numpy.frombuffer(base64.b64decode(point_cloud(numpy.stack([rings, rings * 0, rings * 0], axis=1))), "<i2").reshape(-1, 3)
        self.assertEqual(MAX_CLOUD_POINTS, len(cloud))
        kept = numpy.unique(cloud[:, 0], return_counts=True)[1]
        self.assertEqual(64, len(kept))
        self.assertGreater(kept.min(), 80)


if __name__ == "__main__":
    unittest.main()
