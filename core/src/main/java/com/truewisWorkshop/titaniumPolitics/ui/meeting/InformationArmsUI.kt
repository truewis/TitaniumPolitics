package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Table
import ktx.scene2d.Scene2DSkin.defaultSkin
import kotlin.math.atan2
import kotlin.math.sqrt

internal class InformationArmsLayer : Group() {
    var elapsed = 0f
        private set

    init {
        touchable = Touchable.disabled
        setTransform(false)
    }

    override fun act(delta: Float) {
        super.act(delta)
        elapsed = (elapsed + delta) % MeetingInformationVisuals.FLOW_PERIOD
    }
}

internal class InformationArmsUI(
    private val owner: Table,
    private val bubble: Actor,
    private val agenda: Actor,
    private val presenter: Actor?,
    private val layer: InformationArmsLayer
) : Actor() {
    private val pixel = defaultSkin.getRegion("white-pixel")

    init {
        touchable = Touchable.disabled
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        val previous = batch.color.cpy()
        val start = center(bubble)
        drawCurve(batch, start, center(agenda), 30f, parentAlpha)
        presenter?.let { drawCurve(batch, start, center(it), -45f, parentAlpha) }
        batch.color = previous
    }

    private fun center(actor: Actor): Vector2 =
        owner.stageToLocalCoordinates(actor.localToStageCoordinates(Vector2(actor.width / 2f, actor.height / 2f)))

    private fun drawCurve(batch: Batch, from: Vector2, to: Vector2, bend: Float, parentAlpha: Float) {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val controlX = (from.x + to.x) / 2f - dy / length * bend
        val controlY = (from.y + to.y) / 2f + dx / length * bend
        var oldX = from.x
        var oldY = from.y
        for (i in 1..32) {
            val t = i / 32f
            val u = 1f - t
            val x = u * u * from.x + 2f * u * t * controlX + t * t * to.x
            val y = u * u * from.y + 2f * u * t * controlY + t * t * to.y
            val segmentX = x - oldX
            val segmentY = y - oldY
            val segmentLength = sqrt(segmentX * segmentX + segmentY * segmentY)
            val angle = Math.toDegrees(atan2(segmentY, segmentX).toDouble()).toFloat()
            val alpha = MeetingInformationVisuals.armAlpha((i - 0.5f) / 32f, layer.elapsed)
            batch.setColor(0.3f, 0.7f, 1f, alpha * parentAlpha * color.a)
            batch.draw(pixel, oldX, oldY - 1f, 0f, 1f, segmentLength, 2f, 1f, 1f, angle)
            oldX = x
            oldY = y
        }
    }
}
