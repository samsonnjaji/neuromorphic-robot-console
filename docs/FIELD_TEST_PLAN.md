# Plan for testing NRC on a real robot and a drone

The question at every stage is the same: **can this robot still see when conditions get bad, and can we prove it?** Each stage costs more than the one before, so finish one before you pay for the next.

Prices were looked up on 26 December 2026, in US dollars, without shipping and import tax. Check them before you buy.

| Stage | What you prove | Cost |
| --- | --- | --- |
| 1. Datasets | NRC compares a model in real fog, rain and darkness | Free |
| 2. Simulator | The same street in every weather, with radar and event camera | Free, if you can use a computer with an NVIDIA card |
| 3. Raspberry Pi | Live camera, pairing and alerts work on real hardware | One Raspberry Pi 5 and its camera |
| 4. Rover | A full field test in at least two conditions | About $730, or $1,200 with radar and Jetson, plus the event camera |
| 5. Drone | The same test in the air | About $510 to $1,150 |

## Stage 1 and 2: no robot

Follow [Test a model on datasets and in a simulator](DATASETS.md).

**Go on when** you have a proof report that compares two versions of one model in two conditions.

## Stage 3: Raspberry Pi on a desk

Use the [Raspberry Pi starter](../starters/README.md). Keep it running for one hour. Then turn its Wi-Fi off for a minute, restart it, and lock the phone with alerts turned on.

**Go on when** the picture returns by itself each time and the phone alert arrives.

## Stage 4: rover

| Part | For | Price |
| --- | --- | --- |
| [Waveshare UGV Rover, ROS 2 kit for Raspberry Pi 5](https://www.waveshare.com/ugv-rover-ros2-kit.htm) | Rover with LiDAR and depth camera | $727 |
| [Prophesee GenX320 kit for Raspberry Pi 5](https://www.prophesee.ai/event-based-starter-kit-genx320-raspberry-pi-5/) | Event camera | Ask for a quote |
| [TI IWR6843ISK](https://www.ti.com/tool/IWR6843ISK) | Radar | About $210 |
| [NVIDIA Jetson Orin Nano Super](https://www.nvidia.com/en-us/autonomous-machines/embedded-systems/jetson-orin/nano-super-developer-kit/) | Runs a larger model on the rover | $249 |

Start with the rover alone. Add the event camera next, because comparing two kinds of camera is what NRC does and others do not. Radar comes last.

Check before you buy:

- **Software.** NRC reads the event camera as `event_camera_msgs/EventPacket` and radar as `radar_msgs/RadarScan`. Ask whether the driver sends these. Many radar drivers send a point cloud, which NRC does not read yet.
- **Radio law.** In Japan a radio device, including a 60 GHz radar, needs Japanese certification (the 技適 mark) or a special exemption before you turn it on.
- **Stopping.** The rover needs its own stop button. NRC cannot stop a robot.

### The test

1. Mark a route of about 20 metres on private ground, with ten objects the model should see, such as cones, boxes and a person who stands still. Write down where they are.
2. Set the rover to its lowest speed. One person drives and holds the stop. A second person watches NRC and does nothing else.
3. Drive the route five times in clear light. Record a mission each time. Tap **Missed it** or **False alarm** at each mistake.
4. Repeat five times in one bad condition. Low light is the safest first one: do it indoors with the lamps off. Do not make rain or smoke near electronics or people without protection for both.
5. Label the missions, then compare them and save the proof report.
6. Improve the model, name the new version and repeat all ten drives. The before and after comparison shows whether it helped.

**Go on when** the report compares at least five drives in each of two conditions, and a person who did not take part can understand it.

## Stage 5: drone

| Part | For | Price |
| --- | --- | --- |
| [Holybro X500 V2, PX4 kit](https://holybro.com/products/px4-development-kit-x500-v2) | Drone with flight controller | $508 to $1,150, depending on shop and version |
| Raspberry Pi 5 with camera | Runs ROS 2 and `nrc-edge` | From stage 3 |

With MAVROS, a PX4 drone offers messages that NRC reads: `/mavros/local_position/odom`, `/mavros/imu/data` and `/mavros/battery`. This has not been tried with NRC yet.

Order of work: propellers off on the desk, then tied down, then hovering at one metre in a net or hall with nobody inside, and only then the stage 4 test.

Rules in Japan, from the [Ministry of Land, Infrastructure, Transport and Tourism](https://www.mlit.go.jp/en/koku/uas.html). Read the current text before each flight, because it changes:

- A drone of 100 g or more must be registered and carry a remote ID before it flies outdoors.
- You need permission to fly over densely inhabited districts, at 150 m or higher, at night, out of sight, or within 30 m of people and property. Almost every test in fog or darkness outdoors needs it.
- The radio in kits for the US or Europe is usually not certified for Japan. Order a version that is.

## What to keep from every test

The mission files, the proof report, the model version, the weather and time, photos of the route, and everything that went wrong. Do not leave out bad runs. A result without them proves nothing.
