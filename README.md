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

## UI design system: Stealth AMOLED
- Theme: Stealth Minimal
- Appearance: true AMOLED black
- Density: balanced
- Background: `#000000`
- Surface: `#101010`
- Elevated surface: `#181818`
- Border/divider: `#292929`
- Primary text: `#FFFFFF`
- Secondary text: `#929292`
- Accent/success: `#32C878`
- Warning: `#E6AD45`
- Error: `#E05252`
- Corner radius: 12–16 dp; spacing based on an 8 dp grid
- Interactive controls: minimum 48 dp touch target
- Use Material 3 Compose components with a custom `ColorScheme` and restrained shapes/typography. Avoid gradients, glassmorphism, blur, animated backgrounds, and decorative motion.

### Compose UI structure
Use a single-activity Compose app with Navigation Compose and a small set of feature screens:
1. **Home / Stream dashboard** — connection status, selected quality profile, stream destination, large Start/Stop action, and compact health indicators.
2. **Stream setup** — RTMPS server URL and stream key fields, visibility toggle, local secure credential storage, and a connection validation action. Never log or display the full key after entry.
3. **Quality** — 720p60 Normal and 720p30 Efficiency profiles, bitrate selection, and adaptive mode. Clearly show when thermal policy changes quality.
4. **Overlays** — master enable switch, text overlay editor, static PNG/WebP image picker, position/scale/opacity controls, and a simple single-layout preview/editor. Keep preview/editor off during live streaming unless explicitly opened.
5. **Audio** — internal audio and microphone toggles, source availability explanations, and basic level indicators only when useful. Do not poll continuously when idle.
6. **Settings / Diagnostics** — thermal status, encoder state, dropped-frame/network statistics, permissions, and app information.

### Compose architecture
- Keep UI state in screen-level `ViewModel`s using `StateFlow` and immutable UI state models.
- Use unidirectional data flow: events from Compose go to ViewModels; state is collected with lifecycle-aware collection.
- Separate `ui`, `domain`, and `data` packages; keep capture/encoder/network services outside composables.
- Use Navigation Compose for Home, Setup, Quality, Overlays, Audio, and Settings.
- Use reusable components: `PrimaryActionButton`, `StatusChip`, `MetricRow`, `SettingsSection`, `QualityProfileCard`, and `OverlayLayerRow`.
- Do not keep a continuously updating preview in Compose. The streaming pipeline owns capture and encoding; UI receives low-frequency status events only.
- Keep configuration changes and navigation from accidentally restarting MediaProjection or the encoder.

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
1. Buildable Android project shell, Stealth AMOLED Compose theme, navigation shell, and CI build.
2. Home dashboard and local stream configuration UI.
3. Stable MediaProjection foreground-service lifecycle.
4. Direct hardware H.264 capture/encode path with no preview.
5. Manual RTMPS publishing and reconnect/error handling.
6. Optional internal audio and microphone, with capture limitations clearly surfaced.
7. Optional GPU text/static-image overlay compositor and a single gameplay layout.
8. Thermal-aware 60-to-30 FPS and bitrate adaptation.
9. On-device testing for PUBG, audio compatibility, dropped frames, battery drain, and sustained thermals.

## Development status
Architecture, UI design system, and roadmap documented. Streaming, RTMPS transport, audio capture, overlay composition, and on-device validation are not yet implemented.
