package com.titaniumPolitics.game.ui.meeting

import kotlin.math.abs

/** Places information on a stable grid, prioritizing free space nearest its agenda. */
internal object MeetingInfoLayout {
    data class Point(val x: Float, val y: Float)
    data class Box(val x: Float, val y: Float, val width: Float, val height: Float)

    fun place(
        agenda: Point,
        bounds: Box,
        obstacles: List<Box>,
        width: Float,
        height: Float
    ): Point {
        val gap = 12f
        val stepX = width + gap
        val stepY = height + gap
        val columns = ((bounds.width - width) / stepX).toInt().coerceAtLeast(0)
        val rows = ((bounds.height - height) / stepY).toInt().coerceAtLeast(0)
        val candidates = (0..columns).flatMap { column ->
            (0..rows).map { row ->
                Point(bounds.x + width / 2 + column * stepX, bounds.y + height / 2 + row * stepY)
            }
        }
        fun overlap(point: Point): Float {
            val left = point.x - width / 2
            val bottom = point.y - height / 2
            return obstacles.sumOf { box ->
                val x = (minOf(left + width + gap, box.x + box.width) - maxOf(left - gap, box.x)).coerceAtLeast(0f)
                val y = (minOf(bottom + height + gap, box.y + box.height) - maxOf(bottom - gap, box.y)).coerceAtLeast(0f)
                (x * y).toDouble()
            }.toFloat()
        }
        return candidates.minWithOrNull(compareBy<Point>(
            { overlap(it) },
            { abs(it.x - agenda.x) + abs(it.y - agenda.y) },
            { it.y },
            { it.x }
        )) ?: Point(bounds.x + width / 2, bounds.y + height / 2)
    }
}
