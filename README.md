# Pocket Guide

An Android floating pool-table guide built with Java and native Android views. It estimates cue, object-ball and rebound paths from a screen scan or manual calibration.

## Build and test

Requires JDK 17 or 21 and Android SDK platform 35. Set `ANDROID_HOME`, or create an ignored `local.properties` containing `sdk.dir` (escape the drive colon on Windows).

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat assembleDebug lintDebug coreTest
.\gradlew.bat connectedDebugAndroidTest
```

On macOS/Linux, use `bash ./gradlew` with the same tasks. Device tests require an unlocked Android 13+ device or emulator and grant overlay/notification access for the test app. They use synthetic table graphics and the actual system screen-sharing consent flow. No game installation is required. The app supports Android 8.0 (API 26) and newer; the current device test setup requires API 33+.

APK: `app/build/outputs/apk/debug/app-debug.apk`. Install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. This is a development APK signed with the local Android debug key, not a release artifact.

`coreTest` runs deterministic collision, rebound, pocket, spin and vision assertions on the host JVM. `check` includes it. `tools/test-core.ps1` also runs the same tests and any optional ignored `.local/reference/*.argb` samples. `tools/make_reference_samples.py path/to/video.mp4` creates those local samples and requires Python with OpenCV. User video and reference frames are excluded from Git.

GitHub Actions builds the debug APK, checks lint and runs core assertions on pushes and pull requests. Connected device tests run locally.

## Use

1. Install and open Pocket Guide. Grant **Allow overlay**.
2. Tap **Start overlay** and approve whole-screen sharing, then open the game in landscape. Every new session needs fresh consent.
3. Tap **Scan** after the balls stop. The guide hides briefly while reading the screen. Verify all detected rings and the cue marker.
4. Use **Table** to mark the inner top-left and bottom-right felt edges if automatic detection fails. Calibration is saved for the current aspect ratio.
5. Use **Cue**, **Ball**, **Remove** and **Size** to correct the detected positions and radius. **Aim** changes the shot direction. Drag the GUIDE grip to move controls; **Hide** compacts them.
6. Use **Spin** to enter tip offset manually, or **Read spin** to calibrate the full spin widget before scanning its red marker. Top is follow and bottom is draw.
7. Tap **Play** to pass table touches through to the game. **Edit** resumes editing. Scan again after every shot.
8. Stop through the expanded controls, the session notification, the setup screen, or Android's screen-sharing controls.

Solid lines show the cue path, dashed lines the object path, and dotted lines the cue's estimated deflection. Distances use cue-ball diameters. A display size/orientation change resizes sharing, clears the current ball positions, and returns to Play mode. Scan again after rotating.

## Limits and privacy

The app requests screen capture and display-over-other-apps access. Captured images are processed locally on demand, closed after analysis, and never saved or uploaded. The app has no Internet permission. Only table/spin calibration and the latest session status are stored in preferences.

Detection is heuristic and expects a clear teal/green landscape table. Touching balls, aim lines, green balls that blend into the felt, stripes, pockets and game effects can confuse it. Labels identify approximate colors, not verified ball numbers. Use manual corrections when needed.

Physics assumes equal circular balls with idealized cushion reflections and six pocket mouths. Spin is a bounded visual approximation; shot power, friction, throw and detailed pocket jaws are omitted. Paths are estimates and do not automate shots. Check the game's rules before using an overlay.

The capture lifecycle follows [Android media projection guidance](https://developer.android.com/media/grow/media-projection). Play mode uses Android's [overlay touch pass-through rules](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_TOUCHABLE); some games may reject all overlay touches or hide overlays.
