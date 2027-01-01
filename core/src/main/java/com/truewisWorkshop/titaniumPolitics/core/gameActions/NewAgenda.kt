package com.titaniumPolitics.game.core.gameActions

import com.titaniumPolitics.game.core.*
import com.titaniumPolitics.game.core.NPCRoutines.BuyRoutine
import com.titaniumPolitics.game.core.AgendaType.*
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlin.collections.component1
import kotlin.collections.component2
import kotlin.collections.get
import kotlin.math.max

@Serializable
data class NewAgenda(override val sbjCharacter: String, override val tgtPlace: String) : GameAction() {
    constructor(sbjCharacter: String, tgtPlace: String, gameState: GameState) : this(sbjCharacter, tgtPlace) {
        injectParent(gameState)
    }

    lateinit var agenda: MeetingAgenda

    override fun execute() {
        executeProposal()
        super.execute()
    }

    internal fun executeProposal() {
        val meeting = parent.characters[sbjCharacter]!!.currentMeeting!!
        if (agenda.type == AgendaType.POLICY_CHANGE) {
            val party = parent.parties[meeting.involvedParty]!!
            parent.places[party.home]!!.resources -= Resources(
                "phosphorus" to ReadOnly.const("ChangePolicyCost")
            )
        }
        meeting.agendas.add(agenda)
        if (agenda.type == AgendaType.REQUEST || agenda.type == AgendaType.PROMISE) {
            agenda.attachedRequest?.let {
                if (it.origin == "unclassified") {
                    it.origin = if (sbjCharacter == parent.playerName) {
                        "player.NewAgenda"
                    } else {
                        "routine.unattributed"
                    }
                }
                RequestInstrumentation.record(
                    "proposed",
                    parent.time,
                    it,
                    actor = sbjCharacter,
                    agendaType = agenda.type.name,
                    meeting = meeting
                )
            }
        }
        meeting.setCurrentAgenda(agenda)
        if (sbjCharacter == parent.playerName) {
            parent.eventSystem.registerMeetingObjective(meeting)
        }

        meeting.currentAttention += MeetingAttention.agendaChange(agenda.type)
        meeting.legacyMutualityAttention = max(
            meeting.legacyMutualityAttention + (10 * sbjCharObj.will / ReadOnly.const("mutualityMax")).toInt() - 20,
            0
        )
    }


    override fun isValid(): Boolean = isValidProposal(false)

