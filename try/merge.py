"""The new pictures with the results of the models from the run before; every picture must be the same one."""
import json, sys
from pathlib import Path
base = [json.loads(l) for l in open(sys.argv[2])]
for old in sorted(Path(sys.argv[1]).glob('*.jsonl')):
    lines = [json.loads(l) for l in open(old)]; assert len(lines) == len(base)
    for a, b in zip(lines[1:], base[1:]):
        assert a['telemetry']['cameraJpeg'] == b['telemetry']['cameraJpeg'] and a['telemetry'].get('lidarCloud') == b['telemetry'].get('lidarCloud')
        for k in ('eventPicture',):
            if k in b['telemetry']: a['telemetry'][k] = b['telemetry'][k]
    (Path(sys.argv[3]) / old.name).write_text('\n'.join(json.dumps(l, separators=(',', ':')) for l in lines) + '\n'); print(old.name, 'same pictures', len(lines) - 1)
