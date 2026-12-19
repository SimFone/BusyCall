# Building BusyCall

BusyCall builds in **Android Studio on any computer, Windows included**.

baresip's native libraries (SIP, audio, encryption: the `distribution/` folder)
can only be built on Linux or macOS, so GitHub builds them and the Android Studio
build downloads them automatically. You only build the app.

## One-time: publish the native libraries

Do this once, and again only when `native-libs.properties` changes.

1. On GitHub, open the repo's **Actions** tab.
2. Choose **Native libraries** on the left, then **Run workflow** and pick your
   branch.
3. Wait for it to finish (roughly 30–60 minutes). It creates a release named
   `native-libs-<version>` containing `distribution.zip`. It's marked
   "pre-release" and isn't an app release.

Pushing a change to `native-libs.properties` or the `libbaresip-android`
submodule starts the workflow automatically. If the release already exists, it
does nothing unless you tick **rebuild**.

## Every time: build in Android Studio

1. Clone the repo **with its submodule**, e.g. in Android Studio:
   **File › New › Project from Version Control**, URL
   `https://github.com/SimFone/BusyCall.git`, then check out your branch.
   From a terminal:
   ```
   git clone --recurse-submodules https://github.com/SimFone/BusyCall.git
   ```
2. In **Settings › Languages & Frameworks › Android SDK › SDK Tools**, tick
   **Show Package Details** and install:
   - **NDK (Side by side)** version `30.0.16248370` (must match `ndkVersion` in
     `app/build.gradle.kts`)
   - **CMake** version `3.31.6`
3. **Build › Make Project** (or Run on a connected phone).

The first build prints `Downloading baresip native libraries …` and unpacks them
into `distribution/`. Later builds skip that until the version changes.

### If the build says it couldn't download the native libraries

The release for that version doesn't exist yet: run the **Native libraries**
workflow (above), then build again.

## Building the native libraries yourself (Linux, macOS or WSL)

Not needed normally. Follow `libbaresip-android/README.md`, passing the paths on
the command line instead of editing its Makefile:

```
cd libbaresip-android
make download-sources
make debug NDK_PATH=/path/to/ndk/30.0.16248370 OUTPUT_DIR="$PWD/../distribution"
```

Then write the version from `native-libs.properties` into
`distribution/.native-libs-version`, so the Android Studio build uses your
libraries instead of downloading.

To download from somewhere other than GitHub releases, set
`busycall.nativeLibsUrl=<url of distribution.zip>` in `gradle.properties`.

## Release builds

GitHub's **App** workflow (`.github/workflows/app.yml`) runs on every push: unit tests,
240×320 screenshots of the real screens (artifact `screenshots`), lint and the release APK
(artifact `apk`). Push a tag such as `v0.1.1` to publish the signed APK as a GitHub release, which
phones update from.

- **Version:** see [Version numbers](#version-numbers) below.
- **Signing:** make one keystore and keep it safe; every update must be signed with it.
  ```
  keytool -genkeypair -v -keystore busycall-release.jks -alias busycall -keyalg RSA -keysize 4096 -validity 10000
  ```
  Add the repo secrets `BUSYCALL_KEYSTORE_BASE64` (`base64 -w0 busycall-release.jks`),
  `BUSYCALL_KEYSTORE_PASSWORD`, `BUSYCALL_KEY_ALIAS` and `BUSYCALL_KEY_PASSWORD`. To sign
  locally, put `busycall.keystore=…` and the matching `busycall.keystorePassword`,
  `busycall.keyAlias`, `busycall.keyPassword` in `~/.gradle/gradle.properties`, never in git.
  Without a keystore the build makes `app-release-unsigned.apk`.
- **Native libraries** are checked against `sha256` in `native-libs.properties`; after
  publishing new ones, copy the SHA-256 from the release notes there.
- **Lint** fails on anything new; known findings in upstream code are in `app/lint-baseline.xml`.

## Version numbers

Set them in `app/build.gradle.kts`, inside `defaultConfig { … }`:

```
versionCode = 582      // a whole number: raise it by 1 for every build you hand out
versionName = "0.1.1"  // the text people see
```

Then press **Sync Now** and build. Android Studio's **Project Structure › Default Config**
shows these fields empty: the file sets them inside `configure<ApplicationExtension> { … }`
(upstream's style), which that dialog can't read. Don't type them there, edit the file.

`versionCode` may only go up: a phone refuses an APK with a lower code than the one installed,
unless BusyCall is uninstalled first, which loses its settings. To see what a phone has:

```
adb shell dumpsys package com.busycall.app | grep version
```
