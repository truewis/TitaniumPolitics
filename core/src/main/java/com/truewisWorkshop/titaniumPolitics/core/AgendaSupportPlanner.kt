package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.gameActions.Examine
import com.titaniumPolitics.game.core.gameActions.Salary
import com.titaniumPolitics.game.core.gameActions.SetWorkers
import com.titaniumPolitics.game.core.NPCRoutines.projectStaffingAction
import kotlin.math.abs

data class PredictedAgendaSupport(
    val meeting: Meeting,
    val agenda: MeetingAgenda,
    val support: Boolean
)

data class AgendaEvidenceNeed(
    val targetPlace: String,
    val informationType: InformationType
)

object AgendaSupportPlanner {
    internal const val LEADER_DISLIKE_THRESHOLD = -0.1
    private const val FRESH_INFO_THRESHOLD = 0.75

    fun predictFor(state: GameState, characterName: String): List<PredictedAgendaSupport> {
        val horizon = 2 * ReadOnly.constInt("lengthOfDay")
        val predictions = arrayListOf<PredictedAgendaSupport>()

        state.scheduledMeetings.values
            .filter {
                characterName in it.scheduledCharacters &&
                    it.time >= state.time &&
                    it.time - state.time <= horizon &&
                    it.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE
            }
            .sortedBy { it.time }
            .forEach { scheduledMeeting ->
                val party = scheduledMeeting.involvedParty?.let { state.parties[it] } ?: return@forEach
                val leader = party.leader ?: return@forEach
                if (characterName !in party.members || leader !in scheduledMeeting.scheduledCharacters)
                    return@forEach

                val relationship = if (characterName == leader) 1.0 else state.getMutNorm(characterName, leader)
                val favorsLeader = relationship >= LEADER_DISLIKE_THRESHOLD
                val meeting = scoringMeeting(scheduledMeeting)

                if (party.type == Party.Type.WORKPLACE) {
                    val staffing = projectStaffingAction(state, leader, party.workplace)
                    if (staffing != null && staffing.sbjCharacter != leader &&
                        staffing.sbjCharacter in scheduledMeeting.scheduledCharacters
                    ) {
                        predictions += PredictedAgendaSupport(
                            meeting,
                            MeetingAgenda(
                                AgendaType.REQUEST, leader, attachedRequest = Request(
                                    staffing, issuedTo = hashSetOf(staffing.sbjCharacter),
                                    issuedBy = hashSetOf(leader),
                                    origin = "routine.LeadDivisionMeetingRoutine.project_staffing"
                                )
                            ),
                            support = favorsLeader
                        )
                    }
                }
                if (characterName == leader) return@forEach

                if (party.type in setOf(Party.Type.WORKPLACE, Party.Type.DIVISION)) {
                    PolicyCatalog.bestProposal(party, leader, scheduledMeeting.scheduledCharacters)
                        ?.let { policy ->
                            val stance = PolicyCatalog.preferenceScore(party, policy, characterName, leader)
                            if (abs(stance) >= PolicyCatalog.POLICY_STANCE_THRESHOLD) {
                                predictions += PredictedAgendaSupport(
                                    meeting,
                                    MeetingAgenda(
                                        AgendaType.POLICY_CHANGE,
                                        leader,
                                        subjectParams = hashMapOf("policy" to policy)
                                    ),
                                    support = stance > 0.0
                                )
                            }
                        }
                }

                if (party.home != null && !party.isSalaryPaid) {
                    scheduledMeeting.scheduledCharacters
                        .filter { it != leader && it in party.members }
                        .forEach { requester ->
                            predictions += PredictedAgendaSupport(
                                meeting,
                                MeetingAgenda(
                                    AgendaType.REQUEST,
                                    requester,
                                    attachedRequest = Request(
                                        Salary(leader, party.home!!),
                                        issuedTo = hashSetOf(leader),
                                        issuedBy = hashSetOf(requester),
                                        executeTime = scheduledMeeting.time
                                    )
                                ),
                                support = true
                            )
                        }
                }

                run {
                    val places = when (party.type) {
                        Party.Type.DIVISION -> party.divisionPlaces.toList()
                        Party.Type.WORKPLACE -> listOf(party.workplace)
                        else -> emptyList()
                    }
                    places.forEach { place ->
                        listOf(
                            InformationType.RESOURCES,
                            InformationType.HUMAN_RESOURCES,
                            InformationType.APPARATUS
                        ).forEach { type ->
                            if (state.informations.values.none {
                                    it.tgtPlace == place.name &&
                                        it.type == type &&
                                        leader in it.knownTo
                                }
                            ) {
                                val recipients = scheduledMeeting.scheduledCharacters
                                    .filter { it != leader }
                                    .toHashSet()
                                if (recipients.isNotEmpty()) {
                                    predictions += PredictedAgendaSupport(
                                        meeting,
                                        MeetingAgenda(
                                            AgendaType.REQUEST,
                                            leader,
                                            attachedRequest = Request(
                                                Examine(leader, place.name, type),
                                                issuedTo = recipients,
                                                issuedBy = hashSetOf(leader),
                                                executeTime = scheduledMeeting.time
                                            )
                                        ),
                                        support = favorsLeader
                                    )
                                }
                            }
                        }
                    }
                }
            }

        return predictions
    }

