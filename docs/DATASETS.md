# Test a model on datasets and in a simulator

You can compare a model in fog, rain, snow and darkness before you own a robot. NRC does not contain or download any dataset. You download it yourself and accept its terms.

## Which one to use

| Source | Good for | Terms |
| --- | --- | --- |
| [DSEC](https://dsec.ifi.uzh.ch/) with [DSEC-Detection](https://github.com/uzh-rpg/dsec-det) | Normal and event camera side by side, day and night, labelled objects | CC BY-SA 4.0: name the authors, share changed data the same way |
| [M3ED](https://m3ed.io/) | A Prophesee event camera and a 3D LiDAR on one car, by day and at night | CC BY-SA 4.0: name the authors, share changed data the same way |
| [ACDC](https://acdc.vision.ee.ethz.ch/) | Fog, night, rain and snow pictures, with the same places in normal conditions | Read them on its site before you use it |
| [K-Radar](https://github.com/kaist-avelab/K-Radar) | Camera, LiDAR and radar in fog, rain and snow | CC BY-NC-ND: no commercial use, and do not share changed data. A mission file is changed data, so keep it to yourself. The full set is 16 TB, and one sample sequence is over 200 GB |
| [CARLA](https://carla.org/) | The same street in every weather, as often as you like | A simulator. It says how a model compares, not how it does in the real world |

## Turn a sequence into a mission

Install the gateway with its dataset parts, then name the folder that holds the pictures of one camera:

```bash
pip install "services/edge-gateway[dataset]"
nrc-edge dataset ./fog_sequence --condition FOG --output fog.nrc.jsonl
```

In the app, open Missions and import the file. The picture, the condition and the timeline are there. Do this for at least two conditions, then compare them on the Conditions screen.

A mission holds up to 1,800 pictures. ACDC and K-Radar pictures work the same way: one folder for each condition.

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

If the DSEC site does not answer, Hugging Face has copies: [camera pictures and events of some drives](https://huggingface.co/datasets/Voxel51/DSEC-Sample) and [original event files](https://huggingface.co/datasets/mavlab-tudelft/benchmark_dsec).

## LiDAR, and M3ED

`--lidar` reads one scan for each picture, saved by NumPy as rows of metres ahead, to the left and up. The app shows the scan from above.

M3ED keeps a whole drive in one `_data.h5` file. `--events` reads that file directly. The pictures (`ovc`) and the LiDAR packets (`ouster`) must first be saved as files, and the scans turned from the LiDAR's position to that of the camera with `T_to_prophesee_left`. M3ED's colour pictures have blue before red.

```bash
nrc-edge dataset night/pictures --condition LOW_LIGHT --output night.nrc.jsonl \
  --timestamps night/timestamps.txt --events car_urban_night_penno_small_loop_data.h5 --lidar night/lidar
```

## More cameras, and K-Radar with its radar

`--other-camera NAME=FOLDER` adds up to four more cameras. `--radar` reads one point cloud for each picture, saved by NumPy as rows of x, y, z and power. K-Radar's sensors do not start together, so `--frames` reads its label files to find the pictures and radar scans that belong together:

```bash
nrc-edge dataset 58/cam-front --condition SNOW --output snow.nrc.jsonl \
  --frames 58/info_label --radar 58/radar_points \
  --other-camera Left=58/cam-left --other-camera Right=58/cam-right --other-camera Rear=58/cam-rear
```

K-Radar names the weather of a sequence in its `description.txt`.

## CARLA

[`starters/carla/nrc_carla.py`](../starters/carla/nrc_carla.py) starts a car with a normal camera, an event camera, LiDAR and radar, and sends them to NRC live. It needs CARLA 0.9.16 and a computer with an NVIDIA graphics card to drive at normal speed. CARLA's documentation asks for at least 6 GB of graphics memory and recommends 8 GB.

```bash
nrc-edge nearby                                # in one window
python starters/carla/nrc_carla.py --condition FOG   # in another
```

It has clear weather, heavy rain, fog and low light. Do not start CARLA with `-quality-level=Low`: it then draws no fog, and a mission labelled as fog would show clear weather. CARLA has no snow, and its dust setting changed nothing that we could see. The program sends no detections, because it has no detection model.

## What was tested

- **DSEC:** two real drives through Zurich, one by day (13 seconds) and one at night (18 seconds), with both cameras and the event camera. Two versions of a public detection model ran on them, and the app compared the results. The pictures came from the Hugging Face copy, so they were not the prepared ones that belong to the labels. **Mistakes have not been counted against real DSEC labels.**
- **M3ED:** 20 seconds by day and 20 seconds at night in Philadelphia, with the event camera, the LiDAR and two cameras. The event picture was compared with the one that Prophesee's open code ([OpenEB](https://github.com/prophesee-ai/openeb)) draws from the same events, at three moments of each drive. All 230,400 pixels were the same each time. A public detection model found 6.5 objects per picture by day and 0.9 at night. **Its mistakes have not been counted.**
- **CARLA 0.9.16:** the program drove for four minutes at a time and the app replayed the drives. This ran without a graphics card, at under one step per second, so driving speeds and radar speeds were too low. It has not run at normal speed.
- **K-Radar:** all 34,994 label files of its second version were read to match the sensors. Its pictures and radar files have not been tried, because Google Drive's download limit was reached.
- **ACDC:** not tried.
