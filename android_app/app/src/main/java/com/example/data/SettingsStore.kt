package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.*
import com.example.update.ReleaseInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.*
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "app_dashboard_prefs")

class SettingsStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    companion object {
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        private val KEY_LANG_OVERRIDE = stringPreferencesKey("lang_override")
        private val KEY_FIT_TO_SCREEN = booleanPreferencesKey("fit_to_screen")
        private val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        private val KEY_FULLSCREEN = booleanPreferencesKey("fullscreen")
        private val KEY_HIDE_STATUS = booleanPreferencesKey("hide_status_bar")
        private val KEY_EVENT_ALERTS = booleanPreferencesKey("event_alerts")
        private val KEY_VIBRATE = booleanPreferencesKey("vibrate_on_touch")
        private val KEY_PC_NOTIF = booleanPreferencesKey("pc_notifications")
        private val KEY_VOL_KEYS = booleanPreferencesKey("vol_keys_modes")
        private val KEY_RECONNECT_TIMEOUT_ENABLED = booleanPreferencesKey("reconnect_timeout_enabled")
        private val KEY_RECONNECT_TIMEOUT_SEC = intPreferencesKey("reconnect_timeout_sec")
        private val KEY_TIMEOUT_APP_PACKAGE = stringPreferencesKey("timeout_app_package")
        private val KEY_TIMEOUT_APP_LABEL = stringPreferencesKey("timeout_app_label")
        private val KEY_PAIRED_PCS = stringPreferencesKey("paired_pcs_json")
        private val KEY_ACTIVE_PC_ID = stringPreferencesKey("active_pc_id")
        private val KEY_POMO_STATE = stringPreferencesKey("pomodoro_state_json")
        private val KEY_AUTO_UPDATE_CHECK = booleanPreferencesKey("auto_update_check")
        private val KEY_LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        private val KEY_DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        private val KEY_UPDATE_ETAG = stringPreferencesKey("update_etag")
        private val KEY_CACHED_RELEASE_JSON = stringPreferencesKey("cached_release_json")

