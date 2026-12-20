package com.sokusub.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.sokusub.app.BuildConfig
import com.sokusub.app.R
import com.sokusub.app.SokuSubApp
import com.sokusub.app.model.ModelCatalog
import com.sokusub.app.model.ModelProgress
import com.sokusub.app.model.ModelSpec
import com.sokusub.app.service.LiveTranslateService
import com.sokusub.app.service.ServiceController
import com.sokusub.app.translation.MlKitTextTranslator
import com.sokusub.app.ui.components.BaBottomNavBar
import com.sokusub.app.ui.components.BaButtonFill
import com.sokusub.app.ui.components.BaFourSymbolAccent
import com.sokusub.app.ui.components.BaGeometricBackground
import com.sokusub.app.ui.components.BaPopupDialog
import com.sokusub.app.ui.components.BaSlantedButton
import com.sokusub.app.ui.components.SokuTab
import com.sokusub.app.ui.screens.DashboardScreen
import com.sokusub.app.ui.screens.GlossaryScreen
import com.sokusub.app.ui.screens.ModelsScreen
import com.sokusub.app.ui.screens.ReadinessStatus
import com.sokusub.app.ui.screens.SettingsScreen
import com.sokusub.app.ui.theme.BaColors
import com.sokusub.app.ui.theme.SokuSubTheme
import com.sokusub.app.update.AppUpdateManager
import com.sokusub.app.update.UpdateState
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val app by lazy { application as SokuSubApp }
    private val settingsRepo by lazy { app.settingsRepository }
    private val modelDownloader by lazy { app.modelDownloader }
    private val appUpdateManager by lazy { app.appUpdateManager }

    private var pendingImportSpec: ModelSpec? = null
    private var pendingInstallApk: File? = null
    private var autoCheckDone = false
    private var debugMessageState = mutableStateOf<String?>(null)
    private var permissionTick = mutableStateOf(0)

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(this, LiveTranslateService::class.java).apply {
                action = LiveTranslateService.ACTION_START_PROJECTION
                putExtra(LiveTranslateService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(LiveTranslateService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, intent)
        } else {
            ServiceController.update { it.copy(statusMessage = "已取消螢幕擷取授權") }
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionTick.value++
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionTick.value++
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        permissionTick.value++
    }

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apk = pendingInstallApk
        pendingInstallApk = null
        if (apk != null && apk.exists() && packageManager.canRequestPackageInstalls()) {
            launchApkInstaller(apk)
        }
    }

    private val importArchiveLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val spec = pendingImportSpec ?: return@registerForActivityResult
        pendingImportSpec = null
        if (uri != null) {
            lifecycleScope.launch {
                modelDownloader.importLocalArchive(spec, uri)
            }
        }
    }

    private val importFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val spec = pendingImportSpec ?: return@registerForActivityResult
        pendingImportSpec = null
        if (uri != null) {
            lifecycleScope.launch {
                modelDownloader.importLocalDirectoryTree(spec, uri)
            }
        }
    }

    private val debugAudioFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (!ensureOverlayAndMicForDebug()) return@registerForActivityResult
            val intent = Intent(this, LiveTranslateService::class.java).apply {
                action = LiveTranslateService.ACTION_START_DEBUG_AUDIO_FILE
                putExtra(LiveTranslateService.EXTRA_AUDIO_URI, uri.toString())
            }
            ContextCompat.startForegroundService(this, intent)
            debugMessageState.value = "已送入 100ms 模擬餵音：${uri.lastPathSegment}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            SokuSubTheme {
                SokuSubRootScreen()
            }
        }

        if (intent?.getBooleanExtra(EXTRA_REQUEST_PROJECTION, false) == true) {
            requestScreenCaptureAndStart()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_REQUEST_PROJECTION, false)) {
            requestScreenCaptureAndStart()
        }
    }

    override fun onResume() {
        super.onResume()
        permissionTick.value++
        modelDownloader.refreshAllStates()
    }

    @Composable
    private fun SokuSubRootScreen() {
        val scope = rememberCoroutineScope()
        var selectedTab by remember { mutableStateOf(SokuTab.DASHBOARD) }

        val settings by settingsRepo.settingsFlow.collectAsState(initial = com.sokusub.app.data.AppSettings())
        val glossary by settingsRepo.glossaryFlow.collectAsState(initial = com.sokusub.app.data.DefaultGlossary.rules)
        val serviceState by ServiceController.state.collectAsState()
        val modelStates by modelDownloader.states.collectAsState()
        val updateState by appUpdateManager.state.collectAsState()
        val tick by permissionTick
        val debugMsg by debugMessageState

        var showUpdateDialog by remember { mutableStateOf(false) }

        LaunchedEffect(settings.autoCheckUpdate, settings.githubToken) {
            if (!autoCheckDone && settings.autoCheckUpdate) {
                autoCheckDone = true
                appUpdateManager.startCheckForUpdate(
                    currentVersion = BuildConfig.VERSION_NAME,
                    githubToken = settings.githubToken,
                    silent = true
                )
            }
        }

        LaunchedEffect(updateState) {
            when (val u = updateState) {
                is UpdateState.Available -> if (!u.dismissed) showUpdateDialog = true
                is UpdateState.Downloading -> showUpdateDialog = true
                is UpdateState.ReadyToInstall -> {
                    showUpdateDialog = true
                    triggerApkInstall(u.apkFile)
                }
                else -> Unit
            }
        }

        var mlKitSrcReady by remember { mutableStateOf(false) }
        var mlKitDstReady by remember { mutableStateOf(false) }
        var mlKitDownloading by remember { mutableStateOf(false) }
        var mlKitStatusMsg by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(settings.sourceLang, settings.targetLang, tick) {
            mlKitSrcReady = MlKitTextTranslator.isModelDownloaded(settings.sourceLang)
            mlKitDstReady = MlKitTextTranslator.isModelDownloaded(settings.targetLang)
        }

        val overlayGranted = remember(tick) { Settings.canDrawOverlays(this@MainActivity) }
        val micGranted = remember(tick) {
            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        }
        val notifGranted = remember(tick) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        val streamingReady = modelStates[ModelCatalog.STREAMING_ZIPFORMER_ID] is ModelProgress.Ready
        val vadReady = modelStates[ModelCatalog.SILERO_VAD_ID] is ModelProgress.Ready
        val senseReady = modelStates[ModelCatalog.SENSEVOICE_SMALL_ID] is ModelProgress.Ready
        val reazonReady = modelStates[ModelCatalog.REAZONSPEECH_JA_EN_ID] is ModelProgress.Ready

        val readiness = ReadinessStatus(
            overlayGranted = overlayGranted,
            micGranted = micGranted,
            notifGranted = notifGranted,
            streamingModelReady = streamingReady,
            vadOfflineReady = vadReady && (senseReady || reazonReady),
            mlKitReady = mlKitSrcReady && mlKitDstReady
        )

        BaGeometricBackground(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Single unique top-level shell header containing the generated SokuSub brand logo
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BaColors.White.copy(alpha = 0.96f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.sokusub_brand_logo),
                            contentDescription = "SokuSub",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(34.dp)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            BaFourSymbolAccent()
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "OFFLINE v${BuildConfig.VERSION_NAME}",
                                color = BaColors.Muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                    // Short yellow underline bar under top header (BA signature)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .weight(0.28f)
                                .height(3.dp)
                                .background(BaColors.YellowLine)
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.72f)
                                .height(3.dp)
                                .background(BaColors.Cyan)
                        )
                    }
                }

                // Active tab content
                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        SokuTab.DASHBOARD -> DashboardScreen(
                            settings = settings,
                            serviceState = serviceState,
                            readiness = readiness,
                            updateState = updateState,
                            onOpenUpdateDialog = {
                                appUpdateManager.reopenPrompt()
                                showUpdateDialog = true
                            },
                            onStartSystemAudio = { requestScreenCaptureAndStart() },
                            onStartMicMode = { startMicrophoneService() },
                            onStopService = { sendServiceAction(LiveTranslateService.ACTION_STOP) },
                            onTogglePause = { sendServiceAction(LiveTranslateService.ACTION_TOGGLE_PAUSE) },
                            onToggleClickThrough = { sendServiceAction(LiveTranslateService.ACTION_TOGGLE_CLICK_THROUGH) },
                            onRequestOverlayPermission = { openOverlaySettings() },
                            onRequestMicPermission = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onRequestNotifPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onGoToModels = { selectedTab = SokuTab.MODELS }
                        )

                        SokuTab.MODELS -> ModelsScreen(
                            settings = settings,
                            modelStates = modelStates,
                            mlKitSourceReady = mlKitSrcReady,
                            mlKitTargetReady = mlKitDstReady,
                            mlKitDownloading = mlKitDownloading,
                            mlKitStatusMessage = mlKitStatusMsg,
                            onDownloadModel = { spec, force ->
                                modelDownloader.startDownload(spec, force)
                            },
                            onCancelDownload = { spec ->
                                modelDownloader.cancelDownload(spec.id)
                            },
                            onDeleteModel = { spec -> modelDownloader.deleteModel(spec) },
                            onImportArchive = { spec ->
                                pendingImportSpec = spec
                                importArchiveLauncher.launch(arrayOf("*/*"))
                            },
                            onImportFolder = { spec ->
                                pendingImportSpec = spec
                                importFolderLauncher.launch(null)
                            },
                            onDownloadMlKitPair = {
                                scope.launch {
                                    mlKitDownloading = true
                                    mlKitStatusMsg = "下載 ${settings.sourceLang.uppercase()} / ${settings.targetLang.uppercase()} 離線模型中…"
                                    val r1 = MlKitTextTranslator.downloadLanguageModel(settings.sourceLang)
                                    val r2 = MlKitTextTranslator.downloadLanguageModel(settings.targetLang)
                                    mlKitSrcReady = r1.isSuccess || MlKitTextTranslator.isModelDownloaded(settings.sourceLang)
                                    mlKitDstReady = r2.isSuccess || MlKitTextTranslator.isModelDownloaded(settings.targetLang)
                                    mlKitDownloading = false
                                    mlKitStatusMsg = if (mlKitSrcReady && mlKitDstReady) {
                                        "ML Kit 離線模型已就緒"
                                    } else {
                                        "下載未完成：${r1.exceptionOrNull()?.message ?: r2.exceptionOrNull()?.message ?: "請檢查網路"}"
                                    }
                                }
                            }
                        )

                        SokuTab.GLOSSARY -> GlossaryScreen(
                            rules = glossary,
                            onAddRule = { src, dst, stage ->
                                scope.launch { settingsRepo.addGlossaryRule(src, dst, stage) }
                            },
                            onToggleRule = { id, enabled ->
                                scope.launch { settingsRepo.toggleGlossaryRule(id, enabled) }
                            },
                            onDeleteRule = { id ->
                                scope.launch { settingsRepo.deleteGlossaryRule(id) }
                            },
                            onResetDefault = {
                                scope.launch { settingsRepo.resetGlossaryToDefault() }
                            }
                        )

                        SokuTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            isFeederRunning = serviceState.isFeederRunning,
                            debugMessage = debugMsg,
                            onAsrModeChange = { scope.launch { settingsRepo.updateAsrMode(it) } },
                            onThreadsChange = { scope.launch { settingsRepo.updateAsrThreads(it) } },
                            onSourceLangChange = { scope.launch { settingsRepo.updateSourceLang(it) } },
                            onTargetLangChange = { scope.launch { settingsRepo.updateTargetLang(it) } },
                            onSegmentationPresetChange = { scope.launch { settingsRepo.updateSegmentationPreset(it) } },
                            onTranslatePartialChange = { scope.launch { settingsRepo.updateTranslatePartial(it) } },
                            onS2TwpChange = { scope.launch { settingsRepo.updateEnableS2Twp(it) } },
                            onAutoThermalFallbackChange = { scope.launch { settingsRepo.updateAutoThermalFallback(it) } },
                            onShowDebugHudChange = { scope.launch { settingsRepo.updateShowDebugHud(it) } },
                            onFontSizeChange = { scope.launch { settingsRepo.updateOverlayFontSize(it) } },
                            onBgAlphaChange = { scope.launch { settingsRepo.updateOverlayBgAlpha(it) } },
                            onClickThroughChange = { scope.launch { settingsRepo.updateOverlayClickThrough(it) } },
                            updateState = updateState,
                            onAutoCheckUpdateChange = { scope.launch { settingsRepo.updateAutoCheckUpdate(it) } },
                            onGithubTokenSave = { token -> scope.launch { settingsRepo.updateGithubToken(token) } },
                            onCheckUpdate = {
                                appUpdateManager.startCheckForUpdate(
                                    currentVersion = BuildConfig.VERSION_NAME,
                                    githubToken = settings.githubToken,
                                    silent = false
                                )
                            },
                            onOpenUpdateAction = {
                                when (val u = updateState) {
                                    is UpdateState.Available -> {
                                        appUpdateManager.reopenPrompt()
                                        showUpdateDialog = true
                                    }
                                    is UpdateState.ReadyToInstall -> triggerApkInstall(u.apkFile)
                                    else -> Unit
                                }
                            },
                            onOpenReleasesPage = { openReleasesInBrowser() },
                            onStartMockSubtitles = {
                                if (ensureOverlayAndMicForDebug()) {
                                    sendServiceAction(LiveTranslateService.ACTION_START_DEBUG_MOCK_SUBTITLES)
                                    debugMessageState.value = "已啟動日文直播模擬字幕測試（請查看懸浮窗）"
                                }
                            },
                            onPickDebugAudioFile = {
                                debugAudioFileLauncher.launch(arrayOf("audio/*", "application/octet-stream"))
                            },
                            onStartSyntheticFeeder = {
                                if (ensureOverlayAndMicForDebug()) {
                                    val intent = Intent(this@MainActivity, LiveTranslateService::class.java).apply {
                                        action = LiveTranslateService.ACTION_START_DEBUG_AUDIO_FILE
                                        putExtra(LiveTranslateService.EXTRA_USE_SYNTHETIC, true)
                                    }
                                    ContextCompat.startForegroundService(this@MainActivity, intent)
                                    debugMessageState.value = "正在送入 6 秒合成音訊（100ms 節奏）測試 RTF"
                                }
                            },
                            onDownloadSampleWav = {
                                scope.launch {
                                    debugMessageState.value = "下載 test_silero_vad.wav 中…"
                                    val res = modelDownloader.downloadTestWav()
                                    debugMessageState.value = res.fold(
                                        onSuccess = { "已下載測試音檔：${it.name}（${it.length() / 1024} KB）" },
                                        onFailure = { "下載失敗：${it.message}" }
                                    )
                                }
                            }
                        )
                    }
                }

                // Default BA bottom navigation bar
                BaBottomNavBar(
                    selectedTab = selectedTab,
                    onSelect = { selectedTab = it }
                )
            }

            if (showUpdateDialog) {
                UpdatePromptDialog(
                    updateState = updateState,
                    onDismiss = {
                        appUpdateManager.dismissPrompt()
                        showUpdateDialog = false
                    },
                    onDownload = { release ->
                        appUpdateManager.startDownloadUpdate(release, settings.githubToken)
                    },
                    onCancel = { appUpdateManager.cancelDownload() },
                    onInstall = { apk -> triggerApkInstall(apk) },
                    onOpenBrowser = { openReleasesInBrowser() }
                )
            }
        }
    }

    @Composable
    private fun UpdatePromptDialog(
        updateState: UpdateState,
        onDismiss: () -> Unit,
        onDownload: (com.sokusub.app.update.ReleaseInfo) -> Unit,
        onCancel: () -> Unit,
        onInstall: (File) -> Unit,
        onOpenBrowser: () -> Unit
    ) {
        when (updateState) {
            is UpdateState.Available -> {
                val r = updateState.release
                val sizeMb = if (r.apkSizeBytes > 0L) {
                    String.format(Locale.US, "（%.1f MB）", r.apkSizeBytes / (1024.0 * 1024.0))
                } else {
                    ""
                }
                BaPopupDialog(
                    title = "發現新版本 ${r.tagName}",
                    onDismiss = onDismiss,
                    body = {
                        Text(
                            text = "目前版本：v${BuildConfig.VERSION_NAME} → 新版本：${r.tagName}$sizeMb",
                            color = BaColors.Navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (r.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(
                                    text = r.notes,
                                    color = BaColors.SecondaryText,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    },
                    footer = {
                        BaSlantedButton(
                            text = "稍後",
                            onClick = onDismiss,
                            fill = BaButtonFill.WHITE,
                            slantDegrees = 0f,
                            minHeight = 38.dp
                        )
                        if (r.apkAssetName != null) {
                            BaSlantedButton(
                                text = "下載並安裝",
                                onClick = { onDownload(r) },
                                fill = BaButtonFill.YELLOW,
                                slantDegrees = 0f,
                                minHeight = 38.dp
                            )
                        } else {
                            BaSlantedButton(
                                text = "開啟頁面",
                                onClick = onOpenBrowser,
                                fill = BaButtonFill.CYAN,
                                slantDegrees = 0f,
                                minHeight = 38.dp
                            )
                        }
                    }
                )
            }

            is UpdateState.Downloading -> {
                val readMb = updateState.bytesRead / (1024.0 * 1024.0)
                val totalMb = updateState.totalBytes / (1024.0 * 1024.0)
                BaPopupDialog(
                    title = "正在下載更新 ${updateState.release.tagName}",
                    onDismiss = onDismiss,
                    body = {
                        LinearProgressIndicator(
                            progress = { updateState.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = BaColors.Cyan,
                            trackColor = BaColors.LightBlue
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f / %.1f MB (%d%%)", readMb, totalMb, updateState.percent),
                            color = BaColors.Navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    footer = {
                        BaSlantedButton(
                            text = "背景繼續",
                            onClick = onDismiss,
                            fill = BaButtonFill.LIGHT_BLUE,
                            slantDegrees = 0f,
                            minHeight = 38.dp
                        )
                        BaSlantedButton(
                            text = "取消下載",
                            onClick = onCancel,
                            fill = BaButtonFill.WHITE,
                            slantDegrees = 0f,
                            minHeight = 38.dp
                        )
                    }
                )
            }

            is UpdateState.ReadyToInstall -> {
                BaPopupDialog(
                    title = "更新下載完成",
                    onDismiss = onDismiss,
                    body = {
                        Text(
                            text = "${updateState.release.tagName} 已準備就緒，請點擊「立即安裝」完成覆蓋更新。",
                            color = BaColors.Navy,
                            fontSize = 13.sp
                        )
                    },
                    footer = {
                        BaSlantedButton(
                            text = "稍後",
                            onClick = onDismiss,
                            fill = BaButtonFill.WHITE,
                            slantDegrees = 0f,
                            minHeight = 38.dp
                        )
                        BaSlantedButton(
                            text = "立即安裝",
                            onClick = { onInstall(updateState.apkFile) },
                            fill = BaButtonFill.YELLOW,
                            slantDegrees = 0f,
                            minHeight = 38.dp
                        )
                    }
                )
            }

            else -> Unit
        }
    }

    private fun triggerApkInstall(apkFile: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstallApk = apkFile
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            installPermissionLauncher.launch(intent)
            return
        }
        launchApkInstaller(apkFile)
    }

    private fun launchApkInstaller(apkFile: File) {
        runCatching {
            startActivity(AppUpdateManager.buildInstallIntent(this, apkFile))
        }
    }

    private fun openReleasesInBrowser() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateManager.RELEASES_PAGE_URL)))
        }
    }

    private fun requestScreenCaptureAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            ServiceController.update { it.copy(statusMessage = "請先開啟懸浮窗權限後再啟動內錄") }
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            ServiceController.update { it.copy(statusMessage = "請先允許錄音權限後再啟動內錄") }
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun startMicrophoneService() {
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            ServiceController.update { it.copy(statusMessage = "請先開啟懸浮窗權限") }
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            ServiceController.update { it.copy(statusMessage = "請先允許麥克風權限") }
            return
        }
        val intent = Intent(this, LiveTranslateService::class.java).apply {
            action = LiveTranslateService.ACTION_START_MICROPHONE
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun ensureOverlayAndMicForDebug(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings()
            debugMessageState.value = "請先允許懸浮窗權限以顯示測試字幕"
            return false
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            debugMessageState.value = "Android 14+ 前景服務需先授權 RECORD_AUDIO"
            return false
        }
        return true
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, LiveTranslateService::class.java).apply { this.action = action }
        if (action == LiveTranslateService.ACTION_START_DEBUG_MOCK_SUBTITLES) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    companion object {
        const val EXTRA_REQUEST_PROJECTION = "extra_request_projection"
    }
}
