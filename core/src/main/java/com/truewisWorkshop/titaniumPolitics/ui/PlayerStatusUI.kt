package com.titaniumPolitics.game.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.ReactionSpeech
import com.titaniumPolitics.game.ui.meeting.MutualityArrowUI
import com.titaniumPolitics.game.ui.meeting.mutualityCenter
import com.titaniumPolitics.game.ui.widget.HealthMeter
import com.titaniumPolitics.game.ui.widget.SimpleHeadPortraitUI
import com.titaniumPolitics.game.ui.widget.SpeechUI
import com.titaniumPolitics.game.ui.widget.WillMeter
import ktx.scene2d.*
import ktx.scene2d.Scene2DSkin.defaultSkin
import java.util.*

//This class is a UI element that displays the player's portrait and their health and will meters.
class PlayerStatusUI(private val gameState: GameState) : Table(defaultSkin), KTable {
    private val portrait = SimpleHeadPortraitUI(gameState.player.name, false)
    private val speech = SpeechUI().apply {
        touchable = Touchable.disabled
        displayEmoji(SpeechUI.EmojiType.NONE)
    }
    private val changes = PlayerStatusChanges(gameState.player.health, gameState.player.will)
    private var effect: MutualityArrowUI? = null
    private val updateStatus: (GameState) -> Unit = {
        changes.update(it.player.health, it.player.will)
        startNextReaction()
    }

    init {
        stack {
            it.right()
            container(
                image(CapsuleStage.instance.assetManager.get<Texture>("idcard_contrast.png"))
            ) {
                size(480f, 300f)
                setColor(1f, 1f, 1f, 0.75f) // Semi-transparent background
            }
            container {
                padRight(100f)
                padLeft(50f)
                padTop(40f)
                padBottom(40f)
                table {
                    label("The Triumvirate of Titanium     " + UUID.randomUUID(), "MartiusEnglish") {
                        it.colspan(3)
                        it.left()
                        it.padLeft(10f)
                        setFontScale(0.15f)
                        color = this@PlayerStatusUI.skin.getColor("BackgroundGray")
                        setAlignment(com.badlogic.gdx.utils.Align.center)
                    }
                    row()
                    table {
                        it.size(100f, 200f).top().padRight(5f).padTop(10f)
                        add(this@PlayerStatusUI.portrait).fill().top().size(100f).expandY()
                        row()
                        label(ReadOnly.prop("PlayerStatusUI-Verified"), "docTitle") {
                            it.center()
                            //it.padLeft(2f)
                            setFontScale(0.2f)
                            color = this@PlayerStatusUI.skin.getColor("BackgroundGray")
                        }
                        row()
                        label(ReadOnly.prop("PlayerStatusUI-IDNumber"), "MartiusEnglish") {
                            it.center()
                            //it.padLeft(2f)
                            setFontScale(0.3f)
                            color = this@PlayerStatusUI.skin.getColor("BackgroundGray")
                        }

                    }

                    table {
                        label(ReadOnly.charProp(this@PlayerStatusUI.gameState.player.name), "docTitle") {
                            it.left()
                            //it.padLeft(2f)
                            setFontScale(0.7f)
                            color = Color.BLACK
                            setAlignment(com.badlogic.gdx.utils.Align.center)
                        }
                        row()
                        label(ReadOnly.prop(this@PlayerStatusUI.gameState.player.division!!.name), "docTitle") {
                            it.left()
                            //it.padLeft(2f)
                            setFontScale(0.25f)
                            color = this@PlayerStatusUI.skin.getColor("BackgroundGray")
                            setAlignment(com.badlogic.gdx.utils.Align.center)
                        }
                        row()
                        label(ReadOnly.prop("PlayerStatusUI-Director"), "docTitle") {
                            it.left()
                            //it.padLeft(2f)
                            setFontScale(0.20f)
                            color = this@PlayerStatusUI.skin.getColor("BackgroundGray")
                            setAlignment(com.badlogic.gdx.utils.Align.center)
                        }
                        row()
                        add(HealthMeter(this@PlayerStatusUI.gameState)).fill().padTop(30f)
                        row()
                        add(WillMeter(this@PlayerStatusUI.gameState)).fill()
                        row()

                    }
                }
            }

            addListener(
                object : ClickListener() {
                    override fun clicked(
                        event: com.badlogic.gdx.scenes.scene2d.InputEvent?,
                        x: Float,
                        y: Float
                    ) {
                        if (event?.button == 0) { // Left click
                            CharacterDetailUI.instance.refresh(this@PlayerStatusUI.gameState.player)
                            CharacterDetailUI.instance.isVisible = true
                        }
                    }
                }
            )

        }
        addActor(speech)
        speech.setSize(450f, 150f)
        gameState.updateUI += updateStatus
    }

    private fun startNextReaction() {
        if (effect != null) return
        val change = changes.next() ?: return
        ReactionSpeech.choose(gameState.player.name, change.kind, change.delta.toDouble())?.let {
            speech.displaySpeechSequence(listOf(SpeechUI.Line(it))) { error ->
                if (error != null) throw error
            }
        }
        val animation = MutualityArrowUI(this, null, { portrait.portrait }, change.delta.toFloat()) {
            effect = null
            startNextReaction()
        }
        effect = animation
        addActor(animation)
        speech.toFront()
    }

    override fun act(delta: Float) {
        super.act(delta)
        if (speech.parent === this) {
            val location = mutualityCenter(this, portrait, portrait.width / 2f, portrait.height)
            speech.setPosition(location.x - speech.width / 2f, location.y)
        }
    }

    override fun setParent(parent: Group?) {
        if (parent == null) {
            changes.clear()
            effect?.finish()
            speech.clearSpeech()
            gameState.updateUI -= updateStatus
        } else if (updateStatus !in gameState.updateUI) {
            gameState.updateUI += updateStatus
        }
        super.setParent(parent)
    }
}
