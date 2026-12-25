package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly

internal object AgendaPresentation {
    fun key(type: AgendaType): String = when (type) {
        AgendaType.PROOF_OF_WORK -> "proofOfWork"
        AgendaType.PRAISE -> "praise"
        AgendaType.DENOUNCE -> "denounce"
        AgendaType.PRAISE_PARTY -> "praiseParty"
        AgendaType.DENOUNCE_PARTY -> "denounceParty"
        AgendaType.REQUEST -> "request"
        AgendaType.PROMISE -> "promise"
        AgendaType.NOMINATE -> "nominate"
        AgendaType.BUDGET_PROPOSAL -> "budgetProposal"
        AgendaType.APPOINT_MEETING -> "scheduleMeeting"
        AgendaType.FIRE_MANAGER -> "fireManager"
        AgendaType.POLICY_CHANGE -> "policyChange"
    }

    fun title(agenda: MeetingAgenda): String = ReadOnly.prop("NewAgendaUI-${key(agenda.type)}")

    fun description(agenda: MeetingAgenda): String =
        ReadOnly.prop("NewAgendaUI-${key(agenda.type)}-desc")

    fun subject(agenda: MeetingAgenda): String? =
        agenda.subjectParams["character"]?.let(ReadOnly::charProp)
            ?: agenda.subjectParams["party"]?.let {
                ReadOnly.getAllPropsFromBundle("ui").getProperty(it, it)
            }
            ?: agenda.subjectParams["policy"]?.let { ReadOnly.prop("policy-$it") }
}
