package com.titaniumPolitics.game.ui.actions

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Button
import com.badlogic.gdx.scenes.scene2d.ui.ButtonGroup
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Scaling
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.MeetingAttention
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.AddInfo
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.ui.meeting.AgendaBubbleUI
import com.titaniumPolitics.game.ui.meeting.MeetingInformationVisuals
import com.titaniumPolitics.game.ui.widget.ActionSheetUI
import com.titaniumPolitics.game.ui.widget.AddInfoEffectivityTooltipUI
import com.titaniumPolitics.game.ui.widget.AttentionChangePreviewUI
import com.titaniumPolitics.game.ui.widget.SegmentedValueUI
import ktx.scene2d.Scene2DSkin.defaultSkin

class AddInfoUI(val gameState: GameState, actionCallback: (GameAction) -> Unit) :
    ActionSheetUI("AddInfoTitle", gameState, actionCallback) {
    private val dataTable = Table()
    private val agendaTable = Table()
    private val attentionPreview = AttentionChangePreviewUI(Color.WHITE)
    private val sbjChar get() = gameState.characters[subject]!!
    lateinit var agenda: MeetingAgenda

    init {
        val infoSelectPane = ScrollPane(dataTable).apply {
            setScrollingDisabled(true, false)
        }
        content.add(label(ReadOnly.prop("AddInfoUI-agendaPrompt"))).growX().pad(4f)
        content.row()
        content.add(agendaTable).center()
        content.row()
        content.add(label(ReadOnly.prop("AddInfoUI-information"))).growX().pad(4f)
        content.row()
        content.add(infoSelectPane).grow()
        content.row()
        content.add(attentionPreview).center().padBottom(4f)
        content.row()
        content.add(submitButton)
    }

    fun refresh() {
        submitButton.clearAction()
        attentionPreview.setPreview(null)
        agendaTable.clear()
        dataTable.clear()
        agenda = sbjChar.currentMeeting?.currentAgenda ?: return
        agendaTable.add(AgendaBubbleUI(agenda)).size(AgendaBubbleUI.SIZE)
        refreshInfoOptions()
    }

    fun refreshInfoOptions() {
        submitButton.clearAction()
        attentionPreview.setPreview(null)
        dataTable.clear()
        val meeting = sbjChar.currentMeeting ?: return
        val presented = meeting.agendas.flatMap { it.informationKeys }.toSet()
        val group = ButtonGroup<Button>().apply {
            setMinCheckCount(0)
            setMaxCheckCount(1)
        }
        val selected = defaultSkin.newDrawable("white-pixel", Color(0.1f, 0.55f, 0.2f, 1f))
        val style = Button.ButtonStyle().apply { checked = selected }
        var count = 0

        gameState.informations.forEach { (key, info) ->
            if (gameState.playerName !in info.knownTo || key in presented) return@forEach
            val evaluation = agenda.effectivityEvaluation(gameState, meeting, info, sbjChar)
            if (evaluation.effectivity == 0) return@forEach
            val attention = MeetingAttention.informationPreview(meeting.currentAttention, agenda, evaluation.effectivity)
            count++

            val button = Button(style)
            val icon = Image(defaultSkin.getDrawable(MeetingInformationVisuals.icon(info.type))).apply {
                setScaling(Scaling.fit)
            }
            val iconColumn = Table().apply {
                add(icon).size(34f)
                row()
                add(SegmentedValueUI(evaluation.effectivity, unitWidth = 9f)).padTop(2f)
            }
            val textColumn = Table().apply {
                top().left()
                MeetingInformationVisuals.listLines(info).forEach { line ->
                    add(label(line, Align.left)).growX().minWidth(0f).left()
                    row()
                }
            }
            button.add(iconColumn).width(46f).top().pad(4f)
            button.add(textColumn).growX().minWidth(0f).top().pad(4f)
            group.add(button)
            button.addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent?, actor: Actor?) {
                    if (button.isChecked) {
                        submitButton.refresh(AddInfo(subject, tgtPlace, infoKey = key, gameState))
                        attentionPreview.setPreview(attention)
                    } else if (group.checked == null) {
                        submitButton.clearAction()
                        attentionPreview.setPreview(null)
                    }
                }
            })
            val reasons = gameState.getSignificantEffectivityReasons(agenda, meeting, info, sbjChar, evaluation)
            button.addListener(AddInfoEffectivityTooltipUI(info, evaluation, reasons, attention))
            val outlinedRow = Stack().apply {
                add(button)
                add(Image(defaultSkin.getDrawable("simpleBorderWhite")).apply {
                    setScaling(Scaling.stretch)
                    touchable = Touchable.disabled
                })
            }
            dataTable.add(outlinedRow).growX().minWidth(0f).padBottom(2f)
            dataTable.row()
        }
        if (count == 0) dataTable.add(label(ReadOnly.prop("AddInfoUI-noInformation"))).growX().minWidth(0f)
        dataTable.top()
    }

    private fun label(text: String, alignment: Int = Align.center) = Label(text, defaultSkin, "docTitle").apply {
        color = Color.WHITE
        setFontScale(0.2f)
        setAlignment(alignment)
        wrap = true
    }
}
