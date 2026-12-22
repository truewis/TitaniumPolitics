package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.Tooltip
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.widget.BudgetDisplayUI
import ktx.scene2d.Scene2DSkin.defaultSkin
import ktx.scene2d.image
import ktx.scene2d.label
import ktx.scene2d.scene2d
import ktx.scene2d.stack
import ktx.scene2d.table

private fun agendaDetails(agenda: MeetingAgenda): Table = Table().apply {
    top().left().pad(8f)
    fun line(text: String) {
        val line = Label(text, defaultSkin, "docTitle").apply {
            setFontScale(0.2f)
            setAlignment(Align.topLeft)
            wrap = true
            setWidth(310f)
        }
        add(line).size(310f, line.prefHeight).left().padBottom(6f)
        row()
    }

    line(AgendaPresentation.description(agenda))
    AgendaPresentation.subject(agenda)?.let(::line)
    agenda.attachedRequest?.let { request ->
        line("${ReadOnly.prop("AgendaTooltipUI-action")} ${ReadOnly.prop(request.action::class.simpleName!!)}")
        line("${ReadOnly.prop("AgendaTooltipUI-character")} ${ReadOnly.charProp(request.action.sbjCharacter)}")
        line("${ReadOnly.prop("AgendaTooltipUI-place")} ${ReadOnly.placeProp(request.action.tgtPlace)}")
        line("${ReadOnly.prop("AgendaTooltipUI-issuedBy")} ${request.issuedBy.joinToString { ReadOnly.charProp(it) }}")
        line("${ReadOnly.prop("AgendaTooltipUI-issuedTo")} ${request.issuedTo.joinToString { ReadOnly.charProp(it) }}")
    }
    if (agenda.type == AgendaType.POLICY_CHANGE) {
        agenda.subjectParams["policy"]?.let { line(ReadOnly.prop("policy-$it-description")) }
    }
    agenda.attachedBudget?.let { budget ->
        add(BudgetDisplayUI(budget = budget)).size(300f, 250f).left()
        row()
    }
}

private fun agendaTooltipContent(agenda: MeetingAgenda): Table {
    val details = agendaDetails(agenda)
    val height = maxOf(350f, details.prefHeight + 90f)
    return scene2d.table {
        addActor(scene2d.image("TooltipShadow10p") {
        it.width = 450f
        it.height = height + 100f
        it.x = -50f
        it.y = -50f
        setColor(0f, 0f, 0f, 0.7f)
        touchable = Touchable.disabled
    })
    stack {
        it.size(350f, height)
        image("BlackPx")
        image("NoiseBackground") { setColor(1f, 1f, 1f, 0.1f) }
        image("PanelDottedShade700x700")
        table {
            top()
            stack {
                it.size(350f, 50f)
                image("TooltipTitle")
                table {
                    label(AgendaPresentation.title(agenda), "docTitle") {
                        it.growX()
                        setFontScale(0.2f)
                    }
                }
            }
            row()
            label(
                "${ReadOnly.prop("AgendaTooltipUI-persuasiveness")} " +
                    "${agenda.persuasiveness.toInt()} / ${ReadOnly.const("AgendaPersuasivenessMax").toInt()}",
                "docTitle"
            ) {
                it.width(334f).height(40f).left()
                setFontScale(0.2f)
            }
            row()
            add(details).width(350f).growY().top()
        }
    }
    }
}

class AgendaTooltipUI(agenda: MeetingAgenda) : Tooltip<Table>(agendaTooltipContent(agenda)) {
    init {
        manager.initialTime = 0.5f
    }
}
