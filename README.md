<div align="center">
  <img src="netlify-site/assets/favicon.svg" alt="Notch Capsule logo" width="88" height="88">
  <h1>Notch Capsule</h1>
  <p><strong>Your notch finally has a job.</strong><br>
  New alerts unfold from the camera cutout and close by themselves. Music turns the pill into a neon visualizer that borrows its colors from album art. Swipe up just under the notch to close it right away.</p>
  <p>
    <a href="https://notchcapsule.netlify.app/"><img src="https://img.shields.io/badge/Website-notchcapsule.netlify.app-7c5cff?style=for-the-badge&amp;logo=netlify&amp;logoColor=white" alt="Website: notchcapsule.netlify.app"></a>
    <a href="https://notchcapsule.netlify.app/NotchCapsule.apk"><img src="https://img.shields.io/badge/Download-APK%20%C2%B7%2066%20KB-ff3dbe?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="Download the 66 KB APK"></a>
  </p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&amp;logoColor=white" alt="Android 8.0 and newer">
    <img src="https://img.shields.io/badge/version-1.3.1-35f2ff" alt="Version 1.3.1">
    <img src="https://img.shields.io/badge/APK-66%20KB-ff3dbe" alt="APK size: 66 KB">
    <img src="https://img.shields.io/badge/internet%20permission-none-0b0e1e" alt="No internet permission">
    <img src="https://img.shields.io/badge/license-MIT-b8ff3d" alt="MIT license">
  </p>
</div>

---

<p align="center">
  <img src="netlify-site/assets/shots/music-demo.webp" width="240" alt="Notch Capsule music visualizer above the setup screen">
  &nbsp;
  <img src="netlify-site/assets/shots/alert-over-music.webp" width="240" alt="A notification alert expanded from the notch">
  &nbsp;
  <img src="netlify-site/assets/shots/music-notification-art.webp" width="240" alt="Music capsule colors taken from album art">
</p>

## Live

