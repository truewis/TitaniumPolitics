package com.titaniumPolitics.game.ui

import com.titaniumPolitics.game.core.ReactionKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlayerStatusChangesTest {
    @Test
    fun tracksDisplayedValuesAndQueuesBothStats() {
        val changes = PlayerStatusChanges(80.9, 50.2)
        changes.update(80.1, 50.9)
        assertNull(changes.next())
        changes.update(79.9, 51.1)
        assertEquals(PlayerStatusChange(ReactionKind.HEALTH, -1), changes.next())
        assertEquals(PlayerStatusChange(ReactionKind.WILL, 1), changes.next())
        assertNull(changes.next())
    }

    @Test
    fun combinesConsecutiveChangesButPreservesDirectionAndOrder() {
        val changes = PlayerStatusChanges(90.0, 40.0)
        changes.update(89.0, 40.0)
        changes.update(87.0, 40.0)
        changes.update(88.0, 41.0)
        assertEquals(PlayerStatusChange(ReactionKind.HEALTH, -3), changes.next())
        assertEquals(PlayerStatusChange(ReactionKind.HEALTH, 1), changes.next())
        assertEquals(PlayerStatusChange(ReactionKind.WILL, 1), changes.next())
        assertNull(changes.next())
    }
}
