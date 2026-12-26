# Starters

Small programs that show a robot in the NRC app without ROS 2 and without a server. First [install the NRC program](https://nrc.sionaglobal.com/guide/#program) on a Raspberry Pi or a Linux computer, and start it:

```bash
~/nrc/bin/nrc-edge nearby
```

It shows a pairing code and a QR code. Keep it running.

## Raspberry Pi

You need a Raspberry Pi with Raspberry Pi OS 13. A Raspberry Pi camera is optional.

```bash
curl -LO https://raw.githubusercontent.com/samsonnjaji/neuromorphic-robot-console/main/starters/raspberry-pi/nrc_pi.py
~/nrc/bin/python nrc_pi.py
```

The app shows the camera picture and the processor load. Add your own sensors in `read_sensors()`.

## ESP32

You need an ESP32 board, an HC-SR04 distance sensor, and two resistors (1 kΩ and 2 kΩ) for its echo pin.

| Sensor | ESP32 |
| --- | --- |
| VCC | 5V |
| GND | GND |
| Trig | GPIO 5 |
| Echo | Through 1 kΩ to GPIO 18, and from GPIO 18 through 2 kΩ to GND |

Open [`nrc_esp32.ino`](esp32/nrc_esp32/nrc_esp32.ino) in the Arduino IDE, fill in the five lines at the top, choose your board and upload it. The app shows the distance ahead as one LiDAR point. Without an answer from the sensor nothing is shown, because NRC never invents a value.

## CARLA simulator

See [Test a model on datasets and in a simulator](../docs/DATASETS.md#carla).

## What was tested

GitHub runs the Raspberry Pi program without a camera, compiles the ESP32 program and tests the CARLA conversions with every change. The first two have not run on the real hardware yet. The CARLA program has driven in CARLA, but [only without a graphics card](../docs/DATASETS.md#what-was-tested).
