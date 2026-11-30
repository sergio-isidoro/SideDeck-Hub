package com.example.layout

import com.example.model.OrientationGridConfig
import com.example.model.ScreenAltMetricsPayload
import com.example.model.ScreenGridPayload
import com.example.model.ScreenMetricsPayload
import com.example.model.WidgetConfig
import com.example.util.clampTo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PlacedWidget(
    val widget: WidgetConfig,
    val index: Int,
    val col: Int,
    val row: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val page: Int = 0
)

data class PackedGrid(
    val placements: List<PlacedWidget>,
    val totalRows: Int
)

data class PackedPage(
    val pageIndex: Int,
    val placements: List<PlacedWidget>
)

data class FitResult(
    val rowsPerScreen: Int,
    val rowHeightDp: Double,
    val crossings: Int
)

object GridPacker {

    const val DEFAULT_GAP_DP = 14

    /**
     * Computes auto columns from available width in dp:
     * 2 on phones, 3-4 on small tablets, up to 8 on large screens in landscape.
     */
    fun computeColumns(widthDp: Float, fixedColumns: Int): Int {
        if (fixedColumns in 1..10) return fixedColumns
        return when {
            widthDp < 540f -> 2
            widthDp < 720f -> 3
            widthDp < 920f -> 4
            widthDp < 1140f -> 5
            widthDp < 1360f -> 6
            widthDp < 1580f -> 7
            else -> 8
        }
    }

    /**
     * Usual row height `base` in dp:
     * ~128 dp on phones portrait, ~112 dp in phone landscape, ~150 dp on tablets.
     */
    fun computeBaseRowHeight(
        widthDp: Float,
        heightDp: Float,
        isLandscape: Boolean = widthDp > heightDp
    ): Int {
        val shortest = min(widthDp, heightDp)
        return when {
            shortest >= 600f -> 150
            isLandscape -> 112
            else -> 128
        }
    }

