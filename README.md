# 8bp-EXT

An Android live pool-table overlay. It follows visible ball positions, cue direction, spin and the power rail, and draws colored collision paths with estimated stopping positions. Screen analysis is local; the app does not read game memory or automate shots.

## Install and use

1. Install the debug APK and open **8bp-EXT**. Enable **Allow overlay**.
2. Tap **Start overlay**, approve whole-screen sharing, then open the game in landscape.
3. Tracking starts automatically. Tap the floating **8** icon to expand the controls; drag it to move it. **Hide** returns the controls to the icon while tracking and paths continue.
4. Aim or pull the visible power control to update the projected shot. The visible white/red spin indicator is read automatically, including the enlarged picker. A hidden spin setting is held briefly as **last seen**.
5. **Pause** freezes the guide. **Live** resumes it. **Edit** pauses automatic corrections; **Play** returns touches to the game and resumes tracking.
6. **Menu** contains optional **Scan**, table/cue/aim/ball corrections, spin calibration, ball size, reset and stop. No Scan tap is required during ordinary live use.
7. Stop through Menu, the setup screen, the notification, or Android's sharing controls.

A dotted cyan line identifies the cue path, solid bright ball colors identify object paths, and dashed circles mark estimated resting positions. Ball rings and center dots identify detected positions. When power is unknown, dotted direction guides have no stopping markers; no full-power distance is invented. A zero/very low known power does not produce an object-ball trajectory unless it can reach contact. The simulator includes secondary collisions so multiple balls can receive paths.

## Accuracy and performance

This is a visual estimate, not a verified replica of a game's physics. Aim requires a visible aiming line or recognizable cue shaft. The power reader targets the left cue-pull rail in the supplied reference layout; unsupported or obscured controls show **?**. Ball numbers and solid/stripe markings are inferred from the standard eight-ball color scheme and visible white pattern, not read with OCR. Ambiguous or duplicate identities stay unnumbered and show ?. They are not guaranteed to match every printed number. Touching balls, motion blur, dark/green balls, stripes and other overlays can cause misses. Manual corrections remain available.

Power changes launch speed in a finite-distance equal-mass model with rolling deceleration, cushion losses, pocket openings and approximate spin response. Observed cue motion can adapt the launch-speed estimate. Friction and spin parameters remain approximate: **the app does not identify or reproduce every cue's hidden power/spin statistics**, and exact stopping positions across all cues are not guaranteed. A video reference demonstrates the desired behavior but does not establish those parameters.

Analysis runs in a bounded background loop on downsampled frames (up to 640 pixels wide). It drops old frames rather than building a queue. Updates depend on device speed and frame availability; there is no guarantee of 30/60 updates per second. Rendering stays visible between analyses. Morphology removes thin guide strokes from ball grouping. Paths are clipped around detected balls so their centers stay visible, and the dotted cyan cue line leaves gaps for reading the underlying game guideline. Keep the controls away from the playing surface. Sharing resizes across rotation and reacquires the scene automatically.

Game rules may restrict overlays; review them before use.

## Build and test

Requires JDK 17 or 21 and Android SDK platform 35. Set `ANDROID_HOME`, or create an ignored `local.properties` with `sdk.dir` (escape the drive colon on Windows).

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat assembleDebug lintDebug coreTest
.\gradlew.bat connectedDebugAndroidTest
```

On macOS/Linux use `bash ./gradlew` with the same tasks. Connected tests require an unlocked Android 13+ device/emulator; the app itself supports Android 8.0+. Tests use synthetic table graphics and actual screen-sharing consent. They exercise automatic cue acquisition, aim rotation, power/spin readings, touch pass-through, collapse/expand, pause/resume, optional refresh, editing, stop and restart.

`coreTest` includes finite-power reachability, multi-ball collision chains, spin changes, reader abstention, overlay feedback rejection, spin-picker occlusion and cue reacquisition. `check` includes it. `tools/test-core.ps1` also checks optional ignored `.local/reference/*.argb` frames. `tools/make_reference_samples.py path/to/video.mp4` generates local samples and requires OpenCV. Reference video and frames are never committed.

Build output: `app/build/outputs/apk/debug/app-debug.apk`. The shareable copy is `8bp-EXT-debug.apk` in the project folder. Both use the local Android debug key; this is a development build. GitHub Actions builds the APK, checks lint and runs host assertions. Device tests run locally.

## Assets and privacy

Editable SVG artwork: [`assets/8bp-ext-icon.svg`](assets/8bp-ext-icon.svg). The app has matching Android vector artwork and a monochrome notification icon. The application ID stays `app.pocketguide` so an APK signed with the same key updates the previous installation.

Frames are processed continuously on-device while sharing, closed after analysis, and never saved or uploaded by the app. It has no Internet permission. Only calibration and session status are stored. Debug instrumentation can save synthetic failure screenshots for developers. The reference video is a development input and is not bundled in the APK.

Capture follows [Android media projection guidance](https://developer.android.com/media/grow/media-projection), and touch pass-through uses [Android overlay window rules](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_TOUCHABLE).
