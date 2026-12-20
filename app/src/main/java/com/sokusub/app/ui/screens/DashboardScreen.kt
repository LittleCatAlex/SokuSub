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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sokusub.app.data.AppSettings
import com.sokusub.app.data.AsrMode
import com.sokusub.app.service.ServiceRuntimeState
import com.sokusub.app.ui.components.BaButtonFill
import com.sokusub.app.ui.components.BaFlatStripCard
import com.sokusub.app.ui.components.BaSectionTag
import com.sokusub.app.ui.components.BaSlantedButton
import com.sokusub.app.ui.components.BaSlantedCard
import com.sokusub.app.ui.components.BaStatusChip
import com.sokusub.app.ui.theme.BaColors
import com.sokusub.app.update.UpdateState
import java.util.Locale

data class ReadinessStatus(
    val overlayGranted: Boolean,
    val micGranted: Boolean,
    val notifGranted: Boolean,
    val streamingModelReady: Boolean,
    val vadOfflineReady: Boolean,
    val mlKitReady: Boolean
)

@Composable
fun DashboardScreen(
    settings: AppSettings,
    serviceState: ServiceRuntimeState,
    readiness: ReadinessStatus,
    updateState: UpdateState,
    onOpenUpdateDialog: () -> Unit,
    onStartSystemAudio: () -> Unit,
    onStartMicMode: () -> Unit,
    onStopService: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleClickThrough: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestNotifPermission: () -> Unit,
    onGoToModels: () -> Unit
) {
    val activeModelReady = when (settings.asrMode) {
        AsrMode.STREAMING_ZIPFORMER -> readiness.streamingModelReady
        AsrMode.VAD_OFFLINE_SENSEVOICE -> readiness.vadOfflineReady
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Optional compact update banner when a newer release is detected
        when (updateState) {
            is UpdateState.Available -> {
                BaFlatStripCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            BaSectionTag("發現新版本 ${updateState.release.tagName}")
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "點擊立即下載並安裝更新",
                                color = BaColors.Muted,
                                fontSize = 12.sp
                            )
                        }
                        BaSlantedButton(
                            text = "立即更新",
                            onClick = onOpenUpdateDialog,
                            fill = BaButtonFill.YELLOW,
                            slantDegrees = 0f,
                            minHeight = 36.dp
                        )
                    }
                }
            }

            is UpdateState.Downloading -> {
                BaFlatStripCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "正在下載更新 ${updateState.release.tagName}（${updateState.percent}%）",
                            color = BaColors.Navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        BaSlantedButton(
                            text = "檢視",
                            onClick = onOpenUpdateDialog,
                            fill = BaButtonFill.CYAN,
                            slantDegrees = 0f,
                            minHeight = 32.dp
                        )
                    }
                }
            }

            is UpdateState.ReadyToInstall -> {
                BaFlatStripCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "更新 ${updateState.release.tagName} 已就緒",
                            color = BaColors.Navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        BaSlantedButton(
                            text = "立即安裝",
                            onClick = onOpenUpdateDialog,
                            fill = BaButtonFill.YELLOW,
                            slantDegrees = 0f,
                            minHeight = 34.dp
                        )
                    }
                }
            }

            else -> Unit
        }

        // Hero slanted launch card
        BaSlantedCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BaSectionTag(text = if (serviceState.isRunning) "運行中" else "待機中")
                Text(
                    text = settings.asrMode.shortLabel,
                    color = BaColors.SecondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "純離線低延遲直播翻譯",
                color = BaColors.Navy,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = serviceState.statusMessage,
                color = if (serviceState.lastError != null) BaColors.ErrorText else BaColors.Muted,
                fontSize = 13.sp
            )
            if (serviceState.lastError != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = serviceState.lastError,
                    color = BaColors.ErrorText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            if (!serviceState.isRunning) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BaSlantedButton(
                        text = "啟動系統內錄",
                        onClick = onStartSystemAudio,
                        fill = BaButtonFill.YELLOW,
                        slantDegrees = 14f,
                        modifier = Modifier.weight(1.15f)
                    )
                    BaSlantedButton(
                        text = "麥克風模式",
                        onClick = onStartMicMode,
                        fill = BaButtonFill.CYAN,
                        slantDegrees = 10f,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BaSlantedButton(
                        text = if (serviceState.isPaused) "繼續翻譯" else "暫停",
                        onClick = onTogglePause,
                        fill = BaButtonFill.CYAN,
                        modifier = Modifier.weight(1f)
                    )
                    BaSlantedButton(
                        text = if (serviceState.isClickThrough) "解鎖拖曳" else "鎖定穿透",
                        onClick = onToggleClickThrough,
                        fill = BaButtonFill.LIGHT_BLUE,
                        modifier = Modifier.weight(1f)
                    )
                    BaSlantedButton(
                        text = "停止",
                        onClick = onStopService,
                        fill = BaButtonFill.WHITE,
                        modifier = Modifier.weight(0.75f)
                    )
                }
            }
        }

        // Permission & model readiness strip
        BaFlatStripCard {
            Text(
                text = "權限與離線資源檢查",
                color = BaColors.Navy,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            ReadinessRow(
                label = "懸浮窗顯示權限 (SYSTEM_ALERT_WINDOW)",
                ready = readiness.overlayGranted,
                fixText = "前往開啟",
                onFix = onRequestOverlayPermission
            )
            Spacer(modifier = Modifier.height(6.dp))
            ReadinessRow(
                label = "麥克風／錄音權限 (RECORD_AUDIO)",
                ready = readiness.micGranted,
                fixText = "立即授權",
                onFix = onRequestMicPermission
            )
            Spacer(modifier = Modifier.height(6.dp))
            ReadinessRow(
                label = "通知顯示權限 (Android 13+)",
                ready = readiness.notifGranted,
                fixText = "立即授權",
                onFix = onRequestNotifPermission
            )
            Spacer(modifier = Modifier.height(6.dp))
            ReadinessRow(
                label = "ASR 模型（${settings.asrMode.shortLabel}）",
                ready = activeModelReady,
                fixText = "去下載",
                onFix = onGoToModels
            )
            Spacer(modifier = Modifier.height(6.dp))
            ReadinessRow(
                label = "ML Kit 翻譯模型（${settings.sourceLang.uppercase()} → ${settings.targetLang.uppercase()}）",
                ready = readiness.mlKitReady,
                fixText = "去下載",
                onFix = onGoToModels
            )
        }

        // Live telemetry card
        BaFlatStripCard {
            Text(
                text = "即時效能與溫控遙測",
                color = BaColors.Navy,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            val h = serviceState.hud
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricBox("ASR RTF", String.format(Locale.US, "%.2f", h.rtf), h.rtf > 0.75f, Modifier.weight(1f))
                MetricBox("ML Kit", "${h.mlKitMs} ms", false, Modifier.weight(1f))
                MetricBox("總延遲", "${h.totalLatencyMs} ms", h.totalLatencyMs > 1000L, Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BaStatusChip("音訊：${h.audioHealth.label}", ok = h.audioHealth.name != "BLOCKED_SUSPECTED")
                BaStatusChip("溫控：${h.thermalLevel.label}", ok = h.thermalLevel.ordinal < 2)
                BaStatusChip("執行緒：${settings.asrThreads}", ok = true)
            }
            if (h.thermalWarning != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = h.thermalWarning,
                    color = BaColors.WarnText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Latest subtitle preview inside app
        if (serviceState.latestLines.isNotEmpty() || serviceState.latestPartial.isNotEmpty()) {
            BaFlatStripCard {
                Text(
                    text = "最新字幕預覽",
                    color = BaColors.Navy,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                serviceState.latestLines.forEach { line ->
                    Text(
                        text = line.translated,
                        color = BaColors.Navy,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = line.original,
                        color = BaColors.Muted,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                if (serviceState.latestPartial.isNotEmpty()) {
                    Text(
                        text = "… ${serviceState.latestPartial}",
                        color = BaColors.SlateIcon,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ReadinessRow(
    label: String,
    ready: Boolean,
    fixText: String,
    onFix: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = BaColors.Navy,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        if (ready) {
            BaStatusChip("就緒", ok = true)
        } else {
            BaSlantedButton(
                text = fixText,
                onClick = onFix,
                fill = BaButtonFill.LIGHT_BLUE,
                slantDegrees = 0f,
                minHeight = 32.dp
            )
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, warn: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text(text = label, color = BaColors.Muted, fontSize = 11.sp)
        Text(
            text = value,
            color = if (warn) BaColors.WarnText else BaColors.Navy,
            fontSize = 16.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}