    internal fun isValidProposal(intercepting: Boolean): Boolean {
        //People will be more interested in agendas related to their interest. However, this is handled in NPC class.
        val mt = parent.characters[sbjCharacter]!!.currentMeeting!!
        if (!::agenda.isInitialized || agenda.author != sbjCharacter) return false
        if (!intercepting && mt.currentSpeaker != sbjCharacter) return false
        val additionalNomination = mt.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION &&
            agenda.type == NOMINATE && mt.nominationFinishedTime == null &&
            mt.currentAgenda?.type == NOMINATE
        val currentTrade = mt.currentAgenda?.attachedRequest
        val counteroffer = agenda.attachedRequest
        val tradeCounteroffer = mt.type == Meeting.MeetingType.TALK &&
            agenda.type == REQUEST && currentTrade?.origin == BuyRoutine.TRADE_ORIGIN &&
            counteroffer?.origin == BuyRoutine.COUNTEROFFER_ORIGIN &&
            sbjCharacter in currentTrade.issuedTo &&
            counteroffer.issuedTo == currentTrade.issuedBy &&
            counteroffer.issuedBy == currentTrade.issuedTo
        if (!reason(intercepting || mt.currentAgenda == null || additionalNomination || tradeCounteroffer, "newAgenda-CurrentAgendaExists"))
            return false
        if (!reason(mt.agendas.size < 4, "newAgenda-AgendaLimit"))
            return false //Idea Draft: A meeting can have at most 4 agendas.
        when (agenda.type) {
            AgendaType.PROOF_OF_WORK -> return agenda.attachedRequest != null && mt.agendas.none { oldAgenda -> oldAgenda.type == AgendaType.REQUEST && oldAgenda.attachedRequest == agenda.attachedRequest }
            //You have to choose which command you are responding to. The character who issued the command must be present in the meeting.
            //Other people may add supporting or disapproving information.
            AgendaType.BUDGET_PROPOSAL -> return mt.type == Meeting.MeetingType.BUDGET_PROPOSAL && with(parent) {
                //If there is already my budget proposal in the meeting, I can't propose another one.
                if (mt.agendas.any { it.type == AgendaType.BUDGET_PROPOSAL && it.author == agenda.author }) return false
                val proposed = agenda.attachedBudget ?: return false
                val targetParty = if (mt.involvedParty == "cabinet" || mt.involvedParty == "triumvirate") {
                    parties[mt.involvedParty]?.takeIf { it.name == "cabinet" || it.name == "triumvirate" } ?: parties["cabinet"]!!
                } else {
                    parties[mt.involvedParty] ?: return false
                }
                val currentBudget = targetParty.budget
                val resourceTypes = setOf("water", "ration", "phosphorus")
                val budgetWithinBand = resourceTypes.all { resource ->
                    val currentValue = currentBudget.sum(resource)
                    val proposedValue = proposed.sum(resource)
                    val delta = kotlin.math.abs(proposedValue - currentValue)
                    currentValue <= 0.0 || delta <= currentValue * 0.2 + 1e-6
                }
                val validKeys = proposed.value.values.none { resources -> resources.keys.any { resource -> resource !in resourceTypes } }
                val hasResources = if (mt.involvedParty == "cabinet") {
                    places["reservoirEast"]!!.resources["water"] >= proposed.sum("water")
                            && places["farm"]!!.resources["ration"] >= proposed.sum("ration")
                            && places["mainControlRoom"]!!.resources["phosphorus"] >= proposed.sum("phosphorus")
                } else {
                    places[targetParty.home]!!.resources.contains(proposed.sum())
                }
                reason(budgetWithinBand, "newAgenda-BudgetProposal-change") &&
                        reason(validKeys, "newAgenda-BudgetProposal-key") &&
                        reason(hasResources, "newAgenda-BudgetProposal-resources")
            }

            AgendaType.POLICY_CHANGE -> {
                val party = mt.involvedParty?.let { parent.parties[it] } ?: return false
                if (!reason(mt.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE, "policyAgenda-wrongMeeting"))
                    return false
                if (!reason(
                        party.type == Party.Type.DIVISION || party.type == Party.Type.WORKPLACE,
                        "policyAgenda-wrongParty"
                    )
                ) return false
                if (!reason(
                        party.leader == sbjCharacter && agenda.author == sbjCharacter,
                        "policyAgenda-notLeader"
                    )
                ) return false
                val policy = agenda.subjectParams["policy"]
                if (!reason(
                        policy != null && PolicyCatalog.isAllowed(policy, party.type),
                        "policyAgenda-unsupportedPolicy"
                    )
                ) return false
                if (!reason(policy !in party.policies, "changePolicy-alreadyActive")) return false
                val category = PolicyCatalog.categoryOf(policy!!) ?: return false
                if (mt.agendas.any {
                        it.type == AgendaType.POLICY_CHANGE &&
                                PolicyCatalog.categoryOf(it.subjectParams["policy"].orEmpty()) == category
                    }
                ) return reason(false, "policyAgenda-categoryExists")
                if (!reason(
                        mt.currentAttention >= 4,
                        "changePolicy-attention"
                    )
                ) return false
                val partyHome = party.home?.let { parent.places[it] }
                    ?: return reason(false, "changePolicy-noHome")
                return reason(
                    partyHome.resources["phosphorus"] >= ReadOnly.const("ChangePolicyCost"),
                    "changePolicy-resources"
                )
            }

            //Can't praise or denounce the same character or party more than once in a meeting.
            AgendaType.PRAISE, AgendaType.DENOUNCE -> return reason(mt.agendas.none { oldAgenda ->
                oldAgenda.type in listOf(
                    AgendaType.PRAISE,
                    AgendaType.DENOUNCE
                ) && oldAgenda.subjectParams["character"] == agenda.subjectParams["character"]
            }, "newAgenda-RepeatPraiseDenounce")

            AgendaType.PRAISE_PARTY, AgendaType.DENOUNCE_PARTY -> return reason(mt.agendas.none { oldAgenda ->
                oldAgenda.type in listOf(
                    AgendaType.PRAISE_PARTY,
                    AgendaType.DENOUNCE_PARTY
                ) && oldAgenda.subjectParams["party"] == agenda.subjectParams["party"]
            }, "newAgenda-RepeatPraiseDenounce")

            AgendaType.REQUEST -> return agenda.attachedRequest != null && mt.currentCharacters.containsAll(agenda.attachedRequest!!.issuedTo) &&
                    agenda.attachedRequest!!.let {
                        it.issuedTo.intersect(
                            it.issuedBy
                        ).isEmpty()
                    }

            AgendaType.PROMISE -> return agenda.attachedRequest != null &&
                    agenda.attachedRequest!!.issuedTo.singleOrNull() == sbjCharacter

            AgendaType.NOMINATE -> {
                if (mt.type != Meeting.MeetingType.DIVISION_LEADER_ELECTION) return false
                if (!reason(mt.nominationFinishedTime == null, "newAgenda-NominationsClosed")) return false
                val nominee = agenda.subjectParams["character"] ?: return false
                val party = mt.involvedParty?.let { parent.parties[it] } ?: return false
                return nominee in party.members && nominee in mt.scheduledCharacters &&
                    reason(mt.agendas.none { it.type == NOMINATE && it.subjectParams["character"] == nominee },
                        "newAgenda-DuplicateNominee")
            }
            //You can choose the person to request, and one of the actions that the person can do. The command is issued immediately, and other people can opt in.
            //The below actions are executed by the leader. Party members can request the leader to do these actions.
            //"workingHoursChange" -> return mt.involvedParty != "" && mt.type == "divisionDailyConference" && parent.places[agenda.subjectParams["where"]]!!.responsibleParty == mt.involvedParty
            //"reassignWorkersToApparatus" -> return mt.involvedParty != "" && mt.type == "divisionDailyConference" && parent.places[agenda.subjectParams["where"]]!!.responsibleParty == mt.involvedParty //TODO: check apparatus key.
            //"salary" -> return mt.involvedParty != "" && mt.type == "divisionDailyConference" && !parent.parties[mt.involvedParty]!!.isSalaryPaid
            AgendaType.APPOINT_MEETING -> return true

            AgendaType.FIRE_MANAGER -> return mt.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE && parent.parties[mt.involvedParty]!!.leader == sbjCharacter &&
                    agenda.subjectParams["character"] in mt.currentCharacters
                    && sbjCharObj.division?.policies?.contains("jobStability") != true
            //TODO: impeach, fire division leader, etc. This is done by the cabinet meeting.
            //TODO: Also update NewAgendaUI.kt


        }
        return false
    }

