package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.Align
import ktx.scene2d.Scene2DSkin
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log
import kotlin.math.sqrt

class MutualityArrowUI(
    val from: Actor,
    val to: Actor,
    val delta: Float
) : Image(Scene2DSkin.defaultSkin, "Arrow2Right") {
    init {
        color = if (delta > 0) Color.GREEN else Color.RED
        height = log(abs(delta) + 1, 2f) * 10f // 로그 스케일로 높이 조정
        addAction(
            Actions.sequence(
                Actions.delay(1f),
                Actions.run { isVisible = false }
            )
        )
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        val owner = MeetingUI.instance
        val start = owner.stageToLocalCoordinates(from.localToStageCoordinates(Vector2(from.width / 2, from.height / 2)))
        val end = owner.stageToLocalCoordinates(to.localToStageCoordinates(Vector2(to.width / 2, to.height / 2)))
        val startX = start.x
        val startY = start.y
        val endX = end.x
        val endY = end.y
        val angle = atan2(endY - startY, endX - startX)
        setPosition(startX, startY)
        setPosition(startX, startY, Align.center)
        rotation = Math.toDegrees(angle.toDouble()).toFloat()
        width = sqrt((endX - startX) * (endX - startX) + (endY - startY) * (endY - startY))
        super.draw(batch, parentAlpha)
    }

    var visibleForReplay: Boolean = true

}