package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.ReadOnly.IDTH
import com.titaniumPolitics.game.core.Request
import com.titaniumPolitics.game.core.RequestInstrumentation
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.gameActions.EndMeeting
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.Intercept
import com.titaniumPolitics.game.core.gameActions.JoinMeeting
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.Repair
import com.titaniumPolitics.game.core.gameActions.ShareInformation
import com.titaniumPolitics.game.core.gameActions.StartMeeting
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlin.math.min

@Serializable
sealed class MeetingRoutine : Routine() {
    abstract val meetingName: String
    var hasAttended: Boolean = false
    val meeting
        get() =
            gState.ongoingMeetings[meetingName]!!

    final override fun newRoutineCondition(
        name: String,
        place: String,
        subroutines: List<Routine>
    ): Routine? {
        meetingControl(name, place)?.let { return it }
        if (gState.characters[name]!!.currentMeeting == null) return null //Wait until the meeting starts.
        if (gState.ongoingMeetings[meetingName] == null) return null //Wait until the meeting starts.
        if (failed || success) return null
        if (gState.characters[name]!!.currentMeeting != meeting) throw Exception(
            "Character $name is not in the meeting $meetingName, but instead in ${
                gState.characters[name]!!.currentMeeting?.let {
                    gState.meetingName(
                        it
                    )
                }
            }"
        )
        newIMeetingRoutineCondition(name, place, subroutines)?.let { return it as Routine }
        return null
    }

    open fun newIMeetingRoutineCondition(
        name: String,
        place: String,
        subroutines: List<Routine>
    ): IMeetingRoutine? {
        return null
    }

    final override fun execute(name: String, place: String): GameAction {
        if (gState.characters[name]!!.currentMeeting == null)
            joinMeetingActions(name, place)?.let { return it }
        return executeInMeeting(name, place)
    }

    abstract fun executeInMeeting(name: String, place: String): GameAction

    open fun meetingControl(name: String, place: String): Routine? {
        if (meetingRoutineEndCondition(name)) {
            return if (hasAttended) success() else failed()
        }
        val mt = gState.ongoingMeetings[meetingName] ?: gState.scheduledMeetings[meetingName]
        if (mt == null) {
            Logger.write(
                "Meeting routine failed because the character is not in a meeting and there is no meeting to join.",
                Logger.LogLevel.WARNING
            )
            return failed()
            return null
        }
        if (gState.characters[name]!!.currentMeeting == mt) hasAttended = true
        // Continue traveling if the meeting started before this attendee arrived.
        if (gState.characters[name]!!.currentMeeting == null) {
            if (place != mt.place)
                return MoveRoutine(mt.place)
        }
        return null
    }

    open fun joinMeetingActions(
        name: String,
        place: String
    ): GameAction? {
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
        return Wait(
            name,
            place
        )//If no meeting found, wait. Note that this action is only executed once because the routine will end after this action.
        //This happens if the number of people condition of the meeting is not met.
    }

    ////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////
    //Shared Functions
    fun electionNominee(name: String): String? {
        val party = gState.parties[meeting.involvedParty]!!
        val nominated = meeting.agendas.filter { it.type == AgendaType.NOMINATE }
            .mapNotNull { it.subjectParams["character"] }.toSet()
        return meeting.scheduledCharacters.asSequence()
            .filter { it != name && it in party.members && it !in nominated }
            .maxByOrNull { gState.getMutuality(name, it) }
    }

    fun sharedMeetingEndCondition() = meeting.startTime + 2 * IDTH <= gState.time || meeting.currentAttention == 0

    var try_support_proofOfWork = 0
    fun supportProofOfWork(name: String): IMeetingRoutine? {

        //If speaker, try supporting proof of work if I am involved.
        //Proof of work should have corresponding request. If there is no request or no relevant information, do not propose proof of work.
        if (meeting.currentAgenda?.let {
                it.type == AgendaType.PROOF_OF_WORK && (name in it.attachedRequest!!.issuedBy && it.attachedRequest!!.issuedTo.intersect(
                    meeting.currentCharacters
                ).isNotEmpty())
            } == true) {

            //If we haven't tried this branch in the current routine
            if (try_support_proofOfWork == 0) {
                //If the agenda is already proposed, and we have a supporting information, support it.
                try_support_proofOfWork += 1
                return AddInfoToAgendaRoutine(
                    support = true
                )//Add a routine, priority higher than work.
            }
        }
        return null
    }

    val tried_proposeProofOfWork = mutableSetOf<String>()
    fun proposeProofOfWork(name: String, place: String): GameAction? {
        //Proof of work should have corresponding request. If there is no request or no relevant information, do not propose proof of work.
        //Some information are more relevant than others.
        gState.requests.values.firstOrNull {
            name in it.issuedBy && it.issuedTo.intersect(meeting.currentCharacters)
                .isNotEmpty() && !it.completed &&
                (it.executeTime == null ||
                    it.executeTime!! <= gState.time + 24 * IDTH)
                && it.name !in tried_proposeProofOfWork
            /*Do not demand the request submitted in this meeting to be proved right away.
            * Wait at least one day to execute the request, so that the issuer has time to execute it.
            * */
        }?.let { req ->
            tried_proposeProofOfWork += req.name
            NewAgenda(name, place, gState).also {
                it.agenda = MeetingAgenda(AgendaType.PROOF_OF_WORK, name, attachedRequest = req)
                if (it.isValid())
                    return it
            }
        }
        return null
    }

    fun matchRequests(name: String, place: String): GameAction? {
        //Find all requests in this meeting that is issued to me.
        val requests = meeting.agendas.filter { it.type == AgendaType.REQUEST }.map { it.attachedRequest }
            .filter { it != null && name in it.issuedTo }
        val char = gState.characters[name]!!
        if (requests.isEmpty()) return null

        //Compute the aggregate value of the requests.
        val totalValue = -requests.sumOf { char.actionValue(it!!.action) }
        if (totalValue <= 0.0) return null
        val isTrade = requests.any { it!!.origin == BuyRoutine.TRADE_ORIGIN }

        //Compute the total item value of each of the issuers.
        val issuers = requests.flatMap { it!!.issuedBy }.distinct()
        val issuersItemValues =
            issuers
                .map { n1 ->
                    Pair(n1, char.itemValue(gState.characters[n1]!!.resources.filter { it.key != "energy" }))
                }

        val issuersActionValues =
            issuers
                .map { n1 -> Pair(n1, askForValuableAction(n1, name)?.let { char.actionValue(it) } ?: .0) }

        val issuersInformationValues =
            issuers.map { issuer ->
                val informationValue = gState.informations.values
                    .asSequence()
                    .filter { issuer in it.knownTo }
                    .maxOfOrNull { char.infoValue(it) } ?: .0
                Pair(issuer, informationValue)
            }


        val maxItemValue = issuersItemValues.maxOfOrNull { it.second } ?: 0.0
        val maxActionValue = issuersActionValues.maxOfOrNull { it.second } ?: 0.0
        val maxInformationValue = issuersInformationValues.maxOfOrNull { it.second } ?: 0.0

        if (maxInformationValue >= maxItemValue && maxInformationValue >= maxActionValue &&
            maxInformationValue >= totalValue
        ) {
            val bestIssuer = issuersInformationValues.maxByOrNull { it.second }?.first ?: return null
            val information = gState.informations.values
                .filter { bestIssuer in it.knownTo }
                .maxByOrNull { char.infoValue(it) } ?: return null
            val value = char.infoValue(information)
            if (value >= totalValue) {
                NewAgenda(name, place, gState).also {
                    it.agenda = MeetingAgenda(
                        AgendaType.REQUEST,
                        author = name,
                        attachedRequest = Request(
                            action = ShareInformation(name, place, information.name, bestIssuer, gState),
                            issuedTo = hashSetOf(bestIssuer),
                            issuedBy = hashSetOf(name),
                            executeTime = gState.time + if (isTrade) 2 * ReadOnly.IDTH else 0,
                            origin = if (isTrade) BuyRoutine.COUNTEROFFER_ORIGIN else "routine.MeetingRoutine.information_counteroffer"
                        )
                    )
                    if (it.isValid()) return it
                }
            }
        }

        //If the maximum value is 0, then there is no matching request.
        if (maxItemValue <= 0 && maxActionValue <= 0) return null

        if (maxItemValue >= maxActionValue) {

            //Find the issuer with the highest item value.
            val bestIssuer = issuersItemValues.maxByOrNull { it.second }?.first ?: return null

            //If the best issuer's item value is higher than the total value of the requests, propose a new agenda to match the requests.
            if (issuersItemValues.maxOf { it.second } >= totalValue) {

                //Pick resources from the best issuer until the total value of the requests is met.
                val resourcesToTransfer = gState.characters[bestIssuer]!!.resources
                    .keys.filter { it != "energy" && char.itemValue(it) > 0 }

                // Sort the resource keys by my relative demand.
                val sortedResources = resourcesToTransfer.sortedByDescending { char.itemValueModifier(it) }

                // Pick resources until the total value of the requests is met.
                val resourcesToTransferMap = hashMapOf<String, Double>()
                var remainingValue = totalValue
                for (resource in sortedResources) {
                    if (remainingValue <= 0) break
                    val unitValue = char.itemValue(resource)
                    if (unitValue <= 0.0) continue
                    val amount = min(gState.characters[bestIssuer]!!.resources[resource], remainingValue / unitValue)
                    if (amount > 0) {
                        resourcesToTransferMap[resource] = amount
                        remainingValue -= amount * unitValue
                    }
                }

                if (resourcesToTransferMap.isNotEmpty() && remainingValue <= 1e-8)
                    NewAgenda(name, place, gState).also {
                        it.agenda = MeetingAgenda(
                            AgendaType.REQUEST,
                            author = name,
                            attachedRequest = Request(
                                action = UnofficialResourceTransfer(
                                    bestIssuer, place, fromHome = true,
                                    toWhere = "home_$name",
                                    resources = Resources(resourcesToTransferMap)
                                ),
                                issuedTo = hashSetOf(bestIssuer),
                                issuedBy = hashSetOf(name),
                                executeTime = gState.time + if (isTrade) 2 * ReadOnly.IDTH else 0,
                                origin = if (isTrade) BuyRoutine.COUNTEROFFER_ORIGIN else "routine.MeetingRoutine.resource_counteroffer"
                            )
                        )
                        if (it.isValid())
                            return it
                    }
            }
        } else {
            //If the maximum action value is higher than the total value of the requests, propose a new agenda to match the requests.
            val bestActionIssuer = issuersActionValues.maxByOrNull { it.second }?.first ?: return null
            val action = askForValuableAction(bestActionIssuer, name) ?: return null

            if (char.actionValue(action) >= totalValue) {
                NewAgenda(name, place, gState).also {
                    it.agenda = MeetingAgenda(
                        AgendaType.REQUEST,
                        author = name,
                        attachedRequest = Request(
                            action = action,
                            issuedTo = hashSetOf(bestActionIssuer),
                            issuedBy = hashSetOf(name),
                            executeTime = gState.time + if (isTrade) 2 * ReadOnly.IDTH else 0,
                            origin = if (isTrade) BuyRoutine.COUNTEROFFER_ORIGIN else "routine.MeetingRoutine.action_counteroffer"
                        )
                    )
                    if (it.isValid())
                        return it
                }
            }
        }

        return null
    }

    fun executeRequestInMeeting(name: String, place: String): GameAction? {
        gState.requests.values.firstOrNull {
            if (!it.isPendingFor(name)) return@firstOrNull false
            if (it.action.tgtPlace != place) return@firstOrNull false
            if (it.remainingResources()?.isEmpty() == true) return@firstOrNull false
            return@firstOrNull it.matchesExecutionTime(
                gState.time,
                ReadOnly.constInt("CommandExecuteTolerance")
            ) && (it.issuedBy.isEmpty() /*System request must be executed regardless of mutualities.*/ || it.issuedBy.sumOf {
                gState.getMutuality(
                    name,
                    it
                )
            } / it.issuedBy.size > it.difficulty(gState))
        }?.also { request ->
            RequestInstrumentation.record(
                "execution_attempt",
                gState.time,
                request,
                actor = name,
                detail = "meeting execution"
            )
            request.actionForShipment(name, place, gState).apply {
                if (isValid()) {
                    RequestInstrumentation.record(
                        "execution_action_submitted",
                        gState.time,
                        request,
                        actor = name,
                        detail = "meeting execution"
                    )
                    return this
                }
                RequestInstrumentation.record(
                    "execution_action_rejected",
                    gState.time,
                    request,
                    actor = name,
                    detail = "meeting request action was invalid"
                )
            }

        }
        return null
    }

    fun askForValuableAction(who: String, name: String): GameAction? {
        val tgtChar = gState.characters[who] ?: return null
        if ("engineer" in tgtChar.trait) {
            //If the place I am managing has a broken apparatus, request repair.
            gState.places.values.filter { it.manager == name }.forEach { placeObj ->
                if (placeObj.apparatuses.any { it.durability < 70f })
                    return Repair(who, placeObj.name, placeObj.apparatuses.first { it.durability < 70f }.ID, gState)
            }


        }
        return null
    }

    fun meetingRoutineEndCondition(name: String): Boolean {
        if (meetingName in gState.scheduledMeetings) {
            return false //The meeting has not started yet.
        }
        if (gState.ongoingMeetings[meetingName] == null) {
            return true //The meeting has ended, so the routine should end.
        }
        val mt = gState.characters[name]!!.currentMeeting
        if (mt == null && !hasAttended && name in meeting.scheduledCharacters) return false
        if (mt != meeting) {
            return true //The character has been transferred to another meeting.
        }
        //Now, given that we are in the correct meeting, check if the meeting is over.
        if (meeting.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION && meeting.voteResults.isEmpty()) return false //If the meeting is a division leader election and there are no vote results, the meeting is not over yet.
        if (meeting.time + 1800 / ReadOnly.DT >= gState.time) return false //At least, wait until the meeting has happened for 30 minutes.
        return false

    }

    fun interceptCondition(
        name: String,
        place: String,
        desiredAgenda: MeetingAgenda? = null
    ): GameAction {
        if (gState.getMutuality(
                name,
                meeting.currentSpeaker!!
            ) > ReadOnly.const("SpeakerInterceptMutualityThreshold")
        )
            return Wait(name, place)
        else {
            val candidates = meeting.agendas.withIndex()
                .filter { it.value !== meeting.currentAgenda && it.value.author in gState.characters &&
                    (it.value.author == name || gState.getMutNorm(name, it.value.author) > 0.1) }
                .sortedByDescending { gState.getMutuality(name, it.value.author) }
            candidates.forEach { candidate ->
                val action = Intercept(name, place, gState).apply { agendaIndex = candidate.index }
                if (action.isValid()) return action
            }
            val proposals = arrayListOf<MeetingAgenda>()
            if (desiredAgenda != null) proposals.add(desiredAgenda)
            if (meeting.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION) {
                if (meeting.nominationFinishedTime == null) {
                    electionNominee(name)?.let { nominee ->
                        proposals.add(MeetingAgenda(AgendaType.NOMINATE, name, hashMapOf("character" to nominee)))
                    }
                }
            } else {
                val friends = meeting.currentCharacters.filter { it != name && it in gState.characters }
                friends.maxByOrNull { gState.getMutuality(name, it) }?.let { friend ->
                    if (gState.getMutuality(name, friend) > ReadOnly.const("FriendMutualityThreshold"))
                        proposals.add(MeetingAgenda(AgendaType.PRAISE, name, hashMapOf("character" to friend)))
                }
                friends.minByOrNull { gState.getMutuality(name, it) }?.let { enemy ->
                    if (gState.getMutNorm(name, enemy) < -0.1)
                        proposals.add(MeetingAgenda(AgendaType.DENOUNCE, name, hashMapOf("character" to enemy)))
                }
            }
            proposals.forEach { proposal ->
                val action = Intercept(name, place, gState).apply { newAgenda = proposal }
                if (action.isValid()) return action
            }
            return Wait(name, place)
        }
    }

    fun endMeetingIfLowAttention(
        name: String,
        place: String
    ): GameAction? {
        //If the attention of the meeting is low, end the meeting.
        if (sharedMeetingEndCondition()) {
            return EndMeeting(name, place)
        }
        return null
    }

    override fun onSubroutineFail(subroutine: Routine) {
        //Only fail if failed to attend the meeting. Do not fail if a subroutine inside the meeting fails.
        if (subroutine !is IMeetingRoutine)
            super.onSubroutineFail(subroutine)
    }
}