    /**
     * Exact widget placement algorithm from PROTOCOL.md section 13 ("Where each widget goes",
     * mirroring `layoutGrid` in `webclient/app.js`):
     *
     * 1. Widgets with an explicit `pos` for the active rotation (`pos.portrait` or `pos.landscape`)
     *    are placed first in list order: `x` is clamped left to `min(x, cols - w)`; in paged mode
     *    ([pageRows] != null), a widget that would cross into the next page moves to the top of
     *    that next page. If any of its cells are already taken by an earlier placed widget, it is
     *    treated as having no place (deferred to step 2).
     * 2. Remaining widgets are placed in list order in the first free slot from the top-left
     *    (left to right, top to bottom), starting at the row directly below the lowest placed
     *    widget from step 1 (row 0 when none was placed). In paged mode, no widget crosses into
     *    the next page.
     * 3. Empty cells and empty rows are preserved as gaps (`totalRows` covers up to the bottom
     *    of the lowest widget).
     */
    fun layoutGrid(
        widgets: List<WidgetConfig>,
        columns: Int,
        maxRowSpan: Int = 10,
        isLandscape: Boolean = false,
        pageRows: Int? = null
    ): PackedGrid {
        val cols = max(1, columns)
        val effectivePageRows = pageRows?.let { max(1, it) }
        val capRows = if (effectivePageRows != null) {
            min(max(1, maxRowSpan), effectivePageRows)
        } else {
            max(1, maxRowSpan)
        }

        val grid = mutableListOf<BooleanArray>()
        val placements = mutableListOf<PlacedWidget>()
        val unplaced = mutableListOf<Pair<Int, WidgetConfig>>()

        fun isFree(r: Int, c: Int, w: Int, h: Int): Boolean {
            for (dr in 0 until h) {
                val rowIdx = r + dr
                if (rowIdx >= grid.size) continue
                val rowArr = grid[rowIdx]
                for (dc in 0 until w) {
                    if (rowArr[c + dc]) return false
                }
            }
            return true
        }

        fun occupy(r: Int, c: Int, w: Int, h: Int) {
            while (grid.size < r + h) {
                grid.add(BooleanArray(cols))
            }
            for (dr in 0 until h) {
                val rowArr = grid[r + dr]
                for (dc in 0 until w) {
                    rowArr[c + dc] = true
                }
            }
        }

        // Step 1: place widgets with explicit `pos` for this rotation first, in list order
        widgets.forEachIndexed { idx, widget ->
            val explicitPos = widget.pos?.forOrientation(isLandscape)
            if (explicitPos == null) {
                unplaced.add(idx to widget)
                return@forEachIndexed
            }
            val w = widget.cols.clampTo(1, cols)
            val h = widget.rows.clampTo(1, capRows)
            val x = explicitPos.x.coerceAtLeast(0).coerceAtMost((cols - w).coerceAtLeast(0))
            var y = explicitPos.y.coerceAtLeast(0)
            if (effectivePageRows != null && h <= effectivePageRows) {
                val rowInPage = y % effectivePageRows
                if (rowInPage + h > effectivePageRows) {
                    y = ((y / effectivePageRows) + 1) * effectivePageRows
                }
            }
            if (isFree(y, x, w, h)) {
                occupy(y, x, w, h)
                val pageIdx = if (effectivePageRows != null) y / effectivePageRows else 0
                placements.add(PlacedWidget(widget, idx, x, y, w, h, page = pageIdx))
            } else {
                // Cells already occupied by an earlier placed widget -> treat as unplaced
                unplaced.add(idx to widget)
            }
        }

        // Step 2: place remaining widgets starting under the lowest placed widget (row 0 if none)
        val autoStartRow = placements.maxOfOrNull { it.row + it.rowSpan } ?: 0
        for ((idx, widget) in unplaced) {
            val w = widget.cols.clampTo(1, cols)
            val h = widget.rows.clampTo(1, capRows)
            var placed = false
            var r = autoStartRow
            while (!placed) {
                if (effectivePageRows != null && h <= effectivePageRows) {
                    val rowInPage = r % effectivePageRows
                    if (rowInPage + h > effectivePageRows) {
                        r = ((r / effectivePageRows) + 1) * effectivePageRows
                    }
                }
                for (c in 0..(cols - w)) {
                    if (isFree(r, c, w, h)) {
                        occupy(r, c, w, h)
                        val pageIdx = if (effectivePageRows != null) r / effectivePageRows else 0
                        placements.add(PlacedWidget(widget, idx, c, r, w, h, page = pageIdx))
                        placed = true
                        break
                    }
                }
                if (!placed) r++
            }
        }

        val totalRows = placements.maxOfOrNull { it.row + it.rowSpan } ?: 0
        return PackedGrid(placements = placements, totalRows = totalRows)
    }

    /**
     * Continuous grid layout honoring per-rotation `pos` (falling back to CSS
     * `grid-auto-flow: dense` packing when no widget has `pos` for this rotation).
     * Widget spans are capped to [columns] and [maxRowSpan].
     */
    fun packDense(
        widgets: List<WidgetConfig>,
        columns: Int,
        maxRowSpan: Int = 10,
        isLandscape: Boolean = false
    ): PackedGrid = layoutGrid(
        widgets = widgets,
        columns = columns,
        maxRowSpan = maxRowSpan,
        isLandscape = isLandscape,
        pageRows = null
    )

