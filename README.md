<div align="center">
  <img src="netlify-site/assets/favicon.svg" alt="Notch Capsule logo" width="88" height="88">
  <h1>Notch Capsule</h1>
  <p><strong>Your notch finally has a job.</strong><br>
  A tiny Dynamic Island-style pill for alerts, live call minutes, earbud and charging notices, and a neon music visualizer that borrows its colors from album art. Swipe up just under the pill to close it right away.</p>
  <p>
    <a href="https://notchcapsule.netlify.app/"><img src="https://img.shields.io/badge/Website-notchcapsule.netlify.app-7c5cff?style=for-the-badge&amp;logo=netlify&amp;logoColor=white" alt="Website: notchcapsule.netlify.app"></a>
    <a href="https://github.com/FayazAkil/notch-capsule/releases/tag/v1.4.3"><img src="https://img.shields.io/badge/Download-APK%20%C2%B7%2074%20KB-ff3dbe?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="Download the 74 KB APK"></a>
    <a href="https://github.com/FayazAkil/notch-capsule"><img src="https://img.shields.io/badge/GitHub-Source-0b0e1e?style=for-the-badge&amp;logo=github&amp;logoColor=white" alt="Source code on GitHub"></a>
  </p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&amp;logoColor=white" alt="Android 8.0 and newer">
    <img src="https://img.shields.io/badge/version-1.4.3-35f2ff" alt="Version 1.4.3">
    <img src="https://img.shields.io/badge/APK-74%20KB-ff3dbe" alt="APK size: 74 KB">
    <img src="https://img.shields.io/badge/internet%20permission-none-0b0e1e" alt="No internet permission">
    <img src="https://img.shields.io/badge/license-MIT-b8ff3d" alt="MIT license">
  </p>
</div>

---

<p align="center">
  <img src="netlify-site/assets/shots/music.webp" width="220" alt="Compact music pill with album art and ten neon bars">
  &nbsp;
  <img src="netlify-site/assets/shots/alert.webp" width="220" alt="Dynamic Island alert card with circular app picture and now label">
  &nbsp;
  <img src="netlify-site/assets/shots/call.webp" width="220" alt="Call pill with live timer and waveform">
</p>

## Live

