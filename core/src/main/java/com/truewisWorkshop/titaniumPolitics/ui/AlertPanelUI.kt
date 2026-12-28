package com.titaniumPolitics.game.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Scaling
import com.titaniumPolitics.game.core.ReadOnly
import ktx.scene2d.*

class AlertPanelUI(var type: String, action: () -> Unit, val docList: Group, vararg params: String) : Table(), KTable {

    init {
        setTransform(true)
        setScale(0f)
        addAction(
            Actions.sequence(
                Actions.scaleTo(1.2f, 1.2f, 0.08f),
                Actions.scaleTo(0.9f, 0.9f, 0.08f),
                Actions.scaleTo(1.07f, 1.07f, 0.08f),
                Actions.scaleTo(0.96f, 0.96f, 0.08f),
                Actions.scaleTo(1.025f, 1.025f, 0.08f),
                Actions.scaleTo(0.985f, 0.985f, 0.08f),
                Actions.scaleTo(1.008f, 1.008f, 0.08f),
                Actions.scaleTo(1f, 1f, 0.08f)
            )
        )
        stack {
            it.size(500f, 75f)
            image("GradientBottom") {
                color = Color.BLACK
            }
            image("BackgroundNoiseHD")


            table {
                stack {
                    it.size(75f)
                    val icon = when (this@AlertPanelUI.type) {
                        "newInfo" -> "icon_activity_66"
                        "moved", "progressionUnlocked", "budgetProposed", "budgetResolved",
                        "budgetFailed", "electionFinished" -> "StatsGrunge"
                        "vital", "will" -> "icon_activity_105"
                        "accident", "death" -> "skull_white"
                        "hunger", "thirst" -> "HandLeftGrunge"
                        "meeting", "meetingCanceled", "meetingFinished" -> "ChatGrunge"
                        "apparatus", "ppsFlammableGas", "ppsCorrosiveGas", "ppsGasLeak",
                        "ppsReactionRisk" -> "CogGrunge"
                        "alarm" -> "ClockGrunge"
                        else -> "Help"
                    }
                    image(icon) { setScaling(Scaling.fit) }
                    image("simpleBorderWhite")
                }
                when (this@AlertPanelUI.type) {
                    "moved" ->
                        label(
                            ReadOnly.prop("AlertPanelUI-" + this@AlertPanelUI.type).format(params[0], params[1]),
                            "description"
                        ) {
                            it.growX().minWidth(0f)
                            setFontScale(0.2f)
                            wrap = true
                            this@label.addListener(object : ClickListener() {
                                override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                    super.clicked(event, x, y)
                                    action()
                                }
                            })
                        }

                    "hunger", "thirst", "vital", "will", "accident", "death" ->
                        label(ReadOnly.prop("AlertPanelUI-" + this@AlertPanelUI.type).format(*params), "description") {
                            it.growX().minWidth(0f)
                            setFontScale(0.3f)
                            wrap = true
                            color = Color.RED
                            this@label.addListener(object : ClickListener() {
                                override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                    super.clicked(event, x, y)
                                    action()
                                }
                            })
                            this@AlertPanelUI.color = Color.RED
                            //Add blinking action to indicate urgency
                            this@AlertPanelUI.addAction(
                                Actions.forever(
                                    Actions.sequence(
                                        Actions.alpha(1f, 0.5f), Actions.alpha(0.5f, 0.5f)
                                    )
                                )
                            )
                        }

                    "ppsFlammableGas", "ppsCorrosiveGas", "ppsGasLeak", "ppsReactionRisk" ->
                        label(ReadOnly.prop("AlertPanelUI-" + this@AlertPanelUI.type).format(*params), "description") {
                            it.growX().minWidth(0f)
                            setFontScale(0.25f)
                            wrap = true
                            color = Color.ORANGE
                            this@label.addListener(object : ClickListener() {
                                override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                    super.clicked(event, x, y)
                                    action()
                                }
                            })
                            this@AlertPanelUI.color = Color.ORANGE
                        }

                    "interrupted" -> {
                        label(
                            ReadOnly.prop("AlertPanelUI-" + this@AlertPanelUI.type).format(params[0]),
                            "description"
                        ) {
                            it.growX().minWidth(0f)
                            setFontScale(0.2f)
                            wrap = true
                            this@label.addListener(object : ClickListener() {
                                override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                    super.clicked(event, x, y)
                                    action()
                                }
                            })
                        }
                    }

                    else ->
                        label(ReadOnly.prop("AlertPanelUI-" + this@AlertPanelUI.type).format(*params), "description") {
                            it.growX().minWidth(0f)
                            setFontScale(0.2f)
                            wrap = true
                            this@label.addListener(object : ClickListener() {
                                override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                    super.clicked(event, x, y)
                                    action()
                                }
                            })
                        }
                }
                button {
                    it.size(50f)
                    image("XGrunge") {
                        it.size(18f)
                    }
                    this@button.addListener(object : ClickListener() {
                        override fun clicked(event: InputEvent?, x: Float, y: Float) {
                            super.clicked(event, x, y)
                            this@AlertPanelUI.docList.removeActor(this@AlertPanelUI)
                            if (this@AlertPanelUI.docList.children.isEmpty)
                                this@AlertPanelUI.isVisible = false
                        }

                    }
                    )

                }
            }
        }
    }

    override fun sizeChanged() {
        super.sizeChanged()
        setOrigin(Align.center)
    }
}