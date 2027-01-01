package com.titaniumPolitics.game.core

object ProgressionKeys {
    const val EXAMINE_HR = "Examine-HR"
    const val EXAMINE_APPARATUS = "Examine-Apparatus"
    const val EXAMINE_RESOURCES = "Examine-Resources"
    val EXAMINE_ANY = setOf(EXAMINE_HR, EXAMINE_APPARATUS, EXAMINE_RESOURCES)

    const val NEW_AGENDA_PROOF_OF_WORK = "NewAgenda-ProofOfWork"
    const val NEW_AGENDA_DENOUNCE = "NewAgenda-Denounce"
    const val NEW_AGENDA_PRAISE_PARTY = "NewAgenda-PraiseParty"
    const val NEW_AGENDA_DENOUNCE_PARTY = "NewAgenda-DenounceParty"
    const val NEW_AGENDA_PROMISE = "NewAgenda-Promise"
    const val NEW_AGENDA_APPOINT_MEETING = "NewAgenda-AppointMeeting"
    const val NEW_AGENDA_NOMINATE = "NewAgenda-Nominate"
    const val NEW_AGENDA_POLICY_CHANGE = "NewAgenda-PolicyChange"
    val NEW_AGENDA_ANY = setOf(
        NEW_AGENDA_PROOF_OF_WORK,
        NEW_AGENDA_DENOUNCE,
        NEW_AGENDA_PRAISE_PARTY,
        NEW_AGENDA_DENOUNCE_PARTY,
        NEW_AGENDA_PROMISE,
        NEW_AGENDA_APPOINT_MEETING,
        NEW_AGENDA_NOMINATE,
        NEW_AGENDA_POLICY_CHANGE,
    )
}
