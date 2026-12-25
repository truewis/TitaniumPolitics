package com.titaniumPolitics.game.ui.actions

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox
import com.badlogic.gdx.scenes.scene2d.ui.TextField
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.Array
import com.titaniumPolitics.game.core.Apparatus
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.ConstructionProject
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.SetWorkers
import com.titaniumPolitics.game.ui.widget.ActionSheetUI
import ktx.scene2d.Scene2DSkin
import ktx.scene2d.label
import ktx.scene2d.scene2d

class EngineeringActionUI(
    private val state: GameState,
    private val construction: Boolean,
    actionCallback: (GameAction) -> Unit
) : ActionSheetUI(if (construction) "ConstructionProjectTitle" else "SetWorkers", state, actionCallback) {
    private val options = SelectBox<String>(Scene2DSkin.defaultSkin)
    private val workerCount = TextField("0", Scene2DSkin.defaultSkin)
    private var keys = emptyList<String>()
    private var updating = false

    override var tgtPlace: String = state.player.place.name
        set(value) {
            field = value
            refresh()
        }

    init {
        content.add(scene2d.label(ReadOnly.prop(if (construction) "ConstructionProjectUI-SelectApparatus" else "EngineeringUI-SelectApparatus"))).left()
        content.row()
        content.add(options).width(600f).height(60f)
        if (!construction) {
            content.row()
            content.add(scene2d.label(ReadOnly.prop("EngineeringUI-WorkerCount"))).left()
            content.row()
            content.add(workerCount).width(200f).height(60f)
        }
        content.row()
        content.add(submitButton).size(200f, 75f)
        options.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: Actor?) {
                if (!updating) {
                    if (!construction) {
                        keys.getOrNull(options.selectedIndex)?.let { id ->
                            workerCount.text = state.places[tgtPlace]!!.getApparatus(id).plannedWorker.toString()
                        }
                    }
                    updateAction()
                }
            }
        })
        workerCount.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: Actor?) {
                if (!updating) updateAction()
            }
        })
    }

    fun refresh() {
        updating = true
        val place = state.places[tgtPlace]!!
        keys = if (construction) {
            ReadOnly.appJson.keys.filter { name ->
                val proto = Apparatus().apply { this.name = name }
                ConstructionProject.isSupportedApparatus(name) &&
                    proto.isTransportInfrastructure == tgtPlace.contains("corridor") &&
                    proto.requiredResourcePerRepair.isNotEmpty()
            }.sorted()
        } else {
            place.apparatuses.sortedBy { it.ID }.map { it.ID }
        }
        val labels = Array<String>()
        keys.forEach { key ->
            val name = if (construction) key else place.getApparatus(key).name
            labels.add(ReadOnly.appProp(name))
        }
        options.setItems(labels)
        workerCount.text = if (construction) "0"
        else keys.firstOrNull()?.let { place.getApparatus(it).plannedWorker.toString() } ?: "0"
        updating = false
        updateAction()
    }

    private fun updateAction() {
        val key = keys.getOrNull(options.selectedIndex)
        if (key == null) {
            submitButton.clearAction()
            return
        }
        val action = if (construction) {
            ConstructionProject(subject, tgtPlace, key, hashMapOf(), state)
        } else {
            val count = workerCount.text.toIntOrNull()
            if (count == null || count < 0) {
                submitButton.clearAction()
                return
            }
            SetWorkers(subject, tgtPlace, count, key, state)
        }
        submitButton.refresh(action)
    }
}
