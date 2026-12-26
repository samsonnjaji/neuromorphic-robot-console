# Google Play and the App Store

## Google Play

The app is ready to upload: every release has a signed `androidApp-release.aab`. Only the owner of the developer account can do the steps below, because they need a payment, an identity check and accepted terms.

1. Create a [Play Console](https://play.google.com/console) account and pay the one-time fee (about $25). A personal account created after 13 November 2023 must first run a closed test with at least 12 people for 14 days in a row ([Google's rule](https://support.google.com/googleplay/android-developer/answer/14151465)). Invite more than 12, in case some leave.
2. Create the app: name **NRC Robot Console**, English, app, free, category Tools.
3. Under App signing, choose to use your own key and upload it, so that people who installed NRC from GitHub can update from Google Play. If Google makes a new key instead, add its SHA-256 fingerprint to [`assetlinks.json`](../composeApp/src/wasmJsMain/resources/.well-known/assetlinks.json), or the QR code opens the website instead of the app.
4. Upload the `.aab` to a closed test and add the testers.
5. Fill in App content with the answers below.
6. After 14 days, apply for production access.

### Texts

**Short description:** See what your robot sees, live, and prove how well it sees in bad weather.

**Full description:**

> NRC shows what a robot senses, live on your phone: its camera picture, event camera, LiDAR, radar, detections, speed and battery.
>
> Scan the QR code that your robot shows and watch it on the same Wi-Fi. You need no account, no server and no internet.
>
> Test how well your robot sees. Record it in clear light, fog, rain or darkness, and tap when it misses something or raises a false alarm. NRC compares the conditions and makes a one-page report with real counts. A value the robot did not measure is never made up.
>
> Turn on phone alerts to hear about a low battery, an emergency stop or a lost connection.
>
> NRC works with ROS 2 robots, and with your own Raspberry Pi and ESP32 projects. Your robot needs the free NRC program from nrc.sionaglobal.com/guide.
>
> NRC only watches. It never sends commands to a robot, and it is not a safety system.

### Answers for App content

| Question | Answer |
| --- | --- |
| Privacy policy | `https://nrc.sionaglobal.com/privacy/` |
| Ads | No |
| App access | Some parts need a robot. Say that Missions, Import a file works without one, and attach a mission file |
| Data safety | The developer collects and shares no data. The app sends data only to a robot or server that the person enters |
| Target age | 18 and over. This avoids the extra rules for apps for children |
| Foreground service | Connected device. NRC keeps the connection to the robot that the person chose, so that it can warn about an emergency stop. The person turns it on and a notification shows that it is running |

For the foreground service, Google asks for a short video. Record the phone: scan the QR code, connect, turn on phone alerts in Settings, leave the app, and make an alert arrive.

## iPhone

There is no iPhone app yet. Until then an iPhone can use the web app through a server.

What it takes:

1. An [Apple Developer Program](https://developer.apple.com/programs/) membership, which costs $99 a year, and an iPhone to test on. GitHub's Mac computers can build the app, so you do not need a Mac for that.
2. A new iOS target in `core/nrc-core` and `composeApp`. The screens and rules are shared already. These parts must be written for iOS: saving files, keeping settings, checking the robot's certificate, alerts and a small app to start it.
3. Pairing by QR code first. Finding robots by search needs a [special permission from Apple](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.networking.multicast), so it comes later.
4. Alerts in the background need another design. iOS stops an app that keeps a connection open, so the robot or the server would have to send the alert.
