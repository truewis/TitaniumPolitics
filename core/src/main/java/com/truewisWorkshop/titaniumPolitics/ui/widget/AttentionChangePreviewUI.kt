package com.titaniumPolitics.game.ui.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.AttentionPreview
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.meeting.ATTENTION_COLOR
import ktx.scene2d.Scene2DSkin.defaultSkin

internal fun attentionPreviewText(preview: AttentionPreview): String = buildString {
    val delta = if (preview.change > 0) "+${preview.change}" else preview.change.toString()
    append(ReadOnly.prop("AttentionPreview-title")).append(": ").append(delta)
    preview.reasons.forEach {
        val amount = if (it.amount > 0) "+${it.amount}" else it.amount.toString()
        val color = if (it.amount > 0) "{COLOR=BLUE}" else "{COLOR=RED}"
        append('\n').append(color).append(amount).append("  ")
            .append(ReadOnly.prop("AttentionPreview-${it.reason.name.lowercase()}"))
    }
}

internal class AttentionChangePreviewUI(private val textColor: Color) : Table() {
    private var tooltip: SimpleTextTooltipUI? = null

    fun setPreview(preview: AttentionPreview?) {
        tooltip?.let { removeListener(it) }
        tooltip = null
        clearChildren()
        if (preview == null) return

        add(Label(ReadOnly.prop("AttentionPreview-title"), defaultSkin, "docTitle").apply {
            color = textColor
            setFontScale(0.2f)
            setAlignment(Align.center)
        }).padRight(8f)
        add(SegmentedValueUI(preview.before, threshold = 4, fillColor = ATTENTION_COLOR))
        add(Label("→", defaultSkin, "docTitle").apply {
            color = textColor
            setFontScale(0.25f)
        }).padLeft(6f).padRight(6f)
        add(SegmentedValueUI(preview.after, threshold = 4, fillColor = ATTENTION_COLOR))
        tooltip = SimpleTextTooltipUI(attentionPreviewText(preview), colored = true).also { addListener(it) }
    }
}
