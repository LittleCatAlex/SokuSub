package com.sokusub.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.sokusub.app.R
import com.sokusub.app.SokuSubApp
import com.sokusub.app.asr.AsrEngine
import com.sokusub.app.asr.StreamingZipformerEngine
import com.sokusub.app.asr.VadOfflineAsrEngine
import com.sokusub.app.audio.AudioCaptureEngine
import com.sokusub.app.audio.PcmAudioProcessor
import com.sokusub.app.audio.WavFileReader
import com.sokusub.app.data.AppSettings
import com.sokusub.app.data.AsrMode
import com.sokusub.app.data.AudioSourceMode
import com.sokusub.app.data.GlossaryRule
import com.sokusub.app.domain.AsrEvent
import com.sokusub.app.domain.AudioChunk
import com.sokusub.app.domain.AudioHealthState
import com.sokusub.app.domain.HudMetrics
import com.sokusub.app.domain.OverlayUiState
import com.sokusub.app.model.ModelCatalog
import com.sokusub.app.overlay.SubtitleOverlayManager
import com.sokusub.app.translation.DualTrackTranslationPipeline
import com.sokusub.app.translation.MlKitTextTranslator
import com.sokusub.app.translation.TextTranslator
import com.sokusub.app.translation.TranslationConfig
import com.sokusub.app.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Central 4-channel concurrent translation hub (Audio -> ASR -> Translation -> Overlay UI).
 *
 * Strictly enforces Android 14/15 MediaProjection foreground service rules:
 * ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) is ALWAYS called
 * BEFORE mediaProjectionManager.getMediaProjection().
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveTranslateService : LifecycleService() {

    private val app by lazy { application as SokuSubApp }
    private val settingsRepo by lazy { app.settingsRepository }
    private val modelDownloader by lazy { app.modelDownloader }
    private val notificationManager by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    private val projectionManager by lazy { getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager }

    private val asrDispatcher = Dispatchers.Default.limitedParallelism(1)

    // Channel 1 -> Channel 2 bounded ring queue (capacity 8, DROP_OLDEST prevents lag buildup)
    private val audioChannel = Channel<AudioChunk>(
        capacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    // Synthetic / mock ASR events injected by Debug Feeder (bypasses model when testing UI/ML Kit)
    private val mockAsrEvents = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 32)

    private var currentSettings = AppSettings()
    private var currentGlossary: List<GlossaryRule> = emptyList()

    private var mediaProjection: MediaProjection? = null
    private var audioCaptureEngine: AudioCaptureEngine? = null
    private var asrEngine: AsrEngine? = null
    private var translator: TextTranslator? = null
    private var translationPipeline: DualTrackTranslationPipeline? = null
    private var overlayManager: SubtitleOverlayManager? = null
    private var thermalMonitor: ThermalMonitor? = null

    private var asrWorkerJob: Job? = null
    private var uiObserverJob: Job? = null
    private var feederJob: Job? = null
    private var settingsJob: Job? = null

    private val isPaused = AtomicBoolean(false)
    private val isBlockedSuspected = AtomicBoolean(false)
    private val isShuttingDown = AtomicBoolean(false)
    private var activeAudioSource = AudioSourceMode.SYSTEM_PLAYBACK
    private var activeAsrMode = AsrMode.STREAMING_ZIPFORMER
    private var activeAudioHealth = AudioHealthState.IDLE
    private var lastRtf = 0f
    private var thermalFallbackInProgress = AtomicBoolean(false)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user; cleaning up safely")
            stopPipelineAndSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        isShuttingDown.set(false)

        overlayManager = SubtitleOverlayManager(
            context = this,
            onSwitchToMicClicked = { switchToMicrophoneMode() },
            onToggleClickThrough = { toggleClickThrough() },
            onPositionChanged = { x, y ->
                lifecycleScope.launch { settingsRepo.updateOverlayPosition(x, y) }
            }
        )

        thermalMonitor = ThermalMonitor(this) { reason ->
            if (currentSettings.autoThermalFallback &&
                activeAsrMode == AsrMode.STREAMING_ZIPFORMER &&
                thermalFallbackInProgress.compareAndSet(false, true)
            ) {
                lifecycleScope.launch {
                    Log.w(TAG, "Auto thermal fallback triggered: $reason")
                    ServiceController.update {
                        it.copy(statusMessage = "溫控保護：自動切換為 VAD + 離線模式")
                    }
                    switchAsrEngine(AsrMode.VAD_OFFLINE_SENSEVOICE)
                    thermalFallbackInProgress.set(false)
                }
            }
        }.also { it.start() }

        audioCaptureEngine = AudioCaptureEngine(
            context = this,
            outputChannel = audioChannel,
            onBlockStateChanged = { blocked ->
                isBlockedSuspected.set(blocked)
                if (activeAudioSource == AudioSourceMode.SYSTEM_PLAYBACK) {
                    activeAudioHealth = if (blocked) AudioHealthState.BLOCKED_SUSPECTED else AudioHealthState.CAPTURING
                }
                pushUiSnapshot()
            },
            onError = { err ->
                ServiceController.update { it.copy(lastError = err, statusMessage = err) }
            }
        )

        settingsJob = lifecycleScope.launch {
            launch {
                settingsRepo.settingsFlow.collect { newSettings ->
                    val prev = currentSettings
                    currentSettings = newSettings
                    if (newSettings.sourceLang != prev.sourceLang ||
                        newSettings.targetLang != prev.targetLang ||
                        newSettings.segmentationPreset != prev.segmentationPreset
                    ) {
                        if (ServiceController.state.value.isRunning) {
                            rebuildTranslatorAndPipeline()
                        }
                    }
                    if (newSettings.asrMode != prev.asrMode ||
                        newSettings.asrThreads != prev.asrThreads ||
                        newSettings.segmentationPreset != prev.segmentationPreset
                    ) {
                        if (ServiceController.state.value.isRunning) {
                            switchAsrEngine(newSettings.asrMode)
                        }
                    }
                    pushUiSnapshot()
                }
            }
            launch {
                settingsRepo.glossaryFlow.collect { rules ->
                    currentGlossary = rules
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val action = intent?.action ?: return START_NOT_STICKY

        when (action) {
            ACTION_START_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                // MANDATORY ANDROID 14/15 ORDER: call startForeground() BEFORE getMediaProjection()
                startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION, "啟動系統內錄中…")

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    ServiceController.update { it.copy(lastError = "未取得螢幕擷取授權") }
                    stopPipelineAndSelf()
                    return START_NOT_STICKY
                }

                lifecycleScope.launch {
                    val projection = runCatching {
                        projectionManager.getMediaProjection(resultCode, resultData)
                    }.getOrNull()

                    if (projection == null) {
                        ServiceController.update { it.copy(lastError = "無法建立 MediaProjection") }
                        stopPipelineAndSelf()
                        return@launch
                    }

                    releaseProjection()
                    mediaProjection = projection
                    projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

                    activeAudioSource = AudioSourceMode.SYSTEM_PLAYBACK
                    activeAudioHealth = AudioHealthState.CAPTURING
                    isBlockedSuspected.set(false)
                    startFullPipeline(startAudio = {
                        audioCaptureEngine?.startSystemPlayback(lifecycleScope, projection) == true
                    })
                }
            }

            ACTION_START_MICROPHONE -> {
                startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, "啟動麥克風收音中…")
                lifecycleScope.launch {
                    releaseProjection()
                    activeAudioSource = AudioSourceMode.MICROPHONE
                    activeAudioHealth = AudioHealthState.MICROPHONE_MODE
                    isBlockedSuspected.set(false)
                    startFullPipeline(startAudio = {
                        audioCaptureEngine?.startMicrophone(lifecycleScope) == true
                    })
                }
            }

            ACTION_START_DEBUG_MOCK_SUBTITLES -> {
                startForegroundCompat(
                    safeDataOrMicForegroundType(),
                    "模擬字幕測試模式執行中…"
                )
                lifecycleScope.launch {
                    audioCaptureEngine?.stop()
                    releaseProjection()
                    activeAudioHealth = AudioHealthState.DEBUG_FEEDER
                    isBlockedSuspected.set(false)
                    isPaused.set(false)
                    ensureOverlayAndPipeline(requireAsrModel = false)
                    startMockSubtitleSequence()
                }
            }

            ACTION_START_DEBUG_AUDIO_FILE -> {
                val uriStr = intent.getStringExtra(EXTRA_AUDIO_URI)
                val useSynthetic = intent.getBooleanExtra(EXTRA_USE_SYNTHETIC, false)
                startForegroundCompat(
                    safeDataOrMicForegroundType(),
                    "Debug 音檔餵音測試中…"
                )
                lifecycleScope.launch {
                    audioCaptureEngine?.stop()
                    releaseProjection()
                    activeAudioHealth = AudioHealthState.DEBUG_FEEDER
                    isBlockedSuspected.set(false)
                    isPaused.set(false)
                    ensureOverlayAndPipeline(requireAsrModel = true)
                    startDebugAudioFeeder(uriStr?.let(Uri::parse), useSynthetic)
                }
            }

            ACTION_TOGGLE_PAUSE -> {
                val nowPaused = !isPaused.get()
                isPaused.set(nowPaused)
                updateNotification()
                pushUiSnapshot()
            }

            ACTION_TOGGLE_CLICK_THROUGH -> toggleClickThrough()

            ACTION_TOGGLE_AUDIO_SOURCE -> {
                if (activeAudioSource == AudioSourceMode.SYSTEM_PLAYBACK) {
                    switchToMicrophoneMode()
                } else {
                    // Switching back to MediaProjection requires user consent token via MainActivity
                    val launch = Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_REQUEST_PROJECTION, true)
                    }
                    startActivity(launch)
                }
            }

            ACTION_STOP -> stopPipelineAndSelf()
        }

        return START_NOT_STICKY
    }

    private suspend fun startFullPipeline(startAudio: () -> Boolean) {
        isPaused.set(false)
        ensureOverlayAndPipeline(requireAsrModel = true)
        val ok = startAudio()
        if (!ok) {
            stopPipelineAndSelf()
            return
        }
        ServiceController.update {
            it.copy(
                isRunning = true,
                isPaused = false,
                audioSource = activeAudioSource,
                activeAsrMode = activeAsrMode,
                lastError = null,
                statusMessage = if (activeAudioSource == AudioSourceMode.MICROPHONE) {
                    "麥克風即時翻譯中"
                } else {
                    "系統內錄即時翻譯中"
                }
            )
        }
        updateNotification()
        pushUiSnapshot()
    }

    private suspend fun ensureOverlayAndPipeline(requireAsrModel: Boolean) {
        activeAsrMode = currentSettings.asrMode
        overlayManager?.show(currentSettings.overlayX, currentSettings.overlayY, buildOverlayUiState())

        // Channel 3: Translation pipeline + ML Kit model preload
        rebuildTranslatorAndPipeline()

        // Channel 2: ASR Engine
        val ready = initializeAsrEngine(activeAsrMode)
        if (!ready && requireAsrModel) {
            ServiceController.update {
                it.copy(
                    lastError = "ASR 模型尚未準備就緒，請先至「模型」頁下載或匯入",
                    statusMessage = "等待 ASR 模型"
                )
            }
        }
        startAsrConsumerLoop()

        // Channel 4: UI Render Collector (Main thread)
        startUiObserverLoop()
    }

    private suspend fun rebuildTranslatorAndPipeline() {
        translationPipeline?.stop()
        translator?.close()

        val newTranslator = MlKitTextTranslator(
            sourceLangCode = currentSettings.sourceLang,
            targetLangCode = currentSettings.targetLang
        )
        translator = newTranslator

        val pipeline = DualTrackTranslationPipeline(
            translator = newTranslator,
            configProvider = {
                TranslationConfig(
                    targetLang = currentSettings.targetLang,
                    translatePartial = currentSettings.translatePartial,
                    enableS2Twp = currentSettings.enableS2Twp,
                    glossaryRules = currentGlossary,
                    clauseMergeWindowMs = currentSettings.segmentationPreset.clauseMergeWindowMs,
                    partialMinChars = currentSettings.segmentationPreset.partialMinChars
                )
            },
            partialSampleMs = currentSettings.segmentationPreset.partialSampleMs
        )
        translationPipeline = pipeline

        val combinedEvents = listOfNotNull(asrEngine?.events, mockAsrEvents).merge()
        pipeline.start(lifecycleScope, combinedEvents)

        // Preload ML Kit model in background without blocking audio startup
        lifecycleScope.launch(Dispatchers.IO) {
            newTranslator.ensureModelReady().onFailure { e ->
                Log.w(TAG, "ML Kit preload failed: ${e.message}")
                ServiceController.update {
                    it.copy(statusMessage = "ML Kit 離線模型下載中或失敗：${e.message}")
                }
            }
        }
    }

    private suspend fun initializeAsrEngine(mode: AsrMode): Boolean {
        asrEngine?.release()
        asrEngine = null

        val engine: AsrEngine = when (mode) {
            AsrMode.STREAMING_ZIPFORMER -> {
                val dir = modelDownloader.getResolvedDir(
                    ModelCatalog.STREAMING_ZIPFORMER_ID,
                    currentSettings.streamingModelDir
                )
                StreamingZipformerEngine(
                    modelDir = dir,
                    numThreads = currentSettings.asrThreads,
                    preset = currentSettings.segmentationPreset
                )
            }

            AsrMode.VAD_OFFLINE_SENSEVOICE -> {
                val offlineDir = modelDownloader.getResolvedDir(
                    ModelCatalog.SENSEVOICE_SMALL_ID,
                    currentSettings.offlineModelDir
                )
                val vadFile = if (currentSettings.vadModelPath.isNotBlank()) {
                    File(currentSettings.vadModelPath)
                } else {
                    modelDownloader.getResolvedDir(ModelCatalog.SILERO_VAD_ID)
                }
                VadOfflineAsrEngine(
                    offlineModelDir = offlineDir,
                    vadModelFile = vadFile,
                    languageHint = currentSettings.sourceLang,
                    numThreads = currentSettings.asrThreads,
                    preset = currentSettings.segmentationPreset
                )
            }
        }

        val result = engine.initialize()
        return if (result.isSuccess) {
            asrEngine = engine
            activeAsrMode = mode
            // Re-wire translation pipeline to include the new ASR engine's SharedFlow
            translationPipeline?.let { pipe ->
                pipe.start(lifecycleScope, listOf(engine.events, mockAsrEvents).merge())
            }
            true
        } else {
            engine.release()
            Log.w(TAG, "ASR init failed for $mode: ${result.exceptionOrNull()?.message}")
            false
        }
    }

    private suspend fun switchAsrEngine(targetMode: AsrMode) {
        val ok = initializeAsrEngine(targetMode)
        if (ok) {
            ServiceController.update {
                it.copy(
                    activeAsrMode = targetMode,
                    statusMessage = "已切換至 ${targetMode.shortLabel}"
                )
            }
        } else {
            ServiceController.update {
                it.copy(lastError = "無法切換至 ${targetMode.shortLabel}（模型未下載）")
            }
        }
        updateNotification()
        pushUiSnapshot()
    }

    private fun startAsrConsumerLoop() {
        asrWorkerJob?.cancel()
        asrWorkerJob = lifecycleScope.launch(asrDispatcher) {
            for (chunk in audioChannel) {
                if (!isActive) break
                if (isPaused.get()) continue
                val engine = asrEngine ?: continue
                if (!engine.isReady()) continue
                val rtf = runCatching { engine.acceptWaveform(chunk) }.getOrDefault(0f)
                lastRtf = rtf
                thermalMonitor?.reportRtf(rtf)
                pushUiSnapshot()
            }
        }
    }

    private fun startUiObserverLoop() {
        uiObserverJob?.cancel()
        uiObserverJob = lifecycleScope.launch(Dispatchers.Main.immediate) {
            translationPipeline?.output?.collect {
                pushUiSnapshot()
            }
        }
    }

    private fun switchToMicrophoneMode() {
        lifecycleScope.launch {
            audioCaptureEngine?.stop()
            releaseProjection()
            startForegroundCompat(ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, "麥克風收音備案中…")
            activeAudioSource = AudioSourceMode.MICROPHONE
            activeAudioHealth = AudioHealthState.MICROPHONE_MODE
            isBlockedSuspected.set(false)
            val ok = audioCaptureEngine?.startMicrophone(lifecycleScope) == true
            if (ok) {
                settingsRepo.updateAudioSource(AudioSourceMode.MICROPHONE)
                ServiceController.update {
                    it.copy(
                        isRunning = true,
                        audioSource = AudioSourceMode.MICROPHONE,
                        statusMessage = "已切換為麥克風收音模式"
                    )
                }
            }
            updateNotification()
            pushUiSnapshot()
        }
    }

    private fun toggleClickThrough() {
        lifecycleScope.launch {
            val next = !currentSettings.overlayClickThrough
            settingsRepo.updateOverlayClickThrough(next)
            currentSettings = currentSettings.copy(overlayClickThrough = next)
            updateNotification()
            pushUiSnapshot()
        }
    }

    private fun startMockSubtitleSequence() {
        feederJob?.cancel()
        ServiceController.update {
            it.copy(isRunning = true, isFeederRunning = true, statusMessage = "模擬日文直播字幕測試中")
        }
        val script = listOf(
            listOf("初見さん", "初見さんいらっしゃい", "初見さんいらっしゃい！今日の配信もよろしくね"),
            listOf("スパチャ", "スパチャありがとう", "スパチャありがとうございます！てぇてぇ"),
            listOf("なんか", "なんかラグい草", "アーカイブ残すから安心してね、草")
        )

        feederJob = lifecycleScope.launch(Dispatchers.Default) {
            try {
                for (utterance in script) {
                    val startTs = System.currentTimeMillis()
                    for (i in utterance.indices) {
                        if (!isActive) break
                        val isFinal = i == utterance.lastIndex
                        mockAsrEvents.tryEmit(
                            AsrEvent(
                                text = utterance[i],
                                isFinal = isFinal,
                                captureTimestampMs = startTs,
                                asrDoneTimestampMs = System.currentTimeMillis(),
                                rtf = 0.18f
                            )
                        )
                        lastRtf = 0.18f
                        delay(if (isFinal) 1800L else 380L)
                    }
                }
                ServiceController.update { it.copy(isFeederRunning = false, statusMessage = "模擬字幕測試完成") }
            } finally {
                ServiceController.update { it.copy(isFeederRunning = false) }
            }
        }
    }

    private fun startDebugAudioFeeder(uri: Uri?, useSynthetic: Boolean) {
        feederJob?.cancel()
        ServiceController.update {
            it.copy(isRunning = true, isFeederRunning = true, statusMessage = "100ms 模擬餵音執行中…")
        }
        feederJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val samples: FloatArray = withContext(Dispatchers.IO) {
                    when {
                        useSynthetic -> WavFileReader.generateSyntheticTestPcm(durationSec = 6)
                        uri != null -> {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                WavFileReader.readTo16kMonoFloat(stream, isRawPcmFallback = true)
                            } ?: error("無法開啟選取的音訊檔案")
                        }
                        else -> {
                            val bundled = File(File(filesDir, "debug"), "test_silero_vad.wav")
                            if (bundled.exists()) {
                                FileInputStream(bundled).use { WavFileReader.readTo16kMonoFloat(it) }
                            } else {
                                WavFileReader.generateSyntheticTestPcm(durationSec = 6)
                            }
                        }
                    }
                }

                val chunkSize = PcmAudioProcessor.CHUNK_SAMPLES
                val seq = AtomicLong(0L)
                var offset = 0
                while (isActive && offset < samples.size) {
                    val end = (offset + chunkSize).coerceAtMost(samples.size)
                    val slice = samples.copyOfRange(offset, end)
                    val rms = PcmAudioProcessor.computeRms(slice)
                    audioChannel.trySend(
                        AudioChunk(
                            samples = slice,
                            rms = rms,
                            timestampMs = System.currentTimeMillis(),
                            sequence = seq.incrementAndGet()
                        )
                    )
                    offset = end
                    delay(PcmAudioProcessor.CHUNK_MS.toLong())
                }
                asrEngine?.flush()
                ServiceController.update {
                    it.copy(isFeederRunning = false, statusMessage = "Debug 餵音測試完成（RTF=${"%.2f".format(lastRtf)}）")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Debug feeder failed", e)
                ServiceController.update {
                    it.copy(isFeederRunning = false, lastError = "模擬餵音失敗：${e.message}")
                }
            }
        }
    }

    private fun buildOverlayUiState(): OverlayUiState {
        val out = translationPipeline?.output?.value
        val hud = HudMetrics(
            rtf = lastRtf,
            mlKitMs = out?.lastMlKitMs ?: 0L,
            totalLatencyMs = out?.lastTotalLatencyMs ?: 0L,
            audioHealth = activeAudioHealth,
            thermalLevel = thermalMonitor?.thermalLevel?.value ?: com.sokusub.app.domain.ThermalLevel.NONE,
            activeAsrMode = activeAsrMode,
            thermalWarning = thermalMonitor?.warning?.value
        )
        return OverlayUiState(
            finalizedLines = out?.finalizedLines.orEmpty(),
            partialText = out?.partialText.orEmpty(),
            isPartialTranslated = out?.isPartialTranslated ?: currentSettings.translatePartial,
            isPaused = isPaused.get(),
            isClickThrough = currentSettings.overlayClickThrough,
            showDebugHud = currentSettings.showDebugHud,
            hud = hud,
            blockedBannerVisible = isBlockedSuspected.get() && activeAudioSource == AudioSourceMode.SYSTEM_PLAYBACK,
            fontSizeSp = currentSettings.overlayFontSizeSp,
            bgAlpha = currentSettings.overlayBgAlpha
        )
    }

    private fun pushUiSnapshot() {
        val state = buildOverlayUiState()
        overlayManager?.update(state)
        ServiceController.update {
            it.copy(
                isPaused = state.isPaused,
                isClickThrough = state.isClickThrough,
                activeAsrMode = activeAsrMode,
                audioSource = activeAudioSource,
                hud = state.hud,
                latestLines = state.finalizedLines,
                latestPartial = state.partialText
            )
        }
    }

    private fun startForegroundCompat(fgsType: Int, statusText: String) {
        val notif = buildNotification(statusText)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notif,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) fgsType else 0
        )
    }

    private fun safeDataOrMicForegroundType(): Int {
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    }

    private fun updateNotification() {
        val status = when {
            isPaused.get() -> "已暫停翻譯 · ${activeAudioSource.shortLabel}"
            else -> "翻譯中 · ${activeAudioSource.shortLabel} · ${activeAsrMode.shortLabel}"
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseLabel = if (isPaused.get()) "繼續" else "暫停"
        val lockLabel = if (currentSettings.overlayClickThrough) "解鎖拖曳" else "鎖定穿透"
        val sourceLabel = if (activeAudioSource == AudioSourceMode.SYSTEM_PLAYBACK) "切麥克風" else "切內錄"

        return NotificationCompat.Builder(this, SokuSubApp.NOTIF_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_sokusub)
            .setContentTitle("SokuSub 即時翻譯")
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, pauseLabel, serviceActionPendingIntent(ACTION_TOGGLE_PAUSE, 101))
            .addAction(0, lockLabel, serviceActionPendingIntent(ACTION_TOGGLE_CLICK_THROUGH, 102))
            .addAction(0, sourceLabel, serviceActionPendingIntent(ACTION_TOGGLE_AUDIO_SOURCE, 103))
            .addAction(0, "停止", serviceActionPendingIntent(ACTION_STOP, 104))
            .build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, LiveTranslateService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun releaseProjection() {
        val proj = mediaProjection
        mediaProjection = null
        if (proj != null) {
            runCatching { proj.unregisterCallback(projectionCallback) }
            runCatching { proj.stop() }
        }
    }

    private fun stopPipelineAndSelf() {
        if (!isShuttingDown.compareAndSet(false, true)) return
        cleanupResources()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        feederJob?.cancel()
        feederJob = null
        asrWorkerJob?.cancel()
        asrWorkerJob = null
        uiObserverJob?.cancel()
        uiObserverJob = null
        settingsJob?.cancel()
        settingsJob = null

        audioCaptureEngine?.release()
        audioCaptureEngine = null

        releaseProjection()

        asrEngine?.release()
        asrEngine = null

        translationPipeline?.stop()
        translationPipeline = null

        translator?.close()
        translator = null

        thermalMonitor?.shutdown()
        thermalMonitor = null

        overlayManager?.hide()
        overlayManager = null

        ServiceController.update {
            it.copy(
                isRunning = false,
                isPaused = false,
                isFeederRunning = false,
                statusMessage = "已停止"
            )
        }
    }

    override fun onDestroy() {
        cleanupResources()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LiveTranslateService"
        private const val NOTIFICATION_ID = 4001

        const val ACTION_START_PROJECTION = "com.sokusub.app.action.START_PROJECTION"
        const val ACTION_START_MICROPHONE = "com.sokusub.app.action.START_MICROPHONE"
        const val ACTION_START_DEBUG_MOCK_SUBTITLES = "com.sokusub.app.action.DEBUG_MOCK_SUBTITLES"
        const val ACTION_START_DEBUG_AUDIO_FILE = "com.sokusub.app.action.DEBUG_AUDIO_FILE"
        const val ACTION_TOGGLE_PAUSE = "com.sokusub.app.action.TOGGLE_PAUSE"
        const val ACTION_TOGGLE_CLICK_THROUGH = "com.sokusub.app.action.TOGGLE_CLICK_THROUGH"
        const val ACTION_TOGGLE_AUDIO_SOURCE = "com.sokusub.app.action.TOGGLE_AUDIO_SOURCE"
        const val ACTION_STOP = "com.sokusub.app.action.STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_AUDIO_URI = "extra_audio_uri"
        const val EXTRA_USE_SYNTHETIC = "extra_use_synthetic"
    }
}
