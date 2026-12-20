# Changelog

## [0.1.3] - 2026-12-20
### Added
- **Configurable segmentation rhythm (`SegmentationPreset`)**: choose between **「語意準確」** (default — 0.75s trailing pause, 8.0s max utterance, 800ms clause-continuation merge window), **「平衡」** (0.55s pause, 550ms merge), and **「極速」** (0.35s pause, zero merge delay).
- **Clause-boundary utterance coalescing (`ClauseBoundaryHeuristic`)**: briefly holds incomplete ASR segments ending in Japanese/English dangling particles, conjunctions, or short fragments (e.g., `は`, `が`, `を`, `に`, `で`, `て`, `から`, `けど`, `、`) to merge with the completing verb/negation before calling ML Kit, preventing inverted/broken SOV semantics.

### Changed
- **Default `translatePartial` changed to `false`**: shows live recognized original text while the speaker is talking, and translates accurately once the sentence completes (users can still toggle live partial translation on in Settings).
- **Live ASR/pipeline reload**: changing `segmentationPreset` or `asrThreads` in Settings now reloads the active engine & pipeline immediately.

## [0.1.2] - 2026-12-20
### Added
- **In-app GitHub Releases auto-update checker & APK installer (`AppUpdateManager`, `SemVerComparator`)**: automatically checks `releases/latest` on startup (toggleable), shows a Blue Archive update banner & dialog when a newer SemVer release is available, downloads the `arm64-v8a` APK into cache with progress & cancel, and triggers Android `FileProvider` package installation (`REQUEST_INSTALL_PACKAGES`).
- **Optional read-only GitHub Token setting** in Settings for Private repositories (never hardcoded; `Authorization` header is strictly stripped on CDN redirects).

### Changed
- **Removed hardcoded device model names** from app UI strings and source comments (`ModelCatalog`, `SettingsScreen`, `VadOfflineAsrEngine`, `ThermalMonitor`, `app/build.gradle.kts`), replacing them with generic thermal/performance descriptions.

## [0.1.1] - 2026-12-20
### Fixed
- **Model downloader HTTP 416 (`Range Not Satisfiable`) loop**: parses `Content-Range` on `416` responses; proceeds directly to extraction when the `.part` file already matches the remote file size (avoiding redundant 250 MB re-downloads), or deletes oversized/stale `.part` files and retries cleanly from byte 0.
- **Corrupt archive recovery**: deletes invalid `.part` files when `.tar.bz2` extraction or model validation fails so subsequent retries start cleanly.
- **Lifecycle-safe downloads**: moved downloads to an app-scoped `SupervisorJob` scope inside `ModelDownloader` with per-model `ConcurrentHashMap` deduplication so tab switches or Activity recreation no longer cancel downloads/extraction mid-way.
- **HTTP 206 resume safety**: validates `Content-Range` start offsets and seeks/truncates cleanly before appending.

### Changed
- **Models screen controls**: added a **「取消」** button during downloads and a **「清除暫存並重新下載」** button whenever a partial/failed `.part` file exists.
- **Header version badge**: reads `BuildConfig.VERSION_NAME` dynamically instead of a hardcoded string.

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
