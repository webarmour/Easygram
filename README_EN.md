<p align="center">
  <img src="docs/easygram-icon.svg" alt="Easygram icon" width="144" height="144">
</p>

<h1 align="center">easygram</h1>

<p align="center">English · <a href="README.md">Русский</a></p>

<p align="center">
  <strong>Open-source Telegram client for Android featuring 60 FPS video notes, free on-device voice transcription, built-in protected connectivity, native chat export, and Material 3 Expressive design.</strong>
</p>

**Easygram** is a free, open-source **Android Telegram client (fork of official [DrKLO/Telegram](https://github.com/DrKLO/Telegram))** built on the latest **Telegram 13.5.0** codebase. It keeps the familiar speed and interface of official Telegram while adding features power users miss: a custom 60 FPS camera pipeline for crisp video notes (round videos), private offline speech-to-text without Premium, an optional built-in protected connection for restricted or unreliable networks, on-phone HTML/JSON chat export, and Material 3 Expressive visuals.

---

## Feature Summary

| Need | How Easygram Solves It |
|---|---|
| **Crisp 60 FPS video notes (circles)** | Custom `Camera2 + OpenGL ES + MediaCodec` pipeline up to `640×640 @ 60 FPS` and 2 Mbps |
| **Reliable access in restricted networks** | Built-in protected TLS 1.3 transport channel — keeps Easygram working where direct access fails |
| **Free voice transcription (no Premium)** | On-device offline ASR (English & Russian), voice-based language detection, punctuation & dictation |
| **Export chats on Android** | Export chats and media to standalone HTML or JSON directly on your phone — no Desktop required |
| **Modern Android UI** | Material 3 Expressive mode: wavy progress tracks, morphing loaders, and spring animations |
| **Everyday control & customization** | Notification mute schedules, message edit history, custom bottom bar, hide stories, music widget |

---

## Key Features

### 1. Built-in Protected Connection (Easygram Network)

Easygram includes an optional protected transport layer over **TLS 1.3**, configurable right inside **Settings → Network Settings**.

- **Works where standard connections struggle.** Stay connected, chat, and sign in reliably even on networks with connectivity restrictions or poor routing — without installing or configuring external apps.
- **Smart coexistence.** Automatically yields when you are on an unrestricted connection or using an external system network profile.
- **Ready out of the box.** Text messaging and account login work immediately, with an extended tier available for full-speed photo and video loading.

### 2. Custom Camera Pipeline: 60 FPS Video Notes on Android

On Android 9 and newer, Easygram records video notes ("round videos" / "circles") through a dedicated **Camera2 + OpenGL ES + hardware MediaCodec** pipeline (`video-message-recorder-android`), seamlessly integrated into the Telegram 13.5.0 recording UI.

- **Crisp, fluid video:** up to `640×640 @ 60 FPS`, up to 2 Mbps video bitrate, hardware H.264 (AVC High Profile) encoding, and accurate BT.709 color.
- **Device-tier presets & thermal stability:** one-tap device presets, Android ADPF performance hints, optional 30 FPS preview mode during recording, and dual-camera prewarm for instant front/rear camera switching.
- **Clean start & one-handed ergonomics:** configurable recording start delay eliminates the initial exposure flash, and camera buttons can be docked vertically on the right edge for thumb reach.
- **Shareable presets (`EGV1-...`):** export and import your entire camera configuration via a compact code.
- **Deep manual controls (Settings → Video Messages):** resolution, FPS (`24 / 30 / 60`), video/audio bitrate, bitrate mode (`VBR / CBR / CQ`), ISP controls (noise reduction, sharpness, tonemap, manual Kelvin white balance), manual exposure/ISO, antibanding (`50 / 60 Hz`), tap-to-focus & face metering, OIS/EIS stabilization, microphone source, hardware noise suppression, and AGC. Unsupported options are automatically detected per camera.

### 3. Free On-Device Voice Transcription & Dictation

Under **Settings → On-Device Processing**, Easygram runs speech recognition locally on your phone:

- **Transcribe voice messages and video notes without Telegram Premium.** Audio is processed strictly on your device and **never leaves your phone**.
- **English & Russian with voice-based language detection:** detects spoken language in a fraction of a second, adds punctuation, and splits long transcripts into readable paragraphs.
- **Flexible models & CPU modes:** choose between Lite, Optimal, Max, and official Telegram models; pick Gentle, Balanced, or Fast CPU threading so your phone stays cool.
- **On-device voice dictation:** dictate messages directly into the chat input bar (live or on release).
- **Cache-safe storage:** downloaded models are stored separately and survive Telegram cache cleanups.

### 4. Material 3 Expressive (M3E) Styling

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/m3e-preview-en-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/m3e-preview-en-light.svg">
    <img alt="Animated preview of Easygram Material 3 Expressive components" src="docs/m3e-preview-en-light.svg" width="760">
  </picture>
</p>

Available under **Settings → Material 3 Expressive**:

- Wavy progress bars and audio/voice waveform tracks;
- Shape-morphing indeterminate loaders and growing scalloped download buttons with spring completion motion;
- Morphing play/pause controls and optional haptic feedback when downloads finish.

### 5. Native Chat Export on Android

Export private chats, groups, channels, and forum topics directly from your phone — no Telegram Desktop needed:

- Export to **self-contained HTML** (viewable offline in any browser, with media) or structured **JSON**;
- Filter by date range and media types;
- Saves straight to Android Downloads.

### 6. Message Edit History & Notification Mute Schedules

- **Message edit history:** locally keeps previous versions of edited messages with a clear visual diff.
- **Notification mute schedules:** automatically silence and re-enable notifications by time of day and day of week (sleep, work, study).

### 7. Interface Customization & Everyday Polish

- **Custom bottom navigation bar:** pick visible tabs, reorder via drag-and-drop, and hide tab labels.
- **Reorderable accounts:** arrange multiple Telegram accounts in your preferred order.
- **Clean UI & smooth 120 Hz:** hide the Stories bar and optionally hide the live camera preview tile in the attachment gallery (prevents devices from dropping display refresh rate to 60 Hz).
- **Everyday conveniences:** hide keyboard on chat scroll, pick a default external gallery app, customize the photo viewer menu, switch app icons.
- **Home-screen music widget:** adaptive audio player widget styled from track album art.

---

## Frequently Asked Questions (FAQ)

**What makes Easygram different from the official Telegram Android app?**
Easygram is based on the latest official Telegram (13.5.0) and adds a custom 60 FPS video-note camera pipeline, free on-device voice transcription and dictation, a built-in protected TLS 1.3 connection, native HTML/JSON chat export on Android, notification schedules, message edit history, and Material 3 Expressive styling.

**Do I need Telegram Premium to transcribe voice messages in Easygram?**
No. Transcription runs offline directly on your Android device using downloadable local models — completely free and private.

**Does Easygram work on networks where Telegram normally has trouble connecting?**
Yes. Easygram includes an optional built-in protected connection (**Settings → Network Settings**) designed to keep messaging reliable on restricted or unstable networks without third-party apps.

**Is Easygram open-source and private?**
Yes. Easygram is licensed under GNU GPL v2+. It never collects your Telegram ID, phone number, contacts, or messages; optional anonymous crash diagnostics can be toggled off in settings.

---

## Downloads & APK Updates

Prebuilt APKs are published in **[GitHub Releases](https://github.com/webarmour/Easygram/releases)**:

- **Release** — stable channel (`io.github.webarmour.easygram`).
- **Pre-release** — beta channel (`io.github.webarmour.easygram.beta`), installable side by side with stable.

Standalone builds check [GitHub Releases](https://github.com/webarmour/Easygram/releases) directly (at most once per hour on app resume, or manually via **Settings → Check for Updates**).

---

## Source and License

Easygram is an independent open-source project and is not affiliated with the Telegram team. It is based on [Telegram for Android](https://github.com/DrKLO/Telegram). See [LICENSE](LICENSE) for full license terms.
