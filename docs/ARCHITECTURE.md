# Architecture

## Goal

Keep pixels in hardware from decode to display.

```text
decoder Surface
    → SurfaceTexture (GL_TEXTURE_EXTERNAL_OES)
    → Adreno GLES shader (aspect-fit / future rotate / crop)
    → EGL window surface on the display Surface
```

If a change introduces a `ByteBuffer` of YUV/RGB for every video frame, it has left the design.

## Modules

| Module | Responsibility |
| --- | --- |
| `:engine` | Codec probe/select, EGL, playback session, container inspection |
| `:app` | Compose, SurfaceView host, SAF / intent entry, user-visible errors |

`:engine` must not depend on Compose. `:app` must not call `MediaCodec.createDecoderByType`.

## Codec selection

`HardwareCodecSelector` walks `MediaCodecList(REGULAR_CODECS)`.

Reject:

- `isSoftwareOnly == true`
- `isHardwareAccelerated == false` when hardware is required
- names starting with `c2.android.` or `OMX.google.`

Score descending: Qualcomm +100, vendor +20, hardware +50. Finish with `MediaCodec.createByCodecName`.

On API 31+, after creating a codec, call `getSupportedVendorParameters()` before setting any `vendor.qti-ext-*` key.

## Playback session

`PlaybackSession` runs one worker thread that is also the EGL thread (EGL is thread-affine; GL resources are created and destroyed there):

1. Two `MediaExtractor` walkers (video track, audio track) feed the codecs sample by sample, queueing `BUFFER_FLAG_END_OF_STREAM` at EOF.
2. The video decoder is configured with a `Surface` from a `SurfaceTexture`; frames land in `GL_TEXTURE_EXTERNAL_OES`.
3. Frames are released with `render=true` only when their PTS is due under the master clock (audio playback head, or a wall-clock anchor for audio-less files).
4. `TextureRenderer` draws the OES texture into the display surface with aspect-fit letterboxing; `eglPresentationTimeANDROID` presents at the frame PTS.
5. Audio PCM is written with blocking `AudioTrack` writes, which paces decode to realtime; the playback head is the master clock.
6. Commands (`play` / `pause` / `seekTo` / `release`) are volatile flags + a wake object; the worker executes them at the top of each loop pass. A seek flushes both codecs, seeks both extractors, and rebases the clock.

## State flow

```text
Idle → Preparing → Paused ⇄ Playing → Ended
                        ↘ Error
```

`PlaybackUpdate(state, positionUs, durationUs)` is posted to the main thread; the ViewModel exposes it as a `StateFlow<PlayerUiState>` to Compose.

## Key files

| File | Responsibility |
| --- | --- |
| `codec/HardwareCodecSelector.kt` | enumerate + policy + create by name |
| `codec/CodecName.kt` | pure vendor-family classification (JVM-tested) |
| `playback/PlaybackSession.kt` | the worker loop, demux/feed/drain/render |
| `playback/PlaybackClock.kt` | audio-master / wall-anchor timekeeping |
| `playback/AudioSink.kt` | AudioTrack lifecycle + channel-mask mapping |
| `gpu/EglCore.kt` / `gpu/WindowSurface.kt` | EGL 1.4 context + window surface |
| `gpu/TextureRenderer.kt` | OES shader with letterbox uniform |
| `media/MediaContainerInspector.kt` | track walk + rotation/size/duration |
| `media/VideoGeometry.kt` | rotation/detect/fit-scale math (JVM-tested) |
| `device/DeviceCapabilityProbe.kt` | live capability report for the UI |
| `video/VideoEngine.kt` | facade: inspect + play into a Surface |
| `app/.../PlaybackViewModel.kt` | session lifecycle ↔ UI state |
| `app/.../components/VideoSurfaceHost.kt` | SurfaceView ↔ engine surface handoff |

## Known device-dependent behaviors (verify on hardware)

- Whether the vendor decoder bakes container rotation into the transform matrix (assumed yes; no extra GL rotation is applied).
- `AudioTrack.playbackHeadPosition` precision at the chosen buffer size.
- AV1 decode presence and max resolution per device.