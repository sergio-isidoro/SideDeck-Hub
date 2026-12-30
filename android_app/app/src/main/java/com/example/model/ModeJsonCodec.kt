package com.example.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Serializes and deserializes DashboardMode lists in the exact JSON format used by the
 * SideDeck Hub web dashboard, shared layouts (PROTOCOL.md section 12), and PC visual
 * dashboard editor (PROTOCOL.md section 13).
 *
 * Automatically converts legacy DECK widgets into individual BUTTON widgets with the same color.
 */
/** a picture of the IMAGE widget, as the PC names it (media.py): the start of its SHA-256 and its kind */
val MEDIA_ID = Regex("^[0-9a-f]{16}\\.(jpg|png|gif|webp)$")
val FB_TABS = listOf("game", "today", "table", "next")
private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")

object ModeJsonCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun encodeModes(modes: List<DashboardMode>): String =
        encodeModesToJsonArray(modes).toString()

    fun encodeModesToJsonArray(modes: List<DashboardMode>): JsonArray = buildJsonArray {
        modes.forEach { mode ->
            add(encodeMode(mode))
        }
    }

    fun encodeMode(mode: DashboardMode): JsonObject = buildJsonObject {
        put("id", mode.id)
        put("name", mode.name)
        put("widgets", buildJsonArray {
            mode.widgets.forEach { add(encodeWidget(it)) }
        })
        if (mode.palette.any { it != null }) put("palette", buildJsonArray {
            mode.palette.take(5).forEach { add(if (it != null) JsonPrimitive(it) else JsonNull) }
        })
    }

    fun encodeWidget(w: WidgetConfig): JsonObject = buildJsonObject {
        put("id", w.id)
        put("type", w.type.wireName)
        put("sensors", buildJsonArray { w.sensors.forEach { add(JsonPrimitive(it)) } })
        put("actions", buildJsonArray { w.actions.forEach { add(JsonPrimitive(it)) } })
        if (w.title != null) put("title", w.title) else put("title", JsonNull)
        put("cols", w.cols)
        put("rows", w.rows)
        put("color", w.color)
        put("windowSec", w.windowSec)
        put("alert", buildJsonObject {
            put("enabled", w.alert.enabled)
            if (w.alert.warn != null) put("warn", w.alert.warn) else put("warn", JsonNull)
            if (w.alert.crit != null) put("crit", w.alert.crit) else put("crit", JsonNull)
            put("below", w.alert.below)
        })
        if (w.customMax != null) put("customMax", w.customMax) else put("customMax", JsonNull)
        val pos = w.pos
        if (pos != null && !pos.isEmpty) {
            put("pos", buildJsonObject {
                pos.portrait?.let { p ->
                    put("portrait", buildJsonObject {
                        put("x", p.x.coerceAtLeast(0))
                        put("y", p.y.coerceAtLeast(0))
                    })
                }
                pos.landscape?.let { l ->
                    put("landscape", buildJsonObject {
                        put("x", l.x.coerceAtLeast(0))
                        put("y", l.y.coerceAtLeast(0))
                    })
                }
            })
        }

        // Per-type optional fields
        if (w.text != null) put("text", w.text)
        if (w.items.isNotEmpty() || w.type == WidgetType.CHECKLIST) {
            put("items", buildJsonArray {
                w.items.forEach { item ->
                    add(buildJsonObject {
                        put("id", item.id)
                        put("text", item.text)
                        put("done", item.done)
                    })
                }
            })
        }
        if (w.type == WidgetType.POMODORO || w.work != null || w.brk != null || w.pomo != null) {
            val workMin = w.effectiveWorkMin()
            val brkMin = w.effectiveBreakMin()
            put("work", workMin)
            put("brk", brkMin)
            put("pomo", buildJsonObject {
                put("work", workMin)
                put("brk", brkMin)
            })
        }
        if (w.type == WidgetType.REMINDER || w.rems.isNotEmpty()) {
            put("rems", buildJsonArray {
                w.rems.forEach { r ->
                    add(buildJsonObject {
                        put("id", r.id)
                        put("at", r.at)
                        put("text", r.text)
                        put("before", r.before)
                    })
                }
            })
        }
        w.tmr?.let { t ->
            put("tmr", buildJsonObject {
                put("mode", t.mode)
                put("min", t.min)
                t.run?.let { r ->
                    put("run", buildJsonObject {
                        if (r.end != null) put("end", r.end) else put("end", JsonNull)
                        put("left", r.left)
                        if (r.since != null) put("since", r.since) else put("since", JsonNull)
                        put("acc", r.acc)
                    })
                }
            })
        }
        w.recShow?.let { put("rec", buildJsonObject { put("show", it) }) }
        if (w.fbTabs != null || w.fbTab != null) put("fb", buildJsonObject {
            put("tabs", buildJsonArray { (w.fbTabs ?: FB_TABS).forEach { add(JsonPrimitive(it)) } })
            put("tab", w.fbTab ?: "game")
        })
        if (w.sensorColors.isNotEmpty()) put("sensorColors", buildJsonObject {
            w.sensorColors.forEach { (id, c) -> put(id, c) }
        })
        if (w.cfg.isNotEmpty()) put("cfg", buildJsonObject {
            w.cfg.forEach { (k, v) -> put(k, v) }
        })
        w.img?.let { g ->
            put("img", buildJsonObject {
                put("ids", buildJsonArray { g.ids.forEach { add(JsonPrimitive(it)) } })
                put("every", g.every)
                put("fit", g.fit)
                put("fx", g.fx)
                put("play", g.play)
                put("gif", g.gif)
            })
        }
    }

    fun decodeModes(raw: String): List<DashboardMode> {
        val elem = try {
            json.parseToJsonElement(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        return when (elem) {
            is JsonArray -> decodeModesFromJsonArray(elem)
            is JsonObject -> {
                val arr = elem["modes"] as? JsonArray ?: return emptyList()
                decodeModesFromJsonArray(arr)
            }
            else -> emptyList()
        }
    }

    fun decodeModesFromJsonArray(arr: JsonArray): List<DashboardMode> {
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: ("m_" + UUID.randomUUID().toString().take(8))
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "Dashboard"
            val widgetsArr = obj["widgets"] as? JsonArray ?: JsonArray(emptyList())
            val widgets = mutableListOf<WidgetConfig>()
            for (wEl in widgetsArr) {
                val wObj = wEl as? JsonObject ?: continue
                widgets += decodeWidgetOrExpandDeck(wObj)
            }
            val palette = (obj["palette"] as? JsonArray)?.take(5)?.map { p ->
                (p as? JsonPrimitive)?.contentOrNull?.takeIf { HEX_COLOR.matches(it) }
            }.orEmpty()
            DashboardMode(id = id, name = name, widgets = widgets, palette = palette)
        }
    }

    /**
     * Converts legacy DECK widgets into one BUTTON widget per action, preserving color.
     */
    fun decodeWidgetOrExpandDeck(obj: JsonObject): List<WidgetConfig> {
        val rawType = obj["type"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: return emptyList()
        val baseId = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: ("w_" + UUID.randomUUID().toString().take(8))
        val color = (obj["color"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 14)   // 0..7 the palette, 8 black, 9 white, 10..14 the custom ones

        if (rawType == "DECK") {
            val actions = (obj["actions"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }
                ?: emptyList()
            if (actions.isEmpty()) return emptyList()
            return actions.mapIndexed { idx, actionId ->
                WidgetConfig(
                    id = "${baseId}_b$idx",
                    type = WidgetType.BUTTON,
                    actions = listOf(actionId),
                    cols = 1,
                    rows = 1,
                    color = color
                )
            }
        }

        if (rawType == "STACK") {
            // no longer a widget: its widgets, each one on its own (without a place: they go in the first free one)
            return (obj["children"] as? JsonArray)?.flatMap { el ->
                val c = el as? JsonObject ?: return@flatMap emptyList()
                if (c["type"]?.jsonPrimitive?.contentOrNull?.uppercase() == "STACK") emptyList()
                else decodeWidgetOrExpandDeck(c).map { it.copy(id = "${baseId}_${it.id}".take(40), pos = null) }
            } ?: emptyList()
        }

        val type = WidgetType.fromWire(rawType) ?: return emptyList()
        val sensors = (obj["sensors"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()
        val actions = (obj["actions"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()
        val title = obj["title"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
        val cols = (obj["cols"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, 10)
        val rows = (obj["rows"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, 10)
        val windowSec = (obj["windowSec"]?.jsonPrimitive?.intOrNull ?: 60).coerceIn(30, 7200)
        val alertObj = obj["alert"] as? JsonObject
        val alert = if (alertObj != null) {
            WidgetAlert(
                enabled = alertObj["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                warn = alertObj["warn"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull },
                crit = alertObj["crit"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull },
                below = alertObj["below"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        } else {
            WidgetAlert()
        }
        val customMax = obj["customMax"]?.let { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
        val pos = decodeWidgetPos(obj["pos"] as? JsonObject)
        val text = obj["text"]?.let { if (it is JsonNull) null else it.jsonPrimitive.contentOrNull }
        val items = (obj["items"] as? JsonArray)?.mapNotNull { itemEl ->
            val iObj = itemEl as? JsonObject ?: return@mapNotNull null
            val iText = iObj["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ChecklistItem(
                id = iObj["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString().take(8),
                text = iText,
                done = iObj["done"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        } ?: emptyList()

        val pomoObj = obj["pomo"] as? JsonObject
        val work = pomoObj?.get("work")?.jsonPrimitive?.intOrNull ?: obj["work"]?.jsonPrimitive?.intOrNull
        val brk = pomoObj?.get("brk")?.jsonPrimitive?.intOrNull ?: obj["brk"]?.jsonPrimitive?.intOrNull
        val pomo = if (work != null || brk != null) {
            PomodoroConfig(work = work ?: 25, brk = brk ?: 5)
        } else null

        val remOf = { r: JsonObject ->
            ReminderConfig(
                id = r["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: ("r_" + UUID.randomUUID().toString().take(8)),
                at = r["at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                text = r["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                before = (r["before"]?.jsonPrimitive?.intOrNull ?: 0).coerceIn(0, 60 * 24 * 60)
            )
        }
        // the reminders added on the device (an older widget had one, "rem": it joins the list)
        val rems = ((obj["rems"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(remOf) }.orEmpty() +
            listOfNotNull((obj["rem"] as? JsonObject)?.let(remOf)?.takeIf { it.at.isNotBlank() })).take(100)
        val tmr = (obj["tmr"] as? JsonObject)?.let { t ->
            val r = t["run"] as? JsonObject
            TimerConfig(
                mode = if (t["mode"]?.jsonPrimitive?.contentOrNull == "up") "up" else "down",
                min = (t["min"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 600),
                run = r?.let {
                    TimerRun(
                        end = it["end"]?.jsonPrimitive?.longOrNull ?: it["end"]?.jsonPrimitive?.doubleOrNull?.toLong(),
                        left = it["left"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                        since = it["since"]?.jsonPrimitive?.longOrNull ?: it["since"]?.jsonPrimitive?.doubleOrNull?.toLong(),
                        acc = it["acc"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    )
                }
            )
        } ?: if (type == WidgetType.TIMER) TimerConfig() else null
        val sensorColors = (obj["sensorColors"] as? JsonObject)?.mapNotNull { (id, v) ->
            (v as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..14 }?.let { id to it }
        }?.toMap().orEmpty()
        val cfg = (obj["cfg"] as? JsonObject)?.mapNotNull { (k, v) ->
            val pv = (v as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            k to pv
        }?.toMap().orEmpty()
        val img = (obj["img"] as? JsonObject)?.let { g ->
            ImageConfig(
                ids = (g["ids"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> MEDIA_ID.matches(s) } }.orEmpty(),
                every = (g["every"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(2, 600),
                fit = g["fit"]?.jsonPrimitive?.contentOrNull?.takeIf { it in setOf("cover", "contain", "fill") } ?: "cover",
                fx = g["fx"]?.jsonPrimitive?.contentOrNull?.takeIf { it in setOf("fade", "slide", "up", "zoom", "none") } ?: "fade",
                play = g["play"]?.jsonPrimitive?.booleanOrNull ?: true,
                gif = g["gif"]?.jsonPrimitive?.booleanOrNull ?: true
            )
        }

        return listOf(
            WidgetConfig(
                id = baseId,
                type = type,
                sensors = sensors,
                actions = actions,
                title = title,
                cols = cols,
                rows = rows,
                color = color,
                windowSec = windowSec,
                alert = alert,
                customMax = customMax,
                pos = pos,
                text = text,
                // (a note typed as text before: its lines become its items)
                items = if (type == WidgetType.EMPTY && items.isEmpty() && !text.isNullOrBlank())
                    text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { ChecklistItem(text = it) } else items,
                work = work,
                brk = brk,
                rems = rems,
                img = img,
                sensorColors = sensorColors,
                tmr = tmr,
                fbTabs = (obj["fb"] as? JsonObject)?.let { f -> (f["tabs"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { t -> t in FB_TABS } }?.takeIf { it.isNotEmpty() } }
                    ?: if (type == WidgetType.FOOTBALL) FB_TABS else null,
                fbTab = (obj["fb"] as? JsonObject)?.get("tab")?.jsonPrimitive?.contentOrNull?.takeIf { it in FB_TABS } ?: if (type == WidgetType.FOOTBALL) "game" else null,
                recShow = (obj["rec"] as? JsonObject)?.get("show")?.jsonPrimitive?.contentOrNull?.takeIf { it in setOf("all", "folders", "apps", "files") }
                    ?: if (type == WidgetType.RECENT) "all" else null,
                pomo = pomo,
                cfg = cfg
            )
        )
    }

    private fun decodeWidgetPos(posObj: JsonObject?): WidgetPos? {
        if (posObj == null) return null
        val portrait = decodeGridCellPos(posObj["portrait"] as? JsonObject)
        val landscape = decodeGridCellPos(posObj["landscape"] as? JsonObject)
        if (portrait == null && landscape == null) return null
        return WidgetPos(portrait = portrait, landscape = landscape)
    }

    private fun decodeGridCellPos(cellObj: JsonObject?): GridCellPos? {
        if (cellObj == null) return null
        val xEl = cellObj["x"]?.takeIf { it !is JsonNull }?.jsonPrimitive ?: return null
        val yEl = cellObj["y"]?.takeIf { it !is JsonNull }?.jsonPrimitive ?: return null
        val x = xEl.intOrNull ?: xEl.doubleOrNull?.toInt() ?: return null
        val y = yEl.intOrNull ?: yEl.doubleOrNull?.toInt() ?: return null
        return GridCellPos(x = x.coerceAtLeast(0), y = y.coerceAtLeast(0))
    }

    fun parseJsonObject(raw: String): JsonObject? = try {
        json.parseToJsonElement(raw).jsonObject
    } catch (_: Exception) {
        null
    }

    fun parseJsonElement(raw: String): JsonElement? = try {
        json.parseToJsonElement(raw)
    } catch (_: Exception) {
        null
    }
}
