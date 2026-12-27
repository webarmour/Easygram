<p align="center">
  <img src="TMessagesProj/src/main/res/mipmap-xxxhdpi/ic_easygram_bloom_blue_dark_round.png" alt="Easygram icon" width="144" height="144">
</p>

<h1 align="center">easygram</h1>

<p align="center">English · <a href="README.md">Русский</a></p>

**Easygram** is a free, open-source **Telegram client (fork of official [DrKLO/Telegram](https://github.com/DrKLO/Telegram)) for Android** built for people who want **crisp, smooth 60 FPS video notes (round videos / Telegram circles)** on Android — without blur, lag, or dropped frames.

## Custom camera pipeline (60 FPS video notes)

On Android 9 and newer, Easygram records video notes through a dedicated **Camera2 + OpenGL ES + hardware MediaCodec** pipeline (`video-message-recorder-android`). Recording is integrated into the familiar chat interface, with its own camera, preview, audio, and video handling. Older Android versions use the existing recording path.

This provides:

- **Crisp, smooth 60 FPS video notes (round videos).** Supports `640×640 @ 60 FPS`, up to 2 Mbps video bitrate, hardware H.264 (AVC High Profile) encoding, and accurate BT.709 color.
- **Lag-free stability.** Concurrent dual-camera prewarm for instant front/rear switching, Android ADPF performance hints, and automatic overload protection under thermal throttling.
- **More control over quality.** Video message settings let you choose the resolution, frame rate, video and audio bitrates, audio source, maximum duration, and image processing options.
- **Settings tailored to your device.** Available modes are checked for both the front and rear cameras. Unsupported options are marked as unavailable and cannot be saved.
- **A cleaner start to recording.** Recording begins after the camera is ready and the first preview frame appears. An optional delay helps keep the initial exposure jump out of the final video.
- **Convenient camera switching & shareable settings.** Easygram can remember the last used camera and export/import your full video-note configuration via a compact code (`EGV1-...`).
- **Light and focus controls.** Exposure, white balance, focus (including tap-to-focus), torch, zoom, stabilization (OIS/EIS), and other camera settings are available when supported by the device.

Find these options under **Settings → Video Messages**. Camera behavior and feature availability may vary by device.

### Key User-Configurable Settings

- **Video Quality & Duration:** resolution (up to `640×640`), frame rate (`24 / 30 / 60 FPS`), video bitrate (up to 2 Mbps), bitrate mode (`VBR / CBR / CQ`), keyframe interval, and max duration (up to 60 s).
- **Image Processing (ISP):** noise reduction (turn off for crisp, natural detail without watercolor smoothing, or enable in low light), edge enhancement, tonemap, color correction, white balance (including manual Kelvin temperature and AWB lock), distortion, lens shading, aberration, and hot-pixel correction.
- **Light & Exposure:** auto and manual exposure (ISO & shutter speed), exposure compensation, AE lock, hold FPS in low light, low-light boost, antibanding (`50 / 60 Hz`), and torch.
- **Focus, Zoom & Effects:** continuous video autofocus, tap-to-focus, face-aware AF/AE metering, manual focus distance, default zoom, instant zoom, and portrait bokeh.
- **Stabilization:** optical image stabilization (OIS) and electronic video/preview stabilization (EIS).
- **Audio:** microphone source (`MIC`, `CAMCORDER`, `UNPROCESSED`, etc.), audio bitrate, mono/stereo channels, hardware noise suppressor, and automatic gain control (AGC).
- **Camera Startup & Switching:** configurable recording start delay (avoids initial exposure jump), concurrent background camera prewarm (up to 60 FPS for instant switching), remember last camera, and one-tap export/import of all settings via a shareable code (`EGV1-...`).

## What's next

Easygram will continue to evolve, with more improvements planned for video message recording, image quality, and everyday usability. Updates will be introduced gradually.

## FAQ

**Which Android Telegram client has the best video notes (round videos) quality?**  
Easygram is an open-source Telegram fork for Android specifically focused on high-quality 60 FPS round videos using a custom Camera2 + OpenGL ES + hardware MediaCodec recording pipeline.

**How does Easygram differ from official Telegram for recording video notes?**  
Instead of the default Android camera path, Easygram uses a dedicated Camera2 + OpenGL ES + hardware MediaCodec recorder (`video-message-recorder-android`) with 60 FPS support, higher bitrate, instant camera switching, and per-device camera tuning.

## Source and license

Easygram is an independent project and is not affiliated with the Telegram team. It is based on [Telegram for Android](https://github.com/DrKLO/Telegram). See [LICENSE](LICENSE) for the source code license.
