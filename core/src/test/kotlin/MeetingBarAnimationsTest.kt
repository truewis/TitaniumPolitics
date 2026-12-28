package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MeetingBarAnimationsTest {
    @Test
    fun evidenceAndAgendaAdvanceOneUnitAtATimeAcrossZero() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, -1, 2, "evidence", 3)

        assertEquals(-1, animations.agendaValue(agenda))
        assertEquals(0, animations.infoValue("evidence"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(0, animations.agendaValue(agenda))
        assertEquals(1, animations.infoValue("evidence"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(1, animations.agendaValue(agenda))
        assertEquals(2, animations.infoValue("evidence"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(2, animations.agendaValue(agenda))
        assertEquals(3, animations.infoValue("evidence"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(listOf(agenda), animations.advance(MeetingBarAnimations.STEP_SECONDS))
        assertNull(animations.agendaValue(agenda))
        assertNull(animations.infoValue("evidence"))
    }

    @Test
    fun rapidChangesAreQueuedAndResolvedAgendasRemainUntilFinished() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, 0, 2, "first", 2)
        animations.enqueue(agenda, 2, -1, "second", -3)

        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertEquals(2, animations.agendaValue(agenda))
        assertEquals(2, animations.infoValue("first"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertNull(animations.infoValue("first"))
        assertEquals(0, animations.infoValue("second"))
        assertTrue(animations.activeAgendas.any { it === agenda })
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(1, animations.agendaValue(agenda))
        assertEquals(-1, animations.infoValue("second"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 4)
        assertTrue(animations.activeAgendas.isEmpty())
        assertNull(animations.infoValue("second"))
    }

    @Test
    fun clearDropsPendingVisualState() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, 0, 1, "evidence", 1)
        animations.clear()
        assertTrue(animations.activeAgendas.isEmpty())
        assertNull(animations.infoValue("evidence"))
    }

    @Test
    fun evidenceContinuesAfterTheAgendaReachesItsClampedTarget() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, 2, 3, "evidence", 4)
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertEquals(3, animations.agendaValue(agenda))
        assertEquals(2, animations.infoValue("evidence"))
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertEquals(3, animations.agendaValue(agenda))
        assertEquals(4, animations.infoValue("evidence"))
        assertEquals(listOf(agenda), animations.advance(MeetingBarAnimations.STEP_SECONDS * 2))
    }

    @Test
    fun equalAgendasHaveIndependentAnimations() {
        val first = MeetingAgenda(AgendaType.PRAISE, "author")
        val second = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(first, 0, 1, null, null)
        animations.enqueue(second, 0, -2, null, null)
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(1, animations.agendaValue(first))
        assertEquals(-1, animations.agendaValue(second))
    }

    @Test
    fun newlyFilledSegmentsBounceAndPreviousSegmentsKeepOscillating() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, 0, 2, "evidence", 2)
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(0f, animations.agendaScales(agenda).getValue(1), 0.0001f)
        assertEquals(0f, animations.infoScales("evidence").getValue(1), 0.0001f)
        animations.advance(MeetingBarAnimations.BOUNCE_DURATION / 8f)
        assertEquals(1.2f, animations.agendaScales(agenda).getValue(1), 0.0001f)
        animations.advance(MeetingBarAnimations.BOUNCE_DURATION / 8f)
        assertEquals(0.9f, animations.agendaScales(agenda).getValue(1), 0.0001f)
        animations.advance(MeetingBarAnimations.STEP_SECONDS / 2f)
        assertEquals(0f, animations.agendaScales(agenda).getValue(2), 0.0001f)
        assertEquals(0.96f, animations.agendaScales(agenda).getValue(1), 0.0001f)
        animations.advance(MeetingBarAnimations.BOUNCE_DURATION)
        assertTrue(animations.activeAgendas.isEmpty())
    }

    @Test
    fun bounceSettlesThroughFourDiminishingOscillations() {
        val expected = listOf(0f, 1.2f, 0.9f, 1.07f, 0.96f, 1.025f, 0.985f, 1.008f, 1f)
        expected.forEachIndexed { index, scale ->
            assertEquals(scale, segmentBounceScale(MeetingBarAnimations.BOUNCE_DURATION * index / 8f), 0.0001f)
        }
        assertEquals(0.32f, MeetingBarAnimations.STEP_SECONDS, 0.0001f)
    }

    @Test
    fun delayedFramesPreserveIndependentSegmentAges() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, 0, 3, "evidence", -3)
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertEquals(0.96f, animations.agendaScales(agenda).getValue(1), 0.0001f)
        assertEquals(0f, animations.agendaScales(agenda).getValue(2), 0.0001f)
        assertEquals(0.96f, animations.infoScales("evidence").getValue(-1), 0.0001f)
        assertEquals(0f, animations.infoScales("evidence").getValue(-2), 0.0001f)
    }

    @Test
    fun removingFilledSegmentsDoesNotTriggerBounce() {
        val agenda = MeetingAgenda(AgendaType.PRAISE, "author")
        val animations = MeetingBarAnimations()
        animations.enqueue(agenda, -2, 1, null, null)
        animations.advance(MeetingBarAnimations.STEP_SECONDS * 2)
        assertEquals(0, animations.agendaValue(agenda))
        assertTrue(animations.agendaScales(agenda).isEmpty())
        animations.advance(MeetingBarAnimations.STEP_SECONDS)
        assertEquals(0f, animations.agendaScales(agenda).getValue(1), 0.0001f)
    }
}
