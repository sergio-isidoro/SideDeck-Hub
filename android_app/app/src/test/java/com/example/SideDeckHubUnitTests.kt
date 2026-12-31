package com.example

import androidx.compose.ui.unit.dp
import com.example.layout.GridPacker
import com.example.model.*
import com.example.protocol.FrameDecoder
import com.example.protocol.IncomingMessage
import com.example.protocol.ProtocolCodec
import com.example.protocol.ReconnectBackoff
import com.example.transport.CertPinning
import com.example.ui.components.CardLayoutMetrics
import com.example.ui.components.Formatters
import com.example.ui.components.shouldShowWidgetHeader
import com.example.update.AppUpdater
import com.example.update.VersionComparator
import com.example.util.clampTo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal

class SideDeckHubUnitTests {

    private val json = Json { ignoreUnknownKeys = true }

    // 1. Frame decoder (k/d, empty delta, history append, sequence gap -> key)
    @Test
    fun frameDecoder_decodesKeyframeDeltaAndDetectsGaps() {
        val decoder = FrameDecoder()
        decoder.onSubscribed(listOf("cpu.load", "ram.load", "audio.volume"))

        val kArr = json.parseToJsonElement("[12.5, 39.3, 37.0]").jsonArray
        val r0 = decoder.decodeKeyframe(n = 0, t = 1_000_000L, vArray = kArr)
        assertFalse(r0.needsKey)
        assertEquals(12.5, r0.values["cpu.load"]!!, 0.001)
        assertEquals(39.3, r0.values["ram.load"]!!, 0.001)
        assertEquals(37.0, r0.values["audio.volume"]!!, 0.001)

        // Normal delta n = 1
        val d1Arr = json.parseToJsonElement("[0, 28.58]").jsonArray
        val r1 = decoder.decodeDelta(n = 1, t = 1_001_000L, changes = d1Arr)
        assertFalse(r1.needsKey)
        assertEquals(28.58, r1.values["cpu.load"]!!, 0.001)
        assertEquals(39.3, r1.values["ram.load"]!!, 0.001) // unchanged preserved

        // Empty delta n = 2 still appends all subscribed sensors to history
        val d2Arr = json.parseToJsonElement("[]").jsonArray
        val r2 = decoder.decodeDelta(n = 2, t = 1_002_000L, changes = d2Arr)
        assertFalse(r2.needsKey)
        assertEquals(3, decoder.historyFor("ram.load").size)

        // Gap: jump from n=2 to n=5 -> needsKey must be true
        val d5Arr = json.parseToJsonElement("[2, 80.0]").jsonArray
        val r5 = decoder.decodeDelta(n = 5, t = 1_005_000L, changes = d5Arr)
        assertTrue("Expected needsKey=true when sequence jumps from 2 to 5", r5.needsKey)
        assertEquals(80.0, r5.values["audio.volume"]!!, 0.001)

        // Prepend PC history before live points
        decoder.prependHistory(
            series = mapOf(
                "cpu.load" to listOf(
                    HistoryPoint(990_000L, 5.0),
                    HistoryPoint(995_000L, 10.0)
                )
            ),
            nowMs = 1_005_000L
        )
        val cpuHist = decoder.historyFor("cpu.load")
        assertEquals(6, cpuHist.size)
        assertEquals(990_000L, cpuHist.first().timeMs)
        assertEquals(1_005_000L, cpuHist.last().timeMs)
    }

