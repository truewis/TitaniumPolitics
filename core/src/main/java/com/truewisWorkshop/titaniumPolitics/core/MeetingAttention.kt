package com.titaniumPolitics.game.core

internal enum class AttentionReason {
    INTERESTING, BORING, OPPOSITION, REJECTION, INTERCEPTION, MINIMUM, MAXIMUM
}

internal data class AttentionContribution(val amount: Int, val reason: AttentionReason)

internal data class AttentionPreview(
    val before: Int,
    val after: Int,
    val reasons: List<AttentionContribution>
) {
    val change: Int get() = after - before
}

internal object MeetingAttention {
    fun agendaChange(type: AgendaType): Int = when (type) {
        AgendaType.DENOUNCE, AgendaType.DENOUNCE_PARTY, AgendaType.FIRE_MANAGER -> 1
        else -> -1
    }

    fun informationChange(type: AgendaType, effectivity: Int, rejected: Boolean): Int =
        informationContributions(type, effectivity, rejected).sumOf { it.amount }

    fun agendaPreview(before: Int, type: AgendaType?, intercept: Boolean = false): AttentionPreview {
        val reasons = mutableListOf<AttentionContribution>()
        var attention = before
        if (intercept) {
            attention = apply(before, listOf(AttentionContribution(1, AttentionReason.INTERCEPTION)), reasons)
        }
        if (type != null) {
            attention = apply(attention, listOf(agendaContribution(type)), reasons)
        }
        return AttentionPreview(before, attention, reasons)
    }

    fun informationPreview(before: Int, agenda: MeetingAgenda, effectivity: Int): AttentionPreview {
        val rejected = agenda.persuasiveness > agenda.rejectThreshold &&
            agenda.persuasivenessAfter(effectivity) <= agenda.rejectThreshold
        val contributions = informationContributions(agenda.type, effectivity, rejected)
        val reasons = mutableListOf<AttentionContribution>()
        return AttentionPreview(before, apply(before, contributions, reasons), reasons)
    }

    private fun informationContributions(type: AgendaType, effectivity: Int, rejected: Boolean) = buildList {
        add(agendaContribution(type))
        if (effectivity < 0) add(AttentionContribution(1, AttentionReason.OPPOSITION))
        if (rejected) add(AttentionContribution(1, AttentionReason.REJECTION))
    }

    private fun agendaContribution(type: AgendaType): AttentionContribution {
        val amount = agendaChange(type)
        return AttentionContribution(amount, if (amount > 0) AttentionReason.INTERESTING else AttentionReason.BORING)
    }

    private fun apply(before: Int, contributions: List<AttentionContribution>, reasons: MutableList<AttentionContribution>): Int {
        reasons.addAll(contributions)
        val total = before + contributions.sumOf { it.amount }
        val after = total.coerceIn(0, 4)
        if (total != after) {
            reasons += AttentionContribution(after - total, if (total < 0) AttentionReason.MINIMUM else AttentionReason.MAXIMUM)
        }
        return after
    }
}
