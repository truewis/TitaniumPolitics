package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.Files
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Container
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Skin
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable
import com.badlogic.gdx.scenes.scene2d.utils.Drawable
import com.titaniumPolitics.game.ui.widget.SegmentedValueUI
import ktx.scene2d.Scene2DSkin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class AttentionMeterUITest {
    @Test
    fun meterAlwaysHasFourSegmentsAndRetainsItsFlameActor() {
        val previousFiles = Gdx.files
        val skinField = Scene2DSkin::class.java.getDeclaredField("skin").apply { isAccessible = true }
        val previousSkin = skinField.get(null)
        Gdx.files = Proxy.newProxyInstance(Files::class.java.classLoader, arrayOf(Files::class.java)) { _, _, _ -> null } as Files
        val skin = Skin().apply { add("white-pixel", BaseDrawable(), Drawable::class.java) }
        Scene2DSkin.defaultSkin = skin
        try {
            val meter = AttentionMeterUI()
            val flames = meter.children[1]
            assertEquals(Touchable.disabled, meter.touchable)
            for (attention in 0..4) {
                meter.setAttention(attention)
                assertSame(flames, meter.children[1])
                val container = meter.children[0] as Container<*>
                val table = container.actor as Table
                val segments = table.cells[0].actor as SegmentedValueUI
                assertEquals(4, segments.cells.size)
                for (index in 0..3) {
                    val segment = segments.cells[index].actor as Stack
                    assertEquals(if (index < attention) 2 else 1, segment.children.size)
                    if (index < attention) {
                        val filled = segment.children[1] as Stack
                        val coloredTable = filled.children[1] as Table
                        assertEquals(ATTENTION_COLOR, (coloredTable.cells[0].actor as Image).color)
                    }
                }
                assertEquals(ATTENTION_METER_WIDTH, segments.prefWidth, 0.0001f)
                assertEquals(20f, segments.prefHeight, 0.0001f)
            }
        } finally {
            skinField.set(null, previousSkin)
            Gdx.files = previousFiles
            skin.dispose()
        }
    }

    @Test
    fun flamesBeginAtThreeAndBecomeStrongerAtFour() {
        assertEquals(0, attentionFlameCount(0))
        assertEquals(0, attentionFlameCount(2))
        assertTrue(attentionFlameCount(3) > 0)
        assertTrue(attentionFlameCount(4) > attentionFlameCount(3))

        val initial = attentionFlame(0, 0f, 3)
        val later = attentionFlame(0, 0.5f, 3)
        assertTrue(later.y > initial.y)
        assertTrue(later.alpha < initial.alpha)
        assertTrue(attentionFlame(0, 0.5f, 4).y > later.y)
    }
}