| | |
|---|---|
| **Website** | [notchcapsule.netlify.app](https://notchcapsule.netlify.app/) |
| **GitHub** | [FayazAkil/notch-capsule](https://github.com/FayazAkil/notch-capsule) |
| **Release** | [v1.4.3](https://github.com/FayazAkil/notch-capsule/releases/tag/v1.4.3) |
| **Direct APK** | [NotchCapsule.apk](https://github.com/FayazAkil/notch-capsule/releases/download/v1.4.3/NotchCapsule.apk) |
| **Version** | 1.4.3 (code 9) |
| **APK size** | 75,436 bytes (74 KB) |
| **SHA-256** | `5d8d38f643b66014918845e677b0153106e80564160576bfc2bc8d321ea46eb9` |
| **Package** | `com.notchcapsule.app` |

Notch Capsule is a tiny, root-free Android app for the Samsung Galaxy A17 and other Android 8.0+ phones. It uses Android's own APIs only: no Gradle build, no AndroidX, no third-party libraries, no image assets, and no internet permission. Version 1.4.3 adds no new permissions.

## Features

### Compact Dynamic Island pill
- The idle pill is 126×37 dp at the notch. Call and music stay compact (186×40 dp and 190×42 dp).
- Alerts use a 296×60 dp black island card placed just below the cutout, with a 40 dp circular app or contact picture, a 16 dp app badge when a contact picture exists, 15.2 sp title, 12.8 sp message and a small “now” label. Text never sits behind the camera.
- Earbud and charging notices use a 228×56 dp two-line live-activity pill below the cutout: a blue-tinted circular earbud badge for earbuds, or a green charge ring with a bolt for charging. Each has an 11.4 sp small label and a 16.4 sp bold value.
- **Calls** override everything. An incoming call shows a green phone icon, “Incoming call”, and a moving waveform. Once you answer, a live timer counts the minutes and the waveform keeps moving.
- **Earbuds and headphones** raise a short two-line “Earbuds / Connected” or “Headphones / Connected” live-activity pill with a circular earbud badge below the notch for about five seconds when an audio headset connects.
- **Charging** shows a green charge ring with a bolt, then “Charging” and the percentage below the notch for about five seconds when you plug in, and hides when you unplug.
- **Alerts** open below the notch as a black island card: circular app or contact picture with an optional small app badge, bold title, readable message and “now” label. Each stays for about four seconds; up to six wait in line.
- **Music** keeps the album art and ten neon bars, with colors and glow taken from the cover.
- Priority is call, alert, notice, then music. Music returns by itself when a call, alert or notice finishes.
- The call, earbud and charging states use the phone's audio mode, audio device callback and battery broadcast. They need no phone, Bluetooth or battery permission.

### Swipe up to close
Need the notch back now? Swipe up on the small invisible strip just under the pill.

- The pill slides up and closes in about 130 ms.
- Queued alerts are cleared. Swiping during a call hides it until that call ends or a new call starts. A notice is dismissed for its current display.
- Dismissed music stays hidden for that track or play session. It returns on the next song, after pause and play, or with **Test music**.
- The strip exists only while the pill is visible. Taps outside it pass through to the app underneath.
- The strip stays until your finger lifts, so the rest of the swipe cannot scroll the app below.

### Neon music visualizer
While a media session is playing, the compact pill stays open around the notch, even when the music app is in the background.

- Album art sits on the left; ten neon bars dance on the right.
- Colors and glow come from the current album art.
- With the optional audio permission, bar heights follow the real system output mix. Without it, or when no usable signal is available, a beat-driven fallback keeps the show alive.
- No album art? A neon gradient tile and a default palette step in.
- When music pauses, the bars settle and the pill closes slowly after about three seconds. Play again and it returns.

### Background service and watchdog
A small foreground service keeps the capsule alive while music plays in the background. A check every 2.5 seconds re-shows the capsule if Android drops a callback or the screen was locked. After unlock, the active call, notice or music state is restored.

### Quiet where it matters
- Hides on the lock screen.
- Skips alerts when Do Not Disturb is on.
- Ignores ongoing, media-control and group-summary notifications.
- Does not replay old notifications when it connects.
- Does not read screen content through Accessibility.

### Honest setup screen
If Android stops the capsule service while the settings switch still looks on, the app says so and shows a **Fix** button. Tap it, flip the Accessibility switch off and on, and the capsule reconnects. No mystery errors.

The **Try it** row has five previews: **Test alert**, **Test music**, **Test call**, **Test earbuds** and **Test charging**.

## Screenshots

| Setup | Compact alert | Live call |
| :---: | :---: | :---: |
| <img src="netlify-site/assets/shots/setup.webp" width="210" alt="Setup screen with all four rows on and five test buttons"> | <img src="netlify-site/assets/shots/alert.webp" width="210" alt="Dynamic Island alert card with circular app picture and now label"> | <img src="netlify-site/assets/shots/call.webp" width="210" alt="Call pill with live timer and waveform"> |
| **Four switches. Zero root.** | **All alerts. Big and clear.** | **It counts the minutes for you.** |

| Music | Earbuds | Charging |
| :---: | :---: | :---: |
| <img src="netlify-site/assets/shots/music.webp" width="210" alt="Compact music pill with album art and ten neon bars"> | <img src="netlify-site/assets/shots/earbuds.webp" width="210" alt="Live-activity pill with circular earbud badge and Earbuds Connected"> | <img src="netlify-site/assets/shots/charging.webp" width="210" alt="Live-activity pill with green charge ring, bolt and Charging 100%"> |
| **Neon bars that move.** | **Earbuds in. Pill says hello.** | **Plugged in. Lit up.** |

## Install

1. Open [the v1.4.3 release](https://github.com/FayazAkil/notch-capsule/releases/tag/v1.4.3) and download **NotchCapsule.apk**, or use the [direct APK link](https://github.com/FayazAkil/notch-capsule/releases/download/v1.4.3/NotchCapsule.apk).
2. Open the downloaded `NotchCapsule.apk`. If Android asks, allow **Install unknown apps** for your browser or Files app.
3. Open **Notch Capsule** and turn on the setup rows in order:

   | Row | Where | Needed? |
   |---|---|---|
   | **Notifications** | Allow *Notch Capsule alerts and music* | Required. Reads new alerts and the now-playing track. |
   | **Above the status bar** | Settings → Accessibility → Installed apps → **Notch Capsule overlay** → On | Recommended. Draws above the status bar and over the notch. |
   | **Draw over other apps** | App info → Draw over other apps | Optional fallback. The pill then sits under the status bar. |
   | **Reactive audio bars** | Allow the permission Android labels *Microphone* | Optional. Reads the system audio-output meter only. Nothing is recorded. |

   If the Accessibility switch is greyed out: App info → three dots (⋮) → **Allow restricted settings**, then try again.

4. Tap **Test alert**, **Test music**, **Test call**, **Test earbuds** and **Test charging** to check every mode.
5. On Samsung phones, open Recents → Notch Capsule icon → **Keep open**, and set Battery to **Unrestricted** if One UI still closes background apps.

> **Why does it need Accessibility?** The service has one job: draw the pill above the status bar. It is configured only for window state changes and does not read screen content. The *Draw over other apps* fallback still works if you prefer not to use Accessibility.

## How it works

| Piece | Role |
|---|---|
| `CapsuleNotificationListener` | Listens for new notifications and connects `MusicMonitor` to active media sessions. |
| `MusicMonitor` | Polls active media sessions every 2.5 s, reads metadata, and loads album art off the UI thread. |
| `StatusMonitor` | Polls the phone audio mode for calls, listens for audio-device connections, and reads the sticky battery broadcast. Uses only permission-free signals. |
| `CapsuleAccessibilityService` | Hosts the overlay above the status bar and the camera cutout. |
| `CapsuleForegroundService` | Keeps the app process alive with a low-priority notification while music plays. |
| `CapsuleController` | Owns state: alerts, calls, notices, music priority, timers, swipe dismissal, charging state, previews, and host fallback. |
| `CapsuleView` | Draws the island pill, call timer and waveform, charging ring and earbud badge notices, alert card with circular art and app badge, album art, neon bars, and animations on one custom `View`. |
| `CapsuleSwipeView` | Invisible touch strip that catches swipe-up gestures only while the pill is visible. |
| `AudioSpectrumSource` | Optional system output-level meter using `Visualizer(0)`, with a fallback animator. |
| `ArtworkPalette` | Builds the music palette from album art colors. |

The app has no `INTERNET` permission. Notification text and album art are used only to draw the pill and are never stored or uploaded. Call, earbud and charging states are read from local system signals and are not stored.

## Project structure

```text
app/
  src/main/
    AndroidManifest.xml
    java/com/notchcapsule/app/   Native Java app (15 small classes)
    res/                         Layout, strings, colors, vector drawables
build-apk.sh                     Direct SDK build: aapt2 → javac → d8 → zipalign → apksigner
netlify-site/                    Static landing page for notchcapsule.netlify.app
  index.html
  assets/styles.css
  assets/app.js
  assets/shots/*.webp
  NotchCapsule.apk               APK served by the download button
  _headers                       CSP, security and download headers
netlify.toml                     Netlify publish folder: netlify-site
screenshots/                     Raw phone screenshots for v1.4.3
README.md
LICENSE
```

## Build from source

You need JDK 17 and these Android SDK packages:

- `platforms;android-36`
- `build-tools;36.0.0`
- `platform-tools`

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17
./build-apk.sh
```

The script calls `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner` directly. It needs no Gradle download. The APK is written to `dist/NotchCapsule-v1.4.3.apk`.

The build is debug-signed for sideloading. The signing key is generated once at `.build-key/debug.keystore` and is not tracked in Git. Keep the same key to install updates over older versions.

## Landing page

The site in `netlify-site/` is made for **[notchcapsule.netlify.app](https://notchcapsule.netlify.app/)**.

- Plain HTML, CSS, and JavaScript. No build step.
- `netlify.toml` sets `publish = "netlify-site"`.
- `netlify-site/_headers` adds a Content Security Policy, security headers, the APK content type, and cache rules.
- The page links to the GitHub repository in the header, install card, FAQ, download section, and footer.
- To deploy manually, drag the `netlify-site` folder into [Netlify Drop](https://app.netlify.com/drop).
- When you release a new APK, replace `netlify-site/NotchCapsule.apk` and update the version, size, hash, and `?v=` download links in `netlify-site/index.html`.

Local preview:

```bash
python3 -m http.server 3001 --directory netlify-site
```

## Known limits

- Android does not let a normal app read another player's private audio session. The bars use the global output mix (`session 0`) with the optional `RECORD_AUDIO` permission, so they mix all sound playing on the phone. Some phone makers block output-mix capture or return silence; the fallback bars then animate instead.
- Call, earbud and charging indicators were checked on an Android 11 emulator. Real SIM calls, real earbuds and the Samsung Galaxy A17 were not tested.
- Without Accessibility, the overlay sits under the status bar. That is an Android rule, not an app setting.
- The pill is display-only. Tapping it does nothing. While it is visible, a small invisible strip under it catches an upward swipe; other touches pass through, and the strip is removed when the pill closes.
- The app hides on the lock screen by design.
- Built for the Samsung Galaxy A17 and One UI 8.5, but works on other Android 8.0+ phones. Settings labels can differ a little by model and software version.

## License

[MIT](LICENSE) © Notch Capsule. Not affiliated with Samsung or Google.
