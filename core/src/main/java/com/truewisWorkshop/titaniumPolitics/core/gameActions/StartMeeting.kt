package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.Character
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.NonPlayerAgent
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable

@Serializable
data class StartMeeting(override val sbjCharacter: String, override val tgtPlace: String) : GameAction() {
    constructor(sbjCharacter: String, tgtPlace: String, gameState: GameState) : this(sbjCharacter, tgtPlace) {
        injectParent(gameState)
    }

    val targetMeeting
        get() =
            parent.scheduledMeetings.filter {
                it.value.isValidTimeToStart(parent.time)
                        && it.value.place == tgtPlace
            }
                .filter { !parent.ongoingMeetings.containsKey(it.key) }
                .filter { it.value.scheduledCharacters.contains(sbjCharacter) }
                .filter {
                    it.value.type != Meeting.MeetingType.DIVISION_DAILY_CONFERENCE ||
                        parent.parties[it.value.involvedParty]?.leader == sbjCharacter
                }.keys.firstOrNull()

    override fun chooseParams() {

    }

    //Also refer to Talk.execute()
    override fun execute() {
        val oldTgtMeeting = this.targetMeeting
        parent.addOngoingMeeting(parent.scheduledMeetings[oldTgtMeeting]!!)
        parent.removeScheduledMeeting(oldTgtMeeting!!)
        parent.ongoingMeetings[oldTgtMeeting]!!.currentCharacters.add(sbjCharacter)
        // Interrupt other required characters and add them to the meeting.
        val meeting = parent.ongoingMeetings[oldTgtMeeting]!!
        meeting.currentSpeaker = sbjCharacter
        val partyIntegrity = parent.parties[meeting.involvedParty]?.integrity?.toInt() ?: 0
        meeting.initializeAttention((sbjCharObj.will * sbjCharObj.stats.pScale).toInt() + partyIntegrity)
        meeting.startTime = parent.time
        val requiredCharacters = meeting.scheduledCharacters.intersect(tgtPlaceObj.characters)
            .filter { s -> parent.characters[s]!!.currentMeeting == null /*Forcing characters out of meetings causes bunch of problems, such as missing speaker. Don't do this.*/ }
        requiredCharacters.forEach {
            parent.characters[it]!!.frozen = 1 //Force them to join the meeting.
            parent.ongoingMeetings[oldTgtMeeting]!!.currentCharacters.add(it)
            Logger.write(
                "Interrupt: $it is forced to join by $sbjCharacter starting the meeting.",
                Logger.LogLevel.INFO
            )
        }
        if (meeting.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION) {
            meeting.currentCharacters
                .filter { it in meeting.scheduledCharacters }
                .forEach { attendee ->
                    (parent.nonPlayerAgents[attendee] as? NonPlayerAgent)
                        ?.ensureElectionMeetingRoutine(meeting)
                }
        }
        Logger.write(
            "Meeting $oldTgtMeeting started by $sbjCharacter at ${parent.time} in $tgtPlace.",
            Logger.LogLevel.INFO
        )
        super.execute()

    }

    override fun isValid(): Boolean {
        if (sbjCharObj.type == Character.Type.ANON)
            return false
        if (sbjCharObj.currentMeeting != null) {
            Logger.write(
                "Cannot start a meeting $targetMeeting while already in one: ${sbjCharObj.currentMeeting}",
                Logger.LogLevel.ERROR
            )
            return false
        }
        return targetMeeting != null &&
                //Check if there are enough characters scheduled to attend the meeting.
                parent.scheduledMeetings[targetMeeting]!!.scheduledCharacters.intersect(parent.places[tgtPlace]!!.characters.filter { s -> parent.characters[s]!!.currentMeeting == null }).size >= 2 &&
                (parent.scheduledMeetings[targetMeeting]!!.type != Meeting.MeetingType.DIVISION_LEADER_ELECTION || //Beware that division leader elections can only be started by the controller.
                        sbjCharacter == "ctrler")

        //Division conferences are opened by the division leader; other scheduled meetings remain flexible.
    }

}