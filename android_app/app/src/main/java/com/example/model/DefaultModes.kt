package com.example.model

import java.util.UUID

enum class ModeTemplate {
    EMPTY,
    GENERAL,
    GAMING,
    CONTROL,
    MEDIA,
    DESK,
    AI_CODING
}

data class HardwareSensorIds(
    val cpuLoad: String?,
    val cpuTemp: String?,
    val gpuLoad: String?,
    val gpuTemp: String?,
    val ramLoad: String?
)

object DefaultModes {

    private val cpuTempPrimaryRegex = Regex("package|tctl", RegexOption.IGNORE_CASE)
    private val cpuTempSecondaryRegex = Regex("tdie|average", RegexOption.IGNORE_CASE)
    private val discreteGpuRegex = Regex("nvidia|geforce|quadro|rtx|gtx|radeon\\s+rx|\\barc\\b", RegexOption.IGNORE_CASE)
    private val integratedGpuRegex = Regex("uhd|iris|vega|radeon\\(tm\\)\\s+graphics", RegexOption.IGNORE_CASE)
    private val gpuSkipLoadRegex = Regex("fan|control|memory", RegexOption.IGNORE_CASE)
    private val gpuSkipTempRegex = Regex("hot\\s*spot|memory", RegexOption.IGNORE_CASE)

    fun resolveHardwareSensors(cat: List<SensorCatalogItem>): HardwareSensorIds {
        val cpuLoad = cat.firstOrNull { it.id == "cpu.load" }?.id
            ?: cat.firstOrNull { it.cat.equals("CPU", true) && it.unit == "%" && !it.id.startsWith("cpu.core") }?.id
            ?: cat.firstOrNull { it.cat.equals("CPU", true) && it.unit == "%" }?.id

        val cpuTemps = cat.filter { it.cat.equals("CPU", true) && it.unit == "°C" }
        val cpuTemp = cpuTemps.firstOrNull { cpuTempPrimaryRegex.containsMatchIn(it.name) }?.id
            ?: cpuTemps.firstOrNull { cpuTempSecondaryRegex.containsMatchIn(it.name) }?.id
            ?: cpuTemps.firstOrNull()?.id

        val gpuByGroup = linkedMapOf<String, MutableList<SensorCatalogItem>>()
        for (s in cat) {
            if (s.cat.equals("GPU", true)) {
                gpuByGroup.getOrPut(s.group) { mutableListOf() }.add(s)
            }
        }
        val rankedGroups = gpuByGroup.entries.mapIndexed { idx, (group, items) ->
            val isIgpuName = integratedGpuRegex.containsMatchIn(group)
            var score = 0
            if (discreteGpuRegex.containsMatchIn(group)) score += 4
            if (items.any { it.name == "GPU Memory Used" }) score += 2
            if (items.any { it.unit == "W" } && !isIgpuName) score += 1
            if (isIgpuName && score == 0) score -= 1
            Triple(score, idx, items)
        }.sortedWith(compareByDescending<Triple<Int, Int, List<SensorCatalogItem>>> { it.first }.thenBy { it.second })

        val primaryGpu = rankedGroups.firstOrNull()?.third.orEmpty()
        val allGpu = cat.filter { it.cat.equals("GPU", true) }

        fun pickGpuLoad(items: List<SensorCatalogItem>): String? =
            items.firstOrNull { it.unit == "%" && it.name == "GPU Core" }?.id
                ?: items.firstOrNull { it.unit == "%" && it.name == "D3D 3D" }?.id
                ?: items.firstOrNull { it.unit == "%" && !gpuSkipLoadRegex.containsMatchIn(it.name) }?.id

        fun pickGpuTemp(items: List<SensorCatalogItem>): String? =
            items.firstOrNull { it.unit == "°C" && it.name == "GPU Core" }?.id
                ?: items.firstOrNull { it.unit == "°C" && !gpuSkipTempRegex.containsMatchIn(it.name) }?.id
                ?: items.firstOrNull { it.unit == "°C" }?.id

        val gpuLoad = pickGpuLoad(primaryGpu) ?: pickGpuLoad(allGpu)
        val gpuTemp = pickGpuTemp(primaryGpu) ?: pickGpuTemp(allGpu)

        val ramLoad = cat.firstOrNull { it.id == "ram.load" }?.id
            ?: cat.firstOrNull { it.cat.equals("RAM", true) && it.unit == "%" }?.id

        return HardwareSensorIds(
            cpuLoad = cpuLoad,
            cpuTemp = cpuTemp,
            gpuLoad = gpuLoad,
            gpuTemp = gpuTemp,
            ramLoad = ramLoad
        )
    }

