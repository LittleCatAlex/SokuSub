package com.sokusub.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokusub.app.data.AppSettings
import com.sokusub.app.model.ModelCatalog
import com.sokusub.app.model.ModelProgress
import com.sokusub.app.model.ModelSpec
import com.sokusub.app.ui.components.BaButtonFill
import com.sokusub.app.ui.components.BaFlatStripCard
import com.sokusub.app.ui.components.BaSectionTag
import com.sokusub.app.ui.components.BaSlantedButton
import com.sokusub.app.ui.components.BaStatusChip
import com.sokusub.app.ui.theme.BaColors
import java.util.Locale

@Composable
fun ModelsScreen(
    settings: AppSettings,
    modelStates: Map<String, ModelProgress>,
    mlKitSourceReady: Boolean,
    mlKitTargetReady: Boolean,
    mlKitDownloading: Boolean,
    mlKitStatusMessage: String?,
    onDownloadModel: (ModelSpec, Boolean) -> Unit,
    onCancelDownload: (ModelSpec) -> Unit,
    onDeleteModel: (ModelSpec) -> Unit,
    onImportArchive: (ModelSpec) -> Unit,
    onImportFolder: (ModelSpec) -> Unit,
    onDownloadMlKitPair: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "離線模型管理",
            color = BaColors.Navy,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "模型不打包進 APK，均下載／解壓至 App 私有目錄 files/models/。支援斷點續傳與本機手動匯入。",
            color = BaColors.Muted,
            fontSize = 12.sp
        )

        // ML Kit Offline Translation Pack
        BaFlatStripCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BaSectionTag("ML Kit 離線翻譯")
                BaStatusChip(
                    label = if (mlKitSourceReady && mlKitTargetReady) "已就緒" else "待下載",
                    ok = mlKitSourceReady && mlKitTargetReady
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "語言對：${settings.sourceLang.uppercase()} → ${settings.targetLang.uppercase()}（含台灣繁體中文後處理）",
                color = BaColors.Navy,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            if (!mlKitStatusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = mlKitStatusMessage, color = BaColors.Muted, fontSize = 12.sp)
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (mlKitDownloading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = BaColors.Cyan,
                    trackColor = BaColors.LightBlue
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            BaSlantedButton(
                text = if (mlKitDownloading) "預下載中…" else "預下載／檢查翻譯模型",
                onClick = onDownloadMlKitPair,
                enabled = !mlKitDownloading,
                fill = BaButtonFill.CYAN,
                slantDegrees = 0f,
                minHeight = 40.dp
            )
        }

        // sherpa-onnx ASR / VAD Models
        ModelCatalog.entries.forEach { spec ->
            val progress = modelStates[spec.id] ?: ModelProgress.Idle
            val sizeMb = spec.expectedSizeBytes / (1024.0 * 1024.0)
            BaFlatStripCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BaSectionTag(spec.recommendedFor)
                    BaStatusChip(
                        label = when (progress) {
                            is ModelProgress.Ready -> "已安裝"
                            is ModelProgress.Downloading -> "下載 ${progress.percent}%"
                            is ModelProgress.Extracting -> "解壓 ${progress.percent}%"
                            is ModelProgress.Error -> "未完成"
                            ModelProgress.Idle -> String.format(Locale.US, "%.1f MB", sizeMb)
                        },
                        ok = progress is ModelProgress.Ready
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = spec.displayName,
                    color = BaColors.Navy,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = spec.subtitle,
                    color = BaColors.Muted,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                when (progress) {
                    is ModelProgress.Downloading -> {
                        LinearProgressIndicator(
                            progress = { progress.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = BaColors.Cyan,
                            trackColor = BaColors.LightBlue
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val readMb = progress.bytesRead / (1024.0 * 1024.0)
                        val totalMb = progress.totalBytes / (1024.0 * 1024.0)
                        Text(
                            text = String.format(Locale.US, "下載中 %.1f / %.1f MB (%d%%)", readMb, totalMb, progress.percent),
                            color = BaColors.SecondaryText,
                            fontSize = 11.sp
                        )
                    }

                    is ModelProgress.Extracting -> {
                        LinearProgressIndicator(
                            progress = { progress.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = BaColors.Yellow,
                            trackColor = BaColors.LightBlue
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "解壓縮中：${progress.currentEntry}",
                            color = BaColors.SecondaryText,
                            fontSize = 11.sp
                        )
                    }

                    is ModelProgress.Error -> {
                        Text(
                            text = progress.message,
                            color = BaColors.WarnText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    is ModelProgress.Ready -> {
                        Text(
                            text = "路徑：${progress.path}",
                            color = BaColors.Muted,
                            fontSize = 10.sp
                        )
                    }

                    ModelProgress.Idle -> Unit
                }

                Spacer(modifier = Modifier.height(10.dp))
                val busy = progress is ModelProgress.Downloading || progress is ModelProgress.Extracting
                val isDownloading = progress is ModelProgress.Downloading
                val isResume = progress is ModelProgress.Error && progress.hasPartialFile
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (progress !is ModelProgress.Ready) {
                        BaSlantedButton(
                            text = when {
                                isDownloading -> "下載中…"
                                busy -> "解壓中…"
                                isResume -> "續傳下載"
                                else -> "下載"
                            },
                            onClick = { onDownloadModel(spec, false) },
                            enabled = !busy,
                            fill = BaButtonFill.YELLOW,
                            slantDegrees = 0f,
                            minHeight = 38.dp,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        BaSlantedButton(
                            text = "刪除模型",
                            onClick = { onDeleteModel(spec) },
                            fill = BaButtonFill.WHITE,
                            slantDegrees = 0f,
                            minHeight = 38.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (isDownloading) {
                        BaSlantedButton(
                            text = "取消",
                            onClick = { onCancelDownload(spec) },
                            fill = BaButtonFill.WHITE,
                            slantDegrees = 0f,
                            minHeight = 38.dp,
                            modifier = Modifier.weight(0.75f)
                        )
                    } else {
                        BaSlantedButton(
                            text = if (spec.isArchive) "匯入壓縮檔" else "匯入檔案",
                            onClick = { onImportArchive(spec) },
                            enabled = !busy,
                            fill = BaButtonFill.LIGHT_BLUE,
                            slantDegrees = 0f,
                            minHeight = 38.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (isResume && !busy) {
                    Spacer(modifier = Modifier.height(6.dp))
                    BaSlantedButton(
                        text = "清除暫存並重新下載",
                        onClick = { onDownloadModel(spec, true) },
                        fill = BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (spec.isArchive && !busy) {
                    Spacer(modifier = Modifier.height(6.dp))
                    BaSlantedButton(
                        text = "手動匯入已解壓資料夾",
                        onClick = { onImportFolder(spec) },
                        fill = BaButtonFill.WHITE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
