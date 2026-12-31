package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.*
import com.example.ui.theme.LocalDashColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

private fun cfgBool(cfg: Map<String, String>, key: String, default: Boolean = true): Boolean {
    val raw = cfg[key] ?: return default
    return raw.isBlank() || (raw != "0" && !raw.equals("false", ignoreCase = true))
}

@Composable
fun MixerWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.mixerInfo
    if (info == null) {
        EmptyHintText("No mixer data yet", textScale)
        return
    }
    val maxApps = (widget.cfg["maxApps"]?.toIntOrNull() ?: 4).coerceIn(1, 12)
    val showMaster = cfgBool(widget.cfg, "showMaster", true)
    val filter = widget.cfg["filter"].orEmpty().trim().lowercase()
    val rows = buildList {
        if (showMaster) add(Triple("__master__", "Master", info.masterVol to info.masterMuted))
        info.sessions
            .filter { filter.isBlank() || it.name.lowercase().contains(filter) }
            .take(maxApps)
            .forEach { add(Triple(it.name, it.name, it.vol to it.muted)) }
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        rows.forEach { (key, label, state) ->
            key(key) {
                var dragging by remember { mutableStateOf(false) }
                var localVol by remember(key) { mutableFloatStateOf(state.first.toFloat()) }
                var lastSentMs by remember(key) { mutableLongStateOf(0L) }
                LaunchedEffect(state.first, dragging) {
                    if (!dragging) localVol = state.first.toFloat()
                }
                val muted = state.second
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (key == "__master__") callbacks.onRunAction("volume.mute", null, false)
                            else callbacks.onPcRequest("pc.mixer_mute", key, label)
                        },
                        enabled = callbacks.enabled,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = label,
                            tint = if (muted) colors.muted else accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, color = colors.text, fontSize = (11.5f * textScale).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${localVol.roundToInt()}%", color = colors.muted, fontSize = (10.5f * textScale).sp)
                        }
                        Slider(
                            value = localVol,
                            onValueChange = { v ->
                                dragging = true
                                localVol = v
                                val now = System.currentTimeMillis()
                                if (now - lastSentMs >= 120L) {
                                    lastSentMs = now
                                    if (key == "__master__") callbacks.onRunAction("volume.set", v.roundToInt().toDouble(), true)
                                    else callbacks.onPcRequest("pc.mixer_vol", "$key|${v.roundToInt()}", label)
                                }
                            },
                            onValueChangeFinished = {
                                val pct = localVol.roundToInt()
                                if (key == "__master__") callbacks.onRunAction("volume.set", pct.toDouble(), false)
                                else callbacks.onPcRequest("pc.mixer_vol", "$key|$pct", label)
                                dragging = false
                            },
                            valueRange = 0f..100f,
                            enabled = callbacks.enabled,
                            modifier = Modifier.height(18.dp),
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FpsWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val target = (widget.cfg["targetFps"]?.toIntOrNull() ?: 60).coerceIn(15, 500)
    val showGraph = cfgBool(widget.cfg, "showGraph", true)
    val showGame = cfgBool(widget.cfg, "showGame", true)
    val fps = data.sensorValues["fps.fps"]
    val low1 = data.sensorValues["fps.low1"]
    val ft = data.sensorValues["fps.frametime"]
    val fpsColor = when {
        fps == null -> colors.text
        fps >= target -> Color(0xFF22C55E)
        fps >= target * 0.7 -> Color(0xFFEAB308)
        else -> Color(0xFFEF4444)
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = fps?.roundToInt()?.toString() ?: "—",
                    color = fpsColor,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (30f * textScale).sp
                )
                Text("FPS", color = colors.muted, fontSize = (11f * textScale).sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("1% ${low1?.roundToInt()?.toString() ?: "—"}", color = colors.muted, fontSize = (11f * textScale).sp)
                Text("${ft?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} ms", color = colors.muted, fontSize = (11f * textScale).sp)
            }
        }
        if (showGame) {
            Text(
                text = data.gameInfo?.name?.takeIf { it.isNotBlank() } ?: "No game detected",
                color = colors.muted,
                fontSize = (11f * textScale).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showGraph) {
            val pts = data.histories["fps.frametime"].orEmpty().takeLast(40).map { it.value }
            Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                if (pts.size >= 2) {
                    val mx = (pts.maxOrNull() ?: 16.7).coerceAtLeast(16.7) * 1.1
                    val path = Path()
                    pts.forEachIndexed { idx, v ->
                        val x = idx.toFloat() / (pts.size - 1) * size.width
                        val y = size.height - (v / mx).toFloat().coerceIn(0f, 1f) * (size.height - 2f)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = accent, style = Stroke(width = 3f))
                }
            }
        }
    }
}

