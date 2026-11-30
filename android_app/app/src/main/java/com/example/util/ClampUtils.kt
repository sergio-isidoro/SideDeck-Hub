package com.example.util

import androidx.compose.ui.unit.Dp

/**
 * Safe range clamps that never throw [IllegalArgumentException] when [hi] < [lo]
 * (e.g. on very small or narrow cards in dense 6–10 column/row grids).
 */
fun Float.clampTo(lo: Float, hi: Float): Float = when {
    hi <= lo -> hi
    this < lo -> lo
    this > hi -> hi
    else -> this
}

fun Double.clampTo(lo: Double, hi: Double): Double = when {
    hi <= lo -> hi
    this < lo -> lo
    this > hi -> hi
    else -> this
}

fun Int.clampTo(lo: Int, hi: Int): Int = when {
    hi <= lo -> hi
    this < lo -> lo
    this > hi -> hi
    else -> this
}

fun Dp.clampTo(lo: Dp, hi: Dp): Dp = when {
    hi <= lo -> hi
    this < lo -> lo
    this > hi -> hi
    else -> this
}
