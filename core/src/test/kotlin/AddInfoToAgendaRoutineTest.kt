package com.titaniumPolitics.game.core.NPCRoutines

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AddInfoToAgendaRoutineTest {
    @Test
    fun completedRoutineDoesNotReevaluateTheMeeting() {
        val routine = AddInfoToAgendaRoutine(true)
        routine.success()
        assertNull(routine.newRoutineCondition("speaker", "place", emptyList()))
    }

    @Test
    fun selectsStrongestEvidenceInRequestedDirection() {
        val effectivities = listOf(
            "weak-support" to 2,
            "strong-support" to 8,
            "weak-opposition" to -3,
            "strong-opposition" to -9,
            "neutral" to 0
        )

        assertEquals("strong-support", selectBestInformation(effectivities, support = true))
        assertEquals("strong-opposition", selectBestInformation(effectivities, support = false))
        assertNull(selectBestInformation(listOf("neutral" to 0), support = true))
        assertNull(selectBestInformation(listOf("neutral" to 0), support = false))
    }
}
