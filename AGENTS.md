# AGENTS.md — SnapPlayer

This file is the source of truth for humans and coding agents working in this repository.

## What this project is

SnapPlayer is a **hardware-only Android video player** for Snapdragon devices.

The product constraint is not “play a file”. The product constraint is:

> Decode on dedicated video codec silicon. Render on the GPU (Adreno). The CPU schedules the pipeline; it never touches decoded video frames.

On Snapdragon devices the intended path is:

```text
storage
  → MediaExtractor
  → Qualcomm hardware decoder (MediaCodec, Surface output)
  → SurfaceTexture
  → Adreno (OpenGL ES)
  → display Surface
```

Snapdragon video decode runs on a **dedicated video processing unit / video codec block**, not on Kryo CPU cores and not on the Adreno 3D GPU. Adreno is the renderer; MediaCodec is the decoder. Audio is decoded by a hardware audio decoder and written to `AudioTrack` — the only public low-latency audio output.

## Non-negotiable constraints

These are product rules, not style preferences. A change that violates them is incorrect even if it “works”.

1. **No software decoders.** Reject `c2.android.*`, `OMX.google.*`, `isSoftwareOnly() == true`. Never call `MediaCodec.createDecoderByType()` and assume the result is hardware.
2. **No FFmpeg / libav** as a decode path, and no `libyuv` / software color conversion.
3. **Do not put decoded frames on the CPU.** No `Bitmap` / `ByteArray` / YUV round-trip per video frame. The path is decoder Surface → SurfaceTexture → GL texture → display Surface.
4. **Do not wrap MediaPlayer/ExoPlayer silently.** The engine owns `MediaExtractor` + `MediaCodec` + EGL. Media3 may be studied as a reference, not as the core path.
5. **Missing hardware fails loudly.** If the required hardware decoder is missing, the UI must show an error. Never silently fall back to software decode.
6. **Do not hard-code a SoC marketing name as capability.** Enumerate `MediaCodecList` at runtime. Capability-driven, not “Snapdragon 8 Gen 3 therefore AV1 decode”.
7. **Vendor-family logic lives in `CodecName` / `HardwareCodecSelector`.** Business code asks for “hardware video decoder, Qualcomm preferred”, never greps for `qti` strings.
8. **GL resources are thread-affine.** EGL context, `WindowSurface`, `TextureRenderer`, `SurfaceTexture` must be created and destroyed on the same thread.
9. **Always `release()` codecs, extractors, surfaces, EGL in `finally`.**
10. **Internal docs, comments, commit messages: English.** User-facing UI may be localized.

## Target stack

| Layer | Choice |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose + Material 3 |
| minSdk | 29 (Android 10) — `isHardwareAccelerated` / `isVendor` / `isSoftwareOnly` |
| Vendor extensions | API 31+ via `MediaCodec.getSupportedVendorParameters()` |
| compileSdk / targetSdk | Latest stable installed in CI (currently 36) |
| Demux | `MediaExtractor` |
| Decode | `MediaCodec.createByCodecName(...)` after enumeration |
| GPU | EGL + OpenGL ES 3.x, `GL_OES_EGL_image_external` |
| Audio out | `AudioTrack` (MODE_STREAM, blocking writes) |
| Tests | JVM unit tests for pure policy/name/geometry logic; instrumented tests later for MediaCodec |

## Architecture

Two abstractions dominate. Keep them separate.

```text
HardwareCodecSelector
        │
        ├── selectVideoDecoder(mime, w, h)
        ├── selectAudioDecoder(mime)
        ├── listVideoDecoders() / listAudioDecoders()
        └── createByName(candidate)

PlaybackSession            (one worker thread = EGL thread)
        ├── MediaExtractor (per-track walkers)
        ├── hardware video decoder → SurfaceTexture
        ├── TextureRenderer → display Surface
        ├── hardware audio decoder → AudioSink (AudioTrack)
        └── PlaybackClock  (audio master / wall anchor)
```

Modules:

- `:engine` — codec selection, EGL/GPU, playback session, inspection, policy. No Compose.
- `:app` — Compose UI, SAF + VIEW/SEND intents, ViewModel. Depends on `:engine`.