    // 2. Grid packing (dense packing, Fit-to-screen, page packing)
    @Test
    fun gridPacker_packsDenseFillsGapsAndFitsToScreen() {
        val widgets = listOf(
            WidgetConfig(id = "w1", type = WidgetType.VALUE, cols = 1, rows = 2),
            WidgetConfig(id = "w2", type = WidgetType.VALUE, cols = 1, rows = 1),
            WidgetConfig(id = "w3", type = WidgetType.VALUE, cols = 2, rows = 1),
            WidgetConfig(id = "w4", type = WidgetType.VALUE, cols = 1, rows = 1)
        )
        // Dense packing on 2 cols: w1 at (0,0 1x2), w2 at (1,0 1x1), w3 at (0,2 2x1),
        // w4 backfills gap at (1,1 1x1)!
        val packed = GridPacker.packDense(widgets, columns = 2)
        val byId = packed.placements.associateBy { it.widget.id }
        assertEquals(0, byId["w1"]!!.col)
        assertEquals(0, byId["w1"]!!.row)
        assertEquals(1, byId["w2"]!!.col)
        assertEquals(0, byId["w2"]!!.row)
        assertEquals(0, byId["w3"]!!.col)
        assertEquals(2, byId["w3"]!!.row)
        assertEquals(1, byId["w4"]!!.col)
        assertEquals(1, byId["w4"]!!.row) // Dense backfill!

        // Fit-to-screen should prefer n that avoids splitting 2-row widgets across screen boundary
        val tallWidgets = listOf(
            WidgetConfig(id = "a", type = WidgetType.CHART, cols = 2, rows = 2),
            WidgetConfig(id = "b", type = WidgetType.CHART, cols = 2, rows = 2),
            WidgetConfig(id = "c", type = WidgetType.CHART, cols = 2, rows = 2)
        )
        // With visible height ~720dp, base=128, gap=14 -> n0=5 would split widget c or b at row 5,
        // while n=4 or n=6 yields 0 crossings!
        val fit = GridPacker.computeFit(
            widgets = tallWidgets,
            columns = 2,
            visibleHeightDp = 720.0,
            baseRowDp = 128,
            gapDp = 14
        )
        assertEquals("Fit should choose a row count with 0 crossings", 0, fit.crossings)
        assertTrue(fit.rowsPerScreen % 2 == 0)

        // Page packing never splits a widget across page boundaries
        val pages = GridPacker.packPages(tallWidgets, columns = 2, rowsPerPage = 3)
        assertEquals(3, pages.size)
        pages.forEach { page ->
            page.placements.forEach { p ->
                assertTrue(p.row + p.rowSpan <= 3)
            }
        }

        // Support up to 10 columns and 10 rows
        assertEquals(10, GridPacker.computeColumns(widthDp = 400f, fixedColumns = 10))
        val bigWidget = WidgetConfig(id = "big", type = WidgetType.CHART, cols = 10, rows = 10)
        val packedBig = GridPacker.packDense(listOf(bigWidget), columns = 10, maxRowSpan = 10)
        assertEquals(10, packedBig.placements.first().colSpan)
        assertEquals(10, packedBig.placements.first().rowSpan)
        val roundTrip = ModeJsonCodec.decodeModes(
            ModeJsonCodec.encodeModes(listOf(DashboardMode(id = "m1", name = "Wide", widgets = listOf(bigWidget))))
        )
        assertEquals(10, roundTrip.first().widgets.first().cols)
        assertEquals(10, roundTrip.first().widgets.first().rows)

        // Fixed rows per screen (1..10): shares visible height minus one gap, at least 24 dp
        val fixedRes = GridPacker.computeRowLayout(
            widgets = listOf(bigWidget),
            columns = 4,
            visibleHeightDp = 700.0,
            baseRowDp = 128,
            fitToScreen = false,
            fixedRows = 5,
            gapDp = 14
        )
        // h = 700 - 14 = 686; rowH = (686 - 4 * 14) / 5 = 630 / 5 = 126.0
        assertEquals(5, fixedRes.rowsPerScreen)
        assertEquals(126.0, fixedRes.rowHeightDp, 0.01)

        // Very small screen clamps row height to at least 24 dp
        val tinyFixed = GridPacker.computeRowLayout(
            widgets = listOf(bigWidget),
            columns = 2,
            visibleHeightDp = 160.0,
            baseRowDp = 112,
            fitToScreen = false,
            fixedRows = 10,
            gapDp = 14
        )
        assertEquals(10, tinyFixed.rowsPerScreen)
        assertEquals(24.0, tinyFixed.rowHeightDp, 0.01)

        // Screen payload with fixedRows sets fixed=true, fit=true, rows=n, alt.rows=n, and keeps scroll/dir
        val screenPayload = GridPacker.buildScreenPayload(
            widgets = listOf(bigWidget),
            gridWidthDp = 392f,
            gridHeightDp = 780f,
            fixedColumns = 10,
            fitToScreen = false,
            dpr = 2.75f,
            scrollModeWire = "pages",
            scrollDirWire = "h",
            fixedRows = 6
        )
        assertTrue(screenPayload.fixed)
        assertTrue(screenPayload.fit)
        assertEquals(6, screenPayload.rows)
        assertEquals(10, screenPayload.cols)
        val screenAlt = requireNotNull(screenPayload.alt)
        assertEquals(6, screenAlt.rows)
        assertTrue(screenAlt.fixed)
        assertTrue(screenAlt.fit)

        val encodedScreen = json.parseToJsonElement(ProtocolCodec.encodeScreen(screenPayload)).jsonObject
        assertEquals(true, encodedScreen["fixed"]!!.jsonPrimitive.boolean)
        assertEquals(true, encodedScreen["fit"]!!.jsonPrimitive.boolean)
        assertEquals(6, encodedScreen["rows"]!!.jsonPrimitive.int)
        assertEquals("pages", encodedScreen["scroll"]!!.jsonPrimitive.content)
        assertEquals("h", encodedScreen["dir"]!!.jsonPrimitive.content)
        assertEquals(6, encodedScreen["alt"]!!.jsonObject["rows"]!!.jsonPrimitive.int)
        assertEquals(true, encodedScreen["alt"]!!.jsonObject["fixed"]!!.jsonPrimitive.boolean)

        // Separate portrait vs landscape columns & rows map independently to primary and alt payloads
        val orientPayload = GridPacker.buildScreenPayload(
            widgets = listOf(bigWidget),
            gridWidthDp = 392f,
            gridHeightDp = 780f,
            fixedColumns = 2,
            fitToScreen = false,
            dpr = 2.75f,
            scrollModeWire = "continuous",
            scrollDirWire = "v",
            fixedRows = 4,
            altFixedColumns = 5,
            altFixedRows = 2
        )
        assertEquals("portrait", orientPayload.orientation)
        assertEquals(2, orientPayload.cols)
        assertEquals(4, orientPayload.rows)
        assertTrue(orientPayload.fixed)
        val orientAlt = requireNotNull(orientPayload.alt)
        assertEquals("landscape", orientAlt.orientation)
        assertEquals(5, orientAlt.cols)
        assertEquals(2, orientAlt.rows)
        assertTrue(orientAlt.fixed)

        // Update 3: real orientation (independent of grid shape), top bar height, view feature/message (with grid), and screen in dash reply
        assertTrue(ProtocolCodec.SUPPORTED_FEATURES.contains("view"))
        val parsedView = ProtocolCodec.parseIncoming(
            """{"type":"view","scroll":"pages","dir":"h","grid":{"portrait":{"cols":3,"rows":4},"landscape":{"cols":0,"rows":0}}}"""
        )
        assertTrue(parsedView is IncomingMessage.View)
        val viewMsg = parsedView as IncomingMessage.View
        assertEquals("pages", viewMsg.scroll)
        assertEquals("h", viewMsg.dir)
        assertEquals(3, viewMsg.grid?.portrait?.cols)
        assertEquals(4, viewMsg.grid?.portrait?.rows)
        assertEquals(0, viewMsg.grid?.landscape?.cols)
        assertEquals(0, viewMsg.grid?.landscape?.rows)

        // Partial view message: missing grid or missing one rotation keeps existing fields as null in patch
        val partialView = ProtocolCodec.parseIncoming(
            """{"type":"view","scroll":"continuous","grid":{"landscape":{"cols":5,"rows":2}}}"""
        ) as IncomingMessage.View
        assertEquals("continuous", partialView.scroll)
        assertNull(partialView.dir)
        assertNull(partialView.grid?.portrait)
        assertEquals(5, partialView.grid?.landscape?.cols)
        assertEquals(2, partialView.grid?.landscape?.rows)

        // Force portrait orientation even when width > height (e.g. square-ish foldable or split window)
        val realOrientPayload = GridPacker.buildScreenPayload(
            widgets = listOf(bigWidget),
            gridWidthDp = 420f,
            gridHeightDp = 400f,
            fixedColumns = 3,
            fixedRows = 4,
            altFixedColumns = 0,
            altFixedRows = 0,
            fitToScreen = true,
            dpr = 2.0f,
            scrollModeWire = "pages",
            scrollDirWire = "h",
            isLandscape = false,
            barHeightDp = 54f
        )
        val realOrientAlt = requireNotNull(realOrientPayload.alt)
        assertEquals("portrait", realOrientPayload.orientation)
        assertEquals("landscape", realOrientAlt.orientation)
        assertEquals(54, realOrientPayload.bar)
        assertEquals(54, realOrientAlt.bar)
        assertEquals(3, realOrientPayload.grid.portrait.cols)
        assertEquals(4, realOrientPayload.grid.portrait.rows)
        assertEquals(0, realOrientPayload.grid.landscape.cols)
        assertEquals(0, realOrientPayload.grid.landscape.rows)

        // Landscape orientation maps fixedColumns/fixedRows to grid.landscape and altFixed* to grid.portrait
        val landscapeOrientPayload = GridPacker.buildScreenPayload(
            widgets = listOf(bigWidget),
            gridWidthDp = 800f,
            gridHeightDp = 360f,
            fixedColumns = 5,
            fixedRows = 2,
            altFixedColumns = 3,
            altFixedRows = 4,
            fitToScreen = true,
            dpr = 2.0f,
            scrollModeWire = "continuous",
            scrollDirWire = "v",
            isLandscape = true,
            barHeightDp = 0f
        )
        assertEquals("landscape", landscapeOrientPayload.orientation)
        assertEquals(3, landscapeOrientPayload.grid.portrait.cols)
        assertEquals(4, landscapeOrientPayload.grid.portrait.rows)
        assertEquals(5, landscapeOrientPayload.grid.landscape.cols)
        assertEquals(2, landscapeOrientPayload.grid.landscape.rows)

        val encodedGridScreen = json.parseToJsonElement(ProtocolCodec.encodeScreen(realOrientPayload)).jsonObject
        val gridObj = encodedGridScreen["grid"]!!.jsonObject
        assertEquals(3, gridObj["portrait"]!!.jsonObject["cols"]!!.jsonPrimitive.int)
        assertEquals(4, gridObj["portrait"]!!.jsonObject["rows"]!!.jsonPrimitive.int)
        assertEquals(0, gridObj["landscape"]!!.jsonObject["cols"]!!.jsonPrimitive.int)
        assertEquals(0, gridObj["landscape"]!!.jsonObject["rows"]!!.jsonPrimitive.int)

        val dashReply = json.parseToJsonElement(
            ProtocolCodec.encodeDash(
                modes = listOf(DashboardMode(id = "m1", name = "General", widgets = listOf(bigWidget))),
                activeId = "m1",
                screen = realOrientPayload
            )
        ).jsonObject
        val embeddedScreen = dashReply["screen"]!!.jsonObject
        assertFalse(embeddedScreen.containsKey("type"))
        assertEquals("portrait", embeddedScreen["orientation"]!!.jsonPrimitive.content)
        assertEquals(54, embeddedScreen["bar"]!!.jsonPrimitive.int)
        assertEquals("pages", embeddedScreen["scroll"]!!.jsonPrimitive.content)
        assertEquals("h", embeddedScreen["dir"]!!.jsonPrimitive.content)
        assertEquals("landscape", embeddedScreen["alt"]!!.jsonObject["orientation"]!!.jsonPrimitive.content)
        val embeddedGrid = embeddedScreen["grid"]!!.jsonObject
        assertEquals(3, embeddedGrid["portrait"]!!.jsonObject["cols"]!!.jsonPrimitive.int)
        assertEquals(4, embeddedGrid["portrait"]!!.jsonObject["rows"]!!.jsonPrimitive.int)
        assertEquals(0, embeddedGrid["landscape"]!!.jsonObject["cols"]!!.jsonPrimitive.int)
        assertEquals(0, embeddedGrid["landscape"]!!.jsonObject["rows"]!!.jsonPrimitive.int)

        // Revised Update 3: view parses zoom, interval, theme; screen & dash emit zoom, interval, theme, bar=0
        val fullView = ProtocolCodec.parseIncoming(
            """{"type":"view","scroll":"pages","dir":"h","grid":{"portrait":{"cols":2,"rows":5},"landscape":{"cols":4,"rows":2}},"zoom":125,"interval":500,"theme":"light"}"""
        ) as IncomingMessage.View
        assertEquals(125, fullView.zoom)
        assertEquals(500, fullView.interval)
        assertEquals("light", fullView.theme)

        val partialViewNoAppearance = ProtocolCodec.parseIncoming(
            """{"type":"view","zoom":110}"""
        ) as IncomingMessage.View
        assertEquals(110, partialViewNoAppearance.zoom)
        assertNull(partialViewNoAppearance.interval)
        assertNull(partialViewNoAppearance.theme)
        assertNull(partialViewNoAppearance.scroll)

        val pcViewScreenPayload = GridPacker.buildScreenPayload(
            widgets = listOf(bigWidget),
            gridWidthDp = 392f,
            gridHeightDp = 780f,
            fixedColumns = 2,
            fixedRows = 5,
            altFixedColumns = 4,
            altFixedRows = 2,
            fitToScreen = true,
            dpr = 2.75f,
            scrollModeWire = "pages",
            scrollDirWire = "h",
            isLandscape = false,
            barHeightDp = 0f,
            zoom = 125,
            interval = 500,
            theme = "light"
        )
        val encodedPcViewScreen = json.parseToJsonElement(ProtocolCodec.encodeScreen(pcViewScreenPayload)).jsonObject
        assertEquals(0, encodedPcViewScreen["bar"]!!.jsonPrimitive.int)
        assertEquals(125, encodedPcViewScreen["zoom"]!!.jsonPrimitive.int)
        assertEquals(500, encodedPcViewScreen["interval"]!!.jsonPrimitive.int)
        assertEquals("light", encodedPcViewScreen["theme"]!!.jsonPrimitive.content)

        val dashReplyWithView = json.parseToJsonElement(
            ProtocolCodec.encodeDash(
                modes = listOf(DashboardMode(id = "m1", name = "General", widgets = listOf(bigWidget))),
                activeId = "m1",
                screen = pcViewScreenPayload
            )
        ).jsonObject
        val dashScreenObj = dashReplyWithView["screen"]!!.jsonObject
        assertEquals(0, dashScreenObj["bar"]!!.jsonPrimitive.int)
        assertEquals(125, dashScreenObj["zoom"]!!.jsonPrimitive.int)
        assertEquals(500, dashScreenObj["interval"]!!.jsonPrimitive.int)
        assertEquals("light", dashScreenObj["theme"]!!.jsonPrimitive.content)

        // Formatters parity check
        assertEquals("43.1 KB/s", Formatters.formatBytes(43.1 * 1024.0, true).full)
        assertEquals("238 KB/s", Formatters.formatBytes(238.0 * 1024.0, true).full)
        assertEquals("7.0 ms", Formatters.formatSensorValue(7.0, "ms").full)
        assertEquals("1.24M", Formatters.formatCompactTokens(1_240_000L))
        assertEquals("640k", Formatters.formatCompactTokens(640_000L))
    }