@Composable
fun ObsWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.obsInfo
    if (info == null) {
        EmptyHintText("Enable OBS in PC Settings", textScale)
        return
    }
    val showScenes = cfgBool(widget.cfg, "showScenes", true)
    val showAudio = cfgBool(widget.cfg, "showAudio", true)
    val showReplay = cfgBool(widget.cfg, "showReplay", true)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ObsPillButton(
                label = if (info.streaming) "LIVE ${info.streamTime}".trim() else "LIVE",
                active = info.streaming,
                activeColor = Color(0xFFDC2626),
                enabled = callbacks.enabled,
                modifier = Modifier.weight(1f)
            ) { callbacks.onPcRequest("pc.obs_cmd", "stream", "Stream") }
            ObsPillButton(
                label = if (info.recording) "REC ${info.recTime}".trim() else "REC",
                active = info.recording,
                activeColor = Color(0xFFEA580C),
                enabled = callbacks.enabled,
                modifier = Modifier.weight(1f)
            ) { callbacks.onPcRequest("pc.obs_cmd", "record", "Record") }
            if (showReplay) {
                ObsPillButton(
                    label = "Replay",
                    active = false,
                    activeColor = accent,
                    enabled = callbacks.enabled,
                    modifier = Modifier.wrapContentWidth()
                ) { callbacks.onPcRequest("pc.obs_cmd", "replay", "Replay") }
            }
        }
        if (showScenes && info.scenes.isNotEmpty()) {
            FlowRowSimple(items = info.scenes.take(6)) { sc ->
                val active = sc == info.scene
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) accent else colors.card2)
                        .border(1.dp, if (active) accent else colors.line, RoundedCornerShape(7.dp))
                        .clickable(enabled = callbacks.enabled) { callbacks.onPcRequest("pc.obs_cmd", "scene|$sc", sc) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(sc, color = if (active) Color.White else colors.text, fontSize = (10.5f * textScale).sp, maxLines = 1)
                }
            }
        }
        if (showAudio && info.inputs.isNotEmpty()) {
            FlowRowSimple(items = info.inputs.take(6)) { inp ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(colors.card2)
                        .border(1.dp, if (inp.muted) Color(0xFFEF4444) else colors.line, RoundedCornerShape(7.dp))
                        .clickable(enabled = callbacks.enabled) { callbacks.onPcRequest("pc.obs_cmd", "mute|${inp.name}", inp.name) }
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(
                        "${if (inp.muted) "🔇 " else ""}${inp.name}",
                        color = if (inp.muted) colors.muted else colors.text,
                        fontSize = (10.5f * textScale).sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ObsPillButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalDashColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) activeColor else colors.card2)
            .border(1.dp, if (active) activeColor else colors.line, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) Color.White else colors.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun BatteriesWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val lowPct = (widget.cfg["lowPct"]?.toIntOrNull() ?: 20).coerceIn(5, 50)
    val showPc = cfgBool(widget.cfg, "showPc", true)
    val showBt = cfgBool(widget.cfg, "showBt", true)
    val items = buildList {
        if (showPc) {
            data.sensorValues["bat.level"]?.let { v ->
                add(Triple("PC", v.roundToInt().coerceIn(0, 100), (data.sensorValues["bat.plugged"] ?: 0.0) > 0.5))
            }
        }
        if (showBt) {
            data.catalog.filter { it.id.startsWith("bt.") && it.id.endsWith(".battery") }.forEach { s ->
                data.sensorValues[s.id]?.let { v ->
                    add(Triple(s.name, v.roundToInt().coerceIn(0, 100), false))
                }
            }
        }
    }
    if (items.isEmpty()) {
        EmptyHintText("No battery sensors", textScale)
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (name, pct, plugged) ->
            val low = pct <= lowPct && !plugged
            val barColor = when {
                low -> Color(0xFFEF4444)
                plugged -> Color(0xFF3B82F6)
                else -> Color(0xFF22C55E)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (plugged) "$name ⚡" else name, color = colors.text, fontSize = (11.5f * textScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("$pct%", color = if (low) Color(0xFFEF4444) else colors.text, fontWeight = FontWeight.Bold, fontSize = (11.5f * textScale).sp)
                }
                LinearProgressIndicator(
                    progress = { pct / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    color = barColor,
                    trackColor = colors.line
                )
            }
        }
    }
}

