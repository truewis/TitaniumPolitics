package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.Files
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Table
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class AgendaStrengthLayoutTest {
    @Test
    fun unequalBarsTouchWithSeparatorCenteredOverTheJoin() {
        val previousFiles = Gdx.files
        Gdx.files = Proxy.newProxyInstance(Files::class.java.classLoader, arrayOf(Files::class.java)) { _, _, _ -> null } as Files
        try {
            val negative = Actor().apply { setSize(15f, 9f) }
            val positive = Actor().apply { setSize(45f, 9f) }
            val separator = Actor()
            val table = Table().apply {
                addAgendaStrengthBars(negative, positive, separator, 13f)
                pack()
            }
            assertEquals(negative.x + negative.width, positive.x, 0.001f)
            assertEquals(positive.x, separator.x + separator.width / 2f, 0.001f)
            assertTrue(separator.zIndex > positive.zIndex)
            assertEquals(60f, table.width, 0.001f)
        } finally {
            Gdx.files = previousFiles
        }
    }
}
