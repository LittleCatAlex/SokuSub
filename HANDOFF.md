# SokuSub — 晨間驗收交接報告（HANDOFF.md）

> 專案：`SokuSub`（Android Kotlin 純離線低延遲直播即時翻譯 App）  
> 版本：`0.1.0` (`versionCode = 1`, `minSdk = 29`, `targetSdk = 35`, `arm64-v8a` only)  
> 建置狀態：**全數通過**（`clean testDebugUnitTest assembleDebug` EXIT 0）

---

## 1. 建置與測試結果

| 項目 | 結果 |
|---|---|
| Debug APK 完整路徑 | `C:\Users\alex2\SokuSub\app\build\outputs\apk\debug\app-debug.apk` |
| APK 檔案大小 | `88,308,639` bytes（**84.22 MB**） |
| 打包 ABI 檢查 | **僅含 `lib/arm64-v8a/`**（無 `armeabi-v7a` / `x86` / `x86_64`） |
| 內含 `.so` 函式庫 | `libonnxruntime.so` (22.2MB)、`libtranslate_jni.so` (16.4MB)、`libsherpa-onnx-jni.so` (7.0MB)、`libsherpa-onnx-c-api.so` (6.5MB)、`libsherpa-onnx-cxx-api.so` (1.5MB)、`libandroidx.graphics.path.so`、`libdatastore_shared_counter.so` |
| `assets/` 模型檢查 | **無打包任何 `.onnx` 模型**（`assets/` 為空） |
| Gradle 建置指令 | `.\gradlew.bat clean testDebugUnitTest assembleDebug` — **BUILD SUCCESSFUL in 17s** |
| 單元測試總計 | **14 passed / 0 failed / 0 errors / 0 skipped** |

### 單元測試明細
- `com.sokusub.app.audio.PcmAudioProcessorTest`：**4/4 passed**（PCM 16-bit 正規化端點、正弦波 RMS、全零偵測、4 秒封鎖內錄偵測與重置）
- `com.sokusub.app.audio.AudioChannelBackpressureTest`：**1/1 passed**（`Channel(capacity = 8, DROP_OLDEST)` 背壓不阻塞、保留最新 8 塊 FIFO）
- `com.sokusub.app.translation.DualTrackTranslationPipelineTest`：**6/6 passed**（`<2` 字元過濾、`sample(220L)` 節流、`collectLatest` 取消過時翻譯、暫態原文模式、Final 軌不丟棄保留最新 2 句、VTuber 術語單趟最長匹配替換、OpenCC4J + 台灣用語 `s2twp`）
- `com.sokusub.app.asr.ModelFileLocatorTest`：**3/3 passed**（INT8 優先辨識、巢狀解壓資料夾偵測、SenseVoice 標籤清除）

---

## 2. 已完成模組清單與專案結構

```text
SokuSub/
├── app/
│   ├── libs/sherpa-onnx-2.0.4.aar          # 官方 v2.0.4 預編譯 AAR（.gitignore 排除，可由 scripts/ 重抓）
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml         # Android 14/15 FGS 型態 mediaProjection|microphone
│       │   ├── res/
│       │   │   ├── drawable-nodpi/sokusub_brand_logo.png   # 唯一 BA 風格主標題標誌 (387x199)
│       │   │   └── layout/overlay_subtitle.xml             # 輕量 XML 懸浮字幕排版
│       │   └── java/com/sokusub/app/
│       │       ├── SokuSubApp.kt
│       │       ├── data/                   # AppSettings, GlossaryRule, SettingsRepository (DataStore)
│       │       ├── domain/                 # AudioChunk, AsrEvent, SubtitleLine, HudMetrics, OverlayUiState
│       │       ├── audio/                  # PcmAudioProcessor, CaptureBlockDetector, AudioCaptureEngine, WavFileReader
│       │       ├── asr/                    # AsrEngine, ModelFileLocator, StreamingZipformerEngine, VadOfflineAsrEngine
│       │       ├── model/                  # ModelCatalog, ModelDownloader (HTTP Range 續傳 + tar.bz2 防 Zip-Slip + SAF 匯入)
│       │       ├── translation/            # TextTranslator (ML Kit 17.0.3), GlossaryProcessor, TraditionalChineseConverter (s2twp), DualTrackTranslationPipeline
│       │       ├── overlay/                # SubtitleOverlayManager (Android 12+ Untrusted Touch alpha <= 0.8)
│       │       ├── service/                # LiveTranslateService (4-Channel 中樞 + 通知欄 4 按鈕), ThermalMonitor, ServiceController
│       │       └── ui/
│       │           ├── MainActivity.kt
│       │           ├── theme/BaTheme.kt    # Blue Archive 配色規範（4 種按鈕填充、無紫色）
│       │           ├── components/BaComponents.kt  # 斜面按鈕、呼吸幾何底紋、卡片、彈窗、底部導覽欄
│       │           └── screens/            # DashboardScreen, ModelsScreen, GlossaryScreen, SettingsScreen
│       └── test/java/com/sokusub/app/      # 4 份 JVM 單元測試（14 test cases）
├── scripts/fetch-sherpa-aar.ps1            # 一鍵重新下載 sherpa-onnx AAR
├── CHANGELOG.md
├── THIRD_PARTY_NOTICES.md
└── HANDOFF.md
```

