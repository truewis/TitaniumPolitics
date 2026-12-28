package com.titaniumPolitics.game.ui

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.actions.TemporalAction
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup

internal class AnimatedTaskSlot(
    private val content: Stack,
    private val highlight: Actor,
    private val onRemoved: () -> Unit
) : WidgetGroup() {
    var removing = false
        private set
    private var hasOutcome = false
    private var fraction = 0f
    private var horizontalOffset = 1f

    init {
        addActor(content)
        color.a = 0f
        addAction(resizeAction(entering = true))
    }

    override fun getPrefWidth(): Float = content.prefWidth
    override fun getMinWidth(): Float = 0f
    override fun getPrefHeight(): Float = content.prefHeight * fraction
    override fun getMinHeight(): Float = 0f

    override fun layout() {
        content.setSize(width, content.prefHeight)
        content.setPosition(width * horizontalOffset, height - content.height)
    }

    fun remove(success: Boolean?) {
        if (removing && (success == null || hasOutcome)) return
        removing = true
        hasOutcome = success != null
        touchable = Touchable.disabled
        clearActions()
        highlight.clearActions()
        fraction = 1f
        horizontalOffset = 0f
        color.a = 1f
        invalidateHierarchy()
        if (success == null) {
            fadeOut()
            return
        }
        highlight.color.set(if (success) 0.1f else 0.85f, if (success) 0.8f else 0.1f, 0.1f, 0f)
        highlight.addAction(Actions.sequence(
            Actions.repeat(3, Actions.sequence(Actions.alpha(0.7f, 0.14f), Actions.alpha(0f, 0.14f))),
            Actions.run { fadeOut() }
        ))
    }

    private fun fadeOut() {
        addAction(Actions.sequence(resizeAction(entering = false), Actions.run(onRemoved)))
    }

    private fun resizeAction(entering: Boolean) = object : TemporalAction(0.35f) {
        override fun update(percent: Float) {
            fraction = if (entering) percent else 1f - percent
            horizontalOffset = if (entering) 1f - percent else 0f
            color.a = fraction
            invalidateHierarchy()
        }
    }
}