    /**
     * Exact "Fit to the screen" algorithm from PROTOCOL.md section 13.
     *
     * @param visibleHeightDp visible height under the top bar (already minus bottom gap if caller passed h,
     *                        or pass raw visible area height and set [subtractTrailingGap] = true).
     */
    fun computeFit(
        widgets: List<WidgetConfig>,
        columns: Int,
        visibleHeightDp: Double,
        baseRowDp: Int,
        gapDp: Int = DEFAULT_GAP_DP,
        subtractTrailingGap: Boolean = true,
        isLandscape: Boolean = false
    ): FitResult {
        val h = max(56.0, if (subtractTrailingGap) visibleHeightDp - gapDp else visibleHeightDp)
        val base = baseRowDp.toDouble()
        val gap = gapDp.toDouble()
        val n0 = max(1, ((h + gap) / (base + gap)).roundToInt())

        val minAllowed = max(56.0, base * 0.72)
        val maxAllowed = base * 1.45

        var bestN = n0
        var bestRow = max(56.0, (h - (n0 - 1) * gap) / n0)
        var bestCrossings = Int.MAX_VALUE
        var bestScore = Double.POSITIVE_INFINITY

        val low = max(1, n0 - 2)
        val high = n0 + 2

        for (n in low..high) {
            val rowH = (h - (n - 1) * gap) / n
            if (n != n0 && (rowH < minAllowed || rowH > maxAllowed)) {
                continue
            }
            val packed = layoutGrid(
                widgets = widgets,
                columns = columns,
                maxRowSpan = min(10, n),
                isLandscape = isLandscape,
                pageRows = null
            )
            var crossings = 0
            for (p in packed.placements) {
                val startPage = p.row / n
                val endPage = (p.row + p.rowSpan - 1) / n
                if (endPage > startPage) {
                    crossings++
                }
            }
            val score = crossings * 1000.0 + (abs(rowH - base) / base) * 100.0
            if (score < bestScore) {
                bestScore = score
                bestN = n
                bestRow = rowH
                bestCrossings = crossings
            }
        }

        return FitResult(
            rowsPerScreen = bestN,
            rowHeightDp = bestRow,
            crossings = if (bestCrossings == Int.MAX_VALUE) 0 else bestCrossings
        )
    }

    /**
     * Packs widgets into discrete pages of [rowsPerPage] x [columns] using PROTOCOL.md section 13
     * ("Where each widget goes" with paged rules), never splitting a widget across pages and
     * preserving empty cells, rows, and intermediate pages as gaps.
     */
    fun packPages(
        widgets: List<WidgetConfig>,
        columns: Int,
        rowsPerPage: Int,
        isLandscape: Boolean = false
    ): List<PackedPage> {
        val rows = max(1, rowsPerPage)
        val laidOut = layoutGrid(
            widgets = widgets,
            columns = columns,
            maxRowSpan = min(10, rows),
            isLandscape = isLandscape,
            pageRows = rows
        )
        if (laidOut.placements.isEmpty()) {
            return listOf(PackedPage(0, emptyList()))
        }
        val maxPage = laidOut.placements.maxOf { it.page }
        val byPage = Array(maxPage + 1) { mutableListOf<PlacedWidget>() }
        for (p in laidOut.placements) {
            val localRow = p.row % rows
            byPage[p.page].add(p.copy(row = localRow))
        }
        return byPage.mapIndexed { idx, list -> PackedPage(idx, list) }
    }

    /**
     * Computes rows per screen and row height according to PROTOCOL.md section 13:
     * - When [fixedRows] is in 1..10: rows share `h = visibleHeightDp - gap` with
     *   `rowHeight = max(24.0, (h - (n - 1) * gap) / n)`.
     * - Otherwise when [fitToScreen] is true: runs [computeFit].
     * - Otherwise: uses [baseRowDp].
     */
    fun computeRowLayout(
        widgets: List<WidgetConfig>,
        columns: Int,
        visibleHeightDp: Double,
        baseRowDp: Int,
        fitToScreen: Boolean,
        fixedRows: Int = 0,
        gapDp: Int = DEFAULT_GAP_DP,
        isLandscape: Boolean = false
    ): FitResult {
        if (fixedRows in 1..10) {
            val h = max(24.0, visibleHeightDp - gapDp)
            val rowH = max(24.0, (h - (fixedRows - 1) * gapDp.toDouble()) / fixedRows)
            return FitResult(rowsPerScreen = fixedRows, rowHeightDp = rowH, crossings = 0)
        }
        return if (fitToScreen) {
            computeFit(
                widgets = widgets,
                columns = columns,
                visibleHeightDp = visibleHeightDp,
                baseRowDp = baseRowDp,
                gapDp = gapDp,
                isLandscape = isLandscape
            )
        } else {
            val n = max(1, (visibleHeightDp / (baseRowDp + gapDp)).toInt())
            FitResult(rowsPerScreen = n, rowHeightDp = baseRowDp.toDouble(), crossings = 0)
        }
    }

