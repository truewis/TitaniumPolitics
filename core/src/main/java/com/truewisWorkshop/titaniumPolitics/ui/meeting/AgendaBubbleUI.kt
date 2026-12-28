package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.ui.widget.SimpleHeadPortraitUI
import ktx.scene2d.KTable
import ktx.scene2d.Scene2DSkin.defaultSkin
import ktx.scene2d.container
import ktx.scene2d.image
import ktx.scene2d.stack

class AgendaBubbleUI(val agenda: MeetingAgenda, displayedPersuasiveness: Int = agenda.persuasiveness) : Table(), KTable {
    private val strength = Table()
    private var displayedValue: Int? = null
    private var strengthUI: AgendaStrengthUI? = null

    init {
        addListener(AgendaTooltipUI(agenda))
        setPersuasiveness(displayedPersuasiveness)

        with(agenda) {
            stack {
                it.size(SIZE, SIZE).fill()
                image("BubbleShade") {

                }
                when (type) {


                    AgendaType.PROOF_OF_WORK -> {
                        image("icon_app_147")
                    }

                    AgendaType.NOMINATE -> {
                        image("icon_app_8")
                    }

                    AgendaType.REQUEST -> {
                        image("icon_gesture_58")
                    }

                    AgendaType.PROMISE -> {
                        image("icon_gesture_58")
                    }

                    AgendaType.PRAISE -> {
                        image("icon_gesture_1")
                    }

                    AgendaType.DENOUNCE -> {
                        image("icon_gesture_2")
                    }

                    AgendaType.PRAISE_PARTY -> {
                        image("icon_gesture_1")
                    }

                    AgendaType.DENOUNCE_PARTY -> {
                        image("icon_gesture_2")
                    }

                    AgendaType.BUDGET_PROPOSAL -> {
                        image("icon_app_104")
                    }

                    AgendaType.APPOINT_MEETING -> {
                        image("icon_app_18")
                    }

                    AgendaType.FIRE_MANAGER -> {
                        image("icon_app_7")
                    }

                    AgendaType.POLICY_CHANGE -> {
                        image("icon_app_18")
                    }

                    else -> {

                    }
                }
                AgendaPresentation.targetCharacter(this@AgendaBubbleUI.agenda)?.let { target ->
                    container(SimpleHeadPortraitUI(target, false).apply {
                        background = defaultSkin.newDrawable("white-pixel", Color.BLACK)
                        pad(3f)
                        touchable = Touchable.disabled
                    }) {
                        size(48.75f)
                        align(Align.topRight)
                        padTop(3f)
                        padRight(3f)
                    }
                }
                container(this@AgendaBubbleUI.strength) {
                    padBottom(3f)
                    align(Align.bottom)
                }
            }
            setSize(SIZE, SIZE)
        }
    }

    fun setPersuasiveness(value: Int, scales: Map<Int, Float> = emptyMap()) {
        if (displayedValue != value) {
            displayedValue = value
            strength.clearChildren()
            val ui = AgendaStrengthUI(agenda, value)
            strengthUI = ui
            strength.add(ui)
        }
        strengthUI?.setSegmentScales(scales)
    }

    companion object {
        const val SIZE = 120f
    }
}