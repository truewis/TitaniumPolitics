package com.titaniumPolitics.game.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NewQuestTrackerTest {
    @Test
    fun newQuestsRemainMarkedUntilSelectedOrClosed() {
        val tracker = NewQuestTracker()
        val first = Any()
        val second = Any()
        val whileOpen = Any()
        tracker.added(first)
        tracker.added(second)
        tracker.open()
        assertTrue(tracker.isNew(first))
        assertTrue(tracker.isNew(second))
        tracker.select(first)
        tracker.added(whileOpen)
        assertFalse(tracker.isNew(first))
        assertTrue(tracker.isNew(second))
        assertFalse(tracker.isNew(whileOpen))
        tracker.close()
        tracker.open()
        assertFalse(tracker.isNew(second))
        tracker.close()
        tracker.added(whileOpen)
        assertTrue(tracker.isNew(whileOpen))
    }
}
