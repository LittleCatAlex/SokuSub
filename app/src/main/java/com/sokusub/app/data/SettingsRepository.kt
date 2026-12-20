package com.sokusub.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.sokuSubDataStore: DataStore<Preferences> by preferencesDataStore(name = "sokusub_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ASR_MODE = stringPreferencesKey("asr_mode")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val ASR_THREADS = intPreferencesKey("asr_threads")
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val SEGMENTATION_PRESET = stringPreferencesKey("segmentation_preset")
        val TRANSLATE_PARTIAL = booleanPreferencesKey("translate_partial")
        val ENABLE_S2TWP = booleanPreferencesKey("enable_s2twp")
        val AUTO_THERMAL_FALLBACK = booleanPreferencesKey("auto_thermal_fallback")
        val SHOW_DEBUG_HUD = booleanPreferencesKey("show_debug_hud")
        val OVERLAY_FONT_SIZE = floatPreferencesKey("overlay_font_size")
        val OVERLAY_BG_ALPHA = floatPreferencesKey("overlay_bg_alpha")
        val OVERLAY_CLICK_THROUGH = booleanPreferencesKey("overlay_click_through")
        val OVERLAY_X = intPreferencesKey("overlay_x")
        val OVERLAY_Y = intPreferencesKey("overlay_y")
        val STREAMING_MODEL_DIR = stringPreferencesKey("streaming_model_dir")
        val OFFLINE_MODEL_DIR = stringPreferencesKey("offline_model_dir")
        val VAD_MODEL_PATH = stringPreferencesKey("vad_model_path")
        val AUTO_CHECK_UPDATE = booleanPreferencesKey("auto_check_update")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val GLOSSARY_JSON = stringPreferencesKey("glossary_json")
    }

    val settingsFlow: Flow<AppSettings> = context.sokuSubDataStore.data.map { prefs ->
        AppSettings(
            asrMode = runCatching {
                AsrMode.valueOf(prefs[Keys.ASR_MODE] ?: AsrMode.STREAMING_ZIPFORMER.name)
            }.getOrDefault(AsrMode.STREAMING_ZIPFORMER),
            audioSourceMode = runCatching {
                AudioSourceMode.valueOf(prefs[Keys.AUDIO_SOURCE] ?: AudioSourceMode.SYSTEM_PLAYBACK.name)
            }.getOrDefault(AudioSourceMode.SYSTEM_PLAYBACK),
            asrThreads = (prefs[Keys.ASR_THREADS] ?: 2).coerceIn(2, 3),
            sourceLang = prefs[Keys.SOURCE_LANG] ?: "ja",
            targetLang = prefs[Keys.TARGET_LANG] ?: "zh",
            segmentationPreset = runCatching {
                SegmentationPreset.valueOf(prefs[Keys.SEGMENTATION_PRESET] ?: SegmentationPreset.ACCURATE.name)
            }.getOrDefault(SegmentationPreset.ACCURATE),
            translatePartial = prefs[Keys.TRANSLATE_PARTIAL] ?: false,
            enableS2Twp = prefs[Keys.ENABLE_S2TWP] ?: true,
            autoThermalFallback = prefs[Keys.AUTO_THERMAL_FALLBACK] ?: true,
            showDebugHud = prefs[Keys.SHOW_DEBUG_HUD] ?: true,
            overlayFontSizeSp = (prefs[Keys.OVERLAY_FONT_SIZE] ?: 18f).coerceIn(12f, 32f),
            overlayBgAlpha = (prefs[Keys.OVERLAY_BG_ALPHA] ?: 0.72f).coerceIn(0.2f, 0.8f),
            overlayClickThrough = prefs[Keys.OVERLAY_CLICK_THROUGH] ?: false,
            overlayX = prefs[Keys.OVERLAY_X] ?: 0,
            overlayY = prefs[Keys.OVERLAY_Y] ?: 180,
            streamingModelDir = prefs[Keys.STREAMING_MODEL_DIR] ?: "",
            offlineModelDir = prefs[Keys.OFFLINE_MODEL_DIR] ?: "",
            vadModelPath = prefs[Keys.VAD_MODEL_PATH] ?: "",
            autoCheckUpdate = prefs[Keys.AUTO_CHECK_UPDATE] ?: true,
            githubToken = prefs[Keys.GITHUB_TOKEN] ?: ""
        )
    }

    val glossaryFlow: Flow<List<GlossaryRule>> = context.sokuSubDataStore.data.map { prefs ->
        val raw = prefs[Keys.GLOSSARY_JSON]
        if (raw.isNullOrBlank()) {
            DefaultGlossary.rules
        } else {
            decodeGlossary(raw).ifEmpty { DefaultGlossary.rules }
        }
    }

    suspend fun updateAsrMode(mode: AsrMode) = edit { it[Keys.ASR_MODE] = mode.name }
    suspend fun updateAudioSource(source: AudioSourceMode) = edit { it[Keys.AUDIO_SOURCE] = source.name }
    suspend fun updateAsrThreads(threads: Int) = edit { it[Keys.ASR_THREADS] = threads.coerceIn(2, 3) }
    suspend fun updateSourceLang(lang: String) = edit { it[Keys.SOURCE_LANG] = lang }
    suspend fun updateTargetLang(lang: String) = edit { it[Keys.TARGET_LANG] = lang }
    suspend fun updateSegmentationPreset(preset: SegmentationPreset) = edit { it[Keys.SEGMENTATION_PRESET] = preset.name }
    suspend fun updateTranslatePartial(enabled: Boolean) = edit { it[Keys.TRANSLATE_PARTIAL] = enabled }
    suspend fun updateEnableS2Twp(enabled: Boolean) = edit { it[Keys.ENABLE_S2TWP] = enabled }
    suspend fun updateAutoThermalFallback(enabled: Boolean) = edit { it[Keys.AUTO_THERMAL_FALLBACK] = enabled }
    suspend fun updateShowDebugHud(enabled: Boolean) = edit { it[Keys.SHOW_DEBUG_HUD] = enabled }
    suspend fun updateOverlayFontSize(sizeSp: Float) = edit { it[Keys.OVERLAY_FONT_SIZE] = sizeSp.coerceIn(12f, 32f) }
    suspend fun updateOverlayBgAlpha(alpha: Float) = edit { it[Keys.OVERLAY_BG_ALPHA] = alpha.coerceIn(0.2f, 0.8f) }
    suspend fun updateOverlayClickThrough(locked: Boolean) = edit { it[Keys.OVERLAY_CLICK_THROUGH] = locked }
    suspend fun updateOverlayPosition(x: Int, y: Int) = edit {
        it[Keys.OVERLAY_X] = x
        it[Keys.OVERLAY_Y] = y
    }

    suspend fun updateStreamingModelDir(path: String) = edit { it[Keys.STREAMING_MODEL_DIR] = path }
    suspend fun updateOfflineModelDir(path: String) = edit { it[Keys.OFFLINE_MODEL_DIR] = path }
    suspend fun updateVadModelPath(path: String) = edit { it[Keys.VAD_MODEL_PATH] = path }
    suspend fun updateAutoCheckUpdate(enabled: Boolean) = edit { it[Keys.AUTO_CHECK_UPDATE] = enabled }
    suspend fun updateGithubToken(token: String) = edit { it[Keys.GITHUB_TOKEN] = token.trim() }

    suspend fun addGlossaryRule(source: String, target: String, stage: GlossaryStage) {
        val cleanSrc = source.trim()
        val cleanDst = target.trim()
        if (cleanSrc.isEmpty() || cleanDst.isEmpty()) return
        context.sokuSubDataStore.edit { prefs ->
            val current = prefs[Keys.GLOSSARY_JSON]?.let(::decodeGlossary) ?: DefaultGlossary.rules
            val updated = listOf(
                GlossaryRule(
                    id = UUID.randomUUID().toString(),
                    source = cleanSrc,
                    target = cleanDst,
                    stage = stage,
                    enabled = true
                )
            ) + current
            prefs[Keys.GLOSSARY_JSON] = encodeGlossary(updated)
        }
    }

    suspend fun toggleGlossaryRule(id: String, enabled: Boolean) {
        context.sokuSubDataStore.edit { prefs ->
            val current = prefs[Keys.GLOSSARY_JSON]?.let(::decodeGlossary) ?: DefaultGlossary.rules
            val updated = current.map { if (it.id == id) it.copy(enabled = enabled) else it }
            prefs[Keys.GLOSSARY_JSON] = encodeGlossary(updated)
        }
    }

    suspend fun deleteGlossaryRule(id: String) {
        context.sokuSubDataStore.edit { prefs ->
            val current = prefs[Keys.GLOSSARY_JSON]?.let(::decodeGlossary) ?: DefaultGlossary.rules
            val updated = current.filterNot { it.id == id }
            prefs[Keys.GLOSSARY_JSON] = encodeGlossary(updated)
        }
    }

    suspend fun resetGlossaryToDefault() = edit {
        it[Keys.GLOSSARY_JSON] = encodeGlossary(DefaultGlossary.rules)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.sokuSubDataStore.edit(block)
    }

    companion object {
        fun encodeGlossary(rules: List<GlossaryRule>): String {
            val arr = JSONArray()
            rules.forEach { rule ->
                arr.put(
                    JSONObject().apply {
                        put("id", rule.id)
                        put("source", rule.source)
                        put("target", rule.target)
                        put("stage", rule.stage.name)
                        put("enabled", rule.enabled)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeGlossary(json: String): List<GlossaryRule> {
            return runCatching {
                val arr = JSONArray(json)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val stage = runCatching {
                            GlossaryStage.valueOf(obj.optString("stage", GlossaryStage.PRE.name))
                        }.getOrDefault(GlossaryStage.PRE)
                        add(
                            GlossaryRule(
                                id = obj.optString("id", "rule_$i"),
                                source = obj.optString("source"),
                                target = obj.optString("target"),
                                stage = stage,
                                enabled = obj.optBoolean("enabled", true)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