    fun buildDefaultModes(
        catalog: List<SensorCatalogItem>,
        actions: List<ActionItem>,
        generalName: String = "General",
        gamingName: String = "Gaming",
        controlName: String = "Control"
    ): List<DashboardMode> = listOf(
        createFromTemplate(ModeTemplate.GENERAL, generalName, catalog, actions),
        createFromTemplate(ModeTemplate.GAMING, gamingName, catalog, actions),
        createFromTemplate(ModeTemplate.CONTROL, controlName, catalog, actions)
    )

    fun createFromTemplate(
        template: ModeTemplate,
        name: String,
        catalog: List<SensorCatalogItem>,
        actions: List<ActionItem>
    ): DashboardMode {
        val widgets = when (template) {
            ModeTemplate.EMPTY -> emptyList()
            ModeTemplate.GENERAL -> buildGeneralWidgets(catalog)
            ModeTemplate.GAMING -> buildGamingWidgets(catalog)
            ModeTemplate.CONTROL -> buildControlWidgets(actions)
            ModeTemplate.MEDIA -> buildMediaWidgets(actions)
            ModeTemplate.DESK -> buildDeskWidgets()
            ModeTemplate.AI_CODING -> buildAiCodingWidgets(catalog)
        }
        return DashboardMode(
            id = "m_" + UUID.randomUUID().toString().take(8),
            name = name,
            widgets = widgets
        )
    }

    private fun findCpuLoad(cat: List<SensorCatalogItem>): String =
        resolveHardwareSensors(cat).cpuLoad ?: "cpu.load"

    private fun findCpuTemp(cat: List<SensorCatalogItem>): String =
        resolveHardwareSensors(cat).cpuTemp ?: "cpu0.temperature.0"

    private fun findGpuLoad(cat: List<SensorCatalogItem>): String =
        resolveHardwareSensors(cat).gpuLoad ?: "gpunvidia0.load.0"

    private fun findGpuTemp(cat: List<SensorCatalogItem>): String =
        resolveHardwareSensors(cat).gpuTemp ?: "gpunvidia0.temperature.0"

    private fun findVramSensor(cat: List<SensorCatalogItem>): String? =
        cat.firstOrNull {
            it.cat.equals("GPU", true) &&
                (it.id.contains("smalldata", true) || it.name.contains("VRAM", true) || it.name.contains("Memory", true))
        }?.id

    private fun findNetSensors(cat: List<SensorCatalogItem>): List<String> {
        val downs = cat.filter { it.id.startsWith("net.") && it.id.endsWith(".down") }
        val ups = cat.filter { it.id.startsWith("net.") && it.id.endsWith(".up") }
        val down = downs.firstOrNull()?.id
        val up = down?.replace(".down", ".up")?.takeIf { id -> ups.any { it.id == id } } ?: ups.firstOrNull()?.id
        return listOfNotNull(down, up)
    }

    private fun findDiskSensors(cat: List<SensorCatalogItem>): List<String> {
        val read = cat.firstOrNull { it.id.startsWith("disk.") && it.id.endsWith(".read") }?.id
        val write = read?.replace(".read", ".write")
            ?.takeIf { id -> cat.any { it.id == id } }
            ?: cat.firstOrNull { it.id.startsWith("disk.") && it.id.endsWith(".write") }?.id
        return listOfNotNull(read, write)
    }

    private fun findPowerSensors(cat: List<SensorCatalogItem>): List<String> {
        val gpuW = cat.firstOrNull { it.cat.equals("GPU", true) && it.unit == "W" }?.id
        val cpuW = cat.firstOrNull { it.cat.equals("CPU", true) && it.unit == "W" }?.id
        return listOfNotNull(gpuW, cpuW).ifEmpty {
            cat.filter { it.unit == "W" }.take(2).map { it.id }
        }
    }

