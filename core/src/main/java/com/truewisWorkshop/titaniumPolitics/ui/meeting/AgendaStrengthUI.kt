package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.ui.widget.SegmentedValueUI
import ktx.scene2d.Scene2DSkin.defaultSkin

internal fun Table.addAgendaStrengthBars(negative: Actor, positive: Actor, separator: Actor, height: Float) {
    val separatorWidth = 5f
    setRound(false)
    add(negative).padRight(-separatorWidth / 2f)
    add(separator).size(separatorWidth, height)
    add(positive).padLeft(-separatorWidth / 2f)
    separator.toFront()
}

internal class AgendaStrengthUI(
    agenda: MeetingAgenda, value: Int = agenda.persuasiveness, unitWidth: Float = 12f, height: Float = 9f
) : Table() {
    private val negative = SegmentedValueUI(
        value.coerceAtMost(0), agenda.rejectThreshold, unitWidth, height, reverse = true
    )
    private val positive = SegmentedValueUI(
        value.coerceAtLeast(0), agenda.passThreshold, unitWidth, height
    )

    init {
        addAgendaStrengthBars(
            negative, positive, Image(defaultSkin.getDrawable("Stroke5pxVertical")),
            maxOf(negative.prefHeight, positive.prefHeight) + 4f
        )
    }

    fun setSegmentScales(scales: Map<Int, Float>) {
        negative.setSegmentScales(scales)
        positive.setSegmentScales(scales)
    }
}
