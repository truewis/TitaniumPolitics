package com.titaniumPolitics.game.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.widget.TitleLabel
import ktx.scene2d.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class BlockingWarningUI(var gameState: GameState) : Table(Scene2DSkin.defaultSkin), KTable {
    private data class Warning(
        val title: String, val description: String, val callback: (() -> Unit)?,
        val canCancel: Boolean, val pausesMeeting: Boolean = false
    )
    private val pending = ArrayDeque<Warning>()
    private val renderThread = Thread.currentThread()
    private val questNoticeWaiters = ConcurrentHashMap.newKeySet<CountDownLatch>()
    var pausesMeetingAnimations = false
        private set
    private val titleLabel = TitleLabel("")
    private val descLabel = scene2d.label("", "docTitle") {
        setFontScale(0.3f)
        setAlignment(Align.center)
        wrap = true
        color = Color.WHITE
    }
    private val yesButton = scene2d.button {
        label(ReadOnly.prop("BlockingWarningUI-Proceed"), "docTitle") {
            setFontScale(0.4f)
            setAlignment(Align.center)
            color = Color.WHITE
        }
    }
    private val noButton = scene2d.button {
        label(ReadOnly.prop("BlockingWarningUI-Rescind"), "docTitle") {
            setFontScale(0.4f)
            setAlignment(Align.center)
            color = Color.WHITE
        }
    }
    private val optionTable: Table = table {}
    val bkg: Actor

    init {
        instance = this
        isVisible = false
        gameState.eventSystem.onQuestResolved += { quest, success -> displayQuestResolution(quest, success) }
        stack {
            it.grow()
            this@BlockingWarningUI.bkg = image("white-pixel") {
                color = Color.BLACK
            }
            table {
                stack {
                    it.size(800f, 400f).growY()
                    image("BlackPx")

                    image("NoiseBackground") {
                        setColor(1f, 1f, 1f, 0.1f)
                    }
                    image("PanelDottedShade700x700") {
                        setColor(0f, 0f, 0f, 1f)
                    }
                    image("Stroke500x500") {
                        setColor(0f, 0f, 0f, 1f)
                    }
                    table {
                        val PADDING = 3f
                        pad(PADDING)
                        stack {
                            it.size(350f - PADDING * 2, 50f) /*With the padding, they add up to 350.*/
                            add(this@BlockingWarningUI.titleLabel)
                        }
                        row()
                        add(this@BlockingWarningUI.descLabel).size(800f, 200f).growY()
                        row()
                        add(this@BlockingWarningUI.optionTable)
                    }
                }
            }
        }

    }

    //set visibility with fade in and out
    fun display(warningKey: String, callBack: (() -> Unit)?, vararg params: String) {
        enqueue(Warning(
            ReadOnly.prop("BlockingWarningUI-Warning"),
            ReadOnly.prop("BlockingWarningUI-$warningKey-desc").format(*params),
            callBack,
            callBack != null
        ))
    }

    fun displayNotice(title: String, description: String, onDismiss: () -> Unit) {
        enqueue(Warning(title, description, onDismiss, false))
    }

    private fun displayQuestResolution(quest: Quest, success: Boolean) {
        val finished = CountDownLatch(1)
        val error = AtomicReference<Throwable>()
        questNoticeWaiters.add(finished)
        val finish = {
            questNoticeWaiters.remove(finished)
            finished.countDown()
        }
        try {
            Gdx.app.postRunnable {
                try {
                    if (stage == null || finished.count == 0L) {
                        finish()
                    } else {
                        val category = if (quest.isImprovised) "mission" else "quest"
                        val outcome = if (success) "completed" else "failed"
                        val rewards = if (success) quest.event.rewardProgressions else emptyList()
                        val rewardText = if (rewards.isNotEmpty()) {
                            val names = rewards.joinToString(", ") { localizedProgressionLearning(it) }
                            "\n\n" + ReadOnly.prop("QuestResolution-rewards").format(names)
                        } else {
                            ""
                        }
                        enqueue(Warning(
                            ReadOnly.prop("QuestResolution-$category-$outcome"),
                            ReadOnly.prop("QuestResolution-description").format(quest.name, quest.description) + rewardText,
                            finish, false, true
                        ))
                    }
                } catch (failure: Throwable) {
                    error.set(failure)
                    finish()
                    throw failure
                }
            }
            if (Thread.currentThread() !== renderThread) {
                finished.await()
                error.get()?.let { throw it }
            }
        } catch (failure: Throwable) {
            finish()
            throw failure
        } finally {
            if (Thread.currentThread() !== renderThread) questNoticeWaiters.remove(finished)
        }
    }

    private fun localizedProgressionLearning(progressionKey: String): String {
        val learningKey = "ProgressionLearn-$progressionKey"
        val learning = ReadOnly.prop(learningKey)
        if (learning != "Unknown property [$learningKey]") return learning
        val propKey = "Progression-$progressionKey"
        val localized = ReadOnly.prop(propKey)
        return if (localized == "Unknown property [$propKey]") progressionKey else localized.lowercase()
    }

    private fun enqueue(warning: Warning) {
        pending.addLast(warning)
        showNext()
    }

    private fun showNext() {
        if (isVisible || pending.isEmpty()) return
        val warning = pending.removeFirst()
        isVisible = true
        pausesMeetingAnimations = warning.pausesMeeting
        bkg.color = Color(0f, 0f, 0f, 0.6f) // Semi-transparent black background
        addAction(Actions.fadeIn(0f))// No fade in, just show it immediately, but still need to change alpha to 1f here.
        descLabel.setText(warning.description)
        titleLabel.label.setText(warning.title)
        yesButton.clearListeners()
        yesButton.addListener(
            object : ClickListener() {
                override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                    isVisible = false
                    pausesMeetingAnimations = false
                    yesButton.clearListeners()
                    noButton.clearListeners()
                    warning.callback?.invoke()
                    showNext()
                }
            }
        )
        noButton.clearListeners()
        noButton.addListener(
            object : ClickListener() {
                override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                    isVisible = false
                    pausesMeetingAnimations = false
                    yesButton.clearListeners()
                    noButton.clearListeners()
                    showNext()
                }
            }
        )
        if (warning.canCancel) {
            optionTable.clear()
            optionTable.add(yesButton).size(200f, 75f).pad(20f)
            optionTable.add(noButton).size(200f, 75f).pad(20f)
        } else {
            optionTable.clear()
            optionTable.add(yesButton).size(200f, 75f).pad(20f)
        }

    }

    override fun setParent(parent: Group?) {
        if (parent == null) {
            questNoticeWaiters.forEach { it.countDown() }
            questNoticeWaiters.clear()
        }
        super.setParent(parent)
    }


    companion object {
        lateinit var instance: BlockingWarningUI
    }

}