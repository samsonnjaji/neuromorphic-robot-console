import base64, io, sys; from pathlib import Path
import numpy as np; from PIL import Image
from nrc_edge_gateway.pictures import EventPicture
for raw in sorted(Path(sys.argv[1]).glob('raw_*.bin')):
    v = np.fromfile(raw, dtype=[('x', '<u2'), ('y', '<u2'), ('p', '<i2'), ('pad', '<i2'), ('t', '<i8')]); mine = EventPicture(1280, 720)
    for part in np.array_split(v, 7): mine.add(part['x'], part['y'], part['p'], part['t'])
    a = np.asarray(Image.open(io.BytesIO(base64.b64decode(mine.png()))).convert('RGB')); b = np.asarray(Image.open(raw.with_suffix('.png')).convert('RGB'))
    colours = sorted(map(tuple, np.unique(b.reshape(-1, 3), axis=0).tolist())); different = int((a != b[::2, ::2]).any(-1).sum())
    print(f'METAVISION {raw.name}: {len(v)} events, colours {colours}, pixels that differ from NRC: {different} of {a.shape[0] * a.shape[1]}'); assert different == 0