@Composable
fun PrivacyWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val onAirLabel = widget.cfg["onAirLabel"].orEmpty().ifBlank { "ON AIR" }
    val showMicBtn = cfgBool(widget.cfg, "showMicBtn", true)
    val showLock = cfgBool(widget.cfg, "showLock", true)
    val cam = (data.sensorValues["privacy.camera"] ?: 0.0) > 0.5
    val mic = (data.sensorValues["privacy.mic"] ?: 0.0) > 0.5
    val muted = (data.sensorValues["audio.mic_mute"] ?: 0.0) > 0.5
    val locked = (data.sensorValues["sys.locked"] ?: 0.0) > 0.5
    val active = cam || mic

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(if (active) Color(0x33DC2626) else colors.card2)
                .border(1.dp, if (active) Color(0xFFDC2626) else colors.line, RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (active) Color(0xFFEF4444) else colors.muted))
            Spacer(Modifier.width(6.dp))
            Text(if (active) onAirLabel else "STANDBY", color = if (active) Color(0xFFFCA5A5) else colors.text, fontWeight = FontWeight.ExtraBold, fontSize = (12.5f * textScale).sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PrivacyChip("CAM", cam)
            PrivacyChip("MIC", mic)
            if (showLock) PrivacyChip("LOCK", locked)
        }
        if (showMicBtn) {
            OutlinedButton(
                onClick = { callbacks.onRunAction("mic.mute", null, false) },
                enabled = callbacks.enabled,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(if (muted) Icons.Filled.MicOff else Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (muted) "Unmute mic" else "Mute mic", fontSize = (11f * textScale).sp)
            }
        }
    }
}

