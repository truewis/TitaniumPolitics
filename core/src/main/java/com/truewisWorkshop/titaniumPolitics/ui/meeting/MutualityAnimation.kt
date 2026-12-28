package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val MUTUALITY_LINE_DURATION = 0.5f
internal const val MUTUALITY_REACTION_DURATION = 0.5f

internal fun mutualityNumber(delta: Float): String = abs(delta.toDouble()).roundToInt().toString()

internal fun mutualityCenter(owner: Group, actor: Actor, x: Float, y: Float): Vector2 =
    owner.stageToLocalCoordinates(actor.localToStageCoordinates(Vector2(x, y)))

internal fun mutualityLinePoints(start: Vector2, end: Vector2, positive: Boolean, progress: Float): List<Vector2> {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val distance = sqrt(dx * dx + dy * dy)
    if (distance == 0f || progress <= 0f) return emptyList()
    val amplitude = minOf(30f, distance * 0.1f)
    val segments = if (positive) 60 else 5
    val limit = progress.coerceIn(0f, 1f)
    fun point(t: Float): Vector2 {
        val offset = if (positive) {
            (cos(6.0 * PI * t - PI / 2.0) * amplitude).toFloat()
        } else {
            val scaled = t * 5f
            val index = scaled.toInt().coerceAtMost(4)
            val values = floatArrayOf(0f, 1f, -1f, 1f, -1f, 0f)
            (values[index] + (values[index + 1] - values[index]) * (scaled - index)) * amplitude
        }
        return Vector2(start.x + dx * t - dy / distance * offset, start.y + dy * t + dx / distance * offset)
    }

    val points = arrayListOf(point(0f))
    for (i in 1..segments) {
        val t = minOf(i.toFloat() / segments, limit)
        points.add(point(t))
        if (t >= limit) break
    }
    return points
}

internal fun mutualityKnockback(time: Float): Float {
    val t = time.coerceIn(0f, MUTUALITY_REACTION_DURATION)
    return if (t < 0.1f) 24f * t / 0.1f else 24f * (1f - (t - 0.1f) / 0.4f)
}