    /**
     * Builds the `screen` payload (including `alt` for the opposite rotation) for PROTOCOL.md section 13.
     */
    fun buildScreenPayload(
        widgets: List<WidgetConfig>,
        gridWidthDp: Float,
        gridHeightDp: Float,
        fixedColumns: Int,
        fitToScreen: Boolean,
        dpr: Float,
        scrollModeWire: String,
        scrollDirWire: String,
        fixedRows: Int = 0,
        altFixedColumns: Int = fixedColumns,
        altFixedRows: Int = fixedRows,
        isLandscape: Boolean = gridWidthDp > gridHeightDp,
        barHeightDp: Float = 0f,
        zoom: Int = 100,
        interval: Int = 1000,
        theme: String = "dark"
    ): ScreenMetricsPayload {
        val gap = DEFAULT_GAP_DP
        val safeBar = barHeightDp.coerceAtLeast(0f)
        val barInt = safeBar.roundToInt()
        val isFixedRows = fixedRows in 1..10
        val effectiveFit = fitToScreen || isFixedRows
        val cols = computeColumns(gridWidthDp, fixedColumns)
        val base = computeBaseRowHeight(gridWidthDp, gridHeightDp, isLandscape = isLandscape)
        val fit = computeRowLayout(
            widgets = widgets,
            columns = cols,
            visibleHeightDp = gridHeightDp.toDouble(),
            baseRowDp = base,
            fitToScreen = fitToScreen,
            fixedRows = fixedRows,
            gapDp = gap,
            isLandscape = isLandscape
        )
        val orientation = if (isLandscape) "landscape" else "portrait"

        // Compute `alt` for the other rotation using that orientation's own column & row settings
        val fullW = gridWidthDp
        val fullH = gridHeightDp + safeBar
        val altW = max(200f, fullH)
        val altH = max(160f, fullW - safeBar)
        val altIsLandscape = !isLandscape
        val altIsFixedRows = altFixedRows in 1..10
        val altEffectiveFit = fitToScreen || altIsFixedRows
        val altCols = computeColumns(altW, altFixedColumns)
        val altBase = computeBaseRowHeight(altW, altH, isLandscape = altIsLandscape)
        val altFit = computeRowLayout(
            widgets = widgets,
            columns = altCols,
            visibleHeightDp = altH.toDouble(),
            baseRowDp = altBase,
            fitToScreen = fitToScreen,
            fixedRows = altFixedRows,
            gapDp = gap,
            isLandscape = altIsLandscape
        )
        val altOrientation = if (altIsLandscape) "landscape" else "portrait"

        val portraitCols = (if (isLandscape) altFixedColumns else fixedColumns).coerceIn(0, 10)
        val portraitRows = (if (isLandscape) altFixedRows else fixedRows).coerceIn(0, 10)
        val landscapeCols = (if (isLandscape) fixedColumns else altFixedColumns).coerceIn(0, 10)
        val landscapeRows = (if (isLandscape) fixedRows else altFixedRows).coerceIn(0, 10)

        return ScreenMetricsPayload(
            w = gridWidthDp.roundToInt(),
            h = gridHeightDp.roundToInt(),
            bar = barInt,
            cols = cols,
            row = (fit.rowHeightDp * 10.0).roundToInt() / 10.0,
            gap = gap,
            fit = effectiveFit,
            base = base,
            rows = fit.rowsPerScreen,
            fixed = isFixedRows,
            dpr = (dpr * 100.0).roundToInt() / 100.0,
            orientation = orientation,
            scroll = scrollModeWire,
            dir = scrollDirWire,
            grid = ScreenGridPayload(
                portrait = OrientationGridConfig(cols = portraitCols, rows = portraitRows),
                landscape = OrientationGridConfig(cols = landscapeCols, rows = landscapeRows)
            ),
            zoom = zoom.coerceIn(80, 150),
            interval = interval.coerceIn(250, 5000),
            theme = if (theme.equals("light", ignoreCase = true)) "light" else "dark",
            alt = ScreenAltMetricsPayload(
                w = altW.roundToInt(),
                h = altH.roundToInt(),
                bar = barInt,
                cols = altCols,
                row = (altFit.rowHeightDp * 10.0).roundToInt() / 10.0,
                gap = gap,
                fit = altEffectiveFit,
                base = altBase,
                rows = altFit.rowsPerScreen,
                fixed = altIsFixedRows,
                orientation = altOrientation
            )
        )
    }
}
