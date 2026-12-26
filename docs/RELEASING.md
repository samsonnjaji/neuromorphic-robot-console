# Releasing NRC

1. Set the version in `build.gradle.kts`, `APP_VERSION` in `SettingsScreen.kt` and `versionCode` in `androidApp/build.gradle.kts`, and in `pyproject.toml` and `__init__.py` of the gateway and `deploy/render/Dockerfile`. The Android version code must go up with every release. Set the version in the install command of `composeApp/src/wasmJsMain/resources/guide/index.html` too.
2. Update `CHANGELOG.md` and merge to `main` with green CI.
3. Push a tag such as `v1.0.0`. The Release workflow builds everything and creates a **draft** release.
4. Install and open each file from the draft, then publish it.
5. Update the server before any robot. An older server refuses fields it does not know.
6. Update the website. Copy everything in the server's `web` folder, including `.well-known`, to `deploy/cloudflare/web`.

## Android signing

Android installs only signed apps, and every future update must use the same key. Create the key once, on your own computer, and back it up. If it is lost, existing users cannot update.

```powershell
keytool -genkeypair -v -keystore nrc-release.jks -alias nrc -keyalg RSA -keysize 4096 -validity 10000
```

Add these repository secrets under Settings, Secrets and variables, Actions:

| Secret | Value |
| --- | --- |
| `NRC_ANDROID_KEYSTORE_BASE64` | The keystore file, base64 encoded |
| `NRC_ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `NRC_ANDROID_KEY_ALIAS` | `nrc` |
| `NRC_ANDROID_KEY_PASSWORD` | Key password |

Never commit the keystore. For Google Play, see [the store steps](STORES.md).

## Desktop signing

The Windows and macOS installers are not code-signed, so both systems show a warning on first launch. Removing it needs a code-signing certificate for Windows and an Apple Developer account for macOS.
