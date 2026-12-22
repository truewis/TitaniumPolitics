package com.titaniumPolitics.game.ui.widget

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.ReadOnly
import ktx.scene2d.KTable
import ktx.scene2d.Scene2DSkin.defaultSkin
import ktx.scene2d.Scene2DSkin

class VoteSupportBarUI(val candidateName: String) : Table(defaultSkin), KTable {
    val bar = MeterUI()
    val nameLabel = Label(ReadOnly.charProp(candidateName), Scene2DSkin.defaultSkin, "docTitle")
    val supportLabel = Label("", Scene2DSkin.defaultSkin, "docTitle")

    init {
        nameLabel.apply {
            setFontScale(0.2f)
            setAlignment(Align.left)
            color = Color.WHITE
        }
        add(nameLabel).expandX().fillX()
        
        supportLabel.apply {
            setFontScale(0.2f)
            setAlignment(Align.right)
            color = Color.WHITE
        }
        add(supportLabel).expandX().fillX()
        
        this.row()
        
        add(bar).colspan(2).growX().height(40f)

        bar.cells.first().grow()
        bar.color = Color.BLUE
    }

    fun setValue(value: Float, percentage: Float = value * 100) {
        bar.setValue(value)
        supportLabel.setText("${String.format("%.1f", percentage)}%")
    }
}
