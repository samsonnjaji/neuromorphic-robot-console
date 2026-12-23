# Start NRC

NRC is Samson Sibona Njaji's long-term Kotlin Multiplatform robotics product, not only a KotlinConf submission.

Repository:
https://github.com/samsonnjaji/neuromorphic-robot-console

## 1. Get the source

```bash
git clone https://github.com/samsonnjaji/neuromorphic-robot-console.git
cd neuromorphic-robot-console
```

Open the project folder in Android Studio. Use JDK 17 and allow Gradle to sync. The project uses Kotlin 2.4.21, Compose Multiplatform 1.12.2, Android Gradle Plugin 9.3.1 and Gradle 9.7.0.

For Android builds, install Android SDK Platform 37.0 and Build Tools 37.0.0. The app currently compiles against API 37 while targeting API 36.

## 2. What works

See the feature list and limits in the [README](README.md), and [CHANGELOG.md](CHANGELOG.md) for what is new.

## 3. Run on your PC

The repository includes Gradle bootstrap scripts that download Gradle 9.7.0 and verify its SHA-256 checksum before use.

Windows PowerShell:

```powershell
.\scripts\gradle.ps1 :composeApp:run
.\scripts\gradle.ps1 :composeApp:jvmTest
.\scripts\gradle.ps1 :androidApp:assembleDebug
```

macOS / Linux:

```bash
./scripts/gradle.sh :composeApp:run
./scripts/gradle.sh :composeApp:jvmTest
./scripts/gradle.sh :androidApp:assembleDebug
```

The app opens on Live and asks for a server. [Start one](deploy/server/README.md), then connect a robot with the [edge gateway](services/edge-gateway/README.md).

## 4. Next engineering milestones

1. Stream one physical robot through `nrc-edge live` and record it in at least two conditions.
2. Add labelled ground truth, so that accuracy can be measured and not only confidence.
3. Run conventional and spiking models on identical labelled inputs in a separate inference worker.
4. Add user accounts, roles and per-device credentials to the server.

## Safety

NRC never sends commands to a robot. Every physical robot must enforce its own speed limits, watchdogs and an emergency-stop circuit.
