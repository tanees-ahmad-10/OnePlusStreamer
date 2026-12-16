# OnePlus Streamer

A lightweight native Android streaming studio for the OnePlus 8 IN2019 (OnePlus8VZW), focused on gameplay streaming with optional static overlays.

## V1 product decisions

| Area | V1 decision |
|---|---|
| Target device | OnePlus 8 IN2019, Snapdragon 865 / Adreno 650 |
| OS baseline | Android 11 / API 30 |
| Language and UI | Kotlin, Jetpack Compose, Material 3 |
| Theme | Stealth Minimal, pure AMOLED black, balanced density |
| Navigation | Bottom navigation |
| Capture | Android MediaProjection |
| Video codec | Hardware H.264 via MediaCodec |
| Resolutions | Selectable 480p, 720p, 1080p |
| Frame rates | 30 FPS and 60 FPS where supported |
| Audio | Internal playback audio plus optional microphone |
| Destination | YouTube RTMPS, manual server URL and stream key |
| Overlays | Text and static PNG/WebP; configure before streaming only |
| Network interruptions | Automatic reconnect |
| Severe thermal status | Continue with persistent warning; offer quality reduction |
| Screen awake | Keep screen awake during active streaming |
| Session history | Store session statistics locally |
| Root | Not required; no bootloader or system modification |

## Stealth AMOLED design system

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
- Minimum interactive touch target: 48 dp
- Use Material 3 components with a custom dark color scheme. Avoid gradients, blur, glassmorphism, animated backgrounds, and decorative motion.

## Navigation and screens

Use bottom navigation with three top-level destinations: **Home**, **Studio**, and **Settings**. Studio contains the setup sections.

1. **Home** — stream state, destination readiness, selected quality, Start/Stop action, and compact network/encoder/thermal indicators.
2. **Studio / Stream setup** — manual RTMPS URL, masked stream-key entry, secure local credential storage, and configuration validation.
3. **Studio / Quality** — selectable 480p, 720p and 1080p output, 30/60 FPS where supported, bitrate controls, and efficiency mode.
4. **Studio / Overlays** — pre-stream editor for text and static PNG/WebP assets; configure position, size, opacity and visibility. Lock overlay configuration while live. No animated overlays in V1.
5. **Studio / Audio** — internal audio and optional microphone controls, mute control, and clear explanation when playback capture is blocked by the source app.
6. **Settings** — screen-awake preference (enabled by default during streaming), local session history, permissions, and diagnostics.

## Proposed initial quality profiles

These are starting points for device testing, not guaranteed sustainable performance or YouTube recommendations.

| Profile | Output size | FPS | Initial bitrate |
|---|---:|---:|---:|
| Low | 854×480 | 30 | 1.5 Mbps |
| Balanced | 1280×720 | 60 | 4 Mbps |
| High | 1920×1080 | 30 | 5 Mbps |
| High FPS | 1920×1080 | 60 | 8 Mbps |

Expose supported profiles based on actual encoder capabilities. If a profile is unsupported or unstable, explain why and offer a lower profile. 1080p60 is experimental on this device while PUBG is running and must not be promised as thermally sustainable.

## Architecture

- Single-activity Compose application with Navigation Compose.
- Screen-level ViewModels expose immutable UI state through StateFlow; use lifecycle-aware collection and unidirectional data flow.
- Separate `ui`, `domain`, `data`, and `streaming` packages.
- Keep MediaProjection, MediaCodec, audio capture, muxing and RTMPS networking outside composables and off the main thread.
- Keep capture/encoder lifecycle independent of navigation and configuration changes.
- UI receives low-frequency status/statistics updates, never per-frame updates.
- Keep stream credentials out of logs, analytics and repository files. Store locally using Android-backed secure storage where feasible.

## Capture, audio and overlays

