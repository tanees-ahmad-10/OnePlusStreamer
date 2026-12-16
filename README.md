# OnePlus Streamer

A lightweight native Android screen-streaming app for the OnePlus 8 IN2019 (OnePlus8VZW), with optional low-overhead overlays.

## Target stack
- Kotlin and Jetpack Compose
- Android 11 (API 30) baseline
- MediaProjection screen capture
- Hardware H.264 encoding with MediaCodec
- Manual YouTube RTMPS server URL and stream key
- Optional internal playback audio using Android AudioPlaybackCapture, where the source app permits it
- Optional microphone capture
- Thermal-aware adaptive quality

## Lightweight feature scope
- 720p60 target, with an efficiency fallback to 720p30
- Configurable bitrate, initially around 4 Mbps at 60 FPS and 2.5 Mbps at 30 FPS
- Text overlays and static PNG/WebP logo or image overlays
- One simple gameplay layout in the first release
- Preview disabled by default
- No webcam, animated overlays, transitions, filters, browser sources, or CPU video encoding in the initial release

## Capture and overlay architecture
Use MediaProjection for screen capture and MediaCodec for hardware H.264 encoding. When overlays are enabled, composite the captured screen texture and a small number of static/text overlay layers using a minimal GPU path (for example, OpenGL ES) into the encoder input surface. Avoid CPU readback, per-frame bitmap creation, repeated scaling, and unnecessary texture uploads. When overlays are disabled, bypass the compositor and use the simplest supported capture-to-encoder path. Overlay changes should update only when the user edits them, not trigger needless continuous work.

The GPU compositor has a real performance cost; overlays are optional and must be tested on the actual IN2019. Static overlays are preferred. Animated overlays are deferred.

## Thermal-conscious behavior
- Hardware encoding only; never fall back silently to CPU encoding.
- No always-on preview or decorative animation.
- Avoid busy polling, unnecessary wakeups, and background processing.
- Monitor Android thermal status where supported and reduce frame rate/bitrate progressively.
- Stop or pause safely under severe thermal pressure; do not invent fixed temperature thresholds.
- Hardware encoding and GPU composition still consume power and generate heat; no thermal outcome is guaranteed.

## Security and permissions
Never commit a real YouTube stream key. Keep credentials on-device and store them securely. Request MediaProjection consent for each capture session as required by Android. No root, bootloader unlock, flashing, or system modification is required.

## Target device
OnePlus 8 IN2019 (OnePlus8VZW), Snapdragon 865, Adreno 650, Android 11 / OxygenOS.

## Roadmap
1. Buildable Android project shell and CI build.
2. Stable MediaProjection foreground-service lifecycle.
3. Direct hardware H.264 capture/encode path with no preview.
4. Manual RTMPS publishing and reconnect/error handling.
5. Optional internal audio and microphone, with capture limitations clearly surfaced.
6. Optional GPU text/static-image overlay compositor and a single gameplay layout.
7. Thermal-aware 60-to-30 FPS and bitrate adaptation.
8. On-device testing for PUBG, audio compatibility, dropped frames, battery drain, and sustained thermals.

## Development status
Architecture and roadmap documented. Streaming, RTMPS transport, audio capture, overlay composition, and on-device validation are not yet implemented.
