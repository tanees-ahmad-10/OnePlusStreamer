# OnePlus Streamer

A lightweight native Android screen-streaming app for the OnePlus 8 IN2019 (OnePlus8VZW).

## Planned stack
- Kotlin and Jetpack Compose
- Android 11 (API 30) baseline
- MediaProjection screen capture
- Hardware H.264 encoding with MediaCodec
- Manual YouTube RTMPS server URL and stream key
- Optional internal playback audio using Android AudioPlaybackCapture, where the source app permits it
- Adaptive quality to reduce device load

## Thermal-conscious design
Avoid preview rendering, filters, overlays, CPU video encoding, unnecessary frame copies, busy polling, and needless background work. Hardware encoding can reduce CPU load, but it does not eliminate heat or battery consumption. The app should reduce frame rate and bitrate when Android reports thermal pressure, and stop safely at severe thermal status.

## Security
Never commit a real YouTube stream key. Credentials must remain on-device and be stored securely. No root, bootloader unlock, flashing, or system modification is required.

## Target device
OnePlus 8 IN2019 (OnePlus8VZW), Snapdragon 865, Adreno 650, Android 11 / OxygenOS.

## Development status
Project documentation initialized. The streaming implementation, RTMPS transport, audio capture, and on-device validation are not yet complete.
