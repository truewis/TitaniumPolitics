package com.titaniumPolitics.game.core

internal object MeetingAttention {
    fun agendaChange(type: AgendaType): Int = when (type) {
        AgendaType.DENOUNCE, AgendaType.DENOUNCE_PARTY, AgendaType.FIRE_MANAGER -> 1
        else -> -1
    }

    fun informationChange(type: AgendaType, effectivity: Int, rejected: Boolean): Int =
        agendaChange(type) + (if (effectivity < 0) 1 else 0) + (if (rejected) 1 else 0)
}
