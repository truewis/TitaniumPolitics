package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.gameActions.*
import kotlinx.serialization.Serializable

@Serializable
class AttendDivisionElectionRoutine(override val meetingName: String) : MeetingRoutine() {
    var try_support_nomination = 0

    init {
        priority = PRIORITY_MEETING
    }

    override fun newIMeetingRoutineCondition(
        name: String,
        place: String,
        subroutines: List<Routine>
    ): IMeetingRoutine? {
        if (meeting.currentSpeaker != name || try_support_nomination != 0) return null
        if (meeting.nominationFinishedTime == null && electionNominee(name) != null) return null
        val current = meeting.currentAgenda?.takeIf { it.type == AgendaType.NOMINATE }
            ?.subjectParams?.get("character") ?: return null
        val preferred = meeting.agendas.asSequence()
            .filter { it.type == AgendaType.NOMINATE }
            .mapNotNull { it.subjectParams["character"] }
            .filter { it != name }
            .maxByOrNull { gState.getMutuality(name, it) } ?: return null
        try_support_nomination += 1
        return AddInfoToAgendaRoutine(support = current == preferred)
    }

    override fun executeInMeeting(name: String, place: String): GameAction {
        //If not speaker, wait if the mutuality to the speaker is high. Otherwise, if possible, interrupt the speaker.
        if (meeting.currentSpeaker != name) {
            return interceptCondition(name, place)
        } else //If it is my turn to speak
        {

            //0. Execute a command if there is any. Here, we can move to the place actively if the command is not in the current place.
            //If there is a command that is within the set time window, issued party is trusted enough, and seems to be executable at some place(AvailableActions), start execution routine.
            //Note that the command may not be valid even if it in AvailableActions list. For example, if the character is already at the place, move command is not valid.
            executeRequestInMeeting(name, place)?.let { return it }

            //1.Nominate the person with the highest mutuality, if not nominated yet.
            val nominee = electionNominee(name)
            if (meeting.nominationFinishedTime == null && nominee != null) {
                NewAgenda(name, place, gState).also {
                    it.agenda =
                        MeetingAgenda(
                            AgendaType.NOMINATE,
                            author = name,
                            subjectParams = hashMapOf("character" to nominee)
                        )
                    if (it.isValid())
                        return it
                }
            }
            //otherwise, support the nominee.


//If nothing else to talk about, end the speech. The next speaker is the character with the highest mutuality.
            val nextSpeaker = meeting.currentCharacters.minus(name)
                .maxByOrNull { gState.getMutuality(name, it) }
                ?: return EndMeeting(name, place)
            return EndSpeech(name, place, nextSpeaker, gState)
        }

        //TODO: do something in the meeting. Leave the meeting if nothing to do.

    }
}
