package com.titaniumPolitics.game.ui

import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.widget.WindowUI
import ktx.scene2d.Scene2DSkin.defaultSkin

internal object InformationDetails {
    fun lines(info: Information): List<String> = buildList {
        add(ReadOnly.prop("InformationDetail-type").format(ReadOnly.prop("InfoBubbleUI-type-${info.type}")))
        add(ReadOnly.prop("InformationDetail-time").format(GameState.formatTime(info.tgtTime)))
        add(ReadOnly.prop("InformationDetail-source").format(
            info.author?.let(ReadOnly::charProp) ?: ReadOnly.prop("InformationDetail-unknown-source"),
            GameState.formatTime(info.creationTime)
        ))
        if (info.tgtPlace.isNotEmpty())
            add(ReadOnly.prop("InformationDetail-place").format(ReadOnly.placeProp(info.tgtPlace)))
        info.tgtCharacter?.let {
            add(ReadOnly.prop("InformationDetail-character").format(ReadOnly.charProp(it)))
        }
        info.auxCharacter?.let {
            add(ReadOnly.prop("InformationDetail-other-character").format(ReadOnly.charProp(it)))
        }
        info.tgtParty?.let { add(ReadOnly.prop("InformationDetail-party").format(it)) }
        info.auxParty?.let { add(ReadOnly.prop("InformationDetail-other-party").format(it)) }
        info.tgtApparatusName?.let {
            add(ReadOnly.prop("InformationDetail-apparatus").format(ReadOnly.appProp(it)))
        }
        when (info.type) {
            InformationType.ACTION -> info.action?.let {
                it::class.simpleName?.let { name ->
                    add(ReadOnly.prop("InformationDetail-action").format(ReadOnly.prop(name)))
                }
            }
            InformationType.CASUALTY, InformationType.HUMAN_RESOURCES,
            InformationType.MUTUALITY, InformationType.PARTY_MUTUALITY, InformationType.ACCIDENT ->
                add(ReadOnly.prop("InformationDetail-amount").format(info.amount))
            else -> Unit
        }
        info.description?.takeIf { it.isNotBlank() }?.let {
            add(ReadOnly.prop("InformationDetail-description").format(it))
        }
        info.variables.toSortedMap().forEach { (name, value) ->
            add(ReadOnly.prop("InformationDetail-variable").format(name, value))
        }
    }
}

class InformationDetailUI : WindowUI("InformationDetailTitle") {
    private val dataTable = Table()

    init {
        instance = this
        isVisible = false
        val pane = ScrollPane(dataTable)
        pane.setScrollingDisabled(true, false)
        content.add(pane).grow()
    }

    fun display(information: Information) {
        val lines = InformationDetails.lines(information)
        dataTable.clear()
        dataTable.defaults().width(800f).pad(8f).left()
        lines.forEach { line ->
            val label = Label(line, defaultSkin, "description")
            label.setFontScale(0.35f)
            label.setAlignment(Align.left)
            label.wrap = true
            dataTable.add(label).growX()
            dataTable.row()
        }
        isVisible = true
    }

    companion object {
        lateinit var instance: InformationDetailUI
    }
}