    // 3. DECK -> Button conversion
    @Test
    fun modeJsonCodec_convertsLegacyDeckWidgetIntoButtonsWithSameColor() {
        val legacyJson = """
            [
              {
                "id": "m_ctrl",
                "name": "Control",
                "widgets": [
                  {
                    "id": "deck1",
                    "type": "DECK",
                    "actions": ["sys.lock", "sys.screenshot", "mic.mute"],
                    "color": 5,
                    "cols": 2,
                    "rows": 2
                  }
                ]
              }
            ]
        """.trimIndent()

        val modes = ModeJsonCodec.decodeModes(legacyJson)
        assertEquals(1, modes.size)
        val buttons = modes[0].widgets
        assertEquals(3, buttons.size)
        assertTrue(buttons.all { it.type == WidgetType.BUTTON })
        assertTrue(buttons.all { it.color == 5 })
        assertEquals(listOf("sys.lock"), buttons[0].actions)
        assertEquals(listOf("sys.screenshot"), buttons[1].actions)
        assertEquals(listOf("mic.mute"), buttons[2].actions)
    }

    // 4. QR parser
    @Test
    fun qrPairParser_parsesValidAndRejectsInvalidPayloads() {
        val raw = "pcdash://pair?v=1&c=302949&p=47801&n=mypc&h=192.168.1.74,10.0.0.5&s=1&f=ab:cd:ef"
        val parsed = QrPairParser.parse(raw)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.version)
        assertEquals("302949", parsed.code)
        assertEquals(47801, parsed.port)
        assertEquals("mypc", parsed.mdnsName)
        assertEquals(listOf("192.168.1.74", "10.0.0.5"), parsed.hosts)
        assertTrue(parsed.https)
        assertEquals("AB:CD:EF", parsed.fingerprint)

        // Candidate URL order: each IP in h first, then NAME.local (slow or missing on some phones)
        val urls = parsed.candidateWebSocketUrls().map { it.second }
        assertEquals(
            listOf(
                "wss://192.168.1.74:47801/ws",
                "wss://10.0.0.5:47801/ws",
                "wss://mypc.local:47801/ws"
            ),
            urls
        )

