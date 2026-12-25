package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.Files
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.ui.Table
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class ElectionBarLayoutTest {
    @Test
    fun barsAreLaidOutAsSeparateSizedTableRows() {
        val previousFiles = Gdx.files
        Gdx.files = Proxy.newProxyInstance(Files::class.java.classLoader, arrayOf(Files::class.java)) { _, _, _ -> null } as Files
        try {
            val table = Table()
            val bars = List(3) { Actor() }
            layoutElectionBars(table, bars)
            table.setSize(400f, 400f)
            table.validate()

            assertEquals(3, table.cells.size)
            bars.forEach { bar ->
                assertTrue(bar.parent === table)
                assertEquals(300f, bar.width)
                assertEquals(90f, bar.height)
            }
            assertTrue(bars[0].y > bars[1].y && bars[1].y > bars[2].y)
        } finally {
            Gdx.files = previousFiles
        }
    }
}