    /**
     * General: Clock 2x1, Hardware 2x1, CPU/GPU load chart 2x2, Network 2x1, VRAM bar 2x1,
     * RAM used value, Network traffic chart 2x2, Disk activity chart 2x1, Storage 2x1,
     * Wi-Fi signal and Battery values (if present), Processes 2x2.
     */
    private fun buildGeneralWidgets(cat: List<SensorCatalogItem>): List<WidgetConfig> {
        val cpuLoad = findCpuLoad(cat)
        val gpuLoad = findGpuLoad(cat)
        val vram = findVramSensor(cat)
        val netSensors = findNetSensors(cat)
        val diskSensors = findDiskSensors(cat)
        val wifiSignal = cat.firstOrNull { it.id.startsWith("net.") && it.id.endsWith(".signal") }?.id
        val battery = cat.firstOrNull { it.id == "bat.level" || (it.id.startsWith("battery") && it.unit == "%") }?.id
        val ramUsed = cat.firstOrNull { it.id == "ram.used" }?.id ?: "ram.used"

        val list = mutableListOf<WidgetConfig>()
        list += WidgetConfig(type = WidgetType.CLOCK, cols = 2, rows = 1, color = 2)
        list += WidgetConfig(type = WidgetType.HARDWARE, cols = 2, rows = 1, color = 0)
        list += WidgetConfig(
            type = WidgetType.CHART,
            sensors = listOf(cpuLoad, gpuLoad).distinct(),
            title = "CPU / GPU",
            cols = 2,
            rows = 2,
            color = 2,
            windowSec = 60
        )
        list += WidgetConfig(type = WidgetType.NETWORK, cols = 2, rows = 1, color = 4)
        if (vram != null) {
            list += WidgetConfig(
                type = WidgetType.BAR,
                sensors = listOf(vram),
                title = "VRAM",
                cols = 2,
                rows = 1,
                color = 5
            )
        }
        list += WidgetConfig(
            type = WidgetType.VALUE,
            sensors = listOf(ramUsed),
            cols = 1,
            rows = 1,
            color = 7
        )
        if (netSensors.isNotEmpty()) {
            list += WidgetConfig(
                type = WidgetType.CHART,
                sensors = netSensors,
                title = "Network",
                cols = 2,
                rows = 2,
                color = 4,
                windowSec = 60
            )
        }
        if (diskSensors.isNotEmpty()) {
            list += WidgetConfig(
                type = WidgetType.CHART,
                sensors = diskSensors,
                title = "Disk",
                cols = 2,
                rows = 1,
                color = 3,
                windowSec = 60
            )
        }
        list += WidgetConfig(type = WidgetType.STORAGE, cols = 2, rows = 1, color = 1)
        if (wifiSignal != null) {
            list += WidgetConfig(
                type = WidgetType.VALUE,
                sensors = listOf(wifiSignal),
                cols = 1,
                rows = 1,
                color = 4
            )
        }
        if (battery != null) {
            list += WidgetConfig(
                type = WidgetType.VALUE,
                sensors = listOf(battery),
                cols = 1,
                rows = 1,
                color = 0,
                alert = WidgetAlert(enabled = true, warn = 25.0, crit = 10.0, below = true)
            )
        }
        list += WidgetConfig(type = WidgetType.PROCESSES, cols = 2, rows = 2, color = 6)
        return list
    }

    /**
     * Gaming: GPU, GPU °C, CPU, CPU °C gauges, FPS value, GPU/CPU chart 2x2 (120 s),
     * power chart 2x2, VRAM · RAM bar 2x1.
     */
    private fun buildGamingWidgets(cat: List<SensorCatalogItem>): List<WidgetConfig> {
        val gpuLoad = findGpuLoad(cat)
        val gpuTemp = findGpuTemp(cat)
        val cpuLoad = findCpuLoad(cat)
        val cpuTemp = findCpuTemp(cat)
        val fps = cat.firstOrNull { it.id == "fps.fps" }?.id ?: "fps.fps"
        val power = findPowerSensors(cat)
        val vram = findVramSensor(cat)
        val ramLoad = cat.firstOrNull { it.id == "ram.load" }?.id ?: "ram.load"

        val list = mutableListOf(
            WidgetConfig(type = WidgetType.GAUGE, sensors = listOf(gpuLoad), title = "GPU", cols = 1, rows = 1, color = 0),
            WidgetConfig(
                type = WidgetType.GAUGE,
                sensors = listOf(gpuTemp),
                title = "GPU °C",
                cols = 1,
                rows = 1,
                color = 3,
                alert = WidgetAlert(enabled = true, warn = 80.0, crit = 90.0)
            ),
            WidgetConfig(type = WidgetType.GAUGE, sensors = listOf(cpuLoad), title = "CPU", cols = 1, rows = 1, color = 2),
            WidgetConfig(
                type = WidgetType.GAUGE,
                sensors = listOf(cpuTemp),
                title = "CPU °C",
                cols = 1,
                rows = 1,
                color = 1,
                alert = WidgetAlert(enabled = true, warn = 82.0, crit = 92.0)
            ),
            WidgetConfig(type = WidgetType.VALUE, sensors = listOf(fps), title = "FPS", cols = 1, rows = 1, color = 4),
            WidgetConfig(
                type = WidgetType.CHART,
                sensors = listOf(gpuLoad, cpuLoad).distinct(),
                title = "GPU / CPU",
                cols = 2,
                rows = 2,
                color = 0,
                windowSec = 120
            )
        )
        if (power.isNotEmpty()) {
            list += WidgetConfig(
                type = WidgetType.CHART,
                sensors = power,
                title = "Power",
                cols = 2,
                rows = 2,
                color = 3,
                windowSec = 120
            )
        }
        list += WidgetConfig(
            type = WidgetType.BAR,
            sensors = listOfNotNull(vram, ramLoad).distinct(),
            title = "VRAM · RAM",
            cols = 2,
            rows = 1,
            color = 5
        )
        return list
    }

