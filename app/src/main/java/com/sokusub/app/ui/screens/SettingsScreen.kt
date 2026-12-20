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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokusub.app.BuildConfig
import com.sokusub.app.data.AppSettings
import com.sokusub.app.data.AsrMode
import com.sokusub.app.data.SegmentationPreset
import com.sokusub.app.data.SupportedLanguages
import com.sokusub.app.ui.components.BaButtonFill
import com.sokusub.app.ui.components.BaFlatStripCard
import com.sokusub.app.ui.components.BaSectionTag
import com.sokusub.app.ui.components.BaSlantedButton
import com.sokusub.app.ui.components.BaStatusChip
import com.sokusub.app.ui.theme.BaColors
import com.sokusub.app.update.UpdateState
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: AppSettings,
    isFeederRunning: Boolean,
    debugMessage: String?,
    onAsrModeChange: (AsrMode) -> Unit,
    onThreadsChange: (Int) -> Unit,
    onSourceLangChange: (String) -> Unit,
    onTargetLangChange: (String) -> Unit,
    onSegmentationPresetChange: (SegmentationPreset) -> Unit,
    onTranslatePartialChange: (Boolean) -> Unit,
    onS2TwpChange: (Boolean) -> Unit,
    onAutoThermalFallbackChange: (Boolean) -> Unit,
    onShowDebugHudChange: (Boolean) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onBgAlphaChange: (Float) -> Unit,
    onClickThroughChange: (Boolean) -> Unit,
    updateState: UpdateState,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onGithubTokenSave: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUpdateAction: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    onStartMockSubtitles: () -> Unit,
    onPickDebugAudioFile: () -> Unit,
    onStartSyntheticFeeder: () -> Unit,
    onDownloadSampleWav: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "引擎、外觀與除錯設定",
            color = BaColors.Navy,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold
        )

        // ASR Engine & Thermal Tuning
        BaFlatStripCard {
            BaSectionTag("ASR 引擎與散熱")
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaSlantedButton(
                    text = "模式 A：極速串流",
                    onClick = { onAsrModeChange(AsrMode.STREAMING_ZIPFORMER) },
                    fill = if (settings.asrMode == AsrMode.STREAMING_ZIPFORMER) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                    slantDegrees = 0f,
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
                BaSlantedButton(
                    text = "模式 B：VAD+離線",
                    onClick = { onAsrModeChange(AsrMode.VAD_OFFLINE_SENSEVOICE) },
                    fill = if (settings.asrMode == AsrMode.VAD_OFFLINE_SENSEVOICE) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                    slantDegrees = 0f,
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text("CPU 推論執行緒數（建議 2，高散熱機型可選 3）：${settings.asrThreads}", color = BaColors.Navy, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3).forEach { count ->
                    BaSlantedButton(
                        text = "$count 執行緒",
                        onClick = { onThreadsChange(count) },
                        fill = if (settings.asrThreads == count) BaButtonFill.YELLOW else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            ToggleRow(
                title = "溫控／高 RTF 自動降級",
                subtitle = "進入 MODERATE 以上或持續 RTF > 0.75 自動切換模式 B",
                checked = settings.autoThermalFallback,
                onCheckedChange = onAutoThermalFallbackChange
            )
        }

        // Translation & Post-processing
        BaFlatStripCard {
            BaSectionTag("翻譯與台灣用語")
            Spacer(modifier = Modifier.height(8.dp))
            Text("來源語言", color = BaColors.Navy, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SupportedLanguages.sourceOptions.forEach { opt ->
                    BaSlantedButton(
                        text = opt.code.uppercase(),
                        onClick = { onSourceLangChange(opt.code) },
                        fill = if (settings.sourceLang == opt.code) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 34.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text("目標語言", color = BaColors.Navy, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SupportedLanguages.targetOptions.forEach { opt ->
                    BaSlantedButton(
                        text = opt.code.uppercase(),
                        onClick = { onTargetLangChange(opt.code) },
                        fill = if (settings.targetLang == opt.code) BaButtonFill.CYAN else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 34.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text("斷句與翻譯節奏", color = BaColors.Navy, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SegmentationPreset.entries.forEach { preset ->
                    BaSlantedButton(
                        text = preset.shortLabel,
                        onClick = { onSegmentationPresetChange(preset) },
                        fill = if (settings.segmentationPreset == preset) BaButtonFill.YELLOW else BaButtonFill.LIGHT_BLUE,
                        slantDegrees = 0f,
                        minHeight = 36.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = settings.segmentationPreset.description,
                color = BaColors.Muted,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            ToggleRow(
                title = "暫態即時顯示翻譯",
                subtitle = "預設關閉：講話時先顯示原文、句尾定稿後再翻譯（語意最準）；開啟則邊講邊譯",
                checked = settings.translatePartial,
                onCheckedChange = onTranslatePartialChange
            )
            ToggleRow(
                title = "簡體轉台灣繁體 (s2twp)",
                subtitle = "透過 OpenCC4J 與台灣用語詞庫即時轉換",
                checked = settings.enableS2Twp,
                onCheckedChange = onS2TwpChange
            )
        }

        // Overlay Appearance
        BaFlatStripCard {
            BaSectionTag("懸浮字幕外觀與穿透")
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "字幕字體大小：${settings.overlayFontSizeSp.roundToInt()} sp",
                color = BaColors.Navy,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = settings.overlayFontSizeSp,
                onValueChange = onFontSizeChange,
                valueRange = 12f..32f,
                colors = SliderDefaults.colors(
                    thumbColor = BaColors.Yellow,
                    activeTrackColor = BaColors.Cyan,
                    inactiveTrackColor = BaColors.LightBlue
                )
            )
            Text(
                text = "底板透明度：${(settings.overlayBgAlpha * 100).roundToInt()}%（鎖定穿透上限 80%）",
                color = BaColors.Navy,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = settings.overlayBgAlpha,
                onValueChange = onBgAlphaChange,
                valueRange = 0.2f..0.8f,
                colors = SliderDefaults.colors(
                    thumbColor = BaColors.Yellow,
                    activeTrackColor = BaColors.Cyan,
                    inactiveTrackColor = BaColors.LightBlue
                )
            )
            ToggleRow(
                title = "鎖定點擊穿透（Android 12+ 相容）",
                subtitle = "啟用 FLAG_NOT_TOUCHABLE 並將視窗 alpha 限制 ≤ 0.8",
                checked = settings.overlayClickThrough,
                onCheckedChange = onClickThroughChange
            )
            ToggleRow(
                title = "顯示 Debug HUD 效能小字",
                subtitle = "顯示 RTF、ML Kit 耗時、總延遲與系統溫控等級",
                checked = settings.showDebugHud,
                onCheckedChange = onShowDebugHudChange
            )
        }

        // App Update Checker
        BaFlatStripCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BaSectionTag("應用程式更新")
                BaStatusChip(
                    label = when (updateState) {
                        UpdateState.Checking -> "檢查中…"
                        is UpdateState.UpToDate -> "已最新"
                        is UpdateState.Available -> "新版本 ${updateState.release.tagName}"
                        is UpdateState.Downloading -> "下載 ${updateState.percent}%"
                        is UpdateState.ReadyToInstall -> "待安裝"
                        is UpdateState.Error -> "需注意"
                        UpdateState.Idle -> "v${BuildConfig.VERSION_NAME}"
                    },
                    ok = updateState is UpdateState.UpToDate || updateState is UpdateState.Idle
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "目前版本：v${BuildConfig.VERSION_NAME}",
                color = BaColors.Navy,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            when (updateState) {
                is UpdateState.UpToDate -> Text(
                    text = "目前已經是最新版本。",
                    color = BaColors.OkText,
                    fontSize = 12.sp
                )
                is UpdateState.Available -> Text(
                    text = "偵測到新版本：${updateState.release.tagName}",
                    color = BaColors.Navy,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                is UpdateState.Downloading -> Text(
                    text = "下載中：${updateState.percent}%",
                    color = BaColors.SecondaryText,
                    fontSize = 12.sp
                )
                is UpdateState.ReadyToInstall -> Text(
                    text = "新版本 ${updateState.release.tagName} 下載完成，點擊立即安裝。",
                    color = BaColors.OkText,
                    fontSize = 12.sp
                )
                is UpdateState.Error -> Text(
                    text = updateState.message,
                    color = BaColors.WarnText,
                    fontSize = 12.sp
                )
                else -> Unit
            }
            Spacer(modifier = Modifier.height(6.dp))
            ToggleRow(
                title = "啟動時自動檢查更新",
                subtitle = "連線 GitHub Releases 偵測新版本（不會自動安裝）",
                checked = settings.autoCheckUpdate,
                onCheckedChange = onAutoCheckUpdateChange
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaSlantedButton(
                    text = if (updateState is UpdateState.Checking) "檢查中…" else "立即檢查更新",
                    onClick = onCheckUpdate,
                    enabled = updateState !is UpdateState.Checking && updateState !is UpdateState.Downloading,
                    fill = BaButtonFill.CYAN,
                    slantDegrees = 0f,
                    minHeight = 38.dp,
                    modifier = Modifier.weight(1f)
                )
                BaSlantedButton(
                    text = "開啟 Releases",
                    onClick = onOpenReleasesPage,
                    fill = BaButtonFill.WHITE,
                    slantDegrees = 0f,
                    minHeight = 38.dp,
                    modifier = Modifier.weight(1f)
                )
            }
            if (updateState is UpdateState.Available || updateState is UpdateState.ReadyToInstall) {
                Spacer(modifier = Modifier.height(8.dp))
                BaSlantedButton(
                    text = if (updateState is UpdateState.ReadyToInstall) {
                        "立即安裝 ${updateState.release.tagName}"
                    } else {
                        "下載並安裝 ${(updateState as UpdateState.Available).release.tagName}"
                    },
                    onClick = onOpenUpdateAction,
                    fill = BaButtonFill.YELLOW,
                    slantDegrees = 0f,
                    minHeight = 40.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            var tokenDraft by remember(settings.githubToken) { mutableStateOf(settings.githubToken) }
            OutlinedTextField(
                value = tokenDraft,
                onValueChange = { tokenDraft = it },
                label = { Text("私有倉庫唯讀 GitHub Token（選填）", fontSize = 12.sp) },
                placeholder = { Text("Public 倉庫免填", fontSize = 12.sp) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaSlantedButton(
                    text = "儲存 Token",
                    onClick = { onGithubTokenSave(tokenDraft) },
                    fill = BaButtonFill.LIGHT_BLUE,
                    slantDegrees = 0f,
                    minHeight = 34.dp,
                    modifier = Modifier.weight(1f)
                )
                if (settings.githubToken.isNotBlank()) {
                    BaSlantedButton(
                        text = "清除",
                        onClick = {
                            tokenDraft = ""
                            onGithubTokenSave("")
                        },
                        fill = BaButtonFill.WHITE,
                        slantDegrees = 0f,
                        minHeight = 34.dp,
                        modifier = Modifier.weight(0.6f)
                    )
                }
            }
        }

        // Debug Audio Feeder
        BaFlatStripCard {
            BaSectionTag("Debug 模擬餵音測試")
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "無需真實直播即可驗證端到端字幕、ML Kit、術語表、s2twp 與懸浮窗延遲。",
                color = BaColors.Muted,
                fontSize = 12.sp
            )
            if (!debugMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = debugMessage, color = BaColors.SecondaryText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(10.dp))
            BaSlantedButton(
                text = if (isFeederRunning) "測試進行中…" else "日文直播模擬字幕測試（免模型驗收）",
                onClick = onStartMockSubtitles,
                enabled = !isFeederRunning,
                fill = BaButtonFill.YELLOW,
                slantDegrees = 0f,
                minHeight = 42.dp,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaSlantedButton(
                    text = "選取 WAV/PCM 餵音",
                    onClick = onPickDebugAudioFile,
                    enabled = !isFeederRunning,
                    fill = BaButtonFill.CYAN,
                    slantDegrees = 0f,
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
                BaSlantedButton(
                    text = "合成音訊 RTF 壓測",
                    onClick = onStartSyntheticFeeder,
                    enabled = !isFeederRunning,
                    fill = BaButtonFill.LIGHT_BLUE,
                    slantDegrees = 0f,
                    minHeight = 40.dp,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            BaSlantedButton(
                text = "下載官方測試音檔 (test_silero_vad.wav)",
                onClick = onDownloadSampleWav,
                fill = BaButtonFill.WHITE,
                slantDegrees = 0f,
                minHeight = 36.dp,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, color = BaColors.Navy, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(text = subtitle, color = BaColors.Muted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BaColors.White,
                checkedTrackColor = BaColors.Cyan,
                uncheckedThumbColor = BaColors.White,
                uncheckedTrackColor = BaColors.Border
            )
        )
    }
}