| | |
|---|---|
| **Website** | [notchcapsule.netlify.app](https://notchcapsule.netlify.app/) |
| **Direct APK** | [NotchCapsule.apk](https://notchcapsule.netlify.app/NotchCapsule.apk) |
| **Version** | 1.3.1 (code 5) |
| **APK size** | 67,174 bytes (66 KB) |
| **SHA-256** | `473fb0c7b157a1d16a076d3c8564d6249c0fa4c08718ee6310fa6f68e3af9463` |
| **Package** | `com.notchcapsule.app` |

Notch Capsule is a tiny, root-free Android app for the Samsung Galaxy A17 and other Android 8.0+ phones. It uses Android's own APIs only: no Gradle build, no AndroidX, no third-party libraries, no image assets, and no internet permission.

## Features

### Notification capsules
A new alert expands from the notch as a rounded card with the app icon, app name, title, and text. It stays for about four seconds, then tucks itself back in. Up to six alerts wait in line, one after another.

### Swipe up to close
Need the notch back now? Swipe up on the small invisible strip just under the capsule.

- The capsule slides up and closes in about 130 ms.
- Queued alerts and their timers are cleared.
- Dismissed music stays hidden for that track or play session. It returns on the next song, after pause and play, or with **Test music**.
- New alerts still appear.
- The strip exists only while the capsule is visible. Taps outside it pass through to the app underneath.
- The strip stays until your finger lifts, so the rest of the swipe cannot scroll the app below.

### Neon music visualizer
While a media session is playing, the pill stays open around the notch, even when the music app is in the background.

- Album art sits on the left; ten neon bars dance on the right.
- Colors and glow come from the current album art.
- With the optional audio permission, bar heights follow the real system output mix. Without it, or when no usable signal is available, a beat-driven fallback keeps the show alive.
- No album art? A neon gradient tile and a default palette step in.
- When music pauses, the bars settle and the capsule closes slowly after about three seconds. Play again and it returns.

### Background service and watchdog
A small foreground service keeps the capsule alive while music plays in the background. A check every 2.5 seconds re-shows the capsule if Android drops a callback or the screen was locked.

### Quiet where it matters
- Hides on the lock screen.
- Skips alerts when Do Not Disturb is on.
- Ignores ongoing and media-control notifications.
- Does not replay old notifications when it connects.
- Does not read screen content through Accessibility.

### Honest setup screen
If Android stops the capsule service while the settings switch still looks on, the app says so and shows a **Fix** button. Tap it, flip the Accessibility switch off and on, and the capsule reconnects. No mystery errors.

## Screenshots

| Setup | Alerts | Queue |
| :---: | :---: | :---: |
| <img src="netlify-site/assets/shots/setup.webp" width="210" alt="Setup screen with all four rows on"> | <img src="netlify-site/assets/shots/alert-over-music.webp" width="210" alt="Alert capsule with a message from Maya"> | <img src="netlify-site/assets/shots/alert-queue.webp" width="210" alt="Second alert waiting in line"> |
| **Four switches. Zero root.** | **Maya texted. The notch made it an event.** | **Sam can wait his turn.** |

| Test music | Album-art colors | Real audio bars |
| :---: | :---: | :---: |
| <img src="netlify-site/assets/shots/music-demo.webp" width="210" alt="Demo music visualizer on the setup screen"> | <img src="netlify-site/assets/shots/music-notification-art.webp" width="210" alt="Capsule colored pink and orange from album art"> | <img src="netlify-site/assets/shots/music-real.webp" width="210" alt="Capsule with green and yellow bars from real audio"> |
| **Test music, full volume.** | **Cover art picks the colors.** | **Real bars from real audio.** |

## Install

1. Open [notchcapsule.netlify.app](https://notchcapsule.netlify.app/) on your phone and tap **Download APK**, or use the [direct APK link](https://notchcapsule.netlify.app/NotchCapsule.apk).
2. Open the downloaded `NotchCapsule.apk`. If Android asks, allow **Install unknown apps** for your browser or Files app.
3. Open **Notch Capsule** and turn on the setup rows in order:

   | Row | Where | Needed? |
   |---|---|---|
   | **Notifications** | Allow *Notch Capsule alerts and music* | Required. Reads new alerts and the now-playing track. |
   | **Above the status bar** | Settings → Accessibility → Installed apps → **Notch Capsule overlay** → On | Recommended. Draws above the status bar and over the notch. |
   | **Draw over other apps** | App info → Draw over other apps | Optional fallback. The capsule then sits under the status bar. |
   | **Reactive audio bars** | Allow the permission Android labels *Microphone* | Optional. Reads the system audio-output meter only. Nothing is recorded. |

   If the Accessibility switch is greyed out: App info → three dots (⋮) → **Allow restricted settings**, then try again.

4. Tap **Test alert** and **Test music** to check the capsule.
5. On Samsung phones, open Recents → Notch Capsule icon → **Keep open**, and set Battery to **Unrestricted** if One UI still closes background apps.

> **Why does it need Accessibility?** The service has one job: draw the capsule above the status bar. It is configured only for window state changes and does not read screen content. The *Draw over other apps* fallback still works if you prefer not to use Accessibility.

## How it works

| Piece | Role |
|---|---|
| `CapsuleNotificationListener` | Listens for new notifications and connects `MusicMonitor` to active media sessions. |
| `MusicMonitor` | Polls active media sessions every 2.5 s, reads metadata, and loads album art off the UI thread. |
| `CapsuleAccessibilityService` | Hosts the overlay above the status bar and the camera cutout. |
| `CapsuleForegroundService` | Keeps the app process alive with a low-priority notification while music plays. |
| `CapsuleController` | Owns state: alert queue, music, screen on/off, swipe dismissal, music suppression, and host fallback. |
| `CapsuleView` | Draws the pill, alert cards, album art, neon bars, and animations on one custom `View`. |
| `CapsuleSwipeView` | Invisible touch strip that catches swipe-up gestures only while the capsule is visible. |
| `AudioSpectrumSource` | Optional system output-level meter using `Visualizer(0)`, with a fallback animator. |
| `ArtworkPalette` | Builds the capsule palette from album art colors. |

The app has no `INTERNET` permission. Notification text and album art are used only to draw the capsule and are never stored or uploaded.

## Project structure

```text
app/
  src/main/
    AndroidManifest.xml
    java/com/notchcapsule/app/   Native Java app (14 small classes)
    res/                         Layout, strings, colors, vector drawables
build-apk.sh                     Direct SDK build: aapt2 → javac → d8 → zipalign → apksigner
netlify-site/                    Static landing page deployed at notchcapsule.netlify.app
  index.html
  assets/styles.css
  assets/app.js
  assets/shots/*.webp
  NotchCapsule.apk               APK served by the download button
  _headers                       CSP, security and download headers
netlify.toml                     Netlify publish folder: netlify-site
screenshots/                     Raw phone screenshots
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

The script calls `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner` directly. It needs no Gradle download. The APK is written to `dist/NotchCapsule-v1.3.1.apk`.

The build is debug-signed for sideloading. The signing key is generated once at `.build-key/debug.keystore` and is not tracked in Git. Keep the same key to install updates over older versions.

## Landing page

The site in `netlify-site/` is live at **[notchcapsule.netlify.app](https://notchcapsule.netlify.app/)**.

- Plain HTML, CSS, and JavaScript. No build step.
- `netlify.toml` sets `publish = "netlify-site"`.
- `netlify-site/_headers` adds a Content Security Policy, security headers, the APK content type, and cache rules.
- To deploy manually, drag the `netlify-site` folder into [Netlify Drop](https://app.netlify.com/drop).
- When you release a new APK, replace `netlify-site/NotchCapsule.apk` and update the version, size, hash, and `?v=` download links in `netlify-site/index.html`.

Local preview:

```bash
python3 -m http.server 3001 --directory netlify-site
```

## Known limits

- Android does not let a normal app read another player's private audio session. The bars use the global output mix (`session 0`) with the optional `RECORD_AUDIO` permission, so they mix all sound playing on the phone. Some phone makers block output-mix capture or return silence; the fallback bars then animate instead.
- Without Accessibility, the overlay sits under the status bar. That is an Android rule, not an app setting.
- The capsule is display-only. Tapping it does nothing. While it is visible, a small invisible strip under it catches an upward swipe; other touches pass through, and the strip is removed when the capsule closes.
- The app hides on the lock screen by design.
- Built for the Samsung Galaxy A17 and One UI 8.5, but works on other Android 8.0+ phones. Settings labels can differ a little by model and software version.

## License

[MIT](LICENSE) © Notch Capsule. Not affiliated with Samsung or Google.
