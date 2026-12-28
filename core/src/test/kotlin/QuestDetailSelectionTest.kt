package com.titaniumPolitics.game.ui

import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class QuestDetailSelectionTest {
    @Test
    fun focusAndRefreshKeepTheRelevantQuestSelected() {
        val first = Quest("First", "First details")
        val second = Quest("Second", "Second details")
        val updatedSecond = Quest("Second", "Updated details")
        val quests = listOf(first, updatedSecond)

        assertSame(updatedSecond, selectQuest(quests, second, first))
        assertSame(updatedSecond, selectQuest(quests, null, second))
        assertSame(first, selectQuest(listOf(first), null, second))
        assertNull(selectQuest(emptyList(), null, second))
    }
}
