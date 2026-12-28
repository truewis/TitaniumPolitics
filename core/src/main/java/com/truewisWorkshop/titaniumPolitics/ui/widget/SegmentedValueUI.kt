package com.titaniumPolitics.game.ui.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import ktx.scene2d.Scene2DSkin.defaultSkin
import kotlin.math.abs

internal fun segmentedValueText(value: Int, threshold: Int): String? {
    if (maxOf(abs(value.toLong()), abs(threshold.toLong())) <= 6) return null
    return if (threshold == 0) abs(value.toLong()).toString()
    else "${abs(value.toLong())}/${abs(threshold.toLong())}"
}

internal fun segmentedValueFilled(value: Int, index: Int, count: Int, reverse: Boolean): Boolean =
    if (reverse) index >= count - abs(value) else index < abs(value)

internal fun segmentedBarWidth(count: Int, unitWidth: Float): Float =
    4f * unitWidth * 1.25f / count

internal fun segmentedBarHeight(height: Float): Float = height * 1.25f
internal fun segmentedTextHeight(height: Float): Float = segmentedBarHeight(height) * 1.1f

private class CenteredSegment : Stack() {
    init {
        setTransform(true)
        touchable = Touchable.disabled
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        setOrigin(Align.center)
        super.draw(batch, parentAlpha)
    }
}

class SegmentedValueUI(
    value: Int,
    threshold: Int = 0,
    unitWidth: Float = 12f,
    height: Float = 8f,
    reverse: Boolean = false,
    fillColor: Color? = null
) : Table() {
    private val filledSegments = hashMapOf<Int, Actor>()

    init {
        setRound(false)
        val text = segmentedValueText(value, threshold)
        val magnitude = abs(value.toLong())
        val negative = if (value != 0) value < 0 else threshold < 0
        val intensity = 0.75f + 0.25f * (magnitude.coerceAtMost(8).toFloat() / 8f)
        val fill = fillColor ?: if (negative) Color(intensity, 0.2f, 0.2f, 1f)
            else Color(0.2f, 0.5f, intensity, 1f)
        val barHeight = segmentedBarHeight(height)
        if (text != null) {
            val barWidth = segmentedBarWidth(1, unitWidth)
            val textHeight = segmentedTextHeight(height)
            val label = Label(text, defaultSkin, "docTitle").apply {
                color = Color.WHITE
                setAlignment(Align.center)
                setFontScale(textHeight / style.font.lineHeight)
            }
            val maxTextWidth = barWidth * 1.1f
            if (label.prefWidth > maxTextWidth) {
                label.setFontScale(textHeight / label.style.font.lineHeight * maxTextWidth / label.prefWidth)
            }
            val bar = CenteredSegment().apply {
                add(Image(defaultSkin.getDrawable("white-pixel")))
                add(Table().apply {
                    add(Image(defaultSkin.getDrawable("white-pixel")).apply { color = fill }).grow().pad(1f)
                })
                add(label)
            }
            filledSegments[value] = bar
            add(bar).size(barWidth, barHeight)
        } else if (value != 0 || threshold != 0) {
            val count = maxOf(abs(value), abs(threshold))
            val width = segmentedBarWidth(count, unitWidth)
            repeat(count) { index ->
                val padding = minOf(1f, width / 4f, barHeight / 4f)
                fun segment(segmentColor: Color) = CenteredSegment().apply {
                    add(Image(defaultSkin.getDrawable("white-pixel")))
                    add(Table().apply {
                        add(Image(defaultSkin.getDrawable("white-pixel")).apply { color = segmentColor })
                            .grow().pad(padding)
                    })
                }
                val stack = Stack().apply {
                    add(segment(Color(0.08f, 0.08f, 0.08f, 1f)))
                    if (segmentedValueFilled(value, index, count, reverse)) {
                        val filled = segment(fill)
                        val magnitudeIndex = if (reverse) count - index else index + 1
                        filledSegments[if (negative) -magnitudeIndex else magnitudeIndex] = filled
                        add(filled)
                    }
                }
                add(stack).size(width, barHeight)
            }
        }
    }

    fun setSegmentScales(scales: Map<Int, Float>) {
        filledSegments.forEach { (segment, actor) -> actor.setScale(scales[segment] ?: 1f) }
    }
}