---

## 3. 實機測試步驟（Zenfone 8 / ROG Phone 6）

### 3.1 安裝 APK
```powershell
adb install -r "C:\Users\alex2\SokuSub\app\build\outputs\apk\debug\app-debug.apk"
```

### 3.2 第一次開啟權限順序
進入「總覽」頁，依序完成「權限與離線資源檢查」清單：
1. **通知顯示權限（Android 13+）**：點「立即授權」，用於常駐通知欄 4 個快捷按鈕。
2. **懸浮窗顯示權限（`SYSTEM_ALERT_WINDOW`）**：點「前往開啟」→ 允許 SokuSub 顯示在其他應用程式上層。
3. **麥克風／錄音權限（`RECORD_AUDIO`）**：點「立即授權」（`AudioPlaybackCapture` 與麥克風備案皆需此權限）。
4. **螢幕／音訊擷取授權（`MediaProjection`）**：點擊黃色主按鈕「啟動系統內錄」時彈出，請選擇「單一應用程式」或「整個螢幕」並同意。

> App 內已嚴格遵守 Android 14/15 規範：於 `LiveTranslateService.onStartCommand()` 先呼叫 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` 後才呼叫 `getMediaProjection()`，並已註冊 `MediaProjection.Callback.onStop()` 自動安全釋放資源。

### 3.3 下載離線模型（App 內一鍵下載 or 手動匯入）
切換至底部導覽列 **「模型」** 頁：
1. **ML Kit 離線翻譯模型**：點擊「預下載／檢查翻譯模型」（預設 `JA → ZH`，約數十 MB）。
2. **語音辨識模型（`sherpa-onnx` 官方 Releases）**：

| 模型 | 預設用途 | 官方下載網址 | 大小 |
|---|---|---|---|
| Streaming Zipformer 多語系 (INT8) | 模式 A 預設極速串流 | `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-ar_en_id_ja_ru_th_vi_zh-2025-02-10.tar.bz2` | ~247 MB |
| Silero VAD | 模式 B 必裝切句組件 | `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx` | ~644 KB |
| SenseVoice Small (INT8) | 模式 B 低發熱備案（Zenfone 8 推薦） | `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2` | ~158 MB |
| ReazonSpeech JA-EN (選裝) | 模式 B 日文加強備案 | `https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-zipformer-ja-en-reazonspeech-2025-01-17.tar.bz2` | ~418 MB |

**手動放檔／匯入方式**：
- 推薦直接用 App 內 **「匯入壓縮檔」** 或 **「手動匯入已解壓資料夾」**（透過 Android SAF 選取，解壓並驗證完整性）。
- 若透過 `adb` 手動推送，App 內部目標路徑為：
  - 模式 A：`/data/user/0/com.sokusub.app/files/models/streaming_zipformer_multi/`
  - Silero VAD：`/data/user/0/com.sokusub.app/files/models/silero_vad/silero_vad.onnx`
  - 模式 B (SenseVoice)：`/data/user/0/com.sokusub.app/files/models/sensevoice_small_int8/`
  - Debug 測試音檔：`/data/user/0/com.sokusub.app/files/debug/test_silero_vad.wav`

### 3.4 無需直播快速驗收（Debug Audio Feeder）
切換至 **「設定」** 頁 → **「Debug 模擬餵音測試」**：
- **日文直播模擬字幕測試（免模型驗收）**：不需下載 250MB ASR 模型，直接將含 `初見`、`配信`、`スパチャ`、`てぇてぇ`、`アーカイブ`、`草` 的暫態＋定稿事件送入 `DualTrackTranslationPipeline -> ML Kit -> 術語表 -> s2twp -> 懸浮字幕窗`，可立即驗證字幕排版、雙層更新、延遲 HUD 與術語替換。
- **下載官方測試音檔 (`test_silero_vad.wav`) + 選取 WAV/PCM 餵音**：以真實 100ms 節奏餵給 `AsrEngine` 實測端到端辨識與翻譯。
- **合成音訊 RTF 壓測**：產生 6 秒 16kHz PCM 訊號測試目前手機與執行緒數下的 RTF 基準。

### 3.5 Debug HUD 判讀與實機散熱建議
懸浮窗底部小字格式：`RTF 0.32 | ML 45ms | E2E 420ms | 內錄 | 溫控:正常 | 串流極速`
- **`RTF`**：解碼耗時 ÷ 100ms。**必須 < 1.0**（建議 < 0.65）；若持續 `> 0.75` 達 8 次會亮黃字警告。
- **`ML`**：單次 ML Kit 翻譯 + 術語 + s2twp 耗時（ms）。
- **`E2E`**：從該段音訊擷取時間戳至譯文輸出總延遲（ms），目標 `< 1000ms`。
- **`內錄 / 疑封鎖內錄 / 麥克風`**：若來源 App 封鎖內錄導致連續 4 秒 PCM 全零但媒體音量非零，會出現黃字警示與「切麥克風」按鈕。
- **`溫控`**：取自 `PowerManager.addThermalStatusListener`。
  - **Zenfone 8 (Snapdragon 888)**：建議維持 **2 執行緒**並開啟「**溫控／高 RTF 自動降級**」，機身進入 `MODERATE`（偏熱）時自動切換至模式 B（Silero VAD + SenseVoice Small INT8）。
  - **ROG Phone 6 (Snapdragon 8+ Gen 1)**：預設模式 A（Streaming Zipformer）＋ 2~3 執行緒即可長期穩定壓在低延遲區間。

---

## 4. 自主工程決策與已知限制

### 自主決策
1. **sherpa-onnx 套件版本**：採用官方最新 release `v2.0.4`（`sherpa-onnx-2.0.4.aar`），並於開發前透過 `javap` 驗證所有 Kotlin/Java 建構子簽章（`OnlineRecognizerConfig`、`OfflineRecognizerConfig`、`VadModelConfig`、`SileroVadModelConfig` 等）。
2. **簡轉台灣繁體（`s2twp`）**：使用 Maven Central 穩定可用的 `com.github.houbb:opencc4j:1.14.0`（`ZhTwConverterUtil.toTraditional`）並疊加台灣直播／科技高頻用語對照表（如 `软件→軟體`、`视频→影片`、`网络→網路`、`默认→預設`、`屏幕→螢幕`、`延迟→延遲`），實測 JVM 單元測試與 Android DEX 皆相容無誤。
3. **Android 14/15 前景服務型態**：Manifest 宣告 `mediaProjection|microphone`，並依啟動來源動態傳入 `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` 或 `FOREGROUND_SERVICE_TYPE_MICROPHONE`，確保從通知欄一鍵切換內錄／麥克風符合系統規範。
4. **Android 12+ Untrusted Touch 防護**：鎖定穿透模式（`FLAG_NOT_TOUCHABLE`）時，將 `WindowManager.LayoutParams.alpha` 上限強制設為 `InputManager.maximumObscuringOpacityForTouch.coerceAtMost(0.8f)`，視窗尺寸維持 `WRAP_CONTENT`。
5. **UI 架構與 Blue Archive 風格**：主介面採 Jetpack Compose 實作（遵循 `ba-frontend-style` 四種按鈕填充色、斜面按鈕僅傾斜背景層、167ms 按下回饋、無紫色、唯一 `SokuSub` 主標題標誌）；懸浮窗則維持超輕量 XML + `WindowManager`，降低高更新率字幕渲染開銷。
6. **大檔不入 Git**：`app/libs/*.aar` 加入 `.gitignore`，另附 `scripts/fetch-sherpa-aar.ps1` 方便重現環境。

### 已知限制與待實機驗證項目
- **本地模擬器 ABI 不符（未執行 Emulator 啟動測試）**：本機既有 AVD `ThemeTest_API34` 經檢查為 `abi.type=x86_64`，而本專案依規格嚴格只打包 `arm64-v8a`（以縮減 APK 體積）。為避免違反規格，未加入 `x86_64` ABI，故實際 App 啟動、`AudioPlaybackCapture` 內錄與懸浮窗穿透需明天於 Zenfone 8 / ROG Phone 6 實機驗證。
- **AGP 8.5.2 與 `compileSdk = 35`**：已於 `gradle.properties` 設定 `android.suppressUnsupportedCompileSdk=35`，編譯完全正常，後續可依需要升級 AGP 至 8.7+。
- **Streaming 模型與日文直播語速**：實際日文 VTuber 背景 BGM／高速吐槽場景下的斷句準確率，建議實機對比模式 A（`rule2 = 0.35s`）與模式 B（Silero VAD `minSilence = 0.25s` + SenseVoice Small INT8）的延遲與準確率。
- **ML Kit 翻譯模型首次需聯網**：首次預下載 `JA` / `ZH` 翻譯包需暫時連網，下載完成後即可純離線執行。
- **SokuSub 主標題標誌字體**：本地無原技能 `Nowar Rounded` `.ttf`，因此暫以系統粗體（`Segoe UI Bold`）配合 `bluearchive-logo` 原生幾何演算法（`-0.4` 水平傾斜、`halo.png`、`cross.png`、透明挖空）生成。
