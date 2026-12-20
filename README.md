<p align="center">
  <img src="app/src/main/res/drawable-nodpi/sokusub_brand_logo.png" alt="SokuSub" width="280" />
</p>

<h1 align="center">SokuSub</h1>

<p align="center">
  完全免費、純手機本機離線、低延遲（目標 &lt; 1000 ms）的 Android 直播即時翻譯 App<br />
  主力場景：日文直播／VTuber 實況 → 台灣繁體中文（支援其他語言擴充）
</p>

---

## 核心特色

- **四通道並行 Coroutine 管線**：錄音擷取、ASR 解碼、雙軌翻譯、懸浮字幕渲染完全分離，互不阻塞。
- **嚴格遵守 Android 14/15 規範**：`LiveTranslateService` 嚴格先呼叫 `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` 再呼叫 `getMediaProjection()`，並註冊 `MediaProjection.Callback.onStop()` 安全釋放資源。
- **防封鎖內錄偵測與備案**：即時計算 RMS 與 PCM 全零狀態；若連續 4 秒全零但系統媒體音量非零，立即於懸浮窗提示來源 App 可能封鎖內錄，支援通知欄／懸浮窗一鍵切換「麥克風收音模式」。
- **雙 `sherpa-onnx` v2.0.4 離線 ASR 引擎**：
  - **模式 A（預設極速串流）**：`StreamingZipformerEngine`（`greedy_search`，激進斷句 `rule1 = 1.8s`、`rule2 = 0.35s`、`rule3 = 4.5s`）。
  - **模式 B（低發熱／降頻備案）**：`VadOfflineAsrEngine`（`Silero VAD` 切句 + `SenseVoice Small INT8` 或 `ReazonSpeech JA-EN`），專為 Zenfone 8（Snapdragon 888）與長時間實況調校。
- **雙軌極速離線翻譯（ML Kit `17.0.3`）**：
  - **暫態軌（Live Partial）**：過濾 `< 2` 字元、`sample(220ms)` 節流、`distinctUntilChanged()`、`collectLatest` 立即取消過時翻譯；可切換僅顯示原文。
  - **定稿軌（Final）**：獨立 `Channel` 不丟棄，即時更新最新 2 句已定稿譯文。
  - **後處理**：內建可編輯直播／VTuber 術語表（`配信→直播`、`スパチャ→SC`、`草→笑死`、`アーカイブ→存檔`、`初見→初次見面` 等），並整合 OpenCC4J 與台灣用語 `s2twp` 詞庫轉換。
- **輕量 XML 懸浮字幕窗與 Android 12+ 點擊穿透**：
  - 鎖定穿透（`FLAG_NOT_TOUCHABLE`）時，視窗層級 `alpha` 強制限制在 `InputManager.maximumObscuringOpacityForTouch.coerceAtMost(0.8f)` 以內，視窗尺寸維持 `WRAP_CONTENT`，避免被 Untrusted Touch 擋掉底下 App 點擊。
  - 常駐通知欄提供 4 個快捷按鈕：**暫停／繼續**、**鎖定穿透／解鎖拖曳**、**切換內錄／麥克風**、**停止服務**。
- **溫控保護與 Debug HUD**：監聽 `PowerManager.addThermalStatusListener` 與持續 `RTF > 0.75`，可自動降級切換為低發熱模式 B。
- **Blue Archive 風格 Jetpack Compose 介面**：含內建 **Debug 模擬餵音測試**（免模型日文直播模擬字幕測試、本地 WAV/PCM 100 ms 節奏餵音、合成音訊 RTF 壓測）。

---

## 系統架構（四通道並行管線）

```mermaid
flowchart LR
    A["AudioCaptureEngine<br/>16kHz / 16-bit / 100ms<br/>(MediaProjection / Mic)"] -->|"Channel(8, DROP_OLDEST)"| B["AsrEngine (單執行緒)<br/>Streaming Zipformer<br/>或 Silero VAD + SenseVoice"]
    B -->|"SharedFlow&lt;AsrEvent&gt;"| C["DualTrackTranslationPipeline<br/>Partial: sample(220ms)+collectLatest<br/>Final: 獨立 Channel + 術語 + s2twp"]
    C -->|"StateFlow&lt;OverlayUiState&gt;"| D["SubtitleOverlayManager<br/>輕量 XML + WindowManager<br/>Debug HUD + 溫控提醒"]
```

---

## 安裝與使用

### 1. 下載 APK
前往本專案 [Releases](https://github.com/LittleCatAlex/SokuSub/releases) 下載最新版本（`arm64-v8a` only，Android 10–15 / `minSdk = 29`, `targetSdk = 35`）：

```powershell
adb install -r SokuSub-v0.1.0-arm64-v8a-debug.apk
```

### 2. 首次開啟權限順序
於「總覽」頁依序完成：
1. **通知顯示權限（Android 13+）** — 常駐控制通知欄
2. **懸浮窗權限（`SYSTEM_ALERT_WINDOW`）** — 顯示即時字幕
3. **錄音／麥克風權限（`RECORD_AUDIO`）** — 內錄與麥克風收音備案
4. **螢幕／音訊擷取授權（`MediaProjection`）** — 點擊「啟動系統內錄」時授予

### 3. 下載或匯入離線模型
模型不會打包進 APK（維持輕量體積），請於 App 內 **「模型」** 頁一鍵下載（支援 HTTP Range 斷點續傳與解壓進度顯示），或手動匯入 `.tar.bz2`／已解壓資料夾：

| 模型 | 用途 | 官方下載連結 | 大小 |
|---|---|---|---|
| Streaming Zipformer 多語系 (INT8) | 模式 A 預設極速串流 | [下載 .tar.bz2](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-ar_en_id_ja_ru_th_vi_zh-2025-02-10.tar.bz2) | ~247 MB |
| Silero VAD | 模式 B 必裝切句組件 | [下載 .onnx](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx) | ~644 KB |
| SenseVoice Small (INT8) | 模式 B 低發熱備案（Zenfone 8 推薦） | [下載 .tar.bz2](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2) | ~158 MB |
| ReazonSpeech JA-EN（選裝） | 模式 B 日文加強備案 | [下載 .tar.bz2](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-zipformer-ja-en-reazonspeech-2025-01-17.tar.bz2) | ~418 MB |

> 第一次使用 **ML Kit 離線翻譯**（預設 `JA → ZH`）時亦需在「模型」頁預下載語言包，完成後即可純離線翻譯。

### 4. 免模型快速驗收
至 **「設定」** 頁 → **「Debug 模擬餵音測試」** → 點擊 **「日文直播模擬字幕測試（免模型驗收）」**，即可立即驗證 ML Kit、術語表、台灣繁體 `s2twp`、懸浮窗雙層排版與 Debug HUD 數據。

---

## 從原始碼建置

需求：**JDK 17**、**Android SDK 35**（`platforms;android-35`、`build-tools;35.0.0`）。

```powershell
# 1. 下載官方 sherpa-onnx v2.0.4 Android AAR 至 app/libs/
.\scripts\fetch-sherpa-aar.ps1

# 2. 執行單元測試與打包 arm64-v8a Debug APK
.\gradlew.bat testDebugUnitTest assembleDebug
```

輸出位置：`app/build/outputs/apk/debug/app-debug.apk`

---

## 相關文件

- [HANDOFF.md](HANDOFF.md) — 實機驗收步驟、自主工程決策、Debug HUD 判讀與已知限制
- [CHANGELOG.md](CHANGELOG.md) — 版本變更紀錄
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) — 第三方開源授權聲明
- [LICENSE](LICENSE) — 本專案授權條款