        // Invalid cases
        assertNull(QrPairParser.parse("https://example.com"))
        assertNull(QrPairParser.parse("pcdash://pair?v=1&c=123&p=47801&h=192.168.1.1")) // code != 6 digits
        assertNull(QrPairParser.parse("pcdash://pair?v=1&c=123456&p=47801&h=192.168.1.1&s=1")) // https without fingerprint
        assertNull(QrPairParser.parse("pcdash://pair?v=1&c=123456&p=47801&s=0")) // no n or h
    }

    // 5. Certificate pinning (root fingerprint match/mismatch + hostname verifier)
    @Test
    fun certPinning_acceptsMatchingRootAndRejectsMismatch() {
        val certBytesA = ByteArray(64) { (it + 1).toByte() }
        val certBytesB = ByteArray(64) { (it + 99).toByte() }
        val certA = FakeX509Certificate(certBytesA)
        val certB = FakeX509Certificate(certBytesB)

        val expectedFp = CertPinning.sha256Fingerprint(certA)
        val tm = CertPinning.createPinnedTrustManager(expectedFp)

        // Exact match succeeds
        tm.checkServerTrusted(arrayOf(certA), "RSA")

        // Mismatch throws CertificateException
        try {
            tm.checkServerTrusted(arrayOf(certB), "RSA")
            fail("Expected CertificateException for mismatched root fingerprint")
        } catch (_: CertificateException) {
            // Expected
        }

        // Empty chain throws
        try {
            tm.checkServerTrusted(emptyArray(), "RSA")
            fail("Expected CertificateException for empty chain")
        } catch (_: CertificateException) {
            // Expected
        }

        // Hostname verifier accepts PC names & IPs only
        val hv = CertPinning.createPcHostnameVerifier(setOf("mypc.local", "192.168.1.74"))
        assertTrue(hv.verify("mypc.local", null))
        assertTrue(hv.verify("192.168.1.74", null))
        assertFalse(hv.verify("evil.example.com", null))
    }

    // 6. Reconnect back-off schedule (foreground: 0,1,2,3,5,5... s; background: 3,5,10,20,30 s)
    @Test
    fun reconnectBackoff_followsForegroundFastAndBackgroundSlowSchedules() {
        val backoff = ReconnectBackoff()

        // Foreground schedule: 0, 1, 2, 3, 5, 5... s
        assertEquals(0L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))
        assertEquals(1_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))
        assertEquals(2_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))
        assertEquals(3_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = true))

        // Foreground without alternate transport also starts at 0, 1, 2, 3, 5, 5... s
        backoff.reset()
        assertEquals(0L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))
        assertEquals(1_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))
        assertEquals(2_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))
        assertEquals(3_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = true, hasAlternateTransport = false))

        // Background schedule: 3, 5, 10, 20, 30, 30... s
        backoff.reset()
        assertEquals(3_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))
        assertEquals(10_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))
        assertEquals(20_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))
        assertEquals(30_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))
        assertEquals(30_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = false))

        // Background with alternate transport tries alternate immediately (0 s), then 3, 5, 10, 20, 30 s
        backoff.reset()
        assertEquals(0L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
        assertEquals(3_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
        assertEquals(5_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
        assertEquals(10_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
        assertEquals(20_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
        assertEquals(30_000L, backoff.nextDelayMs(foreground = false, hasAlternateTransport = true))
    }

    // 7. PROTOCOL.md section 13: per-rotation widget `pos` serialization & `layoutGrid` placement
    @Test
    fun widgetPos_roundTripsInCodecAndFollowsSection13LayoutRules() {
        // Codec round-trip: both rotations, single rotation, and omitted when null
        val rawModes = """
            [
              {
                "id": "m_pos",
                "name": "Custom",
                "widgets": [
                  {
                    "id": "w_both",
                    "type": "VALUE",
                    "cols": 2,
                    "rows": 1,
                    "pos": {"portrait": {"x": 0, "y": 3}, "landscape": {"x": 2, "y": 0}}
                  },
                  {
                    "id": "w_portrait_only",
                    "type": "GAUGE",
                    "cols": 1,
                    "rows": 1,
                    "pos": {"portrait": {"x": 1, "y": 1}}
                  },
                  {
                    "id": "w_none",
                    "type": "BAR",
                    "cols": 1,
                    "rows": 1
                  }
                ]
              }
            ]
        """.trimIndent()

        val decoded = ModeJsonCodec.decodeModes(rawModes)
        assertEquals(1, decoded.size)
        val wBoth = decoded[0].widgets[0]
        val wPortOnly = decoded[0].widgets[1]
        val wNone = decoded[0].widgets[2]

        assertEquals(GridCellPos(0, 3), wBoth.pos?.portrait)
        assertEquals(GridCellPos(2, 0), wBoth.pos?.landscape)
        assertEquals(GridCellPos(1, 1), wPortOnly.pos?.portrait)
        assertNull(wPortOnly.pos?.landscape)
        assertNull(wNone.pos)

        val reEncodedArr = ModeJsonCodec.encodeModesToJsonArray(decoded)
        val widgetsArr = reEncodedArr[0].jsonObject["widgets"]!!.jsonArray
        val pos0 = widgetsArr[0].jsonObject["pos"]!!.jsonObject
        assertEquals(0, pos0["portrait"]!!.jsonObject["x"]!!.jsonPrimitive.int)
        assertEquals(3, pos0["portrait"]!!.jsonObject["y"]!!.jsonPrimitive.int)
        assertEquals(2, pos0["landscape"]!!.jsonObject["x"]!!.jsonPrimitive.int)
        assertEquals(0, pos0["landscape"]!!.jsonObject["y"]!!.jsonPrimitive.int)

        val pos1 = widgetsArr[1].jsonObject["pos"]!!.jsonObject
        assertTrue(pos1.containsKey("portrait"))
        assertFalse(pos1.containsKey("landscape"))
        assertFalse(widgetsArr[2].jsonObject.containsKey("pos"))

        // Step 1 + 2 + 3 in continuous mode:
        // - wA placed at (1, 2) 1x1 -> rows 0..1 stay empty as gaps!
        // - wB has x=5 on 2 cols with span 2x1 -> clamped to x = min(5, 2-2) = 0 at y = 0
        // - wCollide tries (1, 2) which is taken by wA -> deferred to step 2!
        // - wUnplaced has no pos -> step 2 starts at row under lowest step-1 widget (row 3), NOT row 1!
        val layoutWidgets = listOf(
            WidgetConfig(id = "wA", type = WidgetType.VALUE, cols = 1, rows = 1, pos = WidgetPos(portrait = GridCellPos(1, 2))),
            WidgetConfig(id = "wB", type = WidgetType.VALUE, cols = 2, rows = 1, pos = WidgetPos(portrait = GridCellPos(5, 0))),
            WidgetConfig(id = "wCollide", type = WidgetType.VALUE, cols = 1, rows = 1, pos = WidgetPos(portrait = GridCellPos(1, 2))),
            WidgetConfig(id = "wUnplaced", type = WidgetType.VALUE, cols = 1, rows = 1)
        )
        val portraitPacked = GridPacker.layoutGrid(layoutWidgets, columns = 2, isLandscape = false)
        val pById = portraitPacked.placements.associateBy { it.widget.id }
        assertEquals(1, pById["wA"]!!.col)
        assertEquals(2, pById["wA"]!!.row)
        assertEquals(0, pById["wB"]!!.col) // clamped left from 5 to 0
        assertEquals(0, pById["wB"]!!.row)
        // Lowest step-1 widget ends at row 3 (wA at row 2 + span 1) -> step 2 starts at row 3
        assertEquals(0, pById["wCollide"]!!.col)
        assertEquals(3, pById["wCollide"]!!.row)
        assertEquals(1, pById["wUnplaced"]!!.col)
        assertEquals(3, pById["wUnplaced"]!!.row)
        assertEquals(4, portraitPacked.totalRows)

        // In landscape, none of these widgets have pos.landscape -> falls back to dense packing from row 0!
        val landscapePacked = GridPacker.layoutGrid(layoutWidgets, columns = 4, isLandscape = true)
        val lById = landscapePacked.placements.associateBy { it.widget.id }
        assertEquals(0, lById["wA"]!!.row)
        assertEquals(0, lById["wA"]!!.col)
        assertEquals(0, lById["wB"]!!.row)
        assertEquals(1, lById["wB"]!!.col)
        assertEquals(0, lById["wCollide"]!!.row)
        assertEquals(3, lById["wCollide"]!!.col)
        assertEquals(1, lById["wUnplaced"]!!.row)
        assertEquals(0, lById["wUnplaced"]!!.col)

        // Paged mode:
        // rowsPerPage = 3, cols = 2
        // - wCross has pos (0, 2) with rows=2 -> crosses page 0 (rows 0..2), so pushed to top of page 1 (global row 3 -> page 1, local row 0)!
        // - wAfter has no pos, rows=2 -> starts at row under lowest step-1 widget (global row 5, which is page 1 local row 2);
        //   2 + 2 > 3 so pushed to top of page 2 (global row 6 -> page 2, local row 0)!
        val pagedWidgets = listOf(
            WidgetConfig(id = "wCross", type = WidgetType.CHART, cols = 2, rows = 2, pos = WidgetPos(portrait = GridCellPos(0, 2))),
            WidgetConfig(id = "wAfter", type = WidgetType.CHART, cols = 2, rows = 2)
        )
        val pages = GridPacker.packPages(pagedWidgets, columns = 2, rowsPerPage = 3, isLandscape = false)
        assertEquals(3, pages.size)
        assertTrue("Page 0 should stay empty as gap", pages[0].placements.isEmpty())
        assertEquals(1, pages[1].placements.size)
        assertEquals("wCross", pages[1].placements[0].widget.id)
        assertEquals(0, pages[1].placements[0].row)
        assertEquals(1, pages[1].placements[0].page)
        assertEquals(1, pages[2].placements.size)
        assertEquals("wAfter", pages[2].placements[0].widget.id)
        assertEquals(0, pages[2].placements[0].row)
        assertEquals(2, pages[2].placements[0].page)

        // An old STACK becomes its widgets, each one on its own (without a place); REMINDER and IMAGE keep their fields
        val oldStack = """[{"id":"ms","name":"Old","widgets":[{"id":"st1","type":"STACK","cols":2,"rows":2,
            "pos":{"portrait":{"x":0,"y":2}},"children":[{"id":"ch1","type":"VALUE","sensors":["cpu.load"],"pos":{"landscape":{"x":3,"y":1}}},
            {"id":"ch2","type":"CLOCK"}]}]}]"""
        val expanded = ModeJsonCodec.decodeModes(oldStack)[0].widgets
        assertEquals(listOf(WidgetType.VALUE, WidgetType.CLOCK), expanded.map { it.type })
        assertTrue(expanded.all { it.pos == null })
        assertEquals(listOf("cpu.load"), expanded[0].sensors)
        val remImg = listOf(
            WidgetConfig(id = "r1", type = WidgetType.REMINDER, rems = listOf(ReminderConfig(id = "a", at = "2026-12-05T14:00", text = "Dentista", before = 1440))),
            WidgetConfig(id = "i1", type = WidgetType.IMAGE, img = ImageConfig(ids = listOf("0123456789abcdef.jpg", "bad id"), every = 8, fit = "contain", fx = "slide", play = false, gif = false))
        )
        val back = ModeJsonCodec.decodeModes(ModeJsonCodec.encodeModes(listOf(DashboardMode(id = "mn", name = "New", widgets = remImg))))[0].widgets
        assertEquals(listOf(ReminderConfig(id = "a", at = "2026-12-05T14:00", text = "Dentista", before = 1440)), back[0].rems)
        assertEquals(ImageConfig(ids = listOf("0123456789abcdef.jpg"), every = 8, fit = "contain", fx = "slide", play = false, gif = false), back[1].img)
        val olds = ModeJsonCodec.decodeModes("""[{"id":"o","name":"O","widgets":[{"id":"r2","type":"REMINDER","rem":{"at":"2026-12-06T09:00","text":"Old","before":0}},
            {"id":"n2","type":"EMPTY","text":"one
two"}]}]""")[0].widgets
        assertEquals(listOf("Old"), olds[0].rems.map { it.text })
        assertEquals(listOf("one", "two"), olds[1].items.map { it.text })
        // every language's texts load (a class with more than 255 parameter slots is refused when it loads: the
        // app then fails to open)
        for (l in listOf(null, "en", "pt", "es", "fr", "de", "it")) {
            val st = com.example.i18n.StringsCatalog.forLang(l)
            assertTrue(st.remAdd.isNotBlank() && st.wtReminder.isNotBlank() && st.eventAlerts.isNotBlank() && st.wtEmpty.isNotBlank())
        }
        assertEquals("Adicionar lembrete", com.example.i18n.StringsCatalog.forLang("pt").remAdd)
        val due = ReminderTime.parse("2026-12-05T14:00")!!
        assertEquals("soon", ReminderTime.state(back[0].rems[0], due - 3_600_000L))
        assertEquals("", ReminderTime.state(back[0].rems[0], due - 3 * 86_400_000L))
        assertEquals("due", ReminderTime.state(back[0].rems[0], due + 60_000L))
        assertEquals("past", ReminderTime.state(back[0].rems[0], due + 2 * 3_600_000L))

        // Fit-to-screen honors per-rotation `pos` (widget placed at row 3 with height 2 crosses n=4 boundary, so Fit picks n=5 or n=3!)
        val fitPosWidgets = listOf(
            WidgetConfig(
                id = "w_split_at_4",
                type = WidgetType.CHART,
                cols = 2,
                rows = 2,
                pos = WidgetPos(
                    portrait = GridCellPos(0, 3),   // row 3..4 -> crosses n=4 (row 4), fits in n=5 (rows 0..4)
                    landscape = GridCellPos(0, 0)   // row 0..1 -> never crosses
                )
            )
        )
        val portraitFit = GridPacker.computeFit(
            widgets = fitPosWidgets,
            columns = 2,
            visibleHeightDp = 580.0, // h=566, base=128, gap=14 -> n0=4, but n=4 has 1 crossing while n=5 has 0 crossings!
            baseRowDp = 128,
            gapDp = 14,
            isLandscape = false
        )
        assertEquals(0, portraitFit.crossings)
        assertNotEquals("Portrait fit should avoid n=4 because widget at y=3,h=2 crosses row 4", 4, portraitFit.rowsPerScreen)
    }

    // The five custom colours (palette, kept with the modes) and the image's new transitions survive the codec;
    // a widget's colour 8 is black, 9 white, 10..14 the custom ones
    @Test
    fun paletteAndImageTransitions_roundTripAndResolveColours() {
        val json = """[{"id":"m1","name":"A","palette":["#ff3366",null,"bad","#00AA00"],
            "widgets":[{"id":"w1","type":"IMAGE","color":10,"img":{"ids":[],"fx":"zoom"},"sensorColors":{"cpu.load":9,"gpu.load":99}},{"id":"w2","type":"IMAGE","img":{"ids":[],"fx":"warp"}}]}]"""
        val m = ModeJsonCodec.decodeModes(json).single()
        assertEquals(listOf("#ff3366", null, null, "#00AA00"), m.palette)
        assertEquals("zoom", m.widgets[0].img?.fx)
        assertEquals("fade", m.widgets[1].img?.fx)
        val back = ModeJsonCodec.decodeModes(ModeJsonCodec.encodeModes(listOf(m))).single()
        assertEquals(m.palette, back.palette)
        assertEquals(10, back.widgets[0].color)
        assertEquals(mapOf("cpu.load" to 9), back.widgets[0].sensorColors)
        com.example.ui.theme.WidgetPalette.set(m.palette)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFF3366), com.example.ui.theme.widgetColorAt(10))
        assertEquals(com.example.ui.theme.WidgetAccentColors[0], com.example.ui.theme.widgetColorAt(11))
        assertEquals(androidx.compose.ui.graphics.Color.Black, com.example.ui.theme.widgetColorAt(8))
        assertEquals(androidx.compose.ui.graphics.Color.White, com.example.ui.theme.widgetColorAt(9))
        assertEquals(com.example.ui.theme.WidgetAccentColors[3], com.example.ui.theme.seriesColorAt(2, 1))
        assertEquals(com.example.ui.theme.WidgetAccentColors[0], com.example.ui.theme.seriesColorAt(8, 1))
    }

    // The new widgets: the timer's state and the recent widget's choice survive the codec; the PC's new blocks parse
    @Test
    fun newPcWidgets_roundTripAndParse() {
        val json = """[{"id":"m","name":"N","widgets":[
            {"id":"t","type":"TIMER","tmr":{"mode":"down","min":7,"run":{"end":1700000000000,"left":420,"since":null,"acc":0}}},
            {"id":"r","type":"RECENT","rec":{"show":"apps"}},{"id":"q","type":"QUEUE"},{"id":"sw","type":"SWITCHER"},{"id":"c","type":"CLIPBOARD"},{"id":"mo","type":"MONTH"},
            {"id":"t2","type":"TIMER"}]}]"""
        val m = ModeJsonCodec.decodeModes(json).single()
        assertEquals(listOf(WidgetType.TIMER, WidgetType.RECENT, WidgetType.CLIPBOARD, WidgetType.MONTH, WidgetType.TIMER), m.widgets.map { it.type })
        assertEquals(7, m.widgets[0].tmr?.min)
        assertEquals(1700000000000L, m.widgets[0].tmr?.run?.end)
        assertEquals("apps", m.widgets[1].recShow)
        assertEquals(TimerConfig(), m.widgets[4].tmr)
        val back = ModeJsonCodec.decodeModes(ModeJsonCodec.encodeModes(listOf(m))).single()
        assertEquals(m.widgets[0].tmr, back.widgets[0].tmr)
        assertEquals("apps", back.widgets[1].recShow)
        val o = { s: String -> Json.parseToJsonElement(s).jsonObject }
        assertEquals("abc", ProtocolCodec.parseClipInfo(o("""{"items":[{"id":"1","text":"abc","t":5},{"id":"2","text":""}]}""")).items.single().text)
        val r = ProtocolCodec.parseRecentInfo(o("""{"folders":[{"id":"d","name":"Docs","kind":"folder"}],"files":[],"apps":[{"id":"a","name":"Code","icon":null}]}"""))
        assertEquals("Docs", r.folders.single().name); assertEquals("Code", r.apps.single().name); assertNull(r.apps.single().icon)
        assertTrue(ProtocolCodec.encodePcRequest("pc.open_recent", "d", 3).contains("\"value\":\"d\""))
        val ai = ProtocolCodec.parseAiInfo(o("""{"providers":[{"id":"gemini","name":"Gemini","status":"working","detail":"1 active","tokens":1200,"msgs":3,"sessions":[{"project":"Antigravity","title":"Audit","model":"gemini","tokens":1200,"last":1000,"active":true,"working":true}]}]}"""))
        assertEquals(1, ai.providers.size)
        assertEquals("Gemini", ai.providers.single().name)
        assertEquals(1200L, ai.providers.single().tokens)
    }

    // FOOTBALL: its tabs survive the codec; the PC's block parses (game, goals, table)
    @Test
    fun football_roundTripAndParse() {
        val m = ModeJsonCodec.decodeModes("""[{"id":"m","name":"F","widgets":[{"id":"f","type":"FOOTBALL","cols":3,"rows":3,"fb":{"tabs":["table","game","bad"],"tab":"table"}}]}]""").single()
        assertEquals(listOf("table", "game"), m.widgets[0].fbTabs); assertEquals("table", m.widgets[0].fbTab)
        val back = ModeJsonCodec.decodeModes(ModeJsonCodec.encodeModes(listOf(m))).single()
        assertEquals(m.widgets[0].fbTabs, back.widgets[0].fbTabs)
        val o = Json.parseToJsonElement("""{"league":{"id":"por.1","name":"Liga"},"team":{"id":"1929","name":"Benfica"},
            "game":{"id":"g","date":"2026-11-30T20:15Z","state":"in","clock":"67'","home":{"id":"1929","name":"Benfica","abbr":"SLB","score":"2"},
            "away":{"id":"437","name":"Porto","abbr":"POR","score":"1"},"goals":[{"team":"home","player":"Pavlidis","min":"23'"}]},
            "today":[],"table":[{"id":"1929","name":"Benfica","abbr":"SLB","rank":2,"p":11,"gd":17,"pts":26}],"next":[],"last":[]}""").jsonObject
        val fb = ProtocolCodec.parseFootballInfo(o)
        assertEquals("1929", fb.teamId); assertEquals("2", fb.game?.home?.score); assertTrue(fb.game!!.goals.single().home)
        assertEquals(26, fb.table.single().pts)
    }

    // 8. Safe clampTo & dense-grid (1..10 cols x 1..10 rows) card layout metrics stress test
    @Test
    fun clampToAndDenseGridMetrics_neverThrowAcrossAllColsRowsRotationsAndKeepDefaultsIdentical() {
        // clampTo handles normal and inverted ranges safely without IllegalArgumentException
        assertEquals(5f, 10f.clampTo(2f, 5f), 0.001f)
        assertEquals(2f, 1f.clampTo(2f, 5f), 0.001f)
        assertEquals(1f, 5f.clampTo(10f, 1f), 0.001f)
        assertEquals(1.0, 5.0.clampTo(10.0, 1.0), 0.001)
        assertEquals(2, 5.clampTo(8, 2))
        assertEquals(18.dp, 40.dp.clampTo(28.dp, 18.dp))

        // Default portrait 1x1 card (390 dp screen -> 174 x 134 dp) keeps exact default styling
        val defaultPortrait = CardLayoutMetrics.compute(174.dp, 134.dp)
        assertEquals(1.0f, defaultPortrait.scaleK, 0.001f)
        assertEquals(16.0f, defaultPortrait.padHDp, 0.001f)   // 1 dp border + 15 dp padding, as the web
        assertEquals(16.0f, defaultPortrait.padVDp, 0.001f)
        assertEquals(20.0f, defaultPortrait.cornerRadiusDp, 0.001f)

        // Default landscape 4x3 1x1 card (792 x 350 dp -> 187.5 x 107.3 dp) keeps exact default styling
        val defaultLandscape = CardLayoutMetrics.compute(187.5.dp, 107.3.dp)
        assertEquals(1.0f, defaultLandscape.scaleK, 0.001f)
        assertEquals(16.0f, defaultLandscape.padHDp, 0.001f)
        assertEquals(16.0f, defaultLandscape.padVDp, 0.001f)

        for (type in WidgetType.entries) {
            val expectedDefaultHeader = type != WidgetType.BUTTON && type != WidgetType.IMAGE   // (a picture: no header without a title)
            assertEquals(
                "Default portrait header mismatch for $type",
                expectedDefaultHeader,
                shouldShowWidgetHeader(type, hasCustomTitle = false, metrics = defaultPortrait)
            )
            assertEquals(
                "Default landscape 4x3 header mismatch for $type",
                expectedDefaultHeader,
                shouldShowWidgetHeader(type, hasCustomTitle = false, metrics = defaultLandscape)
            )
        }

        // Dense 4-row landscape (~77 dp tall): as on the web, SLIDER and CALENDAR keep their header (the card is
        // drawn smaller as a whole) and a gauge, which would be drawn under 44 dp, gives its header up
        val rows4Landscape = CardLayoutMetrics.compute(187.dp, 77.dp)
        assertTrue(shouldShowWidgetHeader(WidgetType.SLIDER, hasCustomTitle = false, metrics = rows4Landscape))
        assertTrue(shouldShowWidgetHeader(WidgetType.CALENDAR, hasCustomTitle = false, metrics = rows4Landscape))
        assertFalse(shouldShowWidgetHeader(WidgetType.GAUGE, hasCustomTitle = false, metrics = rows4Landscape))

        // Dense 10-row landscape (24 dp tall): every widget yields header so body stays visible
        val rows10Landscape = CardLayoutMetrics.compute(187.dp, 24.dp)
        // the web's padding leaves a 24 dp card almost no content box: its content may still use part of the bottom padding
        assertTrue("Some room must remain on a 24 dp row", rows10Landscape.scaledHDp > 0f)
        for (type in WidgetType.entries) {
            assertFalse(
                "Header should drop on 24 dp row for $type",
                shouldShowWidgetHeader(type, hasCustomTitle = true, metrics = rows10Landscape)
            )
        }

        // Exhaustive sweep: cols 1..10 x rows 1..10 x both rotations x spans 1x1..4x2 x all WidgetTypes
        val spans = listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 1, 4 to 2)
        val rotations = listOf(
            Triple(false, 350f, 792f),
            Triple(true, 792f, 350f)
        )
        val gapDp = 14f
        for ((isLandscape, screenW, screenH) in rotations) {
            for (cols in 1..10) {
                for (rows in 1..10) {
                    val sampleWidgets = spans.mapIndexed { idx, (c, r) ->
                        WidgetConfig(
                            id = "w_$idx",
                            type = WidgetType.entries[idx % WidgetType.entries.size],
                            cols = c,
                            rows = r
                        )
                    }
                    val rowLayout = GridPacker.computeRowLayout(
                        widgets = sampleWidgets,
                        columns = cols,
                        visibleHeightDp = screenH.toDouble(),
                        baseRowDp = if (isLandscape) 112 else 128,
                        fitToScreen = true,
                        fixedRows = rows,
                        gapDp = gapDp.toInt(),
                        isLandscape = isLandscape
                    )
                    assertTrue(rowLayout.rowHeightDp >= 24.0)

                    val packed = GridPacker.layoutGrid(
                        widgets = sampleWidgets,
                        columns = cols,
                        maxRowSpan = rows,
                        isLandscape = isLandscape
                    )
                    assertEquals(sampleWidgets.size, packed.placements.size)

                    val pages = GridPacker.packPages(
                        widgets = sampleWidgets,
                        columns = cols,
                        rowsPerPage = rows,
                        isLandscape = isLandscape
                    )
                    assertTrue(pages.isNotEmpty())

                    val colW = ((screenW - gapDp * (cols - 1)) / cols).coerceAtLeast(16f)
                    val rowH = rowLayout.rowHeightDp.toFloat()
                    for ((spanC, spanR) in spans) {
                        val effC = spanC.clampTo(1, cols)
                        val effR = spanR.clampTo(1, rows)
                        val cardW = colW * effC + gapDp * (effC - 1)
                        val cardH = rowH * effR + gapDp * (effR - 1)
                        val metrics = CardLayoutMetrics.compute(cardW.dp, cardH.dp)
                        assertTrue(metrics.scaleK in 0.55f..1.0f)
                        assertTrue(metrics.innerWDp > 0f && metrics.innerHDp > 0f)
                        assertTrue(metrics.scaledWDp >= metrics.innerWDp)
                        assertTrue(metrics.scaledHDp >= metrics.innerHDp)
                        for (type in WidgetType.entries) {
                            shouldShowWidgetHeader(type, hasCustomTitle = false, metrics = metrics)
                        }
                    }
                }
            }
        }
    }

    // 9. GitHub Releases self-updater: version comparison & release JSON asset parsing
    @Test
    fun appUpdater_comparesVersionsAndParsesGithubReleaseAssets() {
        assertTrue(VersionComparator.isNewer("1.2.0", "1.1.0"))
        assertTrue(VersionComparator.isNewer("v1.1.1", "1.1.0"))
        assertTrue(VersionComparator.isNewer("2.0.0", "1.9.9"))
        assertFalse(VersionComparator.isNewer("1.1.0", "1.1.0"))
        assertFalse(VersionComparator.isNewer("1.0.9", "1.1.0"))
        assertFalse(VersionComparator.isNewer("", "1.1.0"))

        val releaseJson = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/tag/v1.2.0",
              "body": "Performance improvements and fixes.",
              "assets": [
                {
                  "name": "SideDeck_Hub_Setup.exe",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_Setup.exe"
                },
                {
                  "name": "SideDeck_Hub_V1.2.0.apk",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk"
                },
                {
                  "name": "SideDeck_Hub_V1.2.0.apk.sha256",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk.sha256"
                },
                {
                  "name": "Untrusted.apk",
                  "browser_download_url": "https://evil.example.com/Untrusted.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdater.parseLatestReleaseJson(releaseJson)
        assertEquals("1.2.0", parsed.version)
        assertEquals("SideDeck_Hub_V1.2.0.apk", parsed.apkName)
        assertEquals(
            "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk",
            parsed.apkUrl
        )
        assertEquals(
            "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk.sha256",
            parsed.shaUrl
        )
        assertEquals("Performance improvements and fixes.", parsed.notes)

        // Untrusted host must be filtered out
        val untrustedOnly = """
            {
              "tag_name": "v1.3.0",
              "assets": [
                {"name": "SideDeck_Hub_V1.3.0.apk", "browser_download_url": "https://evil.example.com/SideDeck_Hub_V1.3.0.apk"}
              ]
            }
        """.trimIndent()
        val parsedUntrusted = AppUpdater.parseLatestReleaseJson(untrustedOnly)
        assertNull(parsedUntrusted.apkUrl)
        assertEquals("", parsedUntrusted.version)

        // Asset filename version takes precedence over release tag
        assertEquals("1.2.0", AppUpdater.extractVersionFromAssetName("SideDeck_Hub_V1.2.0.apk"))
        assertEquals("2.0.1", AppUpdater.extractVersionFromAssetName("SideDeck_Hub_arm64-v8a_V2.0.1.apk"))
        assertNull(AppUpdater.extractVersionFromAssetName("SideDeck_Hub_win64.exe"))

        val tagNewerThanApk = """
            {
              "tag_name": "v1.3.0",
              "assets": [
                {
                  "name": "SideDeck_Hub_V1.3.0.exe",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.3.0/SideDeck_Hub_V1.3.0.exe"
                },
                {
                  "name": "SideDeck_Hub_V1.1.0.apk",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.3.0/SideDeck_Hub_V1.1.0.apk"
                }
              ]
            }
        """.trimIndent()
        val parsedMismatch = AppUpdater.parseLatestReleaseJson(tagNewerThanApk)
        assertEquals("1.1.0", parsedMismatch.version)
        assertEquals("SideDeck_Hub_V1.1.0.apk", parsedMismatch.apkName)
        assertFalse(VersionComparator.isNewer(parsedMismatch.version, "1.1.0"))

        // Releases list skips PC-only, missing-sha256, draft, and prerelease entries and picks the highest published APK
        val releasesListJson = """
            [
              {
                "tag_name": "v2.0.0",
                "draft": true,
                "assets": [
                  {"name": "SideDeck_Hub_V2.0.0.apk", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v2.0.0/SideDeck_Hub_V2.0.0.apk"},
                  {"name": "SideDeck_Hub_V2.0.0.apk.sha256", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v2.0.0/SideDeck_Hub_V2.0.0.apk.sha256"}
                ]
              },
              {
                "tag_name": "v1.5.0",
                "assets": [
                  {"name": "SideDeck_Hub_V1.5.0.apk", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.5.0/SideDeck_Hub_V1.5.0.apk"}
                ]
              },
              {
                "tag_name": "v1.4.0",
                "assets": [
                  {"name": "SideDeck_Hub_V1.4.0.exe", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.4.0/SideDeck_Hub_V1.4.0.exe"},
                  {"name": "SideDeck_Hub_V1.4.0.exe.sha256", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.4.0/SideDeck_Hub_V1.4.0.exe.sha256"}
                ]
              },
              {
                "tag_name": "v1.2.0",
                "assets": [
                  {"name": "SideDeck_Hub_V1.2.0.apk", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk"},
                  {"name": "SideDeck_Hub_V1.2.0.apk.sha256", "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/v1.2.0/SideDeck_Hub_V1.2.0.apk.sha256"}
                ]
              }
            ]
        """.trimIndent()
        val picked = AppUpdater.parseReleasesJson(releasesListJson)
        assertNotNull(picked)
        assertEquals("1.2.0", picked!!.version)
        assertEquals("SideDeck_Hub_V1.2.0.apk", picked.apkName)
        assertNotNull(picked.shaUrl)

        // computeFileSha256 computes uppercase 64-char hex digest for APK cache reuse
        val tmp = File.createTempFile("sidedeck-sha-test", ".bin")
        try {
            tmp.writeText("abc")
            assertEquals(
                "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD",
                AppUpdater.computeFileSha256(tmp)
            )
        } finally {
            tmp.delete()
        }

        // Update strings exist for all supported languages and hold prompt updated to 1s
        for (l in listOf(null, "en", "pt", "es", "fr", "de", "it")) {
            val st = com.example.i18n.StringsCatalog.forLang(l)
            assertTrue(st.updTitle.isNotBlank() && st.updInstall.isNotBlank() && st.updCheckNow.isNotBlank())
            assertTrue(st.fullscreenHint.contains("1s"))
        }
    }

    @Test
    fun appUpdater_parsesCombinedPcAppTags() {
        assertEquals("1.1.1", AppUpdater.extractComponentVersionFromTag("pc-1.1.1-app-1.1.0", "pc"))
        assertEquals("1.1.0", AppUpdater.extractComponentVersionFromTag("pc-1.1.1-app-1.1.0", "app"))
        assertEquals("1.1.1", AppUpdater.extractComponentVersionFromTag("pc-v1.1.1_app-v1.2.0", "pc"))
        assertEquals("1.2.0", AppUpdater.extractComponentVersionFromTag("pc-v1.1.1_app-v1.2.0", "app"))
        assertEquals("1.3.0", AppUpdater.extractComponentVersionFromTag("app-1.3.0-pc-1.1.1", "app"))
        assertNull(AppUpdater.extractComponentVersionFromTag("pc-1.5.0", "app"))
        assertNull(AppUpdater.extractComponentVersionFromTag("v1.2.0", "app"))

        assertEquals("1.1.0", AppUpdater.resolveTagVersionForApp("pc-1.1.1-app-1.1.0"))
        assertEquals("1.2.0", AppUpdater.resolveTagVersionForApp("pc-v1.1.1_app-v1.2.0"))
        assertEquals("1.3.0", AppUpdater.resolveTagVersionForApp("app-1.3.0-pc-1.1.1"))
        assertEquals("", AppUpdater.resolveTagVersionForApp("pc-1.5.0"))
        assertEquals("1.2.0", AppUpdater.resolveTagVersionForApp("v1.2.0"))

        val versionedCombined = """
            {
              "tag_name": "pc-1.1.1-app-1.1.0",
              "assets": [
                {
                  "name": "SideDeck_Hub_V1.1.1.exe",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.1.1-app-1.1.0/SideDeck_Hub_V1.1.1.exe"
                },
                {
                  "name": "SideDeck_Hub_V1.1.0.apk",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.1.1-app-1.1.0/SideDeck_Hub_V1.1.0.apk"
                }
              ]
            }
        """.trimIndent()
        val parsedVersioned = AppUpdater.parseLatestReleaseJson(versionedCombined)
        assertEquals("1.1.0", parsedVersioned.version)
        assertEquals("SideDeck_Hub_V1.1.0.apk", parsedVersioned.apkName)

        val unversionedCombined = """
            {
              "tag_name": "pc-1.1.1-app-1.2.0",
              "assets": [
                {
                  "name": "SideDeck_Hub.exe",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.1.1-app-1.2.0/SideDeck_Hub.exe"
                },
                {
                  "name": "SideDeck_Hub.apk",
                  "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.1.1-app-1.2.0/SideDeck_Hub.apk"
                }
              ]
            }
        """.trimIndent()
        val parsedUnversioned = AppUpdater.parseLatestReleaseJson(unversionedCombined)
        assertEquals("1.2.0", parsedUnversioned.version)
        assertEquals("SideDeck_Hub.apk", parsedUnversioned.apkName)

        val pcOnlyUnversioned = """
            [
              {
                "tag_name": "pc-1.5.0",
                "assets": [
                  {
                    "name": "SideDeck_Hub.apk",
                    "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.5.0/SideDeck_Hub.apk"
                  },
                  {
                    "name": "SideDeck_Hub.apk.sha256",
                    "browser_download_url": "https://github.com/sergio-isidoro/SideDeck-Hub/releases/download/pc-1.5.0/SideDeck_Hub.apk.sha256"
                  }
                ]
              }
            ]
        """.trimIndent()
        assertNull(AppUpdater.parseReleasesJson(pcOnlyUnversioned))
    }

    @Test
    fun protocolHello_checksVersionCompatibility() {
        val helloOut = json.parseToJsonElement(
            ProtocolCodec.encodeHello(
                appVersion = "1.1.0",
                deviceName = "Pixel",
                deviceId = "dev-1",
                lang = "en"
            )
        ).jsonObject
        assertEquals(ProtocolCodec.MIN_PC_VERSION, helloOut["min_pc_version"]!!.jsonPrimitive.content)

        val parsed = ProtocolCodec.parseIncoming(
            """{"type":"hello","proto":2,"agent":"1.1.1","min_app_version":"1.2.0","host":"PC"}"""
        ) as IncomingMessage.Hello
        assertEquals("1.2.0", parsed.info.minAppVersion)

        val warnApp = ProtocolCodec.checkCompatibility(parsed.info, appVersion = "1.1.0", minPcVersion = "1.0.0")
        assertEquals(CompatibilityWarning.UpdateApp("1.2.0"), warnApp)

        val oldPc = PcHelloInfo(agent = "0.9.0", minAppVersion = "1.0.0")
        val warnPc = ProtocolCodec.checkCompatibility(oldPc, appVersion = "1.1.0", minPcVersion = "1.0.0")
        assertEquals(CompatibilityWarning.UpdatePc("1.0.0", "0.9.0"), warnPc)

        val ok = PcHelloInfo(agent = "1.1.1", minAppVersion = "1.0.0")
        assertNull(ProtocolCodec.checkCompatibility(ok, appVersion = "1.1.0", minPcVersion = "1.0.0"))

        for (l in listOf(null, "en", "pt", "es", "fr", "de", "it")) {
            val st = com.example.i18n.StringsCatalog.forLang(l)
            assertTrue(st.compatUpdateApp.contains("{v}"))
            assertTrue(st.compatUpdatePc.contains("{v}") && st.compatUpdatePc.contains("{cur}"))
        }
    }

    @Test
    fun extraPackWidgets_modelsCodecAndStrings() {
        val newTypes = listOf(
            WidgetType.MIXER, WidgetType.FPS, WidgetType.OBS, WidgetType.BATTERIES,
            WidgetType.PRIVACY, WidgetType.HA, WidgetType.DEV, WidgetType.NOTES,
            WidgetType.WORLDCLOCK, WidgetType.FEED, WidgetType.TICKER, WidgetType.POWER
        )
        for (wt in newTypes) {
            assertEquals(wt, WidgetType.fromWire(wt.wireName))
        }

        val mode = DashboardMode(
            id = "m_extra",
            name = "Extra",
            widgets = listOf(
                WidgetConfig(id = "w_mx", type = WidgetType.MIXER, cols = 2, rows = 2, cfg = mapOf("maxApps" to "5", "showMaster" to "1")),
                WidgetConfig(id = "w_pw", type = WidgetType.POWER, cols = 2, rows = 1, cfg = mapOf("buttons" to "lock,sleep", "confirmAll" to "1"))
            )
        )
        val roundTrip = ModeJsonCodec.decodeModes(ModeJsonCodec.encodeModes(listOf(mode)))
        assertEquals(2, roundTrip.first().widgets.size)
        assertEquals("5", roundTrip.first().widgets[0].cfg["maxApps"])
        assertEquals("lock,sleep", roundTrip.first().widgets[1].cfg["buttons"])

        val mixer = ProtocolCodec.parseMixerInfo(
            json.parseToJsonElement("""{"master":{"vol":70,"muted":false},"sessions":[{"name":"Spotify","vol":80,"muted":true}]}""").jsonObject
        )
        assertEquals(70, mixer.masterVol)
        assertEquals("Spotify", mixer.sessions.first().name)
        assertTrue(mixer.sessions.first().muted)

        val obs = ProtocolCodec.parseObsInfo(
            json.parseToJsonElement("""{"connected":true,"recording":true,"recTime":"00:02:10","scene":"Gaming","scenes":["Gaming"],"inputs":[{"name":"Mic","muted":false}]}""").jsonObject
        )
        assertTrue(obs.recording)
        assertEquals("Gaming", obs.scene)
        assertEquals(1, obs.inputs.size)

        val ha = ProtocolCodec.parseHaInfo(
            json.parseToJsonElement("""{"entities":[{"id":"light.desk","name":"Desk","state":"on","on":true,"brightness":75}]}""").jsonObject
        )
        assertEquals(75, ha.entities.first().brightness)

        val dev = ProtocolCodec.parseDevInfo(
            json.parseToJsonElement("""{"repos":[{"name":"SideDeck","branch":"main","dirty":1}],"ports":[{"port":3000,"label":"Web","up":true}],"docker":[{"name":"redis","state":"running"}]}""").jsonObject
        )
        assertEquals("main", dev.repos.first().branch)
        assertTrue(dev.ports.first().up)
        assertEquals("redis", dev.docker.first().name)

        val notes = ProtocolCodec.parseNotesInfo(
            json.parseToJsonElement("""{"file":"notes.md","text":"hello","updated":123}""").jsonObject
        )
        assertEquals("hello", notes.text)

        val feed = ProtocolCodec.parseFeedInfo(
            json.parseToJsonElement("""{"items":[{"title":"News","link":"https://example.com","source":"Ex"}]}""").jsonObject
        )
        assertEquals("News", feed.items.first().title)

        val ticker = ProtocolCodec.parseTickerInfo(
            json.parseToJsonElement("""{"items":[{"symbol":"BTC","label":"BTC/USD","price":94000,"change":2.5,"currency":"USD"}]}""").jsonObject
        )
        assertEquals(94000.0, ticker.items.first().price, 0.01)

        for (l in listOf(null, "en", "pt", "es", "fr", "de", "it")) {
            val st = com.example.i18n.StringsCatalog.forLang(l)
            assertTrue(
                st.wtMixer.isNotBlank() && st.wtFps.isNotBlank() && st.wtObs.isNotBlank() &&
                    st.wtBatteries.isNotBlank() && st.wtPrivacy.isNotBlank() && st.wtHa.isNotBlank() &&
                    st.wtDev.isNotBlank() && st.wtNotes.isNotBlank() && st.wtWorldClock.isNotBlank() &&
                    st.wtFeed.isNotBlank() && st.wtTicker.isNotBlank() && st.wtPower.isNotBlank()
            )
        }
    }

    @Test
    fun resolveHardwareSensors_supportsAmdRyzenAndRadeonOnManyThreadCpu() {
        val catalog = mutableListOf(
            SensorCatalogItem(id = "cpu.load", name = "CPU Total", unit = "%", cat = "CPU", group = "CPU")
        )
        for (i in 0 until 24) {
            catalog += SensorCatalogItem(id = "cpu.core$i.load", name = "Thread #$i", unit = "%", cat = "CPU", group = "CPU (threads)")
        }
        catalog += SensorCatalogItem(id = "ram.load", name = "RAM", unit = "%", cat = "RAM", group = "RAM")
        catalog += SensorCatalogItem(id = "amdcpu0.temperature.1", name = "CCD1 (Tdie)", unit = "°C", cat = "CPU", group = "AMD Ryzen 9 7900X")
        catalog += SensorCatalogItem(id = "amdcpu0.temperature.2", name = "Core (Tctl/Tdie)", unit = "°C", cat = "CPU", group = "AMD Ryzen 9 7900X")
        catalog += SensorCatalogItem(id = "gpuamd0.load.0", name = "D3D 3D", unit = "%", cat = "GPU", group = "AMD Radeon(TM) Graphics")
        catalog += SensorCatalogItem(id = "gpuamd1.load.0", name = "GPU Fan", unit = "%", cat = "GPU", group = "AMD Radeon RX 7800 XT")
        catalog += SensorCatalogItem(id = "gpuamd1.load.1", name = "GPU Core", unit = "%", cat = "GPU", group = "AMD Radeon RX 7800 XT")
        catalog += SensorCatalogItem(id = "gpuamd1.temperature.0", name = "GPU Hot Spot", unit = "°C", cat = "GPU", group = "AMD Radeon RX 7800 XT")
        catalog += SensorCatalogItem(id = "gpuamd1.temperature.1", name = "GPU Core", unit = "°C", cat = "GPU", group = "AMD Radeon RX 7800 XT")
        catalog += SensorCatalogItem(id = "gpuamd1.smalldata.0", name = "GPU Memory Used", unit = "MB", cat = "GPU", group = "AMD Radeon RX 7800 XT")

        val hw = DefaultModes.resolveHardwareSensors(catalog)
        assertEquals("cpu.load", hw.cpuLoad)
        assertEquals("amdcpu0.temperature.2", hw.cpuTemp)
        assertEquals("gpuamd1.load.1", hw.gpuLoad)
        assertEquals("gpuamd1.temperature.1", hw.gpuTemp)
        assertEquals("ram.load", hw.ramLoad)
    }

    private class FakeX509Certificate(private val raw: ByteArray) : X509Certificate() {
        private val pubKey: PublicKey = KeyPairGenerator.getInstance("RSA").apply { initialize(512) }.genKeyPair().public
        override fun getEncoded(): ByteArray = raw.clone()
        override fun verify(key: PublicKey?) {}
        override fun verify(key: PublicKey?, sigProvider: String?) {}
        override fun toString(): String = "FakeX509"
        override fun getPublicKey(): PublicKey = pubKey
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getExtensionValue(oid: String?): ByteArray? = null
        override fun checkValidity() {}
        override fun checkValidity(date: Date?) {}
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): BigInteger = BigInteger.ONE
        override fun getIssuerDN(): Principal = X500Principal("CN=TestCA")
        override fun getSubjectDN(): Principal = X500Principal("CN=TestCA")
        override fun getNotBefore(): Date = Date(0)
        override fun getNotAfter(): Date = Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = raw
        override fun getSignature(): ByteArray = ByteArray(16)
        override fun getSigAlgName(): String = "SHA256withRSA"
        override fun getSigAlgOID(): String = "1.2.840.113549.1.1.11"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = 1
    }
}
