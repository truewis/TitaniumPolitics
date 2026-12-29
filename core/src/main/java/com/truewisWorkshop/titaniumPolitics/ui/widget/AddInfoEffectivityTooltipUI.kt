package com.titaniumPolitics.game.ui.widget

import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.Tooltip
import com.badlogic.gdx.utils.Align
import com.rafaskoberg.gdx.typinglabel.TypingLabel
import com.titaniumPolitics.game.core.AgendaEffectivityEvaluation
import com.titaniumPolitics.game.core.AgendaEffectivityReason
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.AttentionPreview
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.InformationDetails
import ktx.scene2d.Scene2DSkin.defaultSkin
import ktx.scene2d.image
import ktx.scene2d.scene2d
import ktx.scene2d.stack
import ktx.scene2d.table

private fun effectivityContent(
    information: Information,
    evaluation: AgendaEffectivityEvaluation,
    reasons: List<AgendaEffectivityReason>,
    attention: AttentionPreview,
    width: Float,
    minimumHeight: Float
): Table {
    val padding = 8f
    val textWidth = width - padding * 2
    fun heading(text: String, scale: Float) = Label(text, defaultSkin, "description").apply {
        setFontScale(scale)
        setAlignment(Align.topLeft)
        wrap = true
        setWidth(textWidth)
    }
    val title = heading(ReadOnly.prop("AddInfoEffectivityTooltipUI-Title"), 0.23f)
    val detailText = buildList {
        addAll(InformationDetails.lines(information))
        information.resources.toHashMap().entries.sortedBy { it.key }.forEach { (name, amount) ->
            add(ReadOnly.prop("InfoBubbleUI-tooltip-resource").format(ReadOnly.itemProp(name), amount))
        }
    }.joinToString("\n")
    val details = heading(detailText, 0.2f)
    val reasonText = reasons.joinToString("\n") { reason ->
        val color = if (reason.effectivity > 0.0) "{COLOR=BLUE}" else "{COLOR=RED}"
        val template = ReadOnly.prop(reason.localizationKey)
        color + if (reason.arguments.isEmpty()) template else template.format(*reason.arguments.toTypedArray())
    }
    val reasonLabel = TypingLabel("", defaultSkin, "description").apply {
        setText(reasonText)
        skipToTheEnd()
        setFontScale(0.2f)
        setAlignment(Align.topLeft)
        wrap = true
        setWidth(textWidth)
    }
    val attentionLabel = TypingLabel("", defaultSkin, "description").apply {
        setText(attentionPreviewText(attention))
        skipToTheEnd()
        setFontScale(0.2f)
        setAlignment(Align.topLeft)
        wrap = true
        setWidth(textWidth)
    }
    val titleHeight = title.prefHeight
    val detailsHeight = details.prefHeight
    val scoreHeight = 12f
    val reasonHeight = reasonLabel.prefHeight
    val attentionHeight = attentionLabel.prefHeight
    val height = maxOf(minimumHeight, padding * 2 + detailsHeight + 8f + titleHeight + scoreHeight + reasonHeight + 8f + attentionHeight)
    return scene2d.table {
        addActor(scene2d.image("TooltipShadow10p") {
            it.width = width + 100f
            it.height = height + 100f
            it.x = -50f
            it.y = -50f
            setColor(0f, 0f, 0f, 0.7f)
            touchable = Touchable.disabled
        })
        stack {
            it.size(width, height)
            image("BlackPx")
            image("NoiseBackground") { setColor(1f, 1f, 1f, 0.1f) }
            image("PanelDottedShade700x700")
            table {
                top().left().pad(padding)
                add(details).size(textWidth, detailsHeight).left().padBottom(8f)
                row()
                add(title).size(textWidth, titleHeight).left()
                row()
                add(SegmentedValueUI(evaluation.effectivity)).height(scoreHeight).left()
                row()
                add(reasonLabel).size(textWidth, reasonHeight).top().left()
                row()
                add(attentionLabel).size(textWidth, attentionHeight).top().left().padTop(8f)
            }
            image("Stroke500x500") {
                setColor(0f, 0f, 0f, 1f)
                touchable = Touchable.disabled
            }
        }
    }
}

internal class AddInfoEffectivityTooltipUI(
    information: Information,
    evaluation: AgendaEffectivityEvaluation,
    reasons: List<AgendaEffectivityReason>,
    attention: AttentionPreview,
    width: Float = 350f,
    height: Float = 300f
) : Tooltip<Table>(effectivityContent(information, evaluation, reasons, attention, width, height)) {
    init {
        manager.initialTime = 0.5f
    }
}
