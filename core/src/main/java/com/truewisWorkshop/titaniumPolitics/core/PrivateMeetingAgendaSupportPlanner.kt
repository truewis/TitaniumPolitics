package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.NPCRoutines.AnnounceInfoRoutine
import com.titaniumPolitics.game.core.gameActions.*
import kotlin.math.max

object PrivateMeetingAgendaSupportPlanner {
    private const val HORIZON_DAYS = 2

    fun predictFor(state: GameState, characterName: String): List<PredictedAgendaSupport> {
        val character = state.characters[characterName] ?: return emptyList()
        val predictions = arrayListOf<PredictedAgendaSupport>()
        val horizon = HORIZON_DAYS * ReadOnly.constInt("lengthOfDay")

        privateRequestAgendas(state, characterName).forEach { (recipient, agenda) ->
            privateMeetingPrediction(state, characterName, recipient, horizon)?.let { meeting ->
                predictions += PredictedAgendaSupport(meeting, agenda, support = true)
            }
        }

        if ("extrovert" in character.trait) {
            likelyTalkTarget(state, characterName, horizon)?.let { target ->
                val meeting = privateMeetingPrediction(state, characterName, target, horizon)
                if (meeting != null) {
                    gossipAgendas(state, characterName, meeting).forEach { agenda ->
                        predictions += PredictedAgendaSupport(meeting, agenda, support = true)
                    }
                }
            }
        }
        return predictions
    }

