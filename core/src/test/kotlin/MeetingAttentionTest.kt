package com.titaniumPolitics.game.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MeetingAttentionTest {
    @Test
    fun onlyDenouncementsAndDismissalsAreInteresting() {
        val interesting = setOf(AgendaType.DENOUNCE, AgendaType.DENOUNCE_PARTY, AgendaType.FIRE_MANAGER)
        AgendaType.values().forEach { type ->
            assertEquals(if (type in interesting) 1 else -1, MeetingAttention.agendaChange(type), type.name)
        }
    }

    @Test
    fun informationCombinesClassificationOppositionAndRejection() {
        assertEquals(-1, MeetingAttention.informationChange(AgendaType.PRAISE, 2, false))
        assertEquals(0, MeetingAttention.informationChange(AgendaType.PRAISE, -2, false))
        assertEquals(1, MeetingAttention.informationChange(AgendaType.PRAISE, -2, true))
        assertEquals(1, MeetingAttention.informationChange(AgendaType.DENOUNCE, 2, false))
        assertEquals(2, MeetingAttention.informationChange(AgendaType.DENOUNCE, -2, false))
        assertEquals(3, MeetingAttention.informationChange(AgendaType.DENOUNCE, -2, true))
    }
}
