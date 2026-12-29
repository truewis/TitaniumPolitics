package com.titaniumPolitics.game.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.titaniumPolitics.game.ui.widget.attentionPreviewText
import java.util.Locale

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

    @Test
    fun proposalPreviewExplainsEachChangeAndClampInExecutionOrder() {
        val cappedInterception = MeetingAttention.agendaPreview(4, AgendaType.PRAISE, intercept = true)
        assertEquals(3, cappedInterception.after)
        assertEquals(
            listOf(
                AttentionContribution(1, AttentionReason.INTERCEPTION),
                AttentionContribution(-1, AttentionReason.MAXIMUM),
                AttentionContribution(-1, AttentionReason.BORING)
            ),
            cappedInterception.reasons
        )
        val existingAgenda = MeetingAttention.agendaPreview(1, null, intercept = true)
        assertEquals(2, existingAgenda.after)
        assertEquals(listOf(AttentionContribution(1, AttentionReason.INTERCEPTION)), existingAgenda.reasons)

        assertEquals(
            listOf(AttentionContribution(-1, AttentionReason.BORING), AttentionContribution(1, AttentionReason.MINIMUM)),
            MeetingAttention.agendaPreview(0, AgendaType.PRAISE).reasons
        )
    }

    @Test
    fun informationPreviewMatchesTheActualPersuasivenessAndAttentionRules() {
        for (type in AgendaType.values()) {
            for (attention in 0..4) {
                for (effect in -5..5) {
                    val agenda = MeetingAgenda(type, "speaker")
                    for (persuasiveness in agenda.rejectThreshold..agenda.passThreshold) {
                        agenda.persuasiveness = persuasiveness
                        val preview = MeetingAttention.informationPreview(attention, agenda, effect)
                        agenda.applyPersuasivenessDelta("speaker", effect)
                        val rejected = persuasiveness > agenda.rejectThreshold && agenda.isRejected()
                        val expected = (attention + MeetingAttention.informationChange(type, effect, rejected))
                            .coerceIn(0, 4)
                        assertEquals(expected, preview.after, "$type $attention $persuasiveness $effect")
                        assertEquals(preview.change, preview.reasons.sumOf { it.amount })
                    }
                }
            }
        }
    }

    @Test
    fun informationPreviewExplainsRejectionOnlyWhenCrossingThreshold() {
        val agenda = MeetingAgenda(AgendaType.DENOUNCE, "speaker")
        val preview = MeetingAttention.informationPreview(3, agenda, -1)
        assertEquals(
            listOf(
                AttentionContribution(1, AttentionReason.INTERESTING),
                AttentionContribution(1, AttentionReason.OPPOSITION),
                AttentionContribution(1, AttentionReason.REJECTION),
                AttentionContribution(-2, AttentionReason.MAXIMUM)
            ),
            preview.reasons
        )
        agenda.persuasiveness = agenda.rejectThreshold
        assertEquals(false, MeetingAttention.informationPreview(0, agenda, -1).reasons.any {
            it.reason == AttentionReason.REJECTION
        })
    }

    @Test
    fun previewTextLocalizesSignedReasons() {
        val originalLocale = ReadOnly.currentLocale
        try {
            val preview = MeetingAttention.agendaPreview(4, AgendaType.PRAISE, intercept = true)
            ReadOnly.setLocale(Locale.ENGLISH)
            assertEquals(
                "Expected attention change: -1\n{COLOR=BLUE}+1  Interrupting the speaker\n" +
                    "{COLOR=RED}-1  Attention cannot exceed four\n{COLOR=RED}-1  Boring agenda",
                attentionPreviewText(preview)
            )
            ReadOnly.setLocale(Locale.KOREAN)
            val korean = attentionPreviewText(preview)
            assertTrue(korean.contains("{COLOR=BLUE}+1  발언 끼어들기"))
            assertTrue(korean.contains("{COLOR=RED}-1  관심도는 4를 초과할 수 없습니다"))
        } finally {
            ReadOnly.setLocale(originalLocale)
        }
    }
}
