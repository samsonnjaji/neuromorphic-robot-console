# Test a model on datasets and in a simulator

You can compare a model in fog, rain, snow and darkness before you own a robot. NRC does not contain or download any dataset. You download it yourself and accept its terms.

## Which one to use

| Source | Good for | Terms |
| --- | --- | --- |
| [DSEC](https://dsec.ifi.uzh.ch/) with [DSEC-Detection](https://github.com/uzh-rpg/dsec-det) | Normal and event camera side by side, day and night, labelled objects | CC BY-SA 4.0: name the authors, share changed data the same way |
| [ACDC](https://acdc.vision.ee.ethz.ch/) | Fog, night, rain and snow pictures, with the same places in normal conditions | Read them on its site before you use it |
| [K-Radar](https://github.com/kaist-avelab/K-Radar) | Camera, LiDAR and radar in fog, rain and snow | Read them on its site. The full set is 16 TB, so start with one of its sample sequences |
| [CARLA](https://carla.org/) | The same street in every weather, as often as you like | A simulator. It says how a model compares, not how it does in the real world |

## Turn a sequence into a mission

Install the gateway with its dataset parts, then name the folder that holds the pictures of one camera:

```bash
pip install "services/edge-gateway[dataset]"
nrc-edge dataset ./fog_sequence --condition FOG --output fog.nrc.jsonl
```

In the app, open Missions and import the file. The picture, the condition and the timeline are there. Do this for at least two conditions, then compare them on the Conditions screen.

A mission holds up to 1,800 pictures. ACDC and K-Radar pictures work the same way: one folder for each condition. K-Radar names the weather of a sequence in its `description.txt`. NRC has no label for snow yet, so do not label snow as something else.

## Count the mistakes of a model

Run your model on the same pictures and save its results as a COCO list. Boxes are left, top, width, height in pixels of the original picture:

```json
[{ "file_name": "000001.png", "category": "car", "score": 0.91, "bbox": [412, 220, 96, 60] }]
```

```bash
nrc-edge dataset ./fog_sequence --condition FOG --output fog-v2.nrc.jsonl \
  --detections results.json --labels labels.json --model "yolo v2"
```

`--labels` is the dataset's own COCO file. A detection counts as right when its class matches and it overlaps the labelled box by at least half. Every other detection is a false alarm, and every labelled object without a match is missed. The proof report says that the mistakes were counted from labels.

Every picture must be labelled, otherwise the command stops. Counting unlabelled time would make the model look better than it is.

## DSEC, with the event camera

```bash
nrc-edge dataset thun_02_a/images/left/distorted --condition CLEAR --output thun.nrc.jsonl \
  --timestamps thun_02_a/images/timestamps.txt \
  --events thun_02_a/events/left/events.h5 \
  --labels thun_02_a/object_detections/left/tracks.npy --detections results.json --model "yolo v2"
```

Use the `distorted` pictures that DSEC-Detection prepares, because its labels are drawn on those. Choose the condition yourself, for example `LOW_LIGHT` for a night sequence.

## CARLA

[`starters/carla/nrc_carla.py`](../starters/carla/nrc_carla.py) starts a car with a normal camera, an event camera, LiDAR and radar, and sends them to NRC live. It needs CARLA 0.9.16 and a computer with an NVIDIA graphics card. CARLA's documentation asks for at least 6 GB of graphics memory and recommends 8 GB.

```bash
nrc-edge nearby                                # in one window
python starters/carla/nrc_carla.py --condition FOG   # in another
```

## What was tested

The conversion is tested with small files in the formats above, including a DSEC event file. It has not been run on a full download of these datasets, and the CARLA program has not been run against CARLA, because that needs a graphics card the project does not have yet.