    fun recommendInformationKeys(
        state: GameState,
        characterName: String,
        predictions: List<PredictedAgendaSupport> = predictFor(state, characterName)
    ): List<String> {
        val character = state.characters[characterName] ?: return emptyList()
        val recommended = linkedSetOf<String>()
        predictions.forEach { prediction ->
            var bestKey: String? = null
            var bestEffectivity = 0.0
            state.informations.forEach { (key, info) ->
                if (characterName !in info.knownTo) return@forEach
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

    fun nextInformationNeed(
        state: GameState,
        characterName: String,
        predictions: List<PredictedAgendaSupport> = predictFor(state, characterName)
    ): AgendaEvidenceNeed? {
        val character = state.characters[characterName] ?: return null
        for (prediction in predictions) {
            if (bestKnownEvidence(state, characterName, prediction) != null) {
                PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceStatus(prediction, "known_match")
                continue
            }

            val needs = evidenceNeeds(state, prediction.agenda)
            if (needs.isEmpty()) {
                val status = if (isKnownOnlyEvidence(prediction.agenda)) "known_only" else "no_supported_need"
                PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceStatus(prediction, status)
                continue
            }

            for (need in needs) {
                if (state.places[need.targetPlace] == null) {
                    PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceNeed(prediction, need, "missing_place")
                    continue
                }
                val examine = Examine(characterName, need.targetPlace, need.informationType).apply {
                    injectParent(state)
                }
                if (!examine.isValid()) {
                    PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceNeed(prediction, need, "examine_blocked")
                    continue
                }
                if (character.place.shortestPathAndTimeTo(need.targetPlace, characterName) == null) {
                    PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceNeed(prediction, need, "unreachable")
                    continue
                }

                val supportsPrediction = previewInformation(state, characterName, need)
                    .any { info ->
                        val score = prediction.agenda.effectivityScore(
                            state,
                            prediction.meeting,
                            info,
                            character
                        )
                        if (prediction.support) score > 0.0 else score < 0.0
                    }
                if (supportsPrediction) {
                    PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceNeed(prediction, need, "collectable")
                    return need
                } else {
                    PrivateMeetingAgendaPlannerInstrumentation.recordEvidenceNeed(prediction, need, "no_agenda_signal")
                }
            }
        }
        return null
    }

    internal fun denounceThresholdForTalk(
        state: GameState,
        speaker: String,
        otherAttendees: Collection<String>
    ): Double {
        val speakerCharacter = state.characters[speaker]
            ?: throw IllegalArgumentException("Unknown private-talk speaker: $speaker")
        val baseThreshold = AgendaRelationshipThresholds.denounceThreshold(
            speakerCharacter,
            ReadOnly.const("PrivateDenounceMutualityThreshold")
        )
        if (otherAttendees.isEmpty()) return baseThreshold

        val averageMutuality = otherAttendees.map { state.getMutuality(speaker, it) }.average()
        val scaleStart = ReadOnly.const("DenounceMutualityScaleStart")
        val mutualityMax = ReadOnly.const("mutualityMax")
        val maxThreshold = max(baseThreshold, ReadOnly.const("MaxDenounceMutualityThreshold"))
        val closeness = if (mutualityMax > scaleStart) {
            ((averageMutuality - scaleStart) / (mutualityMax - scaleStart)).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        return baseThreshold + (maxThreshold - baseThreshold) * closeness
    }

    private fun bestKnownEvidence(
        state: GameState,
        characterName: String,
        prediction: PredictedAgendaSupport
    ): String? {
        val character = state.characters[characterName] ?: return null
        var bestKey: String? = null
        var bestEffectivity = 0.0
        state.informations.forEach { (key, info) ->
            if (characterName !in info.knownTo) return@forEach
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
        return bestKey
    }

    private fun evidenceNeeds(
        state: GameState,
        agenda: MeetingAgenda
    ): List<AgendaEvidenceNeed> {
        val requestAction = agenda.attachedRequest?.action
        if (agenda.type == AgendaType.REQUEST && requestAction != null) {
            return when (requestAction) {
                is OfficialResourceTransfer -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.RESOURCES),
                    AgendaEvidenceNeed(requestAction.toWhere, InformationType.RESOURCES)
                )

                is UnofficialResourceTransfer -> listOf(
                    AgendaEvidenceNeed(requestAction.toWhere, InformationType.RESOURCES)
                )

                is Repair -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.APPARATUS),
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.RESOURCES)
                )

                is ConstructionProject -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.RESOURCES)
                )

                is SetWorkers -> listOf(
                    AgendaEvidenceNeed(requestAction.tgtPlace, InformationType.APPARATUS)
                )

                else -> emptyList()
            }
        }

        if (agenda.type !in setOf(AgendaType.PRAISE, AgendaType.DENOUNCE)) return emptyList()
        val subject = agenda.subjectParams["character"] ?: return emptyList()
        val relevantPlaces = state.places.values.filter { place ->
            place.manager == subject ||
                place.responsibleDivision?.let { state.parties[it]?.leader == subject } == true
        }
        return relevantPlaces.flatMap { place ->
            listOf(
                InformationType.RESOURCES,
                InformationType.HUMAN_RESOURCES,
                InformationType.APPARATUS
            ).map { AgendaEvidenceNeed(place.name, it) }
        }
    }

    private fun isKnownOnlyEvidence(agenda: MeetingAgenda): Boolean =
        agenda.type == AgendaType.REQUEST &&
            agenda.attachedRequest?.action is AnnounceInfo

    private fun previewInformation(
        state: GameState,
        characterName: String,
        need: AgendaEvidenceNeed
    ): List<Information> {
        val place = state.places[need.targetPlace] ?: return emptyList()
        return when (need.informationType) {
            InformationType.RESOURCES -> {
                val isHome = place.name.contains("home")
                listOf(
                    Information(
                        author = characterName,
                        creationTime = state.time,
                        type = InformationType.RESOURCES,
                        tgtTime = state.time,
                        tgtCharacter = if (isHome) characterName else null,
                        tgtPlace = place.name,
                        resources = if (isHome) {
                            state.characters[characterName]?.resources ?: place.resources
                        } else {
                            place.resources
                        }
                    )
                )
            }

            InformationType.HUMAN_RESOURCES -> listOf(
                Information(
                    author = characterName,
                    creationTime = state.time,
                    type = InformationType.HUMAN_RESOURCES,
                    tgtTime = state.time,
                    tgtPlace = place.name,
                    amount = place.currentWorker
                )
            )

            InformationType.APPARATUS -> place.apparatuses.map {
                it.getInformation(characterName, place.name, state.time, place)
            }

            else -> emptyList()
        }
    }

    private fun privateRequestAgendas(
        state: GameState,
        characterName: String
    ): List<Pair<String, MeetingAgenda>> {
        val character = state.characters[characterName] ?: return emptyList()
        val requests = arrayListOf<Pair<String, MeetingAgenda>>()

        if (character.type == Character.Type.DIRECTOR) {
            predictResourceTransfer(state, characterName)?.let(requests::add)
            predictRepairRequest(state, characterName)?.let(requests::add)
        }
        predictAnnouncementRequest(state, characterName)?.let(requests::add)
        predictTradeRequests(state, characterName).forEach(requests::add)
        return requests
    }

    private fun predictResourceTransfer(
        state: GameState,
        requester: String
    ): Pair<String, MeetingAgenda>? {
        val character = state.characters[requester] ?: return null
        val horizonHours = horizonHours()
        var best: Triple<Double, String, MeetingAgenda>? = null
        character.division?.divisionPlaces?.forEach { destination ->
            resourceRunways(destination, horizonHours).forEach runwayLoop@{ runway ->
                if (runway.resource == "energy") return@runwayLoop
                val source = state.places.values
                    .filter {
                        it.manager != null &&
                            it.name != destination.name &&
                            it.manager != requester &&
                            it.shortestPathAndTimeTo(character.place.name, requester) != null
                    }
                    .maxByOrNull { it.resources[runway.resource] }
                    ?: return@runwayLoop
                if (source.resources[runway.resource] <= runway.hourlyReserve * 10) {
                    return@runwayLoop
                }
                if (state.requests.values.any {
                        !it.completed && requester in it.issuedBy &&
                            (it.action as? OfficialResourceTransfer)?.let { transfer ->
                                transfer.toWhere == destination.name &&
                                    transfer.resources.containsKey(runway.resource)
                            } == true
                    }
                ) return@runwayLoop

                val amount = max(
                    runway.hourlyReserve * 10,
                    source.resources[runway.resource] * 0.3
                )
                val action = OfficialResourceTransfer(
                    source.manager!!,
                    source.name,
                    destination.name,
                    Resources(runway.resource to amount),
                    state
                )
                if (!action.isValid()) return@runwayLoop
                val agenda = MeetingAgenda(
                    AgendaType.REQUEST,
                    requester,
                    attachedRequest = Request(
                        action,
                        issuedTo = hashSetOf(source.manager!!),
                        issuedBy = hashSetOf(requester),
                        executeTime = state.time,
                        origin = "routine.WorkRoutine.resource_transfer"
                    )
                )
                val urgency = horizonHours - runway.hoursUntilShortage
                if (best == null || urgency > best!!.first) {
                    best = Triple(urgency, source.manager!!, agenda)
                }
            }
        }
        val bestForecast = best ?: return null
        return bestForecast.second to bestForecast.third
    }

    private fun predictRepairRequest(
        state: GameState,
        requester: String
    ): Pair<String, MeetingAgenda>? {
        val character = state.characters[requester] ?: return null
        if ("engineer" in character.trait) return null
        val engineer = state.characters.values
            .filter { "engineer" in it.trait && it.name != requester }
            .maxByOrNull { state.getMutuality(requester, it.name) }
            ?: return null
        val horizonHours = horizonHours()
        val damagedApparatus = character.division?.divisionPlaces
            ?.flatMap { place -> place.apparatuses.map { place to it } }
            ?.mapNotNull { (place, apparatus) ->
                val hoursUntilThreshold = hoursUntilRepairThreshold(apparatus) ?: return@mapNotNull null
                if (hoursUntilThreshold > horizonHours) return@mapNotNull null
                if (
                    state.requests.values.none {
                        !it.completed && requester in it.issuedBy &&
                            (it.action as? Repair)?.apparatusID == apparatus.ID
                    }
                ) Triple(place, apparatus, hoursUntilThreshold) else null
            }
            ?.minByOrNull { it.third }
            ?: return null
        val place = damagedApparatus.first
        val apparatus = damagedApparatus.second
        val action = Repair(engineer.name, place.name, apparatus.ID, state)
        if (!action.isValid()) return null
        val agenda = MeetingAgenda(
            AgendaType.REQUEST,
            requester,
            attachedRequest = Request(
                action,
                issuedTo = hashSetOf(engineer.name),
                issuedBy = hashSetOf(requester),
                executeTime = state.time,
                origin = "routine.WorkRoutine.repair"
            )
        )
        return engineer.name to agenda
    }

    private data class ResourceRunway(
        val resource: String,
        val hourlyNetUse: Double,
        val hourlyReserve: Double,
        val hoursUntilShortage: Double
    )

    private fun horizonHours(): Double =
        (HORIZON_DAYS * ReadOnly.constInt("lengthOfDay")).toDouble() / max(1, ReadOnly.IDTH)

    private fun resourceRunways(destination: Place, horizonHours: Double): List<ResourceRunway> {
        if (destination.isAccidentScene) return emptyList()

        val netHourlyUse = hashMapOf<String, Double>()
        val reserveByResource = hashMapOf<String, Double>()
        val hourlyDemandByApparatus = arrayListOf<Map<String, Double>>()
        destination.apparatuses.forEach { apparatus ->
            if (apparatus.durability <= 0.0) return@forEach

            val demand = hashMapOf<String, Double>()
            (apparatus.currentConsumption + apparatus.currentDistribution).forEach { entry ->
                val hourlyAmount = entry.value * ReadOnly.S_PER_HR
                if (hourlyAmount > 0.0) {
                    demand[entry.key] = (demand[entry.key] ?: 0.0) + hourlyAmount
                    netHourlyUse[entry.key] = (netHourlyUse[entry.key] ?: 0.0) + hourlyAmount
                }
            }
            apparatus.currentProduction.forEach { entry ->
                val hourlyAmount = entry.value * ReadOnly.S_PER_HR
                if (hourlyAmount > 0.0) {
                    netHourlyUse[entry.key] = (netHourlyUse[entry.key] ?: 0.0) - hourlyAmount
                }
            }
            demand.forEach { (resource, hourlyAmount) ->
                reserveByResource[resource] = max(reserveByResource[resource] ?: 0.0, hourlyAmount)
            }
            hourlyDemandByApparatus += demand
        }

        return (netHourlyUse.keys + reserveByResource.keys).mapNotNull { resource ->
            val netUse = netHourlyUse[resource] ?: 0.0
            val reserve = reserveByResource[resource] ?: 0.0
            if (reserve <= 0.0) return@mapNotNull null
            val currentStock = destination.resources[resource]
            val isAlreadyShort = hourlyDemandByApparatus.any { demand ->
                currentStock < (demand[resource] ?: 0.0)
            }
            val hoursUntilShortage = when {
                isAlreadyShort || currentStock <= reserve -> 0.0
                netUse > 0.0 -> (currentStock - reserve) / netUse
                else -> return@mapNotNull null
            }
            if (hoursUntilShortage > horizonHours) return@mapNotNull null
            ResourceRunway(resource, netUse, reserve, hoursUntilShortage)
        }
    }

    private fun hoursUntilRepairThreshold(apparatus: Apparatus): Double? {
        if (apparatus.durability < 70.0) return 0.0
        if (apparatus.isTransportInfrastructure && apparatus.currentWorker >= 1) return null
        if (apparatus.isStorage && apparatus.currentWorker < apparatus.idealWorker) return null

        val durabilityTau = apparatus.currentDurabilityTau
        if (durabilityTau <= 0.0 || !durabilityTau.isFinite()) return null
        val durabilityLossPerHour =
            ReadOnly.S_PER_HR / durabilityTau * ReadOnly.const("DurabilityMax")
        if (durabilityLossPerHour <= 0.0 || !durabilityLossPerHour.isFinite()) return null
        return max(0.0, (apparatus.durability - 70.0) / durabilityLossPerHour)
    }

    private fun predictAnnouncementRequest(
        state: GameState,
        requester: String
    ): Pair<String, MeetingAgenda>? {
        val cabinet = state.parties["cabinet"] ?: return null
        val interior = state.parties["interior"] ?: return null
        if (requester !in cabinet.members || requester in interior.directorMembers) return null

        val info = state.informations.values.firstOrNull {
            requester in it.knownTo && AnnounceInfo.isAnnounceable(it) &&
                state.requests.values.none { request ->
                    !request.completed && requester in request.issuedBy &&
                        (request.action as? AnnounceInfo)?.infoKey == it.name
                }
        } ?: return null
        val announcer = state.characters.values
            .filter { it.name in interior.directorMembers && it.name != requester }
            .maxByOrNull { state.getMutuality(requester, it.name) }
            ?: return null
        val announcePlace = AnnounceInfoRoutine.nearestPlaceWithApparatus(
            state.characters[requester]?.place?.name ?: return null,
            state
        ) ?: return null
        val action = AnnounceInfo(announcer.name, announcePlace, info.name, state)
        val agenda = MeetingAgenda(
            AgendaType.REQUEST,
            requester,
            attachedRequest = Request(
                action,
                issuedTo = hashSetOf(announcer.name),
                issuedBy = hashSetOf(requester),
                executeTime = state.time,
                origin = "routine.WorkRoutine.announce_information"
            )
        )
        return announcer.name to agenda
    }

    private fun predictTradeRequests(
        state: GameState,
        buyerName: String
    ): List<Pair<String, MeetingAgenda>> {
        val buyer = state.characters[buyerName] ?: return emptyList()
        val tradeNeeds = linkedMapOf<String, Double>()
        fun addTradeNeed(resource: String, amount: Double) {
            if (resource != "energy" && amount > 0.0) tradeNeeds[resource] = max(tradeNeeds[resource] ?: 0.0, amount)
        }

        state.requests.values.filter { request ->
            request.isPendingFor(buyerName) &&
                request.action is UnofficialResourceTransfer &&
                (request.action as UnofficialResourceTransfer).fromHome &&
                !buyer.resources.contains((request.action as UnofficialResourceTransfer).resources)
        }.forEach { request ->
            val transfer = request.action as UnofficialResourceTransfer
            transfer.resources.toHashMap().forEach { (resource, amount) ->
                addTradeNeed(resource, amount - buyer.resources[resource])
            }
        }

        val divisionParty = state.parties.values.firstOrNull {
            it.leader == buyerName && it.type == Party.Type.DIVISION
        }
        divisionParty?.let { party ->
            val upcomingMeeting = state.scheduledMeetings.values.firstOrNull {
                it.involvedParty == party.name &&
                    buyerName in it.scheduledCharacters &&
                    it.time in state.time..(state.time + HORIZON_DAYS * ReadOnly.constInt("lengthOfDay"))
            }
            if (upcomingMeeting != null) {
                val feastScore = buyer.stats.eScale +
                    (if ("gourmand" in buyer.trait) 0.5 else 0.0) +
                    (if ("charismatic" in buyer.trait) 0.3 else 0.0) +
                    (1.0 - party.integrityNorm).coerceIn(0.0, 1.0) * 0.6
                val neededFood = upcomingMeeting.scheduledCharacters.size.toDouble() -
                    buyer.resources["fineFood"]
                if (feastScore > ReadOnly.const("FeastWillingnessThreshold")) {
                    addTradeNeed("fineFood", neededFood)
                }
            }
        }

        val campaignElection = buyer.division?.let { division ->
            state.scheduledMeetings.values.firstOrNull {
                it.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION &&
                    it.involvedParty == division.name &&
                    it.time in state.time..(state.time + HORIZON_DAYS * ReadOnly.constInt("lengthOfDay"))
            }
        }
        if (campaignElection != null) {
            NonPlayerAgent.chooseLuxuryResource(buyer) { resource ->
                state.publicPlaces.values.any { it.resources[resource] > 0.0 }
            }?.let { gift ->
                addTradeNeed(
                    gift.resourceName,
                    gift.giftAmount * 3.0 - buyer.resources[gift.resourceName]
                )
            }
        }

        if ("bargainer" in buyer.trait && "thief" !in buyer.trait && buyer.reliant > 0) {
            val horizonConsumption = buyer.reliant * HORIZON_DAYS
            val rationNearThreshold = buyer.resources["ration"] - horizonConsumption <= buyer.reliant
            val waterNearThreshold = buyer.resources["water"] - horizonConsumption <= buyer.reliant
            val likelyPurchase = when {
                rationNearThreshold -> "ration"
                waterNearThreshold -> "water"
                else -> null
            }
            likelyPurchase?.let { resource ->
                addTradeNeed(resource, buyer.reliant * 10.0)
            }
        }

        return tradeNeeds.entries.flatMap { (resource, amount) ->
            val storeServer = state.parties.values.firstOrNull { party ->
                party.type == Party.Type.WORKPLACE &&
                    party.treasurer != null &&
                    party.treasurer != buyerName &&
                    party.home?.let { home ->
                        state.places[home]?.let { place ->
                            place.responsibleDivision == null && place.name.contains(resource)
                        }
                    } == true
            }?.treasurer
            val knownSuppliers = state.informations.values
                .filter {
                    it.type == InformationType.RESOURCES &&
                        it.tgtCharacter != null &&
                        it.tgtCharacter != buyerName &&
                        it.resources[resource] > amount &&
                        buyerName in it.knownTo
                }
                .mapNotNull { it.tgtCharacter }
                .distinct()
            val supplier = when {
                storeServer != null -> storeServer.takeIf {
                    (state.characters[it]?.resources?.get(resource) ?: 0.0) >= amount
                }
                knownSuppliers.isNotEmpty() -> knownSuppliers
                    .filter { (state.characters[it]?.resources?.get(resource) ?: 0.0) >= amount }
                    .maxByOrNull { state.getMutuality(buyerName, it) }
                else -> state.activeCharacters.keys
                    .filter {
                        it != buyerName &&
                            state.characters[it]?.type != Character.Type.ANON &&
                            (state.characters[it]?.resources?.get(resource) ?: 0.0) >= amount
                    }
                    .maxByOrNull { state.characters[it]?.resources?.get(resource) ?: 0.0 }
            }
            if (supplier == null) return@flatMap emptyList()
            val action = UnofficialResourceTransfer(
                supplier,
                buyer.place.name,
                "home_$buyerName",
                true,
                Resources(resource to amount)
            ).apply { injectParent(state) }
            if (!action.isValid()) return@flatMap emptyList()
            val agenda = MeetingAgenda(
                AgendaType.REQUEST,
                buyerName,
                attachedRequest = Request(
                    action,
                    issuedTo = hashSetOf(supplier),
                    issuedBy = hashSetOf(buyerName),
                    executeTime = state.time,
                    origin = "routine.BuyRoutine.private_trade"
                )
            )
            listOf(supplier to agenda)
        }
    }

    private fun likelyTalkTarget(
        state: GameState,
        characterName: String,
        horizon: Int
    ): String? {
        val character = state.characters[characterName] ?: return null
        return state.activeCharacters.keys
            .filter { target ->
                target != characterName &&
                    state.getMutNorm(characterName, target) > 0.0 &&
                    state.characters[target]?.place?.let { targetPlace ->
                        character.place.shortestPathAndTimeTo(targetPlace.name, characterName)
                            ?.second?.let { it <= horizon } == true
                    } == true
            }
            .maxByOrNull { state.getMutuality(characterName, it) }
    }

    private fun privateMeetingPrediction(
        state: GameState,
        speaker: String,
        other: String,
        horizon: Int
    ): Meeting? {
        val speakerCharacter = state.characters[speaker] ?: return null
        val otherCharacter = state.characters[other] ?: return null
        val eta = speakerCharacter.place
            .shortestPathAndTimeTo(otherCharacter.place.name, speaker)
            ?.second ?: return null
        if (eta > horizon) return null
        val attendees = hashSetOf(speaker, other)
        return Meeting(
            time = state.time + eta,
            type = Meeting.MeetingType.TALK,
            scheduledCharacters = attendees.toHashSet(),
            place = otherCharacter.place.name,
            currentCharacters = attendees
        ).apply {
            currentSpeaker = speaker
            startTime = state.time + eta
        }
    }

    private fun gossipAgendas(
        state: GameState,
        speaker: String,
        meeting: Meeting
    ): List<MeetingAgenda> {
        val enemy = state.characters.minByOrNull { state.getMutuality(speaker, it.key) }?.key
            ?: return emptyList()
        val otherAttendees = meeting.currentCharacters.filter { it != speaker }
        if (state.getMutuality(speaker, enemy) <
            denounceThresholdForTalk(state, speaker, otherAttendees)
        ) {
            return listOf(
                MeetingAgenda(AgendaType.DENOUNCE, speaker).apply {
                    subjectParams["character"] = enemy
                }
            )
        }

        val friend = state.characters.values
            .filter {
                it.name != speaker &&
                    state.getMutuality(speaker, it.name) > ReadOnly.const("FriendMutualityThreshold")
            }
            .maxByOrNull { state.getMutuality(speaker, it.name) }
            ?: return emptyList()
        return listOf(
            MeetingAgenda(AgendaType.PRAISE, speaker).apply {
                subjectParams["character"] = friend.name
            }
        )
    }
}