        private fun modesKey(pcId: String) = stringPreferencesKey("modes_$pcId")
        private fun activeModeKey(pcId: String) = stringPreferencesKey("active_mode_$pcId")
    }

    suspend fun getOrCreateDeviceId(): String {
        val prefs = context.dataStore.data.first()
        val existing = prefs[KEY_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        context.dataStore.edit { it[KEY_DEVICE_ID] = created }
        return created
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            languageOverride = p[KEY_LANG_OVERRIDE]?.takeIf { it.isNotBlank() },
            fitToScreen = p[KEY_FIT_TO_SCREEN] ?: true,
            keepScreenOn = p[KEY_KEEP_SCREEN_ON] ?: true,
            fullscreen = p[KEY_FULLSCREEN] ?: false,
            hideStatusBar = p[KEY_HIDE_STATUS] ?: true,
            eventAlerts = p[KEY_EVENT_ALERTS] ?: true,
            vibrateOnTouch = p[KEY_VIBRATE] ?: true,
            pcNotifications = p[KEY_PC_NOTIF] ?: true,
            volumeKeysSwitchModes = p[KEY_VOL_KEYS] ?: true,
            reconnectTimeoutEnabled = p[KEY_RECONNECT_TIMEOUT_ENABLED] ?: true,
            reconnectTimeoutSec = (p[KEY_RECONNECT_TIMEOUT_SEC] ?: 5).coerceIn(1, 60),
            timeoutAppPackage = p[KEY_TIMEOUT_APP_PACKAGE]?.takeIf { it.isNotBlank() },
            timeoutAppLabel = p[KEY_TIMEOUT_APP_LABEL]?.takeIf { it.isNotBlank() },
            autoUpdateCheck = p[KEY_AUTO_UPDATE_CHECK] ?: true
        )
    }

    suspend fun saveSettings(s: AppSettings) {
        context.dataStore.edit { p ->
            if (s.languageOverride == null) p.remove(KEY_LANG_OVERRIDE) else p[KEY_LANG_OVERRIDE] = s.languageOverride
            p[KEY_FIT_TO_SCREEN] = s.fitToScreen
            p[KEY_KEEP_SCREEN_ON] = s.keepScreenOn
            p[KEY_FULLSCREEN] = s.fullscreen
            p[KEY_HIDE_STATUS] = s.hideStatusBar
            p[KEY_EVENT_ALERTS] = s.eventAlerts
            p[KEY_VIBRATE] = s.vibrateOnTouch
            p[KEY_PC_NOTIF] = s.pcNotifications
            p[KEY_VOL_KEYS] = s.volumeKeysSwitchModes
            p[KEY_RECONNECT_TIMEOUT_ENABLED] = s.reconnectTimeoutEnabled
            p[KEY_RECONNECT_TIMEOUT_SEC] = s.reconnectTimeoutSec.coerceIn(1, 60)
            p[KEY_AUTO_UPDATE_CHECK] = s.autoUpdateCheck
            if (s.timeoutAppPackage.isNullOrBlank()) {
                p.remove(KEY_TIMEOUT_APP_PACKAGE)
                p.remove(KEY_TIMEOUT_APP_LABEL)
            } else {
                p[KEY_TIMEOUT_APP_PACKAGE] = s.timeoutAppPackage
                if (s.timeoutAppLabel.isNullOrBlank()) p.remove(KEY_TIMEOUT_APP_LABEL)
                else p[KEY_TIMEOUT_APP_LABEL] = s.timeoutAppLabel
            }
        }
    }

    suspend fun loadLastUpdateCheckMs(): Long =
        context.dataStore.data.first()[KEY_LAST_UPDATE_CHECK_MS] ?: 0L

    suspend fun saveLastUpdateCheckMs(ms: Long) {
        context.dataStore.edit { it[KEY_LAST_UPDATE_CHECK_MS] = ms }
    }

    suspend fun loadDismissedUpdateVersion(): String? =
        context.dataStore.data.first()[KEY_DISMISSED_UPDATE_VERSION]?.takeIf { it.isNotBlank() }

    suspend fun saveDismissedUpdateVersion(version: String?) {
        context.dataStore.edit { p ->
            if (version.isNullOrBlank()) p.remove(KEY_DISMISSED_UPDATE_VERSION)
            else p[KEY_DISMISSED_UPDATE_VERSION] = version
        }
    }

    suspend fun loadUpdateEtag(): String? =
        context.dataStore.data.first()[KEY_UPDATE_ETAG]?.takeIf { it.isNotBlank() }

    suspend fun saveUpdateEtag(etag: String?) {
        context.dataStore.edit { p ->
            if (etag.isNullOrBlank()) p.remove(KEY_UPDATE_ETAG)
            else p[KEY_UPDATE_ETAG] = etag
        }
    }

    suspend fun loadCachedRelease(): ReleaseInfo? {
        val raw = context.dataStore.data.first()[KEY_CACHED_RELEASE_JSON]?.takeIf { it.isNotBlank() } ?: return null
        return try {
            val obj = json.parseToJsonElement(raw).jsonObject
            ReleaseInfo(
                version = obj["version"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                htmlUrl = obj["htmlUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                notes = obj["notes"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                apkName = obj["apkName"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
                apkUrl = obj["apkUrl"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
                shaUrl = obj["shaUrl"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveCachedRelease(release: ReleaseInfo?) {
        context.dataStore.edit { p ->
            if (release == null) {
                p.remove(KEY_CACHED_RELEASE_JSON)
            } else {
                p[KEY_CACHED_RELEASE_JSON] = buildJsonObject {
                    put("version", release.version)
                    put("htmlUrl", release.htmlUrl)
                    put("notes", release.notes)
                    if (release.apkName != null) put("apkName", release.apkName) else put("apkName", JsonNull)
                    if (release.apkUrl != null) put("apkUrl", release.apkUrl) else put("apkUrl", JsonNull)
                    if (release.shaUrl != null) put("shaUrl", release.shaUrl) else put("shaUrl", JsonNull)
                }.toString()
            }
        }
    }

    suspend fun loadPairedPcs(): List<PairedPc> {
        val raw = context.dataStore.data.first()[KEY_PAIRED_PCS] ?: return emptyList()
        return decodePcs(raw)
    }

    suspend fun savePairedPcs(pcs: List<PairedPc>) {
        context.dataStore.edit { it[KEY_PAIRED_PCS] = encodePcs(pcs) }
    }

    suspend fun loadActivePcId(): String? = context.dataStore.data.first()[KEY_ACTIVE_PC_ID]

    suspend fun saveActivePcId(pcId: String?) {
        context.dataStore.edit { p ->
            if (pcId == null) p.remove(KEY_ACTIVE_PC_ID) else p[KEY_ACTIVE_PC_ID] = pcId
        }
    }

    suspend fun loadModes(pcId: String): List<DashboardMode> {
        val raw = context.dataStore.data.first()[modesKey(pcId)] ?: return emptyList()
        return ModeJsonCodec.decodeModes(raw)
    }

    suspend fun saveModes(pcId: String, modes: List<DashboardMode>) {
        context.dataStore.edit { it[modesKey(pcId)] = ModeJsonCodec.encodeModes(modes) }
    }

    suspend fun loadActiveModeId(pcId: String): String? =
        context.dataStore.data.first()[activeModeKey(pcId)]

    suspend fun saveActiveModeId(pcId: String, modeId: String?) {
        context.dataStore.edit { p ->
            if (modeId == null) p.remove(activeModeKey(pcId)) else p[activeModeKey(pcId)] = modeId
        }
    }

    suspend fun clearPcData(pcId: String) {
        context.dataStore.edit { p ->
            p.remove(modesKey(pcId))
            p.remove(activeModeKey(pcId))
        }
    }

    suspend fun loadPomodoroState(): PomodoroRuntimeState {
        val raw = context.dataStore.data.first()[KEY_POMO_STATE] ?: return PomodoroRuntimeState()
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return PomodoroRuntimeState()
        }
        return PomodoroRuntimeState(
            running = obj["running"]?.jsonPrimitive?.booleanOrNull ?: false,
            isBreak = obj["isBreak"]?.jsonPrimitive?.booleanOrNull ?: false,
            completedSessions = obj["completedSessions"]?.jsonPrimitive?.intOrNull ?: 0,
            remainingSec = obj["remainingSec"]?.jsonPrimitive?.intOrNull ?: (25 * 60),
            targetEpochMs = obj["targetEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L
        )
    }

    suspend fun savePomodoroState(state: PomodoroRuntimeState) {
        val encoded = buildJsonObject {
            put("running", state.running)
            put("isBreak", state.isBreak)
            put("completedSessions", state.completedSessions)
            put("remainingSec", state.remainingSec)
            put("targetEpochMs", state.targetEpochMs)
        }.toString()
        context.dataStore.edit { it[KEY_POMO_STATE] = encoded }
    }

    private fun encodePcs(pcs: List<PairedPc>): String = buildJsonArray {
        pcs.forEach { pc ->
            add(buildJsonObject {
                put("id", pc.id)
                put("name", pc.name)
                pc.btAddress?.let { put("btAddress", it) }
                pc.wifiHost?.let { put("wifiHost", it) }
                put("wifiHosts", buildJsonArray { pc.wifiHosts.forEach { add(JsonPrimitive(it)) } })
                put("wifiPort", pc.wifiPort)
                put("wifiHttps", pc.wifiHttps)
                pc.certFingerprint?.let { put("certFingerprint", it) }
                pc.token?.let { put("token", it) }
                pc.linkedLayoutId?.let { put("linkedLayoutId", it) }
                pc.linkedLayoutName?.let { put("linkedLayoutName", it) }
                put("scrollMode", pc.scrollMode.wireName)
                put("scrollDir", pc.scrollDirection.wireName)
                put("gridPortraitCols", pc.gridPortraitCols.coerceIn(0, 10))
                put("gridPortraitRows", pc.gridPortraitRows.coerceIn(0, 10))
                put("gridLandscapeCols", pc.gridLandscapeCols.coerceIn(0, 10))
                put("gridLandscapeRows", pc.gridLandscapeRows.coerceIn(0, 10))
                put("zoom", pc.zoomPercent.coerceIn(80, 150))
                put("interval", pc.updateIntervalMs.coerceIn(250, 5000))
                put("theme", pc.themeMode.wireName)
            })
        }
    }.toString()

    private fun decodePcs(raw: String): List<PairedPc> {
        val arr = try {
            json.parseToJsonElement(raw).jsonArray
        } catch (_: Exception) {
            return emptyList()
        }
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "PC"
            val scrollModeWire = obj["scrollMode"]?.jsonPrimitive?.contentOrNull
            val scrollDirWire = obj["scrollDir"]?.jsonPrimitive?.contentOrNull
            val themeWire = obj["theme"]?.jsonPrimitive?.contentOrNull
            PairedPc(
                id = id,
                name = name,
                btAddress = obj["btAddress"]?.jsonPrimitive?.contentOrNull,
                wifiHost = obj["wifiHost"]?.jsonPrimitive?.contentOrNull,
                wifiHosts = (obj["wifiHosts"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                wifiPort = obj["wifiPort"]?.jsonPrimitive?.intOrNull ?: 47801,
                wifiHttps = obj["wifiHttps"]?.jsonPrimitive?.booleanOrNull ?: false,
                certFingerprint = obj["certFingerprint"]?.jsonPrimitive?.contentOrNull,
                token = obj["token"]?.jsonPrimitive?.contentOrNull,
                linkedLayoutId = obj["linkedLayoutId"]?.jsonPrimitive?.contentOrNull,
                linkedLayoutName = obj["linkedLayoutName"]?.jsonPrimitive?.contentOrNull,
                scrollMode = if (scrollModeWire.equals("pages", ignoreCase = true)) {
                    ScrollMode.PAGES
                } else {
                    ScrollMode.CONTINUOUS
                },
                scrollDirection = if (scrollDirWire.equals("h", ignoreCase = true)) {
                    ScrollDirection.HORIZONTAL
                } else {
                    ScrollDirection.VERTICAL
                },
                gridPortraitCols = (obj["gridPortraitCols"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 10),
                gridPortraitRows = (obj["gridPortraitRows"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 10),
                gridLandscapeCols = (obj["gridLandscapeCols"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 10),
                gridLandscapeRows = (obj["gridLandscapeRows"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 10),
                zoomPercent = (obj["zoom"]?.jsonPrimitive?.intOrNull ?: 100).coerceIn(80, 150),
                updateIntervalMs = (obj["interval"]?.jsonPrimitive?.intOrNull ?: 1000).coerceIn(250, 5000),
                themeMode = if (themeWire.equals("light", ignoreCase = true)) ThemeMode.LIGHT else ThemeMode.DARK
            )
        }
    }
}