    fun recommendInformationKeys(state: GameState, characterName: String): List<String> {
        if (state.characters[characterName] == null) return emptyList()
        return recommendInformationKeys(state, characterName, predictFor(state, characterName))
    }

    internal fun recommendInformationKeys(
        state: GameState,
        characterName: String,
        predictions: List<PredictedAgendaSupport>
    ): List<String> {
        val character = state.characters[characterName] ?: return emptyList()
        val knownInformation = state.informations.entries
            .asSequence()
            .filter { (_, info) -> characterName in info.knownTo }
            .map { (key, info) -> key to info }
            .toList()
        val recommended = linkedSetOf<String>()
        predictions.forEach { prediction ->
            var bestKey: String? = null
            var bestEffectivity = 0.0
            knownInformation.forEach { (key, info) ->
                val effectivity = prediction.agenda.effectivityScore(
                    state,
                    prediction.meeting,
                    info,
                    character
                )
                if ((prediction.support && effectivity > bestEffectivity) ||
                    (!prediction.support && effectivity < bestEffectivity)
                ) {
                    bestKey = key
                    bestEffectivity = effectivity
                }
            }
            bestKey?.let(recommended::add)
        }
        return recommended.toList()
    }

    fun nextInformationNeed(state: GameState, characterName: String): AgendaEvidenceNeed? {
        if (state.characters[characterName] == null) return null
        return nextInformationNeed(state, characterName, predictFor(state, characterName))
    }

    internal fun nextInformationNeed(
        state: GameState,
        characterName: String,
        predictions: List<PredictedAgendaSupport>
    ): AgendaEvidenceNeed? {
        val character = state.characters[characterName] ?: return null
        val lifetime = ReadOnly.const("InfoLifetime")
        val freshInformationNeeds = state.informations.values
            .asSequence()
            .filter {
                characterName in it.knownTo &&
                    (lifetime <= 0.0 || it.life / lifetime >= FRESH_INFO_THRESHOLD)
            }
            .mapTo(hashSetOf()) { AgendaEvidenceNeed(it.tgtPlace, it.type) }

        predictions.forEach { prediction ->
            val requestAction = prediction.agenda.attachedRequest?.action
            val needs = when (requestAction) {
                is Examine -> {
                    if (prediction.support) emptyList()
                    else listOf(AgendaEvidenceNeed(requestAction.tgtPlace, requestAction.what))
                }

                is Salary -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.RESOURCES)
                )

                is SetWorkers -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.APPARATUS)
                )

                else -> if (prediction.agenda.type == AgendaType.POLICY_CHANGE) {
                    val party = prediction.meeting.involvedParty?.let { state.parties[it] }
                        ?: return@forEach
                    policyEvidenceNeeds(
                        party,
                        prediction.agenda.subjectParams["policy"],
                        characterName
                    )
                } else {
                    emptyList()
                }
            }

            needs.forEach { need ->
                val hasFreshInformation = if (requestAction is SetWorkers) {
                    state.informations.values.any {
                        characterName in it.knownTo && it.type == need.informationType &&
                            it.tgtPlace == need.targetPlace && it.tgtApparatusID == requestAction.apparatusID &&
                            (lifetime <= 0.0 || it.life / lifetime >= FRESH_INFO_THRESHOLD)
                    }
                } else need in freshInformationNeeds
                if (hasFreshInformation) return@forEach

                val action = Examine(characterName, need.targetPlace, need.informationType).apply {
                    injectParent(state)
                }
                if (action.isValid() &&
                    character.place.shortestPathAndTimeTo(need.targetPlace, characterName) != null
                ) return need
            }
        }
        return null
    }

    private fun policyEvidenceNeeds(
        party: Party,
        policy: String?,
        characterName: String
    ): List<AgendaEvidenceNeed> {
        val types = when (policy) {
            "workhourLimit" -> listOf(
                InformationType.HUMAN_RESOURCES,
                InformationType.APPARATUS
            )

            "lockoutExperiments" -> listOf(InformationType.APPARATUS)
            else -> emptyList()
        }
        if (types.isEmpty()) return emptyList()

        val places = when (party.type) {
            Party.Type.WORKPLACE -> listOf(party.workplace)
            Party.Type.DIVISION -> party.divisionPlaces.toList()
            else -> emptyList()
        }
        return places.flatMap { place ->
            types.map { AgendaEvidenceNeed(place.name, it) }
        }.filter { need ->
            val action = Examine(characterName, need.targetPlace, need.informationType).apply {
                injectParent(party.parent)
            }
            action.isValid()
        }
    }

    private fun scoringMeeting(source: Meeting): Meeting =
        Meeting(
            time = source.time,
            type = source.type,
            scheduledCharacters = source.scheduledCharacters.toHashSet(),
            place = source.place,
            currentCharacters = source.scheduledCharacters.toHashSet()
        ).apply {
            involvedParty = source.involvedParty
        }
}