@Composable
private fun PrivacyChip(label: String, active: Boolean) {
    val colors = LocalDashColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) Color(0x28EF4444) else colors.card2)
            .border(1.dp, if (active) Color(0xFFEF4444) else colors.line, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(label, color = if (active) colors.text else colors.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun HaWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    accent: Color,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.haInfo
    if (info == null || info.entities.isEmpty()) {
        EmptyHintText("Configure Home Assistant", textScale)
        return
    }
    val cols = (widget.cfg["cols"]?.toIntOrNull() ?: 2).coerceIn(1, 4)
    val showSensors = cfgBool(widget.cfg, "showSensors", true)
    val filterSet = widget.cfg["entities"].orEmpty().split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val list = info.entities.filter { (filterSet.isEmpty() || it.id in filterSet) && (showSensors || it.on != null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        list.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { ent ->
                    val isToggle = ent.on != null
                    val on = ent.on == true
                    val valTxt = if (isToggle) (if (on) ent.brightness?.let { "$it%" } ?: "ON" else "OFF")
                    else "${ent.state}${if (ent.unit.isNotBlank()) " ${ent.unit}" else ""}"
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (on) accent.copy(alpha = 0.22f) else colors.card2)
                            .border(1.dp, if (on) accent else colors.line, RoundedCornerShape(8.dp))
                            .clickable(enabled = isToggle && callbacks.enabled) {
                                callbacks.onPcRequest("pc.ha_toggle", ent.id, ent.name)
                            }
                            .padding(8.dp)
                    ) {
                        Text(ent.name, color = colors.muted, fontSize = (10.5f * textScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(valTxt, color = colors.text, fontWeight = FontWeight.Bold, fontSize = (12.5f * textScale).sp, maxLines = 1)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun DevWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.devInfo
    if (info == null) {
        EmptyHintText("Configure Dev monitor", textScale)
        return
    }
    val showRepos = cfgBool(widget.cfg, "showRepos", true)
    val showPorts = cfgBool(widget.cfg, "showPorts", true)
    val showDocker = cfgBool(widget.cfg, "showDocker", true)
    val rows = buildList {
        if (showRepos) info.repos.forEach { r ->
            val dot = when { !r.ok -> Color(0xFFEF4444); r.dirty > 0 -> Color(0xFFEAB308); else -> Color(0xFF22C55E) }
            add(Triple(dot, r.name, "${r.branch.ifBlank { "—" }}${if (r.dirty > 0) " *${r.dirty}" else ""}") to ("pc.open_path" to r.path))
        }
        if (showPorts) info.ports.forEach { p ->
            add(Triple(if (p.up) Color(0xFF22C55E) else colors.muted, p.label, ":${p.port}") to ("pc.open_url" to p.url))
        }
        if (showDocker) info.docker.forEach { d ->
            add(Triple(if (d.state == "running") Color(0xFF22C55E) else colors.muted, d.name, d.state) to ("" to ""))
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { (visual, action) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(colors.card2)
                    .border(1.dp, colors.line, RoundedCornerShape(7.dp))
                    .clickable(enabled = callbacks.enabled && action.first.isNotBlank() && action.second.isNotBlank()) {
                        callbacks.onPcRequest(action.first, action.second, visual.second)
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(visual.first))
                Text(visual.second, color = colors.text, fontSize = (11f * textScale).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(visual.third, color = colors.muted, fontSize = (10.5f * textScale).sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun NotesWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.notesInfo
    val fontSizeSp = when (widget.cfg["fontSize"]) { "sm" -> 11f; "lg" -> 14.5f; else -> 12.5f } * textScale
    val maxLines = (widget.cfg["maxLines"]?.toIntOrNull() ?: 12).coerceIn(2, 40)
    val editable = cfgBool(widget.cfg, "editable", true)
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = colors.card,
            title = { Text("Quick notes", color = colors.text) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) },
            confirmButton = {
                Button(onClick = {
                    callbacks.onPcRequest("pc.notes_save", draft, info?.file ?: "notes.md")
                    editing = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = info?.text?.ifBlank { "No notes yet" } ?: "No data yet",
            color = colors.text,
            fontSize = fontSizeSp.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(info?.file ?: "notes.md", color = colors.muted, fontSize = 10.sp)
            if (editable && callbacks.enabled) {
                IconButton(
                    onClick = { draft = info?.text.orEmpty(); editing = true },
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit notes", tint = colors.muted, modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

@Composable
fun WorldClockWidgetContent(
    widget: WidgetConfig,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val zonesRaw = widget.cfg["zones"].orEmpty().ifBlank { "Lisbon=Europe/Lisbon,New York=America/New_York,Tokyo=Asia/Tokyo" }
    val zones = remember(zonesRaw) {
        zonesRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(6).map { p ->
            if (p.contains('=')) {
                val idx = p.indexOf('=')
                p.substring(0, idx).trim() to p.substring(idx + 1).trim()
            } else {
                p.substringAfterLast('/').replace('_', ' ') to p
            }
        }
    }
    val f24 = cfgBool(widget.cfg, "format24", true)
    val showDate = cfgBool(widget.cfg, "showDate", true)
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(15_000L)
        }
    }
    val now = Date(nowMs)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        zones.forEach { (label, tzId) ->
            val tz = remember(tzId) { TimeZone.getTimeZone(tzId) }
            val timeStr = remember(nowMs, tzId, f24) {
                SimpleDateFormat(if (f24) "HH:mm" else "h:mm a", Locale.getDefault()).apply { timeZone = tz }.format(now)
            }
            val dateStr = remember(nowMs, tzId) {
                SimpleDateFormat("EEE d MMM", Locale.getDefault()).apply { timeZone = tz }.format(now)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label.uppercase(), color = colors.muted, fontSize = (9.5f * textScale).sp, maxLines = 1)
                Text(timeStr, color = colors.text, fontWeight = FontWeight.Bold, fontSize = (18f * textScale).sp)
                if (showDate) Text(dateStr, color = colors.muted, fontSize = (9.5f * textScale).sp)
            }
        }
    }
}

@Composable
fun FeedWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val info = data.feedInfo
    if (info == null || info.items.isEmpty()) {
        EmptyHintText("Add RSS feeds in PC Settings", textScale)
        return
    }
    val maxItems = (widget.cfg["maxItems"]?.toIntOrNull() ?: 6).coerceIn(1, 20)
    val rotateSec = (widget.cfg["rotateSec"]?.toIntOrNull() ?: 0).coerceIn(0, 120)
    val srcFlt = widget.cfg["sourceFilter"].orEmpty().trim().lowercase()
    val list = info.items.filter { srcFlt.isBlank() || it.source.lowercase().contains(srcFlt) }.take(maxItems)
    if (list.isEmpty()) {
        EmptyHintText("No feed items", textScale)
        return
    }
    if (rotateSec > 0) {
        var idx by remember { mutableIntStateOf(0) }
        LaunchedEffect(rotateSec, list.size) {
            while (true) {
                delay(rotateSec * 1000L)
                idx = (idx + 1) % list.size
            }
        }
        val it = list[idx % list.size]
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(colors.card2)
                .clickable(enabled = callbacks.enabled && it.link.isNotBlank()) { callbacks.onPcRequest("pc.open_url", it.link, it.title) }
                .padding(10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(it.title, color = colors.text, fontWeight = FontWeight.Bold, fontSize = (13.5f * textScale).sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text("${it.source}${if (it.date.isNotBlank()) " · ${it.date}" else ""}", color = colors.muted, fontSize = (10f * textScale).sp)
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        list.forEach { it ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(colors.card2)
                    .border(1.dp, colors.line, RoundedCornerShape(7.dp))
                    .clickable(enabled = callbacks.enabled && it.link.isNotBlank()) { callbacks.onPcRequest("pc.open_url", it.link, it.title) }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(it.title, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = (11f * textScale).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (it.source.isNotBlank()) Text(it.source, color = colors.muted, fontSize = (9.5f * textScale).sp)
            }
        }
    }
}

@Composable
fun TickerWidgetContent(
    widget: WidgetConfig,
    data: WidgetLiveData,
    textScale: Float
) {
    val colors = LocalDashColors.current
    val info = data.tickerInfo
    if (info == null || info.items.isEmpty()) {
        EmptyHintText("Add symbols in PC Settings", textScale)
        return
    }
    val syms = widget.cfg["symbols"].orEmpty().split(',', '\n').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
    val showChange = cfgBool(widget.cfg, "showChange", true)
    val list = info.items.filter { syms.isEmpty() || it.symbol.uppercase() in syms }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        list.forEach { it ->
            val pStr = when {
                it.price >= 1000.0 -> String.format(Locale.US, "%,.0f", it.price)
                it.price >= 10.0 -> String.format(Locale.US, "%.2f", it.price)
                else -> String.format(Locale.US, "%.4f", it.price)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(colors.card2)
                    .border(1.dp, colors.line, RoundedCornerShape(7.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(it.label.ifBlank { it.symbol }, color = colors.muted, fontWeight = FontWeight.Bold, fontSize = (11f * textScale).sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(pStr, color = colors.text, fontWeight = FontWeight.Bold, fontSize = (12f * textScale).sp)
                    val ch = it.change
                    if (showChange && ch != null) {
                        Text(
                            "${if (ch >= 0) "+" else ""}${String.format(Locale.US, "%.2f", ch)}%",
                            color = if (ch >= 0) Color(0xFF22C55E) else Color(0xFFEF4444),
                            fontWeight = FontWeight.Bold,
                            fontSize = (10.5f * textScale).sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PowerWidgetContent(
    widget: WidgetConfig,
    accent: Color,
    textScale: Float,
    callbacks: WidgetCallbacks
) {
    val colors = LocalDashColors.current
    val cols = (widget.cfg["cols"]?.toIntOrNull() ?: 2).coerceIn(1, 4)
    val confirmAll = cfgBool(widget.cfg, "confirmAll", false)
    val map = remember {
        mapOf(
            "lock" to Triple("sys.lock", Icons.Filled.Lock, "Lock"),
            "monitor" to Triple("sys.monitor_off", Icons.Filled.DesktopAccessDisabled, "Screen"),
            "sleep" to Triple("sys.sleep", Icons.Filled.Bedtime, "Sleep"),
            "signout" to Triple("sys.signout", Icons.AutoMirrored.Filled.Logout, "Sign out"),
            "restart" to Triple("sys.restart", Icons.Filled.RestartAlt, "Restart"),
            "shutdown" to Triple("sys.shutdown", Icons.Filled.PowerSettingsNew, "Shut down")
        )
    }
    val keys = widget.cfg["buttons"].orEmpty().ifBlank { "lock,monitor,sleep,restart" }
        .split(',').map { it.trim() }.filter { it in map }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }

    pending?.let { (id, label) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = colors.card,
            title = { Text(label, color = colors.text) },
            text = { Text("Run '$label' on the PC?", color = colors.muted) },
            confirmButton = {
                Button(onClick = { callbacks.onRunAction(id, null, false); pending = null }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        keys.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { k ->
                    val (id, iconVec, lbl) = map.getValue(k)
                    val needConfirm = confirmAll || k in setOf("sleep", "signout", "restart", "shutdown")
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.card2)
                            .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                            .clickable(enabled = callbacks.enabled) {
                                if (needConfirm) pending = id to lbl else callbacks.onRunAction(id, null, false)
                            }
                            .padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(iconVec, contentDescription = lbl, tint = accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.height(2.dp))
                        Text(lbl, color = colors.text, fontSize = (10f * textScale).sp, maxLines = 1)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun EmptyHintText(text: String, textScale: Float) {
    val colors = LocalDashColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = colors.muted, fontSize = (11.5f * textScale).sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> FlowRowSimple(items: List<T>, content: @Composable (T) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        items.forEach { content(it) }
    }
}