    override fun deltaWill(): MutualityMatrix {
        val meeting = parent.characters[sbjCharacter]!!.currentMeeting!!
        val w = MutualityMatrix()
        when (agenda.type) {
            AgendaType.PRAISE -> w.addWill(
                sbjCharacter, parent.getMutNorm(
                    sbjCharacter,
                    agenda.subjectParams["character"]!!
                ) * 5.0 * sbjCharObj.stats.eScale, ""
            )

            AgendaType.DENOUNCE -> w.addWill(
                sbjCharacter, parent.getMutNorm(
                    sbjCharacter,
                    agenda.subjectParams["character"]!!
                ) * -7.0 * sbjCharObj.stats.pScale, ""
            )

            AgendaType.NOMINATE -> w.addWill(
                sbjCharacter, parent.getMutNorm(
                    sbjCharacter,
                    agenda.subjectParams["character"]!!
                ) * 20.0 * sbjCharObj.stats.pScale, ""
            )

            AgendaType.PRAISE_PARTY -> w.addWill(
                sbjCharacter, parent.getPartyMutNorm(
                    meeting.involvedParty,
                    agenda.subjectParams["party"]!!
                ) * 3.0 * sbjCharObj.stats.eScale, ""
            )

            AgendaType.DENOUNCE_PARTY -> w.addWill(
                sbjCharacter, parent.getPartyMutNorm(
                    meeting.involvedParty,
                    agenda.subjectParams["party"]!!
                ) * -5.0 * sbjCharObj.stats.pScale, ""
            )

            AgendaType.FIRE_MANAGER -> w.addWill(
                sbjCharacter, parent.getMutNorm(
                    sbjCharacter,
                    agenda.subjectParams["character"]!!
                ) * 10.0 * (sbjCharObj.stats.pScale) - 20.0 * sbjCharObj.stats.eScale //With high ethos, you feel compassion for the fired manager. With high pathos, you feel good about firing the manager you dislike.
                , ""
            )

            //With high pathos, you don't want to show weakness by requesting things.
            //With high ethos, you feel better about requesting things from people you like.
            AgendaType.REQUEST -> w.addWill(
                sbjCharacter, -10.0 * sbjCharObj.stats.pScale
                        + 10 * sbjCharObj.stats.eScale * parent.getMutNorm(
                    sbjCharacter,
                    (agenda.attachedRequest!!.issuedTo).first()
                ), ""
            )

            //With high ethos, making a promise to people you care about feels meaningful.
            //With high pathos, you are more reluctant to commit publicly.
            AgendaType.PROMISE -> w.addWill(
                sbjCharacter,
                meeting.currentCharacters.filter { it != sbjCharacter }
                    .sumOf { parent.getMutNorm(sbjCharacter, it) } * 5.0 * sbjCharObj.stats.eScale
                        - 5.0 * sbjCharObj.stats.pScale, ""
            )

            else -> {}
        }

        val effectivity = meeting.legacyMutualityAttention / 100.0 * sbjCharObj.will / ReadOnly.const("mutualityMax")
        meeting.currentCharacters.filter { it != sbjCharacter }.forEach { listener ->
            affectListenerMutuality(effectivity, w, agenda, sbjCharacter, listener, parent)
        }
        return w
    }

    companion object {

        fun affectListenerMutuality(
            effectivity: Double,
            w: MutualityMatrix,
            agenda: MeetingAgenda,
            sbjCharacter: String,
            listener: String,
            parent: GameState
        ) {
            when (agenda.type) {
                PROOF_OF_WORK -> {

                }

                NOMINATE -> {
                    if (agenda.subjectParams["character"]!! == listener) {
                        w.addMutuality(
                            agenda.subjectParams["character"]!!,
                            sbjCharacter,
                            20.0 * effectivity,
                            "Nominate;$sbjCharacter"
                        )
                    }
                }

                REQUEST -> {
                    //If the request is directed to the listener, decide if this is a reasonable request.
                    if (agenda.attachedRequest!!.issuedTo.contains(listener)) {
                        //If the listener likes the requester, they are more willing to comply with the request.
                        w.addMutuality(
                            listener,
                            sbjCharacter,
                            10.0 * effectivity * (parent.getMutNorm(
                                listener,
                                sbjCharacter
                            ) - agenda.attachedRequest!!.difficulty(parent) / 100.0),
                            "Request;$sbjCharacter"
                        )
                    }

                }

                PRAISE -> {
                    if (agenda.subjectParams["character"]!! == listener) {
                        w.addMutuality(
                            agenda.subjectParams["character"]!!,
                            sbjCharacter,
                            5.0 * effectivity,
                            "Praise;$sbjCharacter"
                        )
                    }
                    w.addMutuality(
                        listener,
                        agenda.subjectParams["character"]!!,
                        1.0 * effectivity,
                        "PraiseByWitness;$sbjCharacter"
                    )
                    //Affect mutuality with the praiser based on how much the listener likes the praised.
                    w.addMutuality(
                        listener,
                        sbjCharacter,
                        1.0 * effectivity * parent.getMutNorm(listener, agenda.subjectParams["character"]!!),
                        "PraiseByWitness;$sbjCharacter"
                    )
                }

                DENOUNCE -> {
                    if (agenda.subjectParams["character"]!! == listener) {
                        w.addMutuality(
                            agenda.subjectParams["character"]!!,
                            sbjCharacter,
                            -7.0 * effectivity,
                            "Denounce;$sbjCharacter"
                        )
                    }
                    w.addMutuality(
                        listener,
                        agenda.subjectParams["character"]!!,
                        -2.0 * effectivity,
                        "DenounceByWitness;$sbjCharacter"
                    )
                    //Affect mutuality with the denouncer based on how much the listener likes the denounced.
                    w.addMutuality(
                        listener,
                        sbjCharacter,
                        -2.0 * effectivity * parent.getMutNorm(listener, agenda.subjectParams["character"]!!),
                        "DenounceByWitness;$sbjCharacter"
                    )
                }

                PRAISE_PARTY -> {
                }

                DENOUNCE_PARTY -> {

                }

                BUDGET_PROPOSAL -> {

                }

                POLICY_CHANGE -> {

                }

                APPOINT_MEETING -> {

                }

                FIRE_MANAGER -> {
                    if (agenda.subjectParams["character"] == listener) {
                        w.addMutuality(
                            agenda.subjectParams["character"]!!,
                            sbjCharacter,
                            -20.0 * effectivity,
                            "FireManager;$sbjCharacter"
                        )
                    }
                }

                PROMISE -> {
                    // Listeners gain mutuality toward the promiser; those the promise was made to gain more.
                    val attendees = agenda.attachedRequest!!.issuedBy
                    val isDirectlyAddressed = listener in attendees || attendees.isEmpty()
                    val base = if (isDirectlyAddressed) 10.0 else 3.0
                    w.addMutuality(
                        listener,
                        sbjCharacter,
                        base * effectivity,
                        "Promise;$sbjCharacter"
                    )
                }
            }
        }

        fun agendaOneShotEffect(
            meeting: Meeting,
            agenda: MeetingAgenda,
            sbjCharacter: String,
            parent: GameState
        ) {
            when (agenda.type) {
                AgendaType.PROOF_OF_WORK -> {
                }

                AgendaType.REQUEST -> {
                    parent.registerRequest(agenda.attachedRequest!!, agenda.type.name, meeting)
                }

                AgendaType.PROMISE -> {
                    // Register the promise as a request with the author as the one who must fulfill it.
                    parent.registerRequest(agenda.attachedRequest!!, agenda.type.name, meeting)
                }

                AgendaType.BUDGET_PROPOSAL -> {
                    with(parent) {
                        val finalBudget = agenda.attachedBudget!!
                        ////////////////////Stationwide budget proposal//////////////////
                        if (meeting.involvedParty == "cabinet") {
                            //triumvirate and cabinet share the same budget.
                            parties["cabinet"]!!.isBudgetProposed = true
                            parties["triumvirate"]!!.isBudgetProposed = true
                            parties["cabinet"]!!.isBudgetResolved = true
                            parties["triumvirate"]!!.isBudgetResolved = true
                            parties["cabinet"]!!.proposedBudgets[agenda.author] = finalBudget
                            parties["triumvirate"]!!.proposedBudgets[agenda.author] = finalBudget
                            parties["cabinet"]!!.budget = finalBudget
                            parties["triumvirate"]!!.budget = finalBudget
                            places["reservoirEast"]!!.resources["water"] -= finalBudget.sum("water")
                            places["farm"]!!.resources["ration"] -= finalBudget.sum("ration")
                            places["mainControlRoom"]!!.resources["phosphorus"] -= finalBudget.sum("phosphorus")
                            finalBudget.value.forEach { budget ->
                                val guildHall = parties[budget.key]!!.home
                                places[guildHall]!!.resources.plusAssign(budget.value)
                            }
                        }
                        ////////////////////Division budget proposal//////////////////
                        else {
                            val division = parties[meeting.involvedParty]!!
                            division.isBudgetProposed = true
                            division.isBudgetResolved = true
                            division.proposedBudgets[agenda.author] = finalBudget
                            division.budget = finalBudget
                            places[division.home]!!.resources -= finalBudget.sum()
                            finalBudget.value.forEach { budget ->
                                parties[budget.key]!!.budget = Budget(hashMapOf(budget.key to budget.value))
                                val workplace = parties[budget.key]!!.home
                                places[workplace]!!.resources.plusAssign(budget.value)
                            }
                        }
                    }
                }

                AgendaType.PRAISE -> {
                    //Spread the information about the relation between the praiser and the praised.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxCharacter = agenda.subjectParams["character"]!!,
                        amount = parent.getMutuality(sbjCharacter, agenda.subjectParams["character"]!!)
                            .toInt() + (0..5).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }
                }

                AgendaType.DENOUNCE -> {
                    //Spread the information about the relation between the denouncer and the denounced.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxCharacter = agenda.subjectParams["character"]!!,
                        amount = parent.getMutuality(sbjCharacter, agenda.subjectParams["character"]!!)
                            .toInt() - (0..7).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }
                }

                AgendaType.PRAISE_PARTY -> {
                    //Spread the information about the relation between the praiser and the praised party.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.PARTY_MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxParty = agenda.subjectParams["party"]!!,
                        amount = parent.getCharToPartyMutuality(sbjCharacter, agenda.subjectParams["party"]!!)
                            .toInt() + (0..3).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }
                }

                AgendaType.DENOUNCE_PARTY -> {
                    //Spread the information about the relation between the denouncer and the denounced party.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.PARTY_MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxParty = agenda.subjectParams["party"]!!,
                        amount = parent.getCharToPartyMutuality(sbjCharacter, agenda.subjectParams["party"]!!)
                            .toInt() - (0..5).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }
                }

                AgendaType.NOMINATE -> {
                    //Nomination is handled in Meeting.kt
                    //Spread the information about the relation between the nominator and the nominee.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxCharacter = agenda.subjectParams["character"]!!,
                        amount = parent.getMutuality(sbjCharacter, agenda.subjectParams["character"]!!)
                            .toInt() + (0..20).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }
                }

                AgendaType.FIRE_MANAGER -> {
                    val manager = agenda.subjectParams["character"] as String

                    //If the manager is in the division, fire them.
                    meeting.involvedParty.run {
                        val party = parent.parties[this]!!
                        if (party.type == Party.Type.DIVISION && manager in party.members) {
                            Logger.write(
                                "The manager $manager of the division ${party.name} is fired.",
                                Logger.LogLevel.INFO
                            )
                            party.removeMember(manager)
                        }
                    }
                    //Fire manager from the workplace parties in the division, too.
                    parent.parties.filter { (_, value) -> value.type == Party.Type.WORKPLACE && manager in value.members && value.workplace.responsibleDivision == meeting.involvedParty }
                        .forEach { (_, value) ->
                            Logger.write(
                                "The manager $manager of the workplace party ${value.name} is fired.",
                                Logger.LogLevel.INFO
                            )
                            value.removeMember(manager)
                        }

                    //Spread the information about the relation between the firer and the fired.
                    Information(
                        author = null,
                        creationTime = parent.time,
                        type = InformationType.MUTUALITY,
                        tgtTime = parent.time,
                        tgtCharacter = sbjCharacter,
                        auxCharacter = agenda.subjectParams["character"]!!,
                        amount = parent.getMutuality(sbjCharacter, agenda.subjectParams["character"]!!)
                            .toInt() - (0..20).random()
                    ).also {
                        it.knownTo.addAll(meeting.currentCharacters)
                        parent.addInformation(it)
                    }

                }

                AgendaType.POLICY_CHANGE -> {
                    val party = meeting.involvedParty?.let { parent.parties[it] }
                        ?: throw IllegalStateException("Policy agenda has no target party.")
                    val policy = agenda.subjectParams["policy"]
                        ?: throw IllegalStateException("Policy agenda has no selected policy.")
                    val category = PolicyCatalog.categoryOf(policy)
                        ?: throw IllegalStateException("Policy agenda contains an unknown policy: $policy")
                    check(PolicyCatalog.isAllowed(policy, party.type)) {
                        "Policy $policy is not allowed for ${party.type} parties."
                    }
                    party.policies.removeAll(PolicyCatalog.categories[category].orEmpty().toSet())
                    party.policies.add(policy)
                    if (policy == "workhourLimit") PolicyCatalog.enforceWorkHourLimits(parent)
                }

                else -> {
                }
            }
        }
    }

}