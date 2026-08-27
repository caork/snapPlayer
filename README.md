# SnapPlayer

Hardware-only Android video player for Snapdragon devices.

Decode on the **video codec block**. Render on **Adreno** through OpenGL ES.
The CPU schedules work; it does not touch decoded video frames.

```text
storage → MediaExtractor → Qualcomm HW decoder (Surface) → SurfaceTexture
       → OpenGL ES (Adreno) → display Surface
```

This is **not** a MediaPlayer / ExoPlayer wrapper and it does not ship a
software decoder path. Every decoded frame stays on the GPU.

## Why this shape

Android already exposes vendor video silicon through `MediaCodec`
(`c2.qti.*` / `OMX.qcom.*`). SnapPlayer enumerates `MediaCodecList` at
runtime, requires hardware decoders, prefers Qualcomm, and rejects software
codecs (`c2.android.*` / `OMX.google.*` / `isSoftwareOnly`). Video frames go
decoder Surface → `SurfaceTexture` → GLES — never `Bitmap` / `ByteArray`.

Audio is decoded on a hardware audio decoder and written to `AudioTrack` (the
only public audio output path); its playback head is the master clock.

## V1 feature set

| | |
| --- | --- |
| Video in | MP4 / MOV / MKV / WebM / TS (anything `MediaExtractor` reads) |
| Video decode | Hardware only, Qualcomm preferred (HEVC / AVC / AV1 / VP9 when enumerated) |
| Render | OpenGL ES 3.x, `GL_OES_EGL_image_external`, aspect-fit letterboxing |
| Audio | Hardware decoder → `AudioTrack`; absent hardware audio = plays muted with a log |
| Controls | Play / pause / seek / position & duration, `VIEW` / `SEND` video intents |
| Device screen | Live capability report from `MediaCodecList` |

Missing hardware fails loudly with a user-visible error; there is no silent
CPU fallback.

## Architecture

```text
                    Android App (Kotlin + Compose)
                                │
                          VideoEngine
                                │
                  ┌─────────────┴─────────────┐
            PlaybackSession             MediaContainerInspector
            (worker thread)                  │
          ┌──────────┬──────────┐      MediaExtractor walk
   HardwareVideo  HardwareAudio  GPU (EGL + GLES)
    Decoder      Decoder → AudioSink
      │ Surface                │ AudioTrack
   SurfaceTexture              │ (master clock)
      │
   TextureRenderer → display Surface
```

Three internal abstractions:

1. **`HardwareCodecSelector`** — enumerate `MediaCodecList`, require hardware,
   reject software, prefer Qualcomm for video.
2. **`PlaybackSession`** — one worker thread owns extractors, codecs, EGL
   context, render loop, and the clock. Thread-affine EGL stays on one thread.
3. **`AudioSink` / `PlaybackClock`** — blocking `AudioTrack` writes pace decode
   to realtime; the playback head is the A/V master clock.

Details: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`AGENTS.md`](AGENTS.md).

## Requirements

- Android 10 (API 29)+. Vendor extension probe uses API 31+.
- A device with hardware media decoders (Snapdragon preferred; any vendor's
  hardware decoders are accepted, software codecs are rejected).
- Android Studio or command-line SDK (`compileSdk` 36).

## Build

```bash
git clone https://github.com/caork/snapPlayer.git
cd snapPlayer
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :engine:test :app:assembleDebug
```

Install on a device:

```bash
./gradlew :app:installDebug
```

## Decoder selection

```text
decoder
AND NOT software-only
AND NOT c2.android.* / OMX.google.*
AND hardware accelerated
→ sort: Qualcomm (+100), vendor (+20), hardware (+50)
→ MediaCodec.createByCodecName(name)
```

Typical Snapdragon names: `c2.qti.vdec.*`, `c2.qti.avc.decoder`,
`c2.qti.hevc.decoder`, older `OMX.qcom.video.decoder.*`.

## Status

This repository is the initial implementation: project layout, hardware codec
selector, GLES Surface render loop, hardware audio sink, Compose UI, and
capability probe. Treat on-device playback as **early**. Device-specific
behavior (rotation baked into the decoder transform, `AudioTrack` pacing on a
given SoC, av1 decode support) must be verified on hardware.

## License

Apache License 2.0. See [LICENSE](LICENSE).

Snapdragon, Adreno, and Qualcomm are trademarks of their owners. This project
is not affiliated with Qualcomm.