# SokuSub 第三方開源元件與授權聲明（Third-Party Notices）

## 1. sherpa-onnx（Apache License 2.0）
- 來源：https://github.com/k2-fsa/sherpa-onnx
- 用途：本機離線串流／非串流語音辨識（`OnlineRecognizer`、`OfflineRecognizer`、`Vad`），固定版本 `v2.0.4`。
- 下載方式：透過 `scripts/fetch-sherpa-aar.ps1` 下載官方預編譯 `sherpa-onnx-2.0.4.aar` 放入 `app/libs/`（不提交至 Git）。

## 2. ML Kit On-Device Translation
- 套件：`com.google.mlkit:translate:17.0.3`
- 用途：裝置端離線機器翻譯（預設日文轉中文）。

## 3. OpenCC4J（Apache License 2.0）
- 套件：`com.github.houbb:opencc4j:1.14.0`
- 用途：簡體中文轉台灣繁體中文基礎轉換，搭配內建台灣用語對照表。

## 4. Apache Commons Compress（Apache License 2.0）
- 套件：`org.apache.commons:commons-compress:1.26.2`
- 用途：安全解壓官方 `.tar.bz2` 語音模型壓縮檔（含 Zip-Slip 路徑遍歷防護）。

## 5. OkHttp（Apache License 2.0）
- 套件：`com.squareup.okhttp3:okhttp:4.12.0`
- 用途：模型 HTTP Range 斷點續傳下載。

## 6. SokuSub 主標題品牌標誌幾何與裝飾圖（MIT License）
- 標誌 `app/src/main/res/drawable-nodpi/sokusub_brand_logo.png` 依 `nulla2011/bluearchive-logo` 演算法及隨附 `halo.png`、`cross.png` 資產重新生成（產品名稱 `Soku` / `Sub`）。
- Copyright (c) 2023 nulla（MIT License），原技能固定來源提交 `08ae82cb5670aa5aeab6b4f9c1073149ab454b2e`。