Package root: `com.snapplayer`.

### Video pipeline (required)

```text
MediaExtractor
  → Qualcomm HW video decoder (Surface output)
  → SurfaceTexture / samplerExternalOES
  → Adreno shader (aspect-fit letterbox)
  → EGL window surface (display Surface from SurfaceView)
```

- Container rotation is baked into the decoder's transform matrix; do **not** add a second GL rotation on top (double-rotation risk). `VideoGeometry.glRotationDegrees` exists only for future explicit-rotation paths.
- `eglPresentationTimeANDROID` presents at the frame's PTS for smooth compositor cadence.

### Audio pipeline (required)

```text
MediaExtractor (audio track)
  → hardware audio decoder (any vendor; software rejected)
  → PCM -> AudioTrack (MODE_STREAM, WRITE_BLOCKING)
```

- Blocking `AudioTrack.write` paces decode to realtime for free.
- The `AudioTrack` playback head is the **master clock**; video frames are released when their PTS is due under that clock. Without audio, a wall-clock anchor is used.
- If no hardware audio decoder exists for the track, play muted with a log — do **not** silently decode audio in software.

### Decoder selection (required)

Never trust `createDecoderByType`.

Required filter for video decode:

```text
isDecoder
AND mime matches
AND NOT isSoftwareOnly
AND isHardwareAccelerated
AND NOT c2.android.* / OMX.google.*
→ sort by score (Qualcomm +100, vendor +20, hardware +50)
→ MediaCodec.createByCodecName(name)
```

Known Qualcomm names (examples, not an allow-list):

- `c2.qti.vdec.avc` / `c2.qti.vdec.hevc` / `c2.qti.vdec.av1`
- `c2.qti.avc.decoder` / `c2.qti.hevc.decoder` / `c2.qti.aac.decoder`
- older `OMX.qcom.video.decoder.*`

## V1 scope (in)

- Video in: any container `MediaExtractor` reads (MP4 / MOV / MKV / WebM / TS / AVI)
- Video decode: H.264 / H.265 / AV1 / VP9 — hardware, Qualcomm preferred
- Audio decode: hardware `MediaCodec` → `AudioTrack`
- Render: OpenGL ES 3.x aspect-fit into a `SurfaceView`
- Controls: play / pause / seek / position / duration
- Incoming: SAF document picker, `ACTION_VIEW`, `ACTION_SEND` (video)
- Device capability screen from live `MediaCodecList`
- Qualcomm vendor parameter probe (API 31+)

## V2 scope (out until explicitly requested)

- Subtitle rendering, playlist / queue, multi-audio selection
- Hardware decode stats / decoder-owned HDR passthrough
- MediaTek / Exynos vendor policy objects (any vendor hardware already accepted)
- Media3 as an alternate engine
- Rotation toggle, playback speed, frame stepping

## Build

JDK 17+. Android SDK with `platforms;android-36` (or the compileSdk in `gradle/libs.versions.toml`).

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :engine:test
./gradlew :app:assembleDebug
```

`local.properties` is gitignored. Do not commit machine SDK paths.

## Code rules

- Prefer small, named types over boolean bags.
- GL resources must be created and destroyed on the same thread as the EGL context.
- Always `release()` `MediaCodec`, `MediaExtractor`, `Surface`, `SurfaceTexture`, `AudioTrack`, EGL in `finally`.
- Probe vendor extensions with `getSupportedVendorParameters()` before setting `vendor.qti-ext-*`.
- Keep UI free of `MediaFormat` key strings.
- When adding a vendor, add a policy object. Do not scatter `if (name.contains("qti"))` through the session.

## What “done” means for a pipeline change

A pipeline change is not done because it compiles. It is done when:

1. Decoder names are chosen by `HardwareCodecSelector`, not by `createDecoderByType`.
2. Frames do not land in `Bitmap`/`ByteArray` on the hot path.
3. Missing hardware fails loudly (or plays muted for audio only, with a log).
4. `:engine:test` still passes.
5. `:app:assembleDebug` still passes.