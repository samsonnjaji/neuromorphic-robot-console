"""One M3ED drive -> pictures, times, LiDAR scans of `seconds` from `start`, and the results of two models."""
import json, sys, time
from pathlib import Path
import h5py, hdf5plugin, numpy as np
from PIL import Image
sys.path.insert(0, str(Path(__file__).parent)); from ouster import points
f, out, start, seconds = h5py.File(sys.argv[1], 'r'), Path(sys.argv[2]), float(sys.argv[3]), float(sys.argv[4])
for n in ('grey', 'colour', 'lidar'): (out / n).mkdir(parents=True)
scans, pics = f['ouster/ts_start'][:], f['ovc/ts'][:]; meta = json.loads(f['ouster/metadata'][()])
print('drive', pics[-1] / 1e6, 's; LiDAR every', np.median(np.diff(scans)) / 1000, 'ms; pictures every', np.median(np.diff(pics)) / 1000, 'ms')
T = f['ouster/calib/T_to_prophesee_left'][()]; times = []
for i in np.flatnonzero((scans >= start * 1e6) & (scans < (start + seconds) * 1e6)):
    k = int(np.abs(pics - scans[i] - 50_000).argmin()); name = f'{len(times):06}'; times.append(int(pics[k]))  # the middle of the scan
    Image.fromarray(f['ovc/left/data'][k].squeeze()).save(out / 'grey' / f'{name}.png', compress_level=1)
    Image.fromarray(f['ovc/rgb/data'][k][:, :, ::-1 if '--bgr' in sys.argv else 1]).save(out / 'colour' / f'{name}.png', compress_level=1)
    p = points(f['ouster/data'][i], meta); c = p @ T[:3, :3].T + T[:3, 3]
    np.save(out / 'lidar' / f'{name}.npy', np.stack([c[:, 2], -c[:, 0], -c[:, 1]], 1).astype('f4'))
(out / 'timestamps.txt').write_text('\n'.join(map(str, times))); print(len(times), 'frames', len(p), 'points in the last scan')
# The raw events of three moments, to compare NRC's picture with Metavision's.
e, m = f['prophesee/left'], f['prophesee/left/ms_map_idx']
for j in (10, len(times) // 2, len(times) - 5):
    b, a = int(m[times[j] // 1000]), int(m[times[j] // 1000 - 40])
    v = np.zeros(b - a, dtype=[('x', '<u2'), ('y', '<u2'), ('p', '<i2'), ('pad', '<i2'), ('t', '<i8')])
    for key in 'xypt': v[key] = e[key][a:b]
    v.tofile(out / f'raw_{j}.bin')
if "--no-models" in sys.argv: sys.exit()
import torch, torchvision
from torchvision.models import detection as d
names = {1: "pedestrian", 2: "bicycle", 3: "car", 4: "motorcycle", 6: "bus", 7: "train", 8: "truck"}
for key, build in (("small", d.fasterrcnn_mobilenet_v3_large_320_fpn), ("large", d.fasterrcnn_resnet50_fpn_v2)):
    model = build(weights="COCO_V1").eval(); results = []; began = time.time()
    with torch.inference_mode():
        for path in sorted((out / 'grey').iterdir()):
            r = model([torchvision.io.read_image(str(path), torchvision.io.ImageReadMode.RGB).float() / 255])[0]
            results += [{"file_name": path.name, "category": names[l], "score": s, "bbox": [a, b, c - a, g - b]} for l, s, (a, b, c, g) in zip(r["labels"].tolist(), r["scores"].tolist(), r["boxes"].tolist()) if l in names]
    (out / f"{key}.json").write_text(json.dumps(results)); print(key, len(results), "results", sum(x['score'] > .5 for x in results), 'above 50%', round(time.time() - began), "s")
