package com.titaniumPolitics.game.ui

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
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.widget.TimeAmountUI
import com.titaniumPolitics.game.ui.widget.WindowUI
import ktx.scene2d.Scene2DSkin.defaultSkin

internal fun selectQuest(quests: List<Quest>, focusedQuest: Quest?, selectedQuest: Quest?): Quest? {
    val selectedName = focusedQuest?.name ?: selectedQuest?.name
    return quests.firstOrNull { it.name == selectedName } ?: quests.firstOrNull()
}

class QuestDetailUI(gameState: GameState) : WindowUI("QuestInfoTitle") {
    private val questList = Table()
    private val details = Table()
    private var selectedQuest: Quest? = null

    init {
        isVisible = false
        instance = this
        val listPane = ScrollPane(questList).apply { setScrollingDisabled(true, false) }
        val detailPane = ScrollPane(details).apply { setScrollingDisabled(true, false) }
        content.add(listPane).width(820f).growY().pad(20f)
        content.add(detailPane).grow().pad(20f)
        questList.top()
        details.top().left()
        gameState.updateUI += { state ->
            if (isVisible) refresh(state.eventSystem.activeQuests.toList())
        }
    }

    fun refresh(quests: List<Quest>, focusedQuest: Quest? = null) {
        val focus = selectQuest(quests, focusedQuest, selectedQuest)
        selectedQuest = focus
        questList.clear()

        if (quests.isEmpty()) {
            questList.add(label(ReadOnly.prop("QuestDetailUI-noQuests"), 0.25f)).growX().minWidth(0f)
            showDetails(null)
            return
        }

        val group = ButtonGroup<Button>().apply {
            setMinCheckCount(0)
            setMaxCheckCount(1)
        }
        val selected = defaultSkin.newDrawable("white-pixel", Color(0.1f, 0.55f, 0.2f, 1f))
        val style = Button.ButtonStyle().apply { checked = selected }
        quests.forEach { quest ->
            val button = Button(style)
            button.add(label("${quest.index}. ${quest.name}", 0.25f)).growX().minWidth(0f).left().pad(8f)
            quest.dueTime?.let { dueTime ->
                button.add(TimeAmountUI(dueTime - quest.parent.time)).pad(8f)
            }
            group.add(button)
            button.isChecked = quest === focus
            button.addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent?, actor: Actor?) {
                    if (button.isChecked) {
                        selectedQuest = quest
                        showDetails(quest)
                    }
                }
            })
            val outlinedRow = Stack().apply {
                add(button)
                add(Image(defaultSkin.getDrawable("simpleBorderWhite")).apply {
                    setScaling(Scaling.stretch)
                    touchable = Touchable.disabled
                })
            }
            quest.getTooltip()?.let { outlinedRow.addListener(it) }
            questList.add(outlinedRow).growX().minWidth(0f).padBottom(2f)
            questList.row()
        }
        group.setMinCheckCount(1)
        showDetails(focus)
    }

    private fun showDetails(quest: Quest?) {
        details.clear()
        if (quest == null) return
        details.add(label(quest.name, 0.35f)).growX().minWidth(0f).padBottom(20f)
        details.row()
        details.add(label(quest.description, 0.3f)).growX().minWidth(0f)
        quest.display?.let {
            details.row()
            it(details)
        }
    }

    private fun label(text: String, scale: Float) = Label(text, defaultSkin, "docTitle").apply {
        color = Color.WHITE
        setFontScale(scale)
        setAlignment(Align.left)
        wrap = true
    }

    companion object {
        lateinit var instance: QuestDetailUI
    }
}
