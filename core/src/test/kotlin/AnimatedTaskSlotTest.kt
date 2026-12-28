package com.titaniumPolitics.game.ui

import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Widget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnimatedTaskSlotTest {
    @Test
    fun entranceSlidesAndExpandsTheRow() {
        val highlight = Actor()
        val content = content(highlight)
        val slot = AnimatedTaskSlot(content, highlight) {}
        assertEquals(0f, slot.prefHeight, 0.001f)
        slot.act(0.175f)
        slot.setSize(200f, slot.prefHeight)
        slot.layout()
        assertEquals(50f, slot.prefHeight, 0.001f)
        assertEquals(100f, content.x, 0.001f)
        assertEquals(0.5f, slot.color.a, 0.001f)
        slot.act(0.175f)
        slot.setSize(200f, slot.prefHeight)
        slot.layout()
        assertEquals(100f, slot.prefHeight, 0.001f)
        assertEquals(0f, content.x, 0.001f)
    }

    @Test
    fun outcomesBlinkThreeTimesBeforeFadingAndRemoving() {
        for (success in listOf(true, false)) {
            val highlight = Actor()
            var removed = false
            val slot = AnimatedTaskSlot(content(highlight), highlight) { removed = true }
            slot.act(0.35f)
            slot.remove(success)
            assertTrue(slot.removing)
            assertEquals(if (success) 0.1f else 0.85f, highlight.color.r, 0.001f)
            assertEquals(if (success) 0.8f else 0.1f, highlight.color.g, 0.001f)
            var flashes = 0
            var wasBright = false
            repeat(40) {
                slot.act(0.07f)
                val bright = highlight.color.a >= 0.69f
                if (bright && !wasBright) flashes++
                wasBright = bright
            }
            assertEquals(3, flashes)
            assertTrue(removed)
            assertEquals(0f, slot.prefHeight, 0.001f)
        }
    }

    @Test
    fun removalWithoutOutcomeDoesNotFlash() {
        val highlight = Actor()
        var removed = false
        val slot = AnimatedTaskSlot(content(highlight), highlight) { removed = true }
        slot.act(0.35f)
        slot.remove(null)
        slot.act(0.2f)
        assertFalse(removed)
        assertEquals(0f, highlight.color.a, 0.001f)
        slot.act(0.2f)
        slot.act(0f)
        assertTrue(removed)
    }

    @Test
    fun resolutionCanReplaceAnInProgressUnclassifiedRemoval() {
        val highlight = Actor()
        var removed = false
        val slot = AnimatedTaskSlot(content(highlight), highlight) { removed = true }
        slot.act(0.35f)
        slot.remove(null)
        slot.act(0.1f)
        slot.remove(true)
        assertEquals(100f, slot.prefHeight, 0.001f)
        slot.act(0.14f)
        assertEquals(0.7f, highlight.color.a, 0.001f)
        repeat(30) { slot.act(0.1f) }
        assertTrue(removed)
    }

    private fun content(highlight: Actor) = Stack().apply {
        highlight.color.a = 0f
        add(highlight)
        add(object : Widget() {
            override fun getPrefHeight() = 100f
        })
    }
}
