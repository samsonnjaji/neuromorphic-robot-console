# NRC safety model

NRC is an observability tool. It is not a safety-rated controller and must never be the only thing preventing hazardous motion.

## Current guarantees

- NRC has no command path. The apps, server and edge gateway contain no code that sends motion or stop commands to a robot.
- The edge gateway only subscribes to the ROS 2 topics you name. It creates no publishers or services of its own.
- The emergency-stop state is shown as the robot reports it. NRC cannot set or release it.
- A value that a robot stops reporting disappears from the live view instead of repeating the last reading, and a stream that goes silent is marked as stale.
- Replay shows recorded telemetry only.

## Before any physical command is ever added

1. Enforce speed and acceleration limits on the robot controller, not only in an interface.
2. Require an authenticated and authorised command channel.
3. Use command sequence numbers, timestamps and expiry.
4. Implement a robot-side watchdog that stops motion when commands expire.
5. Preserve a physical emergency-stop circuit that does not depend on NRC or the network.
6. Reject stale, malformed, out-of-range or replayed commands.
7. Log command intent, acceptance or rejection, and the resulting robot state.
8. Test loss of network, process crash, low battery and sensor failure before field operation.
9. Require an explicit operator mode transition before a transport can accept motion commands.
