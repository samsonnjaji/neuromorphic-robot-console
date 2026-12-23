# Connect a robot

There are two ways to watch a robot in NRC. Both only read. NRC never sends commands to a robot.

| | On the same Wi-Fi | From anywhere |
| --- | --- | --- |
| Needs | The robot program | The robot program and [your own NRC server](../deploy/render/README.md) |
| Password | The code that the robot shows | The access token of your server |
| Apps | Android, Windows, macOS, Linux | Those, and the web app |
| Encrypted | No, so use a network you trust | Yes, with https |

NRC finds only robots that run its program. It cannot see other devices on the Wi-Fi, and it does not use Bluetooth.

## On the same Wi-Fi

### 1. Install the program on the robot

It needs Linux with Python 3.12 or newer, such as Ubuntu 24.04 or Raspberry Pi OS 13.

```bash
python3 -m venv --system-site-packages ~/nrc
~/nrc/bin/pip install "nrc-edge-gateway @ https://github.com/samsonnjaji/neuromorphic-robot-console/archive/refs/tags/v1.2.0.zip#subdirectory=services/edge-gateway"
```

### 2. Share the robot

**With ROS 2 Jazzy**, name the topics that your robot has. The [gateway guide](../services/edge-gateway/README.md) lists them all.

```bash
source /opt/ros/jazzy/setup.bash
~/nrc/bin/nrc-edge live --nearby --robot-id rover-01 --odom-topic /odom --scan-topic /scan --battery-topic /battery_state
```

**Without ROS 2**, start the program and send your robot's readings to it.

```bash
~/nrc/bin/nrc-edge nearby
```

This Python example reports the battery ten times a second. Put in your own code and readings:

```python
import json, time, urllib.request

CODE, ROBOT = "ABCD-2345", "rover-01"  # the code that nrc-edge shows, and a name you choose

while True:
    now = time.time_ns()
    reading = {"sequence": now // 1000, "timestampMs": now // 1_000_000, "batteryPercent": 80, "linearVelocityMps": 0.3}
    body = {"schemaVersion": 1, "messageType": "telemetry.snapshot", "robotId": ROBOT,
            "sequence": reading["sequence"], "timestampUnixMs": reading["timestampMs"], "payload": reading}
    urllib.request.urlopen(urllib.request.Request(
        f"http://127.0.0.1:8791/api/v1/robots/{ROBOT}/telemetry", json.dumps(body).encode(),
        {"Authorization": f"Bearer {CODE}", "Content-Type": "application/json"}))
    time.sleep(0.1)
```

The [telemetry protocol](TELEMETRY_PROTOCOL.md) lists every reading that NRC can show.

### 3. Watch it in the app

1. Connect your phone or computer to the same Wi-Fi as the robot.
2. In NRC, choose **Find robots on this Wi-Fi**.
3. Choose the robot and type the code it shows, such as `ABCD-2345`.

The code stays the same after a restart. To get a new one, delete `~/.nrc-edge-code` on the robot and start the program again.

### If no robot appears

- Check that the program is running on the robot, and that it said "Pairing code".
- Guest, school and hotel Wi-Fi often keeps devices apart. Use a home router or a phone's hotspot.
- If the robot has a firewall, open port 8791 for UDP and TCP, for example with `sudo ufw allow 8791`.
- If the program runs in Docker, start the container with `--network host`.

## From anywhere

1. [Start your own server](../deploy/render/README.md), free of charge, or [on your own computer](../deploy/server/README.md).
2. On the robot, use the server's address in place of `--nearby`:

   ```bash
   export NRC_API_TOKEN=...   # the access token of your server
   ~/nrc/bin/nrc-edge live --api-url https://nrc.example.org --robot-id rover-01 --odom-topic /odom
   ```

3. In NRC, open **Settings**, enter the server's address and access token, and choose the robot.
