package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.core.ReadOnly.constInt
import com.titaniumPolitics.game.core.ReadOnly.DT
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import java.util.UUID
import kotlin.collections.get

/*
*  This class represents a meeting in the game. It is used to represent meetings that are scheduled to happen in the future.
*  It is also used to represent meetings that are happening right now.
*
*  Conferences are meetings that are scheduled to happen regularly, and is run by a specific party.
* */
@Serializable
class Meeting(
    var time: Int,
    var type: MeetingType,
    var scheduledCharacters: HashSet<String>,
    var place: String,
    var currentCharacters: HashSet<String> = hashSetOf()
) {
    val ID = UUID.randomUUID().toString()
    var displayIndex: Int = 0
    var startTime = 0 //The time when the meeting actually starts.
    var involvedParty: String? = null
    var currentSpeaker: String? = null
        set(value) {
            if (field != value) interceptionBlocked = false
            field = value
        }
    var interceptionBlocked = false
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    var agendaRulesVersion = 2
    var currentAttention = 0
        set(value) {
            field = value.coerceIn(0, 4)
        }
    var legacyMutualityAttention = 0
    val informationEffectivities = hashMapOf<String, Int>()

    fun initializeAttention(legacyValue: Int) {
        legacyMutualityAttention = legacyValue.coerceAtLeast(0)
        currentAttention = (legacyValue / 25.0).toInt()
    }
    var agendas = arrayListOf<MeetingAgenda>()
    val informationPresenters = hashMapOf<String, String>()
    var currentAgendaIndex: Int? = null
    var voteResults = hashMapOf<String, Int>()
    @Transient
    var passedAgendas = arrayListOf<MeetingAgenda>()
    @Transient
    var ignoredAgendas = arrayListOf<MeetingAgenda>()
    @Transient
    var deployedInformationKeys = hashSetOf<String>()

    var infoKeysBeforePlayerJoined: HashSet<String> = hashSetOf()

    @Transient
    var onCandidatesSet = ArrayList<(Set<String>) -> Unit>() //Called when the candidates for the election are set.

    @Transient
    var onVoteResults = ArrayList<() -> Unit>()

    @Transient
    var onMeetingEnded = ArrayList<() -> Unit>()

    var nominationFinishedTime: Int? =
        null //This is the time when the nomination is finished. It is used to determine when the election is over.

    val currentAgenda: MeetingAgenda?
        get() = currentAgendaIndex?.let { agendas.getOrNull(it) }

    val isTalkWithoutSubject: Boolean
        get() = type == MeetingType.TALK

    fun setCurrentAgenda(agenda: MeetingAgenda) {
        val idx = agendas.indexOf(agenda)
        if (idx < 0) {
            throw IllegalStateException("Cannot set current agenda: agenda not found in meeting.")
        }
        currentAgendaIndex = idx
    }

    fun clearCurrentAgenda() {
        currentAgendaIndex = null
    }

    fun removeAgenda(agenda: MeetingAgenda) {
        val idx = agendas.indexOf(agenda)
        if (idx < 0) return
        agendas.removeAt(idx)
        val currentIdx = currentAgendaIndex ?: return
        if (currentIdx == idx) {
            currentAgendaIndex = null
        } else if (idx < currentIdx) {
            currentAgendaIndex = currentIdx - 1
        }
    }

    fun finishNomination(currentTime: Int) {
        //This is called when the nomination is finished.
        //It will call the onCandidatesSet callbacks with the candidates.
        val candidates = agendas.filter { it.type == AgendaType.NOMINATE }
            .map { it.subjectParams["character"]!! }
            .toSet()
        nominationFinishedTime = currentTime
        onCandidatesSet.forEach { it(candidates) }
        Logger.write("Nomination finished at time $currentTime with candidates: $candidates", Logger.LogLevel.INFO)
    }

    fun startVoting(gameState: GameState) {
        //involvedParty is not empty for divisionLeaderElections.
        val party = gameState.parties[involvedParty]!!

        if (!party.leader.isNullOrEmpty()) {
            Logger.write("The leader of the party $involvedParty exists as ${party.leader}, but the election is still happening.")
            throw IllegalStateException("The leader of the party $involvedParty exists as ${party.leader}, but the election is still happening.")
        }
        val candidates = party.members.filter { char ->
            agendas.any {
                it.type == AgendaType.NOMINATE && it.subjectParams["character"] == char
            }
        }
        voteResults = party.getVotes(candidates.toSet())
        onVoteResults.forEach { it() }

        val winner =
            voteResults.maxByOrNull { it.value }?.key ?: throw IllegalStateException("No winner found in the election.")

        gameState.parties[involvedParty]!!.changeLeader(winner)
        Logger.write("The leader of the party $involvedParty is elected as $winner.", Logger.LogLevel.INFO)
    }

    fun endMeeting(gameState: GameState) {
        // Unified budget meetings resolve proposal agendas inline. If no budget proposal passes,
        // the current budget remains unchanged; stale proposal state is left intact only for the
        // current scheduling cycle and does not silently rollback the party budget.
        if (type == MeetingType.BUDGET_PROPOSAL) {
            Logger.write(
                "Budget meeting ${this.type} ended for ${involvedParty ?: "unknown party"}; preserving the previous budget unless a proposal passed.",
                Logger.LogLevel.INFO
            )
        }
        //If there are any unsatisfied proof of work requests, affect the mutualities.
        agendas.forEach {
            if (it.type == AgendaType.PROOF_OF_WORK && it.attachedRequest != null && it.informationKeys.isEmpty()) {
                //Mutuality decreases.
                it.attachedRequest!!.issuedBy.forEach { issuedBy ->
                    if (gameState.characters[issuedBy]!!.trait.contains("psychopath"))
                        it.attachedRequest!!.issuedTo.forEach { issuedTo ->
                            gameState.setMutuality(
                                issuedBy,
                                issuedTo,
                                -const("RequestFinishDeltaMutuality") * 2,
                                "RequestFinishDeltaMutuality-Psychopath"
                            )
                        }
                    else {
                        it.attachedRequest!!.issuedTo.forEach { issuedTo ->
                            gameState.setMutuality(
                                issuedBy,
                                issuedTo,
                                -const("RequestFinishDeltaMutuality"),
                                "RequestFinishDeltaMutuality"
                            )
                        }
                    }
                }
            }
        }
        resolveAgendasByPersuasiveness(gameState)
        agendas.filter { it.type == AgendaType.REQUEST || it.type == AgendaType.PROMISE }
            .forEach { agenda ->
                agenda.attachedRequest?.let {
                    RequestInstrumentation.record(
                        "agenda_unresolved",
                        gameState.time,
                        it,
                        actor = agenda.author,
                        agendaType = agenda.type.name,
                        meeting = this
                    )
                }
            }
        gameState.eventSystem.failMeetingObjectivesForMeeting(this)
        //Remove the meeting from the ongoingMeetings.
        if (gameState.ongoingMeetings.containsValue(this)) {
            gameState.removeOngoingMeeting(gameState.ongoingMeetings.filter { it.value == this }.keys.first())
        } else {
            Logger.write("Meeting $this is not found in the ongoingMeetings.")
            throw IllegalStateException("Meeting $this is not found in the ongoingMeetings.")
        }
        onMeetingEnded.forEach { it() }
    }

    fun resolveAgendasByPersuasiveness(gameState: GameState) {
        val constructedWillDelta = ReadOnly.const("AgendaResolutionWillDelta")
        val angstDelta = ReadOnly.const("AgendaResolutionAngstDelta")
        val agendasToResolve = agendas.filter { it.isConstructed() || it.isRejected() }

        agendasToResolve.forEach { agenda ->
            val passed = agenda.isConstructed()
            if (agenda.type == AgendaType.REQUEST || agenda.type == AgendaType.PROMISE) {
                agenda.attachedRequest?.let {
                    RequestInstrumentation.record(
                        if (agenda.isConstructed()) "agenda_passed" else "agenda_rejected",
                        gameState.time,
                        it,
                        actor = agenda.author,
                        agendaType = agenda.type.name,
                        meeting = this
                    )
                }
            }
            if (passed) {
                NewAgenda.agendaOneShotEffect(this, agenda, agenda.author, gameState)
                passedAgendas += copyAgendaForSummary(agenda)
                gameState.setMutuality(
                    agenda.author,
                    agenda.author,
                    constructedWillDelta,
                    "AgendaConstructed-ProposerWill"
                )
                agenda.lastSupporter?.let { supporter ->
                    gameState.setMutuality(
                        supporter,
                        supporter,
                        constructedWillDelta,
                        "AgendaConstructed-SupporterWill"
                    )
                }
            } else {
                ignoredAgendas += copyAgendaForSummary(agenda)
                gameState.setMutuality(
                    agenda.author,
                    agenda.author,
                    -constructedWillDelta,
                    "AgendaRejected-ProposerWill"
                )
                agenda.lastAttacker?.let { attacker ->
                    gameState.setMutuality(
                        agenda.author,
                        attacker,
                        angstDelta,
                        "AgendaRejected-Angst"
                    )
                }
            }
            removeAgenda(agenda)
            gameState.onAgendaResolved.toList().forEach { it(this, agenda, passed) }
        }
    }

    private fun copyAgendaForSummary(agenda: MeetingAgenda): MeetingAgenda {
        return agenda.copy(
            subjectParams = HashMap(agenda.subjectParams),
            subjectIntParams = HashMap(agenda.subjectIntParams),
            informationKeys = ArrayList(agenda.informationKeys)
        )
    }


    //Agreement change is computed every turn based on deltaAgreement, rather than changing once when information are added.
    //This is to prevent the meeting going nowhere when there isn't enough supporting information.
    fun onTimeChange(gameState: GameState) {

//        if (type == MeetingType.TALK) {
//            //Chill meeting
//            currentCharacters.forEach {
//                gameState.setMutuality(
//                    it, it, delta = DT / const("ChillMeetingWillTau") * const("mutualityMax"),
//                    "ChillMeetingWill"
//                )
//            }
//        } else {
//            //Work meeting
//            currentCharacters.forEach {
//                gameState.setMutuality(
//                    it, it, delta = DT / const("WorkMeetingWillTau") * const("mutualityMax"),
//                    "WorkMeetingWill"
//                )
//            }
//        }
        agendas.forEach { agenda ->


        }
    }

    fun isValidTimeToStart(tgtTime: Int): Boolean {
        //Check if the meeting is scheduled in the future.
        return tgtTime - time in -constInt("MeetingStartTolerance")..constInt("MeetingStartTolerance")
    }

    /**
     * Returns the primary [AgendaType] that the player is expected to engage with in this meeting,
     * based on meeting type. The player's specific role within the meeting's party may further
     * refine this in the future, but meeting type alone is sufficient to determine the dominant
     * agenda type for most structured meeting formats.
     */
    fun agendaTypeForPlayer(): AgendaType? {
        return when (type) {
            MeetingType.DIVISION_DAILY_CONFERENCE,
            MeetingType.CABINET_DAILY_CONFERENCE,
            MeetingType.TRIUMVIRATE_DAILY_CONFERENCE -> AgendaType.PROOF_OF_WORK
            MeetingType.BUDGET_PROPOSAL -> AgendaType.BUDGET_PROPOSAL
            MeetingType.DIVISION_LEADER_ELECTION -> AgendaType.NOMINATE
            else -> null
        }
    }

    override fun toString(): String {
        return "Meeting(type=$type, time=$time, place='$place', scheduledCharacters=$scheduledCharacters, currentCharacters=$currentCharacters, involvedParty=$involvedParty, currentSpeaker=$currentSpeaker, currentAttention=$currentAttention, agendas=$agendas, voteResults=$voteResults, nominationFinishedTime=$nominationFinishedTime)"
    }

    enum class MeetingType {
        TALK, DIVISION_LEADER_ELECTION, DIVISION_DAILY_CONFERENCE, BUDGET_PROPOSAL, CABINET_DAILY_CONFERENCE, TRIUMVIRATE_DAILY_CONFERENCE
    }
}
