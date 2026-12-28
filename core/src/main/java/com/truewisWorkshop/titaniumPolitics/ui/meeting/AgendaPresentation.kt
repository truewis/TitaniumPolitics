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

    fun targetCharacter(agenda: MeetingAgenda): String? =
        agenda.subjectParams["character"] ?: agenda.attachedRequest?.let { request ->
            request.action.sbjCharacter.takeIf { it in request.issuedTo } ?: request.issuedTo.singleOrNull()
        }

    fun subject(agenda: MeetingAgenda): String? =
        agenda.subjectParams["character"]?.let(ReadOnly::charProp)
            ?: agenda.subjectParams["party"]?.let {
                ReadOnly.getAllPropsFromBundle("ui").getProperty(it, it)
            }
            ?: agenda.subjectParams["policy"]?.let { ReadOnly.prop("policy-$it") }

    fun resolutionDescription(agenda: MeetingAgenda, passed: Boolean): String = buildList {
        add(title(agenda) + (subject(agenda)?.let { " ($it)" } ?: ""))
        agenda.attachedRequest?.let { request ->
            add(ReadOnly.prop("AgendaResolution-requestDetails").format(
                request.issuedTo.sorted().joinToString { ReadOnly.charProp(it) },
                ReadOnly.prop(request.action::class.simpleName!!),
                ReadOnly.placeProp(request.action.tgtPlace)
            ))
        }
        add(ReadOnly.prop(if (passed) "AgendaResolution-effect-${key(agenda.type)}" else "AgendaResolution-rejectedEffect"))
        add(ReadOnly.prop(if (passed) "AgendaResolution-passedWill" else "AgendaResolution-rejectedWill"))
    }.joinToString("\n")
}
