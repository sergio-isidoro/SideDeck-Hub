package com.example.protocol

import com.example.model.*
import com.example.update.VersionComparator
import kotlinx.serialization.json.*

sealed class IncomingMessage {
    data class Auth(val state: String, val msg: String = "", val token: String? = null) : IncomingMessage()
    data class Hello(val info: PcHelloInfo) : IncomingMessage()
    data class Catalog(val sensors: List<SensorCatalogItem>) : IncomingMessage()
    data class Actions(val list: List<ActionItem>) : IncomingMessage()
    data class Profile(val profile: ProfileInfo) : IncomingMessage()
    data class Subscribed(val ids: List<String>, val interval: Int) : IncomingMessage()
    data class Keyframe(val n: Long, val t: Long, val v: JsonArray) : IncomingMessage()
    data class Delta(val n: Long, val t: Long, val c: JsonArray) : IncomingMessage()
    data class LegacyData(val seq: Long, val t: Long, val v: JsonObject) : IncomingMessage()
    data class Pong(val c: Long, val t: Long) : IncomingMessage()
    data class ActionResult(val req: Int, val id: String, val ok: Boolean, val msg: String) : IncomingMessage()
    data class SetMode(val id: String) : IncomingMessage()
    data class Procs(val data: ProcsData) : IncomingMessage()
    data class Info(val key: String, val data: JsonObject?) : IncomingMessage()
    data class Notify(val event: NotifyEvent) : IncomingMessage()
    data class Ask(val prompt: AskPrompt) : IncomingMessage()
    data class AskDone(val id: String, val answer: String?) : IncomingMessage()
    data class History(val step: Int, val series: Map<String, List<HistoryPoint>>) : IncomingMessage()
    data class Layouts(val list: List<LayoutSummary>) : IncomingMessage()
    data class LayoutData(
        val id: String,
        val name: String,
        val modes: List<DashboardMode>,
        val updated: Long,
        val by: String
    ) : IncomingMessage()
    data class LayoutSaved(val id: String, val name: String) : IncomingMessage()
    data object DashGet : IncomingMessage()
    data class DashSet(val modes: List<DashboardMode>, val active: String?) : IncomingMessage()
    data class View(
        val scroll: String? = null,
        val dir: String? = null,
        val grid: ViewGridPatch? = null,
        val zoom: Int? = null,
        val interval: Int? = null,
        val theme: String? = null
    ) : IncomingMessage()
    /** a piece of a picture of the IMAGE widget (base64), or [error] when the PC hasn't got it */
    data class Media(val id: String, val i: Int, val n: Int, val data: String, val error: String?) : IncomingMessage()
    data class Unknown(val type: String) : IncomingMessage()
}

object ProtocolCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    const val MIN_PC_VERSION = "1.0.0"

    val SUPPORTED_FEATURES = listOf(
        "compact", "delta", "actions", "auth", "token",
        "profiles", "modes", "info", "notify", "ask",
        "history", "layouts", "dash", "view"
    )

    fun checkCompatibility(
        hello: PcHelloInfo,
        appVersion: String,
        minPcVersion: String = MIN_PC_VERSION
    ): CompatibilityWarning? {
        if (hello.minAppVersion.isNotBlank() && appVersion.isNotBlank() &&
            VersionComparator.isNewer(hello.minAppVersion, appVersion)
        ) {
            return CompatibilityWarning.UpdateApp(hello.minAppVersion)
        }
        if (minPcVersion.isNotBlank() && hello.agent.isNotBlank() &&
            VersionComparator.isNewer(minPcVersion, hello.agent)
        ) {
            return CompatibilityWarning.UpdatePc(minPcVersion, hello.agent)
        }
        return null
    }

    // --- Outgoing Encoders ---

    fun encodeHello(
        appVersion: String,
        deviceName: String,
        deviceId: String,
        lang: String,
        token: String? = null,
        pairCode: String? = null
    ): String = buildJsonObject {
        put("type", "hello")
        put("proto", 2)
        put("app", appVersion)
        put("min_pc_version", MIN_PC_VERSION)
        put("device", deviceName)
        put("device_id", deviceId)
        put("lang", lang)
        put("features", buildJsonArray {
            SUPPORTED_FEATURES.forEach { add(JsonPrimitive(it)) }
        })
        if (!token.isNullOrBlank()) put("token", token)
        if (!pairCode.isNullOrBlank()) put("pair", pairCode)
    }.toString()

    fun encodeLang(lang: String): String = buildJsonObject {
        put("type", "lang")
        put("lang", lang)
    }.toString()

    fun encodeSubscribe(ids: List<String>, intervalMs: Int, procs: Boolean): String = buildJsonObject {
        put("type", "subscribe")
        put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        put("interval", intervalMs.coerceIn(100, 5000))
        put("procs", procs)
    }.toString()

    fun encodeKey(): String = """{"type":"key"}"""

    fun encodeBye(): String = """{"type":"bye"}"""

    fun encodeGetCatalog(): String = """{"type":"get_catalog"}"""

    fun encodeGetActions(): String = """{"type":"get_actions"}"""

    fun encodePing(c: Long, rtt: Long?): String = buildJsonObject {
        put("type", "ping")
        put("c", c)
        if (rtt != null) put("rtt", rtt)
    }.toString()

    fun encodeAction(id: String, value: Double?, req: Int): String = buildJsonObject {
        put("type", "action")
        put("id", id)
        if (value != null) put("value", value)
        put("req", req)
    }.toString()

    fun encodeModes(modes: List<DashboardMode>, activeId: String?): String = buildJsonObject {
        put("type", "modes")
        put("list", buildJsonArray {
            modes.forEach { m ->
                add(buildJsonObject {
                    put("id", m.id)
                    put("name", m.name)
                })
            }
        })
        if (activeId != null) put("active", activeId) else put("active", JsonNull)
    }.toString()

    fun encodeAnswer(id: String, option: String): String = buildJsonObject {
        put("type", "answer")
        put("id", id)
        put("option", option)
    }.toString()

    fun encodeHistoryRequest(ids: List<String>, sinceMs: Long? = null): String = buildJsonObject {
        put("type", "history")
        put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        if (sinceMs != null) put("since", sinceMs)
    }.toString()

    fun encodeLayoutsGet(): String = """{"type":"layouts_get"}"""

    fun encodeLayoutLoad(id: String): String = buildJsonObject {
        put("type", "layout_load")
        put("id", id)
    }.toString()

    fun encodeLayoutSave(id: String?, name: String, modes: List<DashboardMode>): String = buildJsonObject {
        put("type", "layout_save")
        if (!id.isNullOrBlank()) put("id", id)
        put("name", name)
        put("modes", ModeJsonCodec.encodeModesToJsonArray(modes))
    }.toString()

    fun encodeLayoutUnlink(): String = """{"type":"layout_unlink"}"""

    fun encodeLayoutDelete(id: String): String = buildJsonObject {
        put("type", "layout_delete")
        put("id", id)
    }.toString()

    private fun buildScreenJsonObject(s: ScreenMetricsPayload, includeType: Boolean): JsonObject = buildJsonObject {
        if (includeType) put("type", "screen")
        put("w", s.w)
        put("h", s.h)
        put("bar", s.bar)
        put("cols", s.cols)
        put("row", s.row)
        put("gap", s.gap)
        put("fit", s.fit)
        put("base", s.base)
        put("rows", s.rows)
        put("fixed", s.fixed)
        put("dpr", s.dpr)
        put("orientation", s.orientation)
        put("platform", "android")
        put("scroll", s.scroll)
        put("dir", s.dir)
        put("grid", buildJsonObject {
            put("portrait", buildJsonObject {
                put("cols", s.grid.portrait.cols.coerceIn(0, 10))
                put("rows", s.grid.portrait.rows.coerceIn(0, 10))
            })
            put("landscape", buildJsonObject {
                put("cols", s.grid.landscape.cols.coerceIn(0, 10))
                put("rows", s.grid.landscape.rows.coerceIn(0, 10))
            })
        })
        put("zoom", s.zoom.coerceIn(80, 150))
        put("interval", s.interval.coerceIn(250, 5000))
        put("theme", if (s.theme.equals("light", ignoreCase = true)) "light" else "dark")
        s.alt?.let { alt ->
            put("alt", buildJsonObject {
                put("w", alt.w)
                put("h", alt.h)
                put("bar", alt.bar)
                put("cols", alt.cols)
                put("row", alt.row)
                put("gap", alt.gap)
                put("fit", alt.fit)
                put("base", alt.base)
                put("rows", alt.rows)
                put("fixed", alt.fixed)
                put("orientation", alt.orientation)
            })
        }
    }

    fun encodeScreen(s: ScreenMetricsPayload): String =
        buildScreenJsonObject(s, includeType = true).toString()

    fun encodeDash(
        modes: List<DashboardMode>,
        activeId: String?,
        screen: ScreenMetricsPayload? = null
    ): String = buildJsonObject {
        put("type", "dash")
        put("modes", ModeJsonCodec.encodeModesToJsonArray(modes))
        if (activeId != null) put("active", activeId) else put("active", JsonNull)
        if (screen != null) {
            put("screen", buildScreenJsonObject(screen, includeType = false))
        }
    }.toString()

    fun encodeDashOk(): String = """{"type":"dash_ok"}"""

    /** asks the PC for a picture of the IMAGE widget (it answers in pieces: "media") */
    fun encodeMediaRequest(id: String): String = buildJsonObject {
        put("type", "media")
        put("id", id)
    }.toString()

    // --- Incoming Parser ---

    fun parseIncoming(raw: String): IncomingMessage? {
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return null
        }
        val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return null
        return when (type) {
            "auth" -> IncomingMessage.Auth(
                state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "pending",
                msg = obj["msg"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                token = obj["token"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
            )
            "hello" -> IncomingMessage.Hello(
                PcHelloInfo(
                    proto = obj["proto"]?.jsonPrimitive?.intOrNull ?: 2,
                    agent = obj["agent"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    host = obj["host"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    os = obj["os"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    admin = obj["admin"]?.jsonPrimitive?.booleanOrNull ?: false,
                    transport = obj["transport"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    features = (obj["features"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty(),
                    t = obj["t"]?.jsonPrimitive?.longOrNull ?: 0L,
                    minAppVersion = obj["min_app_version"]?.jsonPrimitive?.contentOrNull.orEmpty()
                )
            )
            "catalog" -> {
                val arr = obj["sensors"] as? JsonArray ?: JsonArray(emptyList())
                val sensors = arr.mapNotNull { el ->
                    val s = el as? JsonObject ?: return@mapNotNull null
                    val id = s["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    SensorCatalogItem(
                        id = id,
                        name = s["name"]?.jsonPrimitive?.contentOrNull ?: id,
                        unit = s["unit"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        cat = s["cat"]?.jsonPrimitive?.contentOrNull ?: "System",
                        group = s["group"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        min = s["min"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull },
                        max = s["max"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
                    )
                }
                IncomingMessage.Catalog(sensors)
            }
            "actions" -> {
                val arr = obj["list"] as? JsonArray ?: JsonArray(emptyList())
                val actions = arr.mapNotNull { el ->
                    val a = el as? JsonObject ?: return@mapNotNull null
                    val id = a["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val paramObj = a["param"] as? JsonObject
                    val param = paramObj?.let {
                        ActionParam(
                            min = it["min"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                            max = it["max"]?.jsonPrimitive?.doubleOrNull ?: 100.0,
                            step = it["step"]?.jsonPrimitive?.doubleOrNull ?: 1.0,
                            unit = it["unit"]?.jsonPrimitive?.contentOrNull ?: "%"
                        )
                    }
                    ActionItem(
                        id = id,
                        name = a["name"]?.jsonPrimitive?.contentOrNull ?: id,
                        group = a["group"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        icon = a["icon"]?.jsonPrimitive?.contentOrNull ?: "bolt",
                        confirm = a["confirm"]?.jsonPrimitive?.booleanOrNull ?: false,
                        builtin = a["builtin"]?.jsonPrimitive?.booleanOrNull ?: true,
                        param = param,
                        state = a["state"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
                        image = a["image"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
                    )
                }
                IncomingMessage.Actions(actions)
            }
            "profile" -> {
                val id = obj["id"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
                val actions = (obj["actions"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                IncomingMessage.Profile(
                    ProfileInfo(
                        id = id,
                        name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        app = obj["app"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        actions = actions
                    )
                )
            }
            "subscribed" -> {
                val ids = (obj["ids"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val interval = obj["interval"]?.jsonPrimitive?.intOrNull ?: 500
                IncomingMessage.Subscribed(ids, interval)
            }
            "k" -> IncomingMessage.Keyframe(
                n = obj["n"]?.jsonPrimitive?.longOrNull ?: 0L,
                t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                v = obj["v"] as? JsonArray ?: JsonArray(emptyList())
            )
            "d" -> IncomingMessage.Delta(
                n = obj["n"]?.jsonPrimitive?.longOrNull ?: 0L,
                t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                c = obj["c"] as? JsonArray ?: JsonArray(emptyList())
            )
            "data" -> IncomingMessage.LegacyData(
                seq = obj["seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                v = obj["v"] as? JsonObject ?: JsonObject(emptyMap())
            )
            "pong" -> IncomingMessage.Pong(
                c = obj["c"]?.jsonPrimitive?.longOrNull ?: 0L,
                t = obj["t"]?.jsonPrimitive?.longOrNull ?: 0L
            )
            "action_result" -> IncomingMessage.ActionResult(
                req = obj["req"]?.jsonPrimitive?.intOrNull ?: 0,
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
                msg = obj["msg"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
            "set_mode" -> IncomingMessage.SetMode(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
            "procs" -> {
                fun parseProcs(arr: JsonArray?): List<ProcEntry> = arr?.mapNotNull { el ->
                    val p = el as? JsonObject ?: return@mapNotNull null
                    ProcEntry(
                        name = p["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                        pid = p["pid"]?.jsonPrimitive?.intOrNull ?: 0,
                        cpu = p["cpu"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                        mem = p["mem"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    )
                }.orEmpty()
                IncomingMessage.Procs(
                    ProcsData(
                        cpu = parseProcs(obj["cpu"] as? JsonArray),
                        mem = parseProcs(obj["mem"] as? JsonArray)
                    )
                )
            }
            "info" -> {
                val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return null
                val data = obj["data"] as? JsonObject
                IncomingMessage.Info(key, data)
            }
            "media" -> IncomingMessage.Media(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                i = obj["i"]?.jsonPrimitive?.intOrNull ?: 0,
                n = obj["n"]?.jsonPrimitive?.intOrNull ?: 1,
                data = obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                error = obj["error"]?.jsonPrimitive?.contentOrNull
            )
            "notify" -> IncomingMessage.Notify(
                NotifyEvent(
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    level = obj["level"]?.jsonPrimitive?.contentOrNull ?: "info",
                    t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                )
            )
            "ask" -> {
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
                val opts = (obj["options"] as? JsonArray)?.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val oid = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    AskOption(
                        id = oid,
                        label = o["label"]?.jsonPrimitive?.contentOrNull ?: oid,
                        style = o["style"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }.orEmpty()
                IncomingMessage.Ask(
                    AskPrompt(
                        id = id,
                        title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        options = opts,
                        timeout = obj["timeout"]?.jsonPrimitive?.intOrNull ?: 60
                    )
                )
            }
            "ask_done" -> IncomingMessage.AskDone(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                answer = obj["answer"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
            )
            "history" -> {
                val step = obj["step"]?.jsonPrimitive?.intOrNull ?: 5000
                val seriesObj = obj["series"] as? JsonObject ?: JsonObject(emptyMap())
                val series = linkedMapOf<String, List<HistoryPoint>>()
                for ((sensorId, el) in seriesObj) {
                    val ptsArr = el as? JsonArray ?: continue
                    val pts = ptsArr.mapNotNull { ptEl ->
                        val pair = ptEl as? JsonArray ?: return@mapNotNull null
                        if (pair.size < 2) return@mapNotNull null
                        val t = pair[0].jsonPrimitive.longOrNull ?: return@mapNotNull null
                        val v = pair[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
                        HistoryPoint(t, v)
                    }
                    series[sensorId] = pts
                }
                IncomingMessage.History(step, series)
            }
            "layouts" -> {
                val arr = obj["list"] as? JsonArray ?: JsonArray(emptyList())
                val list = arr.mapNotNull { el ->
                    val l = el as? JsonObject ?: return@mapNotNull null
                    val id = l["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    LayoutSummary(
                        id = id,
                        name = l["name"]?.jsonPrimitive?.contentOrNull ?: id,
                        updated = l["updated"]?.jsonPrimitive?.longOrNull ?: 0L,
                        by = l["by"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        modes = l["modes"]?.jsonPrimitive?.intOrNull ?: 0
                    )
                }
                IncomingMessage.Layouts(list)
            }
            "layout" -> {
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
                val modesArr = obj["modes"] as? JsonArray ?: JsonArray(emptyList())
                IncomingMessage.LayoutData(
                    id = id,
                    name = name,
                    modes = ModeJsonCodec.decodeModesFromJsonArray(modesArr),
                    updated = obj["updated"]?.jsonPrimitive?.longOrNull ?: 0L,
                    by = obj["by"]?.jsonPrimitive?.contentOrNull.orEmpty()
                )
            }
            "layout_saved" -> IncomingMessage.LayoutSaved(
                id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
            "dash_get" -> IncomingMessage.DashGet
            "dash_set" -> {
                val modesArr = obj["modes"] as? JsonArray ?: JsonArray(emptyList())
                val active = obj["active"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
                IncomingMessage.DashSet(
                    modes = ModeJsonCodec.decodeModesFromJsonArray(modesArr),
                    active = active
                )
            }
            "view" -> {
                fun parseOrientationGrid(el: JsonElement?): OrientationGridPatch? {
                    val o = el as? JsonObject ?: return null
                    val c = o["cols"]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull?.coerceIn(0, 10) }
                    val r = o["rows"]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull?.coerceIn(0, 10) }
                    if (c == null && r == null) return null
                    return OrientationGridPatch(cols = c, rows = r)
                }
                val gridObj = obj["grid"] as? JsonObject
                val gridPatch = gridObj?.let { g ->
                    val p = parseOrientationGrid(g["portrait"])
                    val l = parseOrientationGrid(g["landscape"])
                    if (p == null && l == null) null else ViewGridPatch(portrait = p, landscape = l)
                }
                IncomingMessage.View(
                    scroll = obj["scroll"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
                    dir = obj["dir"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
                    grid = gridPatch,
                    zoom = obj["zoom"]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull?.coerceIn(80, 150) },
                    interval = obj["interval"]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull?.coerceIn(250, 5000) },
                    theme = obj["theme"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
                )
            }
            else -> IncomingMessage.Unknown(type)
        }
    }

    // --- Info block parsers ---

    fun parseMediaInfo(obj: JsonObject): MediaInfo = MediaInfo(
        title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        album = obj["album"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        app = obj["app"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        playing = obj["playing"]?.jsonPrimitive?.booleanOrNull ?: false,
        position = obj["position"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
        duration = obj["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
        art = obj["art"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull },
        t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
    )

    fun parseWeatherInfo(obj: JsonObject): WeatherInfo {
        val daily = (obj["daily"] as? JsonArray)?.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            DailyForecast(
                date = d["date"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                code = d["code"]?.jsonPrimitive?.intOrNull ?: 0,
                max = d["max"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                min = d["min"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                rain = d["rain"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            )
        }.orEmpty()
        return WeatherInfo(
            place = obj["place"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            code = obj["code"]?.jsonPrimitive?.intOrNull ?: 0,
            day = obj["day"]?.jsonPrimitive?.booleanOrNull ?: true,
            temp = obj["temp"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            feels = obj["feels"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            humidity = obj["humidity"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            wind = obj["wind"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            unit = obj["unit"]?.jsonPrimitive?.contentOrNull ?: "°C",
            windUnit = obj["wind_unit"]?.jsonPrimitive?.contentOrNull ?: "km/h",
            sunrise = obj["sunrise"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sunset = obj["sunset"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            daily = daily,
            t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        )
    }

    fun parseCalendarInfo(obj: JsonObject): CalendarInfo {
        val events = (obj["events"] as? JsonArray)?.mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            CalendarEvent(
                title = e["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                location = e["location"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                start = e["start"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                end = e["end"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                allDay = e["allDay"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.orEmpty()
        return CalendarInfo(
            events = events,
            notice = (obj["notice"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 1440),
            t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        )
    }

    fun parseAiInfo(obj: JsonObject): AiInfo {
        val claudeObj = obj["claude"] as? JsonObject
        val claude = claudeObj?.let { c ->
            val blockObj = c["block"] as? JsonObject
            val block = blockObj?.let { b ->
                ClaudeBlock(
                    start = b["start"]?.jsonPrimitive?.longOrNull ?: 0L,
                    end = b["end"]?.jsonPrimitive?.longOrNull ?: 0L,
                    tokens = b["tokens"]?.jsonPrimitive?.longOrNull ?: 0L,
                    output = b["output"]?.jsonPrimitive?.longOrNull ?: 0L,
                    msgs = b["msgs"]?.jsonPrimitive?.intOrNull ?: 0
                )
            }
            val sessions = (c["sessions"] as? JsonArray)?.mapNotNull { el ->
                val s = el as? JsonObject ?: return@mapNotNull null
                ClaudeSession(
                    project = s["project"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = s["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    model = s["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    tokens = s["tokens"]?.jsonPrimitive?.longOrNull ?: 0L,
                    last = s["last"]?.jsonPrimitive?.longOrNull ?: 0L,
                    active = s["active"]?.jsonPrimitive?.booleanOrNull ?: false,
                    working = s["working"]?.jsonPrimitive?.booleanOrNull ?: false
                )
            }.orEmpty()
            ClaudeInfo(
                block = block,
                burn = c["burn"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                sessions = sessions
            )
        }
        val codexObj = obj["codex"] as? JsonObject
        val codex = codexObj?.let { cx ->
            fun parseLimit(l: JsonObject?): CodexLimit? = l?.let {
                CodexLimit(
                    used = it["used"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    window = it["window"]?.jsonPrimitive?.intOrNull ?: 0
                )
            }
            CodexInfo(
                tokens = cx["tokens"]?.jsonPrimitive?.longOrNull ?: 0L,
                primary = parseLimit(cx["primary"] as? JsonObject),
                secondary = parseLimit(cx["secondary"] as? JsonObject)
            )
        }
        val providers = (obj["providers"] as? JsonArray)?.mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            val name = p["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sessions = (p["sessions"] as? JsonArray)?.mapNotNull { se ->
                val s = se as? JsonObject ?: return@mapNotNull null
                AiProviderSession(
                    project = s["project"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = s["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    model = s["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    tokens = s["tokens"]?.jsonPrimitive?.longOrNull ?: 0L,
                    last = s["last"]?.jsonPrimitive?.longOrNull ?: 0L,
                    active = s["active"]?.jsonPrimitive?.booleanOrNull ?: false,
                    working = s["working"]?.jsonPrimitive?.booleanOrNull ?: false
                )
            }.orEmpty()
            AiProviderInfo(
                id = p["id"]?.jsonPrimitive?.contentOrNull ?: name.lowercase(),
                name = name,
                status = p["status"]?.jsonPrimitive?.contentOrNull ?: "idle",
                detail = p["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                tokens = p["tokens"]?.jsonPrimitive?.longOrNull ?: 0L,
                msgs = p["msgs"]?.jsonPrimitive?.intOrNull ?: 0,
                sessions = sessions
            )
        }.orEmpty()
        return AiInfo(
            claude = claude,
            codex = codex,
            providers = providers,
            t = obj["t"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        )
    }

    fun parseGameInfo(obj: JsonObject): GameInfo = GameInfo(
        appid = obj["appid"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        since = obj["since"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
    )

    private fun str(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()

    fun parseClipInfo(obj: JsonObject): ClipInfo = ClipInfo(
        (obj["items"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o -> ClipItem(str(o, "id"), str(o, "text"), o["t"]?.jsonPrimitive?.longOrNull ?: 0L) } }
            ?.filter { it.text.isNotEmpty() }?.take(20).orEmpty()
    )

    fun parseRecentInfo(obj: JsonObject): RecentInfo {
        fun list(k: String) = (obj[k] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            RecentItem(str(o, "id"), str(o, "name"), str(o, "kind").ifBlank { "file" }, str(o, "where"), o["icon"]?.jsonPrimitive?.contentOrNull)
        } }?.filter { it.id.isNotEmpty() }?.take(30).orEmpty()
        return RecentInfo(list("folders"), list("files"), list("apps"))
    }

    private fun fbSide(o: JsonObject?): FbSide = if (o == null) FbSide() else
        FbSide(str(o, "id"), str(o, "name"), str(o, "abbr"), o["score"]?.jsonPrimitive?.contentOrNull, o["logo"]?.jsonPrimitive?.contentOrNull)

    private fun fbEvent(o: JsonObject): FbEvent = FbEvent(
        str(o, "id"), str(o, "date"), str(o, "state").ifBlank { "pre" }, str(o, "clock"), str(o, "detail"),
        fbSide(o["home"] as? JsonObject), fbSide(o["away"] as? JsonObject),
        (o["goals"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { g -> FbGoal(str(g, "team") == "home", str(g, "player"), str(g, "min"),
            g["pen"]?.jsonPrimitive?.booleanOrNull == true, g["og"]?.jsonPrimitive?.booleanOrNull == true) } }.orEmpty(),
        str(o, "comp")
    )

    fun parseFootballInfo(obj: JsonObject): FootballInfo {
        fun evs(k: String) = (obj[k] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::fbEvent) }.orEmpty()
        val team = obj["team"] as? JsonObject
        return FootballInfo(
            league = (obj["league"] as? JsonObject)?.let { str(it, "name") }.orEmpty(),
            teamId = team?.let { str(it, "id") }?.takeIf { it.isNotEmpty() }, teamName = team?.let { str(it, "name") }.orEmpty(),
            game = (obj["game"] as? JsonObject)?.let(::fbEvent),
            today = evs("today"), next = evs("next"), last = evs("last"), stale = obj["stale"]?.jsonPrimitive?.booleanOrNull == true, src = str(obj, "src"),
            table = (obj["table"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { r ->
                FbRow(str(r, "id"), str(r, "name"), str(r, "abbr"), r["group"]?.jsonPrimitive?.contentOrNull,
                    r["rank"]?.jsonPrimitive?.intOrNull ?: 0, r["p"]?.jsonPrimitive?.intOrNull ?: 0, r["gd"]?.jsonPrimitive?.intOrNull ?: 0, r["pts"]?.jsonPrimitive?.intOrNull ?: 0)
            } }.orEmpty()
        )
    }

    fun parseMixerInfo(obj: JsonObject): MixerInfo {
        val m = obj["master"] as? JsonObject
        val sessions = (obj["sessions"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val name = str(o, "name")
            if (name.isBlank()) null else MixerSession(name, (o["vol"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100), o["muted"]?.jsonPrimitive?.booleanOrNull == true)
        } }.orEmpty()
        return MixerInfo(
            masterVol = (m?.get("vol")?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 100),
            masterMuted = m?.get("muted")?.jsonPrimitive?.booleanOrNull == true,
            sessions = sessions
        )
    }

    fun parseObsInfo(obj: JsonObject): ObsInfo = ObsInfo(
        connected = obj["connected"]?.jsonPrimitive?.booleanOrNull != false,
        recording = obj["recording"]?.jsonPrimitive?.booleanOrNull == true,
        recTime = str(obj, "recTime"),
        streaming = obj["streaming"]?.jsonPrimitive?.booleanOrNull == true,
        streamTime = str(obj, "streamTime"),
        scene = str(obj, "scene"),
        scenes = (obj["scenes"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }.orEmpty(),
        inputs = (obj["inputs"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val n = str(o, "name")
            if (n.isBlank()) null else ObsInput(n, o["muted"]?.jsonPrimitive?.booleanOrNull == true)
        } }.orEmpty()
    )

    fun parseHaInfo(obj: JsonObject): HaInfo = HaInfo(
        (obj["entities"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val id = str(o, "id")
            if (id.isBlank()) null else HaEntity(
                id = id,
                name = str(o, "name").ifBlank { id },
                state = str(o, "state"),
                on = o["on"]?.let { if (it is JsonNull) null else it.jsonPrimitive.booleanOrNull },
                unit = str(o, "unit"),
                domain = str(o, "domain"),
                brightness = o["brightness"]?.let { if (it is JsonNull) null else it.jsonPrimitive.intOrNull }
            )
        } }.orEmpty()
    )

    fun parseDevInfo(obj: JsonObject): DevInfo = DevInfo(
        repos = (obj["repos"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            DevRepo(str(o, "name"), str(o, "path"), str(o, "branch"), o["dirty"]?.jsonPrimitive?.intOrNull ?: 0, o["ok"]?.jsonPrimitive?.booleanOrNull != false)
        } }.orEmpty(),
        ports = (obj["ports"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val port = o["port"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            DevPort(port, str(o, "label").ifBlank { "Port $port" }, o["up"]?.jsonPrimitive?.booleanOrNull == true, str(o, "url"))
        } }.orEmpty(),
        docker = (obj["docker"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val n = str(o, "name")
            if (n.isBlank()) null else DevContainer(n, str(o, "state"), str(o, "status"))
        } }.orEmpty()
    )

    fun parseNotesInfo(obj: JsonObject): NotesInfo = NotesInfo(
        file = str(obj, "file").ifBlank { "notes.md" },
        text = str(obj, "text"),
        updated = obj["updated"]?.jsonPrimitive?.longOrNull ?: 0L
    )

    fun parseFeedInfo(obj: JsonObject): FeedInfo = FeedInfo(
        (obj["items"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val title = str(o, "title")
            if (title.isBlank()) null else FeedItem(title, str(o, "link"), str(o, "source"), str(o, "date"))
        } }.orEmpty()
    )

    fun parseTickerInfo(obj: JsonObject): TickerInfo = TickerInfo(
        (obj["items"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o ->
            val sym = str(o, "symbol")
            val price = o["price"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            TickerItem(sym, str(o, "label").ifBlank { sym }, price, o["change"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }, str(o, "currency").ifBlank { "USD" })
        } }.orEmpty()
    )

    /** a widget's own request to the PC (not in the actions list): open a recent item, a text for the PC's clipboard */
    fun encodePcRequest(id: String, value: String, req: Int): String = buildJsonObject {
        put("type", "action")
        put("id", id)
        put("value", value)
        put("req", req)
    }.toString()
}
