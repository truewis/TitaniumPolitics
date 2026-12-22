package com.titaniumPolitics.game.ui.widget

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.rafaskoberg.gdx.typinglabel.TypingLabel
import com.rafaskoberg.gdx.typinglabel.TypingListener
import com.titaniumPolitics.game.core.ReadOnly
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ktx.scene2d.KTable
import ktx.scene2d.Scene2DSkin.defaultSkin
import ktx.scene2d.container
import ktx.scene2d.image
import ktx.scene2d.scene2d
import ktx.scene2d.stack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class SpeechUI : Table(defaultSkin), KTable {

    data class Line(val text: String, val holdSeconds: Float = 1f)

    private var currentLine: Line? = null
    private val sequence: SpeechSequence<Line> = SpeechSequence(
        showLine = { line ->
            currentLine = line
            bubble.isVisible = true
            speech.restart("${line.text} ")
        },
        hide = {
            speech.clearActions()
            currentLine = null
            bubble.isVisible = false
        }
    )
    private val speech: TypingLabel = TypingLabel("", defaultSkin, "description").apply {
        setFontScale(0.4f)
        color = Color.WHITE
        wrap = true
        addTypingListener(object : TypingListener {
            override fun event(event: String?) {

            }

            override fun end() {
                val line = currentLine ?: return
                addAction(
                    Actions.sequence(
                        Actions.delay(line.holdSeconds),
                        Actions.run {
                            sequence.advance()
                        }
                    )
                )
            }

            override fun replaceVariable(variable: String?): String? {
                return null
            }

            override fun onChar(ch: Char?) {

            }
        })

    }

    /**
     * Display speech from the engine thread.
     */
    fun displaySpeech(text: String, holdSeconds: Float = 1f) {
        val finished = CountDownLatch(1)
        val error = AtomicReference<Throwable>()
        Gdx.app.postRunnable {
            try {
                displaySpeechSequence(listOf(Line(text, holdSeconds))) {
                    error.set(it)
                    finished.countDown()
                }
            } catch (e: Throwable) {
                error.set(e)
                finished.countDown()
            }
        }
        finished.await()
        error.get()?.let { throw it }
    }

    /** Starts a sequence on the render thread and invokes completion on finish or cancellation. */
    fun displaySpeechSequence(lines: List<Line>, onFinished: (Throwable?) -> Unit) {
        sequence.start(lines, onFinished)
    }

    val bubble = scene2d.stack {
        isVisible = false
        image("textbubble") {
            setColor(0f, 0f, 0f, 0.7f) // Semi-transparent bubble
        }
        container(this@SpeechUI.speech) {
            fill()
            pad(30f)
        }
    }
    val theEmoji = scene2d.image("HelpGrunge")

    fun displayEmoji(emojiType: EmojiType) {
        theEmoji.isVisible = emojiType != EmojiType.NONE
        val emojiTexture = when (emojiType) {
            EmojiType.HELP -> "HelpGrunge"
            EmojiType.LIGHT -> "LightGrunge"
            EmojiType.HEART -> "HeartGrunge"
            EmojiType.TALK -> "HelpGrunge"
            EmojiType.UNCONSCIOUS -> "icon_activity_105"
            EmojiType.NONE -> ""
        }
        if (emojiType == EmojiType.NONE) return
        theEmoji.color = when (emojiType) {
            EmojiType.HELP -> Color.WHITE
            EmojiType.LIGHT -> Color.YELLOW
            EmojiType.HEART -> Color.WHITE
            EmojiType.TALK -> Color.WHITE
            EmojiType.UNCONSCIOUS -> Color.RED
            else -> Color.WHITE
        }
        theEmoji.setDrawable(defaultSkin, emojiTexture)
        theEmoji.addListener(SimpleTextTooltipUI(ReadOnly.prop("EmojiTooltip-" + emojiType.name)))
    }

    fun displayActionEmoji(actionName: String) {
        //TODO: if the action is dangerous, make the emoji red.
//            if (dangerous) {
//                color = Color.RED
//            }
        theEmoji.isVisible = true
        theEmoji.clearListeners()
        try {
            theEmoji.setDrawable(
                defaultSkin,
                ReadOnly.actionJson[actionName]!!.jsonObject["image"]!!.jsonPrimitive.content
            )
            theEmoji.addListener(
                ActionTooltipUI(actionName)
            )
        } catch (e: Exception) {
            theEmoji.setDrawable(defaultSkin, "Help")
        }
    }

    fun clearSpeech() {
        sequence.cancel()
    }

    init {
        stack {
            it.size(450f, 150f).fill()
            container(this@SpeechUI.theEmoji) {
                size(100f)
                bottom()
                //Add blink action.
                addAction(
                    Actions.forever(
                        Actions.sequence(
                            Actions.alpha(0f, 0.5f),
                            Actions.alpha(1f, 0.5f)
                        )
                    )
                )
            }
            add(this@SpeechUI.bubble)
        }
    }

    enum class EmojiType {
        HELP, LIGHT, HEART, NONE, TALK, UNCONSCIOUS
    }
}
