package com.titaniumPolitics.game.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TaskWindowTest {
    @Test
    fun keepsAtMostFiveRowsIncludingOutgoingRows() {
        val quests = (1..7).toList()
        assertEquals(listOf(1, 2, 3, 4), taskWindow(quests.take(4), 0))
        assertEquals(listOf(1, 2, 3, 4, 5), taskWindow(quests, 0))
        assertEquals(listOf(1, 2, 3, 4), taskWindow(quests, 1))
        assertEquals(emptyList<Int>(), taskWindow(quests, 5))
    }
}
