package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Container
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.titaniumPolitics.game.ui.widget.SegmentedValueUI
import ktx.scene2d.Scene2DSkin.defaultSkin
import kotlin.math.sin

internal const val ATTENTION_METER_WIDTH = 120f
internal const val ATTENTION_METER_HEIGHT = 60f
private const val BAR_HEIGHT = 20f
internal val ATTENTION_COLOR = Color(0.72f, 0.35f, 1f, 1f)

internal fun attentionFlameCount(attention: Int): Int = (attention.coerceIn(2, 4) - 2) * 12

internal data class AttentionFlame(val x: Float, val y: Float, val size: Float, val alpha: Float)

internal fun attentionFlame(index: Int, elapsed: Float, attention: Int): AttentionFlame {
    val phase = (elapsed * (0.65f + (index % 3) * 0.1f) + (index * 37 % 101) / 101f) % 1f
    val x = 5f + (index * 43 % 110) + sin(elapsed * 3f + index) * 3f
    val rise = 21f + (attention.coerceIn(3, 4) - 3) * 7f
    return AttentionFlame(x, BAR_HEIGHT + phase * rise, 3f + (1f - phase) * 5f, (1f - phase) * 0.85f)
}

private class AttentionFlamesUI : Actor() {
    var attention = 0
    private var elapsed = 0f
    private val pixel = defaultSkin.getDrawable("white-pixel")

    init {
        touchable = Touchable.disabled
    }

    override fun act(delta: Float) {
        super.act(delta)
        if (attention > 2) elapsed += delta
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        val originalColor = batch.color.cpy()
        repeat(attentionFlameCount(attention)) { index ->
            val flame = attentionFlame(index, elapsed, attention)
            val alpha = flame.alpha * color.a * parentAlpha
            batch.setColor(1f, 0.25f, 0.04f, alpha)
            pixel.draw(batch, x + flame.x, y + flame.y, flame.size, flame.size * 1.5f)
            batch.setColor(1f, 0.85f, 0.25f, alpha)
            pixel.draw(batch, x + flame.x + flame.size * 0.25f, y + flame.y, flame.size * 0.5f, flame.size)
        }
        batch.color = originalColor
    }
}

internal class AttentionMeterUI : Stack() {
    private val bar = Table()
    private val flames = AttentionFlamesUI()
    private var displayedAttention = -1

    init {
        touchable = Touchable.disabled
        add(Container(bar).bottom())
        add(flames)
        setAttention(0)
    }

    fun setAttention(value: Int) {
        val attention = value.coerceIn(0, 4)
        if (displayedAttention == attention) return
        displayedAttention = attention
        flames.attention = attention
        bar.clearChildren()
        bar.add(SegmentedValueUI(attention, threshold = 4, unitWidth = 24f, height = 16f, fillColor = ATTENTION_COLOR))
    }
}