    /**
     * Control: Media 2x1 and one Button per action: lock, screen off, screenshot,
     * Task Manager, microphone, show desktop, sleep, shut down, each with its own color.
     */
    private fun buildControlWidgets(actions: List<ActionItem>): List<WidgetConfig> {
        val preferred = listOf(
            "sys.lock" to 2,
            "sys.monitor_off" to 5,
            "sys.screenshot" to 4,
            "sys.task_manager" to 1,
            "mic.mute" to 6,
            "sys.show_desktop" to 7,
            "sys.sleep" to 3,
            "sys.shutdown" to 0
        )
        val availableIds = actions.map { it.id }.toSet()
        val list = mutableListOf<WidgetConfig>()
        list += WidgetConfig(type = WidgetType.MEDIA, cols = 2, rows = 1, color = 2)
        for ((actionId, colorIdx) in preferred) {
            if (availableIds.isEmpty() || actionId in availableIds) {
                list += WidgetConfig(
                    type = WidgetType.BUTTON,
                    actions = listOf(actionId),
                    cols = 1,
                    rows = 1,
                    color = colorIdx
                )
            }
        }
        return list
    }

    private fun buildMediaWidgets(actions: List<ActionItem>): List<WidgetConfig> {
        val volAction = actions.firstOrNull { it.id == "volume.set" }?.id ?: "volume.set"
        return listOf(
            WidgetConfig(type = WidgetType.NOWPLAYING, cols = 2, rows = 2, color = 5),
            WidgetConfig(type = WidgetType.SLIDER, actions = listOf(volAction), cols = 2, rows = 1, color = 2),
            WidgetConfig(type = WidgetType.CLOCK, cols = 2, rows = 1, color = 4)
        )
    }

    private fun buildDeskWidgets(): List<WidgetConfig> = listOf(
        WidgetConfig(type = WidgetType.CLOCK, cols = 2, rows = 1, color = 2),
        WidgetConfig(type = WidgetType.WEATHER, cols = 2, rows = 2, color = 4),
        WidgetConfig(type = WidgetType.CALENDAR, cols = 2, rows = 2, color = 5),
        WidgetConfig(type = WidgetType.POMODORO, cols = 1, rows = 1, color = 3),
        WidgetConfig(type = WidgetType.CHECKLIST, cols = 2, rows = 2, color = 0),
        WidgetConfig(type = WidgetType.NOWPLAYING, cols = 2, rows = 1, color = 6)
    )

    private fun buildAiCodingWidgets(cat: List<SensorCatalogItem>): List<WidgetConfig> {
        val cpuLoad = findCpuLoad(cat)
        val ramLoad = cat.firstOrNull { it.id == "ram.load" }?.id ?: "ram.load"
        return listOf(
            WidgetConfig(type = WidgetType.AI, cols = 2, rows = 3, color = 5),
            WidgetConfig(type = WidgetType.CLOCK, cols = 2, rows = 1, color = 2),
            WidgetConfig(
                type = WidgetType.CHART,
                sensors = listOf(cpuLoad, ramLoad),
                title = "CPU / RAM",
                cols = 2,
                rows = 2,
                color = 0,
                windowSec = 120
            ),
            WidgetConfig(type = WidgetType.POMODORO, cols = 2, rows = 1, color = 3)
        )
    }
}