- Use MediaProjection for screen capture and MediaCodec hardware H.264 encoding.
- Internal audio uses Android AudioPlaybackCapture where supported (Android 10+); capture is subject to source-app usage, policy and opt-out restrictions. Do not promise that every game permits capture.
- Microphone capture is optional and permission-gated. Audio mixing and synchronization must be tested on Android 11.
- Overlay editing is only available before a stream starts. Freeze the selected overlay layout for the active session.
- When overlays are enabled, composite the captured screen texture and a small number of text/static image layers using a minimal GPU path (for example, OpenGL ES) into the encoder input surface.
- Avoid CPU readback, per-frame bitmap creation, repeated scaling, and unnecessary texture uploads. When overlays are disabled, bypass the compositor.
- Overlay preview/editor is not continuously rendered during live streaming. No webcam, animated overlays, transitions, filters or browser sources in V1.

## RTMPS and network recovery

- User supplies the YouTube RTMPS ingest URL and stream key manually.
- Never commit a real stream key or include it in logs.
- Implement bounded automatic reconnect with backoff, visible reconnect state, and a clear Stop action.
- Distinguish network disconnects, server rejection, encoder failure and user cancellation.
- Do not claim a stream is live until the RTMPS publishing handshake succeeds.
- Preserve stream-session statistics across reconnect attempts where practical.

## Thermal and battery policy

- Hardware video encoding only; never silently fall back to CPU encoding.
- No always-on preview, decorative animation, busy polling or unnecessary wakeups.
- Monitor Android thermal status where available and display a persistent warning under severe thermal pressure.
- Per the V1 decision, do not automatically stop solely because Android reports severe thermal status. Continue while the OS permits it, warn clearly, and offer a one-tap quality reduction. Respect system/service failures and user Stop action.
- Do not invent fixed temperature thresholds or promise that the phone will remain cool. Hardware encoding and GPU composition still consume power and generate heat.
- Keep the screen awake only while actively streaming, using a lifecycle-safe screen-awake mechanism; release it on stop or failure.

## Local session history

Store a concise local record per session: start/end time, duration, selected resolution/FPS, approximate bitrate, reconnect count, dropped-frame/network statistics where measurable, and thermal warning events. Do not store stream keys, captured screen content, microphone audio or gameplay recordings. Provide a clear way to clear session history.

## Permissions and device safety

- No root, bootloader unlock, flashing or system modification.
- Request MediaProjection consent for each capture session as required by Android.
- Request microphone permission only when microphone input is enabled.
- Use an appropriate foreground service and persistent notification while streaming.
- Handle rotation, app backgrounding, projection revocation, process/service failure and Android 11 lifecycle restrictions.
- Keep screen-awake behavior scoped to active streaming.

## Development blueprint

1. **Project foundation:** Gradle project, Android manifest, Compose Material 3 Stealth theme, bottom navigation, CI build.
2. **UI and local configuration:** Home dashboard, setup/quality/audio/overlay/settings screens, secure local preferences and session-history data model.
3. **Capture lifecycle:** MediaProjection consent, foreground service, rotation handling, projection revocation and clean stop.
4. **Video pipeline:** Query MediaCodec capabilities; implement hardware H.264 input surface and test 480p/720p/1080p profiles without network output.
5. **RTMPS publishing:** Mux encoded H.264 and AAC, publish to manual RTMPS endpoint, implement bounded reconnect and error reporting.
6. **Audio:** Internal playback capture and optional microphone, permissions, mixing, synchronization and compatibility diagnostics.
7. **Overlay compositor:** Pre-stream editor and minimal GPU text/static-image composition; bypass compositor when disabled.
8. **Adaptive operation:** Thermal warning, user-controlled quality reduction, screen-awake lifecycle and low-frequency telemetry.
9. **Validation:** Build/install on the IN2019; test PUBG capture/audio, orientation, network loss/recovery, all supported resolutions, dropped frames, battery drain and sustained thermals.

## Development status

An initial Android project has been added: Kotlin/Compose Material 3 UI, AMOLED theme, Home/Studio/Settings navigation, setup/quality/audio/overlay configuration screens, Android manifest, MediaProjection consent flow, foreground capture service, and a GitHub Actions debug-APK build workflow. The current capture service is a local encoder smoke-test only: it drains H.264 output and does not publish to YouTube. RTMPS transport, AAC/internal audio and microphone capture, secure persistent credential storage, image overlay import/composition, thermal adaptation, session history, and IN2019 device validation are still outstanding. The first CI build is running; do not treat this commit as a verified APK until that workflow succeeds.
