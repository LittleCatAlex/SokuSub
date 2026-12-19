# Changelog

## [0.1.0] - 2026-12-20
### Added
- **Four-channel offline live translation pipeline** orchestrated by `LiveTranslateService` (`LifecycleService`), isolating audio capture, ASR decoding, ML Kit translation, and overlay rendering.
- **Android 14/15 compliant MediaProjection startup** (`ServiceCompat.startForeground` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` called strictly prior to `getMediaProjection()`), `MediaProjection.Callback.onStop()` cleanup, and 4 persistent notification actions (pause/resume, click-through lock, internal audio/mic switch, stop).
- **Audio capture engine (`AudioCaptureEngine`)** using `AudioPlaybackCaptureConfiguration` (16 kHz mono 16-bit PCM, 100 ms / 1600-sample normalized `FloatArray` chunks) into a bounded `Channel(capacity = 8, DROP_OLDEST)`, plus 4-second zero-PCM capture-block detection and one-tap microphone fallback.
- **Dual `sherpa-onnx` v2.0.4 ASR engine interface** (`StreamingZipformerEngine` with aggressive endpointing `rule1=1.8s / rule2=0.35s / rule3=4.5s` and `VadOfflineAsrEngine` using Silero VAD + SenseVoice Small INT8 / ReazonSpeech Zipformer).
- **Resumable model downloader & manual importer (`ModelDownloader`)** supporting HTTP `Range` resume, safe `.tar.bz2` extraction with Zip-Slip protection, integrity checks, and SAF archive/folder import.
- **Dual-track offline translation pipeline (`DualTrackTranslationPipeline`)** using ML Kit `translate:17.0.3`, live-partial `sample(220ms) + distinctUntilChanged + collectLatest` cancellation, non-dropping final track (latest 2 lines), editable VTuber livestream glossary, and fast local Simplified-to-Taiwan-Traditional (`s2twp`) conversion.
- **Lightweight XML floating subtitle overlay (`SubtitleOverlayManager`)** with Android 12+ Untrusted Touch protection (`alpha <= min(maximumObscuringOpacityForTouch, 0.8)` when `FLAG_NOT_TOUCHABLE` is active), drag-to-reposition, double-tap lock, anti-blocking banner, and toggleable Debug HUD.
- **Thermal & RTF guard (`ThermalMonitor`)** listening to `PowerManager.addThermalStatusListener` and sustained `RTF > 0.75` to recommend or auto-fallback to Mode B on Zenfone 8 (Snapdragon 888).
- **Blue Archive-styled Jetpack Compose UI** with unique `SokuSub` brand logo, 4-tab bottom navigation (`總覽` / `模型` / `術語` / `設定`), and built-in **Debug Audio Feeder** (mock Japanese VTuber subtitle test without models, local WAV/PCM 100 ms streaming, and synthetic RTF benchmark).
- **Unit test suite** covering PCM conversion/RMS, 4-second capture block detection, `DROP_OLDEST` channel backpressure, glossary/s2twp/dual-track throttling & cancellation, and model file discovery.
