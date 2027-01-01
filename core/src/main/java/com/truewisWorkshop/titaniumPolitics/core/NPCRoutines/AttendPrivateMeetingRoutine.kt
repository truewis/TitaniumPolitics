package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.*
import com.titaniumPolitics.game.core.gameActions.*
import kotlinx.serialization.Serializable

/**
 * A routine that attends a private meeting.
 * If the meeting is scheduled, the character will move to the place of the meeting and wait for it to start.
 * If the meeting is not scheduled, the character will try to find the character to meet and start talking.
 * If the character is already in a meeting, the character will try to participate in the meeting.
 * This is only meeting routine that can be used for any meeting type.
 * The routine ends when the meeting ends or the character leaves the meeting.
 * If the meeting is scheduled, but does not exist, the routine fails.
 * If the character cannot find the character to meet, the routine fails.
 */
@Serializable
class AttendPrivateMeetingRoutine(
    val toWho: String? = null, val agenda: MeetingAgenda? = null,
    val scheduledMeetingName: String? = null,
    val talkOrigin: String? = null
) : MeetingRoutine() {
    init {
        priority = PRIORITY_MEETING
    }

    private var hasUnresolvedAgenda = agenda != null
    private var tradeAsked = false
    private var tradeCounterHandedOff = false
    private var tradeAccepted = false
    private var tradeAcceptanceAnnounced = false
    private var tradeSellerFollowupRequested = false
    // Store the meeting name when this routine becomes active. If the meeting name
    // changes afterwards, the routine should terminate.
    private var initialMeetingName: String? = null
    override val meetingName: String
        get() = scheduledMeetingName
            ?: gState.ongoingMeetings.filter { toWho in it.value.currentCharacters }.keys.firstOrNull()
            ?: "NonExistentMeeting" //The meeting does not exist yet, so newRoutineCondition will return null.

    /**
     * Whether the character has tried to add information to the agenda corresponding to the index in this meeting at least once.
     */
    val tryAddInfoAgenda = hashMapOf<Int, Boolean>()
    override fun newIMeetingRoutineCondition(
        name: String,
        place: String,
        subroutines: List<Routine>
    ): IMeetingRoutine? {
        if (meeting.currentSpeaker != name || subroutines.isNotEmpty()) return null
        if (hasUnresolvedAgenda)
            return null //until my agenda is resolved, don't engage in other topics.
        if (agenda?.attachedRequest?.origin == BuyRoutine.TRADE_ORIGIN ||
            (!tradeCounterHandedOff && tradeRequestFor(name) != null)
        ) return null
        supportProofOfWork(name)?.let { return it }
        //If there is a current agenda from someone I like, try to support it.
        //If there is a current agenda from someone I dislike, try to oppose it.
        meeting.currentAgenda?.apply {
            val relationToAuthor = gState.getMutNorm(name, this.author)
            if (author == name || relationToAuthor > 0.1 || relationToAuthor < -0.1) {
                val agendaKey = this.hashCode()
                if (tryAddInfoAgenda[agendaKey] != true) {
                    tryAddInfoAgenda[agendaKey] = true
                    return AddInfoToAgendaRoutine(
                        support = author == name || relationToAuthor > 0.1,
                        meetingName = gState.meetingName(meeting)
                    )
                }
            }
        }
        return null
    }

    private fun condition(name: String): Boolean {
        val currentMeeting = gState.characters[name]!!.currentMeeting
        // If the meetingName has changed since this routine started, terminate.
        if (initialMeetingName != null && meetingName != initialMeetingName) return true
        if (currentMeeting == null) {
            return hasAttended //The routine should end iff the meeting has finished.
        } else {
            if (toWho?.let { it !in currentMeeting.currentCharacters } == true) {
                return true //The character has been transferred to another meeting.
            }
            if (scheduledMeetingName?.let { it != gState.meetingName(currentMeeting) }
                    ?: false)//The character has been transferred to another meeting, if there was a scheduled meeting name provided.
                return true
            //if (meeting.time + 1800 / ReadOnly.DT >= gState.time) false //For talks, we don't wait until the meeting has happened for 30 minutes.
            return false

        }
    }

    override fun meetingControl(name: String, place: String): Routine? {
        // Record the meeting name when this routine first starts so we can detect
        // later if the meeting name changes and terminate the routine.
        if (initialMeetingName == null) {
            initialMeetingName = meetingName.takeUnless { it == "NonExistentMeeting" }
        }
        //////////////////////Routine End Condition Check/////////////////////////
        if (condition(name)) {
            if (hasAttended && !hasUnresolvedAgenda) return success() else return failed()
        }
        if (gState.characters[name]!!.currentMeeting?.let { gState.meetingName(it) } == meetingName) {
            hasAttended = true
        }
        //////////////////////////////////////////////////////////////////////////
        //If there is no ongoing meeting, check if there is a scheduled meeting with the specified name or the character to meet.
        //If neither is specified, this routine fails.
        if (gState.characters[name]!!.currentMeeting == null) {
            if (scheduledMeetingName != null) {
                if (gState.scheduledMeetings[scheduledMeetingName] == null) {
                    return failed()
                    //Scheduled meeting name exists but the meeting does not exist. Either the meeting was cancelled or it is already over. Fail the routine.
                }
                val mtPlace = gState.scheduledMeetings[scheduledMeetingName]!!.place //
                return if (mtPlace != place)
                    MoveRoutine(mtPlace)
                else null //Turn to execute
                //TODO: Convert to information handling.
            } else if (toWho != null) {
                //Check if I am in the same place as the character to meet.
                gState.activeCharacters[toWho]?.place?.let { mtPlace ->
                    if (mtPlace.name == place)
                        return null //Turn to execute
                }
//                If toWho is in the same place but unconscious, fail the routine.
                gState.unconsciousCharacters[toWho]?.place?.let { mtPlace ->
                    if (mtPlace.name == place)
                        return failed()
                }
                return FindCharacterRoutine(toWho) // If this fails, MeetingRoutine onSubroutineFail will handle it.
            }
            throw Exception("Either scheduledMeetingName or toWho must be provided.")
        }
        return null
    }

    override fun executeInMeeting(name: String, place: String): GameAction {
        if (hasUnresolvedAgenda && agenda != null && meeting.agendas.any { it === agenda || it == agenda }) {
            hasUnresolvedAgenda = false
        }
        val ownTrade = agenda?.takeIf { it.attachedRequest?.origin == BuyRoutine.TRADE_ORIGIN }
        if (ownTrade != null && !hasUnresolvedAgenda) {
            return negotiateTrade(name, place, ownTrade)
        }
        if (meeting.currentSpeaker != name) {
            if (!tradeCounterHandedOff && tradeRequestFor(name) != null &&
                meeting.startTime + 2 * ReadOnly.IDTH > gState.time
            ) return Wait(name, place)
            if (sharedMeetingEndCondition()) //Leave the meeting if it is boring or it is getting too long.
                return LeaveMeeting(name, place)
            return interceptCondition(name, place, agenda.takeIf { hasUnresolvedAgenda })
        } else {
            //If it is my turn to speak
            //Check if I had an intention
            if (agenda != null && hasUnresolvedAgenda) {
                NewAgenda(name, place, gState).also {
                    it.agenda = agenda
                    if (it.isValid()) {
                        hasUnresolvedAgenda = false
                        println("$name proposed an agenda: ${it.agenda}")
                        return it
                    }
                }
            } else {
                //No particular intention
                val trade = tradeRequestFor(name)
                if (trade != null && !tradeCounterHandedOff) {
                    val buyer = trade.attachedRequest!!.issuedBy.singleOrNull()
                    if (buyer != null && buyer in meeting.currentCharacters) {
                        if (tradeCounterofferFor(buyer, name) == null) {
                            matchRequests(name, place)?.let { return it }
                        }
                        tradeCounterHandedOff = true
                        return EndSpeech(name, place, buyer, gState)
                    }
                }

                //0. Execute a command if there is any. Here, we can move to the place actively if the command is not in the current place.
                //If there is a command that is within the set time window, issued party is trusted enough, and seems to be executable at some place(AvailableActions), start execution routine.
                //Note that the command may not be valid even if it in AvailableActions list. For example, if the character is already at the place, move command is not valid.
                executeRequestInMeeting(name, place)?.let { return it }

                proposeProofOfWork(name, place)?.let { return it }

                //If there is a new request issued to me, and there is no matching request from me, try to match it.
                val reqAgendas = meeting.agendas.filter { it.type == AgendaType.REQUEST }
                if (reqAgendas.any { name in it.attachedRequest!!.issuedTo } && reqAgendas.none { name in it.attachedRequest!!.issuedBy }) {
                    matchRequests(name, place)?.let { return it }
                }
                gossip(this.gState, name, place)?.also { return it }
            }

            endMeetingIfLowAttention(name, place)?.let { return it }
            return EndSpeech(
                name, place, meeting.currentCharacters.minus(name)
                    .maxByOrNull { gState.getMutuality(name, it) }!!,
                gState
            )
        }
    }

    private fun tradeRequestFor(seller: String): MeetingAgenda? =
        meeting.agendas.firstOrNull {
            it.attachedRequest?.let { request ->
                request.origin == BuyRoutine.TRADE_ORIGIN && seller in request.issuedTo
            } == true
        }

    private fun tradeCounterofferFor(buyer: String, seller: String): MeetingAgenda? =
        meeting.agendas.firstOrNull {
            it.attachedRequest?.let { request ->
                request.origin == BuyRoutine.COUNTEROFFER_ORIGIN &&
                    request.issuedBy == setOf(seller) && request.issuedTo == setOf(buyer)
            } == true
        }

    private fun negotiateTrade(name: String, place: String, original: MeetingAgenda): GameAction {
        val seller = original.attachedRequest!!.issuedTo.single()
        if (meeting.currentSpeaker != name) {
            if (meeting.startTime + 2 * ReadOnly.IDTH <= gState.time) return LeaveMeeting(name, place)
            return Wait(name, place)
        }
        if (!tradeAsked && seller in meeting.currentCharacters) {
            tradeAsked = true
            return EndSpeech(name, place, seller, gState).apply { speechKey = "Trade-AskCounteroffer" }
        }

        val counteroffer = tradeCounterofferFor(name, seller)
        if (counteroffer != null && !tradeAccepted) {
            val character = gState.characters[name]!!
            val value = character.actionValue(original.attachedRequest!!.action) +
                character.actionValue(counteroffer.attachedRequest!!.action)
            if (value < -1e-8) {
                return LeaveMeeting(name, place, gState).apply { speechKey = "Trade-RejectCounteroffer" }
            }
            tradeAccepted = true
        }

        val presented = meeting.agendas.flatMap { it.informationKeys }.toSet() + meeting.informationPresenters.keys
        val character = gState.characters[name]!!
        val currentOriginal = meeting.agendas.firstOrNull {
            it.attachedRequest?.let { request ->
                request.origin == BuyRoutine.TRADE_ORIGIN &&
                    name in request.issuedBy && seller in request.issuedTo
            } == true
        }
        val targets = listOfNotNull(currentOriginal, counteroffer)
        for (target in targets) {
            val info = gState.informations.entries
                .asSequence()
                .filter { name in it.value.knownTo && it.key !in presented }
                .map { it.key to target.effectivityScore(gState, meeting, it.value, character) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second } ?: continue
            val action = AddInfo(name, place, info.first, meeting.agendas.indexOf(target), gState)
            if (action.isValid()) {
                if (tradeAccepted && !tradeAcceptanceAnnounced) {
                    tradeAcceptanceAnnounced = true
                    action.speechKey = "Trade-AcceptCounteroffer"
                }
                return action
            }
        }
        if (counteroffer != null && !tradeSellerFollowupRequested && seller in meeting.currentCharacters) {
            tradeSellerFollowupRequested = true
            return EndSpeech(name, place, seller, gState).apply {
                if (!tradeAcceptanceAnnounced) {
                    tradeAcceptanceAnnounced = true
                    speechKey = "Trade-AcceptCounteroffer"
                }
            }
        }
        endMeetingIfLowAttention(name, place)?.let { return it }
        return EndSpeech(name, place, seller, gState)
    }

    override fun joinMeetingActions(name: String, place: String): GameAction? {
        toWho?.run {
            //Note: This character can interfere with the meeting if it is already ongoing.
            Talk(name, place, this).apply {
                injectParent(gState)
                isDowntimeTalk = talkOrigin == "downtime"
                if (isValid()) {
                    hasAttended = true
                    return this
                }
            }
        }

        JoinMeeting(name, place).apply {
            injectParent(gState)
            if (isValid()) {
                hasAttended = true
                return this
            }
        }
        StartMeeting(name, place).apply {
            injectParent(gState)
            if (isValid()) {
                hasAttended = true
                return this
            }
        }

        //This happens if the number of people condition of the meeting is not met.
        return Wait(name, place)
    }

    companion object {
        fun gossip(gState: GameState, name: String, place: String): GameAction? {
            //Criticize the enemy. It is determined by individual mutuality.
            val enemy = gState.characters.minBy { ch ->
                gState.getMutuality(
                    name,
                    ch.key
                )
            }
            val privateMeeting = gState.characters[name]?.currentMeeting
                ?.takeIf { it.type == Meeting.MeetingType.TALK }
            val otherAttendees = privateMeeting?.currentCharacters
                ?.filter { it != name && gState.characters.containsKey(it) }
                .orEmpty()
            val denounceThreshold =
                PrivateMeetingAgendaSupportPlanner.denounceThresholdForTalk(gState, name, otherAttendees)
            if (gState.getMutuality(name, enemy.key) < denounceThreshold)
                NewAgenda(name, place, gState).also { action ->
                    action.agenda = MeetingAgenda(AgendaType.DENOUNCE, name).also {
                        it.subjectParams["character"] = enemy.key
                    }
                    if (action.isValid()) {
                        return action
                    }
                }

            //Praise the friend.
            //Criticize the enemy. It is determined by individual mutuality.
            gState.characters.filter { ch ->
                gState.getMutuality(
                    name,
                    ch.key
                ) > ReadOnly.const("FriendMutualityThreshold")
            }.keys.randomOrNull()?.let { friend ->
                NewAgenda(name, place, gState).also { action ->
                    action.agenda = MeetingAgenda(AgendaType.PRAISE, name).also {
                        it.subjectParams["character"] = friend
                    }
                    if (action.isValid()) {
                        return action
                    }
                }
            }

            return null
        }
    }
}
