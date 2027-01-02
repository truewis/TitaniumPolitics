package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.AgendaSupportPlanner
import com.titaniumPolitics.game.core.Character
import com.titaniumPolitics.game.core.GameEngine
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.NonPlayerAgent
import com.titaniumPolitics.game.core.Party
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Request
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.PrivateMeetingAgendaSupportPlanner
import com.titaniumPolitics.game.core.ReadOnly.constInt
import com.titaniumPolitics.game.core.gameActions.AnnounceInfo
import com.titaniumPolitics.game.core.gameActions.Examine
import com.titaniumPolitics.game.core.gameActions.ConstructionProject
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.PrepareInfo
import com.titaniumPolitics.game.core.gameActions.Repair
import com.titaniumPolitics.game.core.gameActions.SetWorkers
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.math.max

@Serializable
class WorkRoutine(var workplace: String) : Routine() {
    var corruptionTimer = 0

    /**
     * Timer to limit how often the character acquires luxury resources (fineFood) for feasts and presents.
     */
    var luxuryAcquisitionTimer = 0

    /**
     * Timer to limit how often the character will transfer resource to places that are short of it.
     */
    var transferResourceTimer = 0
    var repairApparatusTimer = 0
    var projectStaffingTimer = 0
    var constructionTimer = 0
    var announceInfoTimer = 0
    var try_prepare_info = 0
    val meetingsAttended = hashSetOf<String>()
    val failedRequests = hashSetOf<String>()
    @Transient
    private val failedMeetingAt = mutableMapOf<String, Int>()
    @Transient
    private var interruptedForMeeting: String? = null
    @Transient
    private var lastProactiveDelivery = -1

    /**
     * Tracks the simple class names of subroutine types that have previously failed during this
     * WorkRoutine's lifetime. Failed subroutine types will not be retried.
     */
    val failedSubroutineTypes = hashSetOf<String>()

    init {
        priority = PRIORITY_WORK
    }

    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        failedMeetingAt.entries.removeIf { it.value != gState.time }
        //If work hours are over, rest. Also, if the character is too hungry, thirsty, or sick, rest. (Which is checked earlier.)
        if (!isWorkCondition(name, place, workplace, gState))
            return success()
        val character = gState.characters[name]!!
        if (subroutines.isNotEmpty()) {
            val active = subroutines.single()
            if (active.success || active.failed) return null
            val isOverseer = gState.places[workplace]?.workplaceParty?.overseer == name
            val workplaceParty = gState.places[workplace]?.workplaceParty?.name
            val currentMeeting = character.currentMeeting
            val alreadyAttending = active is MeetingRoutine &&
                currentMeeting != null && active.meetingName == currentMeeting.ID
            val emergency = active is RescueRoutine || active is InvestigateAndClearAccidentRoutine
            if (isOverseer && !alreadyAttending && !emergency &&
                (currentMeeting == null || currentMeeting.involvedParty == workplaceParty)
            ) {
                val workplaceMeetingDue = (gState.scheduledMeetings.values + gState.ongoingMeetings.values).any {
                    if (it.type != Meeting.MeetingType.DIVISION_DAILY_CONFERENCE ||
                        it.involvedParty != workplaceParty ||
                        name !in it.scheduledCharacters ||
                        (it.ID in meetingsAttended && currentMeeting != it) ||
                        (active is MeetingRoutine && active.meetingName == it.ID) ||
                        failedMeetingAt[it.ID] == gState.time
                    ) return@any false
                    val eta = gState.places[place]!!.shortestPathAndTimeTo(it.place, name)?.second
                        ?: return@any false
                    it.ID in gState.ongoingMeetings ||
                        it.isValidTimeToStart(gState.time + eta) ||
                        it.isValidTimeToStart(gState.time + eta + 30)
                }
                if (workplaceMeetingDue) {
                    if (active is MeetingRoutine && !active.hasAttended)
                        meetingsAttended.remove(active.meetingName)
                    interruptedForMeeting = active.ID
                    active.failed()
                }
            }
            return null
        }

        // Mandatory: already forced into a meeting - handle immediately outside the priority queue.
        if (character.currentMeeting != null) {
            if (subroutines.none {
                    it is MeetingRoutine && it.meetingName == gState.meetingName(character.currentMeeting!!)
                })
                return pickMeetingRoutine(name, character.currentMeeting!!).apply {
                    priority = PRIORITY_MEETING
                }
        }
        // Build a priority queue of candidate subroutines.
        // Each entry is a lazy factory paired with an urgency score; only the winning factory is invoked.
        val candidates = mutableListOf<Pair<() -> Routine, Int>>()

        //1. If an accident happened in the place of my control, investigate and clear it.
        if (!failedSubroutineTypes.contains(InvestigateAndClearAccidentRoutine::class.java.simpleName)) {
            gState.places.values.firstOrNull {
                it.responsibleDivision != null && gState.parties[it.responsibleDivision]!!.members.contains(
                    name
                ) && it.isAccidentScene
            }?.also { accidentPlace ->
                if (subroutines.none { it is InvestigateAndClearAccidentRoutine && it.investigatePlace == accidentPlace.name }) {
                    candidates += Pair(
                        { InvestigateAndClearAccidentRoutine(accidentPlace.name) },
                        PRIORITY_WORK + 10000
                    )
                }
            }
        }

        //2. Rescue people - only if I am in the safety division and has emt trait
        if (character.division?.name == "safety" && "emt" in character.trait) {
            if (!failedSubroutineTypes.contains(RescueRoutine::class.java.simpleName)) {
                gState.places.values.firstOrNull {
                    it.characters.any { charName -> gState.characters[charName]!!.isUnconscious }
                }?.also { place1 ->
                    val charToRescueName = place1.characters.first { charName ->
                        gState.characters[charName]!!.isUnconscious
                    }
                    if (subroutines.none { it is RescueRoutine && it.rescuee == charToRescueName }) {
                        Logger.write(
                            "$name is going to rescue $charToRescueName at ${place1.name}",
                            Logger.LogLevel.ACTION_VERBOSE
                        )
                        candidates += Pair({ RescueRoutine(charToRescueName) }, PRIORITY_WORK + 8000)
                    }
                }
            }
        }

        val canSearchForSuspects = character.division?.name == "safety" &&
            "soldier" in character.trait &&
            !failedSubroutineTypes.contains(ArrestRoutine::class.java.simpleName)
        val safetyMembers = if (canSearchForSuspects) {
            gState.parties["safety"]?.members ?: emptySet()
        } else {
            emptySet()
        }
        val hatedThreshold = if (canSearchForSuspects) {
            constInt("ArrestHatedThreshold").toDouble()
        } else {
            0.0
        }
        //2b. Arrest criminals - only if I am in the safety division and has soldier trait
        val knownIllegalTargets = if (canSearchForSuspects) {
            gState.informations.values
                .asSequence()
                .filter { name in it.knownTo && it.action is UnofficialResourceTransfer }
                .mapNotNull { it.tgtCharacter }
                .toHashSet()
        } else {
            emptySet()
        }
        val suspectName = if (canSearchForSuspects) {
            gState.characters.values.firstOrNull { suspect ->
                if (suspect.isUnconscious ||
                    suspect.name == name ||
                    suspect.name in safetyMembers
                ) return@firstOrNull false
                if (suspect.name in knownIllegalTargets) return@firstOrNull true
                if (safetyMembers.isEmpty()) return@firstOrNull false

                var mutualityTotal = 0.0
                for (member in safetyMembers) {
                    mutualityTotal += gState.getMutuality(member, suspect.name)
                }
                mutualityTotal / safetyMembers.size < hatedThreshold
            }?.name
        } else {
            null
        }
        if (suspectName != null && subroutines.none { it is ArrestRoutine && it.suspect == suspectName }) {
            Logger.write(
                "$name is going to arrest $suspectName",
                Logger.LogLevel.ACTION_VERBOSE
            )
            candidates += Pair({ ArrestRoutine(suspectName) }, PRIORITY_WORK + 7000)
        }

        //3. If missed a conference - urgency is high because the meeting is already happening
        if (subroutines.none { it is MeetingRoutine }) {
            val missingMeeting = gState.ongoingMeetings.values
                .sortedByDescending {
                    it.involvedParty == gState.places[workplace]?.workplaceParty?.name &&
                        gState.places[workplace]?.workplaceParty?.overseer == name
                }
                .firstOrNull {
                    it.scheduledCharacters.contains(name) && !it.currentCharacters.contains(name) &&
                        failedMeetingAt[it.ID] != gState.time &&
                        gState.places[place]!!.shortestPathAndTimeTo(it.place, name) != null
                }
            if (missingMeeting != null && gState.meetingName(missingMeeting) !in meetingsAttended) {
                candidates += Pair(
                    { pickMeetingRoutine(name, missingMeeting).apply { priority = PRIORITY_MEETING } },
                    PRIORITY_MEETING + if (missingMeeting.involvedParty == gState.places[workplace]?.workplaceParty?.name &&
                        gState.places[workplace]?.workplaceParty?.overseer == name) 20000 else 500
                )
            }
        }

        //4. If a conference is scheduled - urgency rises as start time approaches
        if (subroutines.none { it is MeetingRoutine }) {
            gState.scheduledMeetings.values.sortedByDescending {
                it.involvedParty == gState.places[workplace]?.workplaceParty?.name &&
                    gState.places[workplace]?.workplaceParty?.overseer == name
            }.firstOrNull {
                if (!it.scheduledCharacters.contains(name)) return@firstOrNull false
                if (failedMeetingAt[it.ID] == gState.time) return@firstOrNull false
                val eta = gState.places[place]!!.shortestPathAndTimeTo(it.place, name)?.second
                    ?: return@firstOrNull false
                return@firstOrNull it.isValidTimeToStart(gState.time + eta) || it.isValidTimeToStart(gState.time + eta + 30)
            }?.also { conf ->
                val timeUntil = maxOf(0, conf.time - gState.time)
                val meetingUrgency = PRIORITY_MEETING + maxOf(0, ReadOnly.IDTH - timeUntil) +
                    if (conf.involvedParty == gState.places[workplace]?.workplaceParty?.name &&
                        gState.places[workplace]?.workplaceParty?.overseer == name) 20000 else 0
                candidates += Pair(
                    { pickMeetingRoutine(name, conf).apply { priority = PRIORITY_MEETING } },
                    meetingUrgency
                )
            }
        }

        //5. Execute a command if there is any.
        gState.requests.values.firstOrNull {
            if (!it.isPendingFor(name)) return@firstOrNull false
            if (it.name in failedRequests) return@firstOrNull false
            if (it.remainingResources()?.isEmpty() == true) return@firstOrNull false
            if (!it.hasShipmentStock(name, gState)) return@firstOrNull false
            val eta =
                gState.places[place]!!.shortestPathAndTimeTo(it.action.tgtPlace, name)?.second
                    ?: return@firstOrNull false
            return@firstOrNull it.matchesExecutionTime(
                gState.time + eta,
                ReadOnly.constInt("CommandExecuteTolerance")
            ) && (it.issuedBy.isEmpty() || it.issuedBy.sumOf {
                gState.getMutuality(name, it)
            } / it.issuedBy.size > it.difficulty(gState)) && GameEngine.availableActions(
                gState, it.action.tgtPlace, name
            ).contains(it.action.javaClass.simpleName)
        }?.also { request ->
            if (subroutines.none { it is ExecuteRequestRoutine && it.variables["request"] == request.name })
                candidates += Pair(
                    {
                        ExecuteRequestRoutine().also {
                            it.variables["request"] = request.name
                            it.priority = PRIORITY_WORK + 400
                        }
                    },
                    PRIORITY_WORK + 400
                )
        }

        // (c) Acquire resources for pending requests toward this character that require resources they lack.
        gState.requests.values.firstOrNull { req ->
            req.isPendingFor(name) && req.name !in failedRequests &&
                req.action is UnofficialResourceTransfer &&
                (req.action as UnofficialResourceTransfer).fromHome &&
                req.remainingResources()?.let { !gState.characters[name]!!.resources.contains(it) } == true
        }?.also { req ->
            if (subroutines.none { it is BuyRoutine || it is StealRoutine }) {
                req.remainingResources()!!.toHashMap().entries.firstOrNull { entry ->
                    entry.key != "energy" && character.resources[entry.key] < entry.value
                }?.let { entry ->
                    val isThief = "thief" in character.trait
                    val routineTypeName =
                        if (isThief) StealRoutine::class.java.simpleName else BuyRoutine::class.java.simpleName
                    if (!failedSubroutineTypes.contains(routineTypeName)) {
                        val deficit = entry.value - character.resources[entry.key]
                        candidates += Pair(
                            {
                                if (isThief) StealRoutine(entry.key, deficit)
                                else BuyRoutine(entry.key, deficit)
                            },
                            PRIORITY_WORK + 300
                        )
                    }
                }
            }
        }

        //6. Corruption for power: steal resources from workplace to party member's home
        //Only attempted once a day or once a work, whichever is shorter.
        if (gState.time - corruptionTimer > ReadOnly.constInt("CorruptionTau") / ReadOnly.DT) {
            if (!failedSubroutineTypes.contains(StealRoutine::class.java.simpleName)) {
                if (gState.parties.values.any { it.leader == name }) {
                    val party = gState.parties.values.find { it.leader == name }!!
                    val rationThreshold = ReadOnly.const("StealAmountMultiplier")
                    val waterThreshold = ReadOnly.const("StealAmountMultiplier")
                    val member = party.members.find {
                        gState.characters[it]!!.resources["ration"] <= rationThreshold * (gState.characters[it]!!.reliant) || gState.characters[it]!!.resources["water"] <= waterThreshold * (gState.characters[it]!!.reliant)
                    }
                    if (member != null && subroutines.none { it is StealRoutine }) {
                        val wantedResource =
                            if (character.resources["ration"] <= rationThreshold * (character.reliant)
                            ) "ration" else "water"
                        val memberChar = gState.characters[member]!!
                        // Urgency increases as the member's resources drop further below threshold.
                        // Use a small minimum to avoid division by zero when reliant is 0.
                        val minReliant = 0.001
                        val normalizedResource = minOf(
                            memberChar.resources["ration"] / maxOf(memberChar.reliant.toDouble(), minReliant),
                            memberChar.resources["water"] / maxOf(memberChar.reliant.toDouble(), minReliant)
                        ).coerceIn(0.0, 1.0)
                        val corruptionUrgency = PRIORITY_WORK + 200 + ((1.0 - normalizedResource) * 100).toInt()
                        val capturedMember = member
                        candidates += Pair(
                            {
                                corruptionTimer = gState.time
                                StealRoutine(
                                    wantedResource,
                                    (gState.characters[capturedMember]!!.reliant + 1) * ReadOnly.const(
                                        "StealAmountMultiplier"
                                    ),
                                    capturedMember
                                )
                            },
                            corruptionUrgency
                        )
                    }
                }
            }
        }

        //6.5. Acquire luxury resources (fineFood) for feasts and campaign presents if needed.
        //Only attempted periodically.
        if (gState.time - luxuryAcquisitionTimer > ReadOnly.constInt("CorruptionTau") / ReadOnly.DT) {
            // (a) Pre-feast acquisition: division leader with upcoming meeting wants to provide a feast
            val leaderParty = gState.parties.values.find { it.leader == name && it.type == Party.Type.DIVISION }
            if (leaderParty != null) {
                val upcomingMeeting = gState.scheduledMeetings.values.firstOrNull {
                    it.involvedParty == leaderParty.name && name in it.scheduledCharacters
                }
                if (upcomingMeeting != null) {
                    val feastScore = character.stats.eScale +
                        (if ("gourmand" in character.trait) 0.5 else 0.0) +
                        (if ("charismatic" in character.trait) 0.3 else 0.0) +
                        (1.0 - leaderParty.integrityNorm).coerceIn(0.0, 1.0) * 0.6
                    if (feastScore > ReadOnly.const("FeastWillingnessThreshold")) {
                        val neededFineFood =
                            upcomingMeeting.scheduledCharacters.size.toDouble() - character.resources["fineFood"]
                        if (neededFineFood > 0 && subroutines.none { it is BuyRoutine || it is StealRoutine }) {
                            val isThief = "thief" in character.trait
                            val routineTypeName =
                                if (isThief) StealRoutine::class.java.simpleName else BuyRoutine::class.java.simpleName
                            if (!failedSubroutineTypes.contains(routineTypeName)) {
                                val capturedNeeded = neededFineFood
                                candidates += Pair(
                                    {
                                        luxuryAcquisitionTimer = gState.time
                                        if (isThief) StealRoutine("fineFood", capturedNeeded)
                                        else BuyRoutine("fineFood", capturedNeeded)
                                    },
                                    PRIORITY_WORK + 150
                                )
                            }
                        }
                    }
                }
            }
            // (b) Campaign present acquisition: character is involved in a division election campaign
            character.division?.let { division ->
                if (gState.scheduledMeetings.values.any {
                        it.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION && it.involvedParty == division.name
                    } && subroutines.none { it is BuyRoutine || it is StealRoutine }
                ) {
                    val chosen = NonPlayerAgent.chooseLuxuryResource(character) { res ->
                        gState.publicPlaces.values.any { it.resources[res] > 0 }
                    }
                    if (chosen != null) {
                        val needed = chosen.giftAmount * 3.0 - character.resources[chosen.resourceName]
                        if (needed > 0) {
                            val isThief = "thief" in character.trait
                            val routineTypeName =
                                if (isThief) StealRoutine::class.java.simpleName else BuyRoutine::class.java.simpleName
                            if (!failedSubroutineTypes.contains(routineTypeName)) {
                                val capturedChosen = chosen
                                val capturedNeeded = needed
                                candidates += Pair(
                                    {
                                        luxuryAcquisitionTimer = gState.time
                                        if (isThief) StealRoutine(capturedChosen.resourceName, capturedNeeded)
                                        else BuyRoutine(capturedChosen.resourceName, capturedNeeded)
                                    },
                                    PRIORITY_WORK + 150
                                )
                            }
                        }
                    }
                }
            }
        }

        val managedPlaces = gState.places.values.filter {
            it.manager == name || (character.type == Character.Type.DIRECTOR &&
                it.responsibleDivision == character.division?.name)
        }

        val supplySource = gState.places[workplace]
        if (supplySource?.workplaceParty?.treasurer == name &&
            supplySource.responsibleDivision != null &&
            supplySource.responsibleDivision == character.division?.name
        ) {
            if (place != workplace) {
                if (gState.places[place]?.shortestPathAndTimeTo(workplace, name) != null) {
                    candidates += Pair({ MoveRoutine(workplace) }, PRIORITY_WORK + 80)
                }
            } else if (gState.time - lastProactiveDelivery > 60) {
                val stock = TreasurerSupplyPlanner.knownStock(gState, name, supplySource, lastProactiveDelivery)
                val delivery = stock?.let { TreasurerSupplyPlanner.choose(gState, name, supplySource, it) }
                if (delivery != null) {
                    candidates += Pair({
                        lastProactiveDelivery = gState.time
                        TransferResourceRoutine(delivery.resources, workplace, delivery.destination)
                    }, PRIORITY_WORK + 190)
                }
            }
        }

        if (gState.time - projectStaffingTimer > 60 && subroutines.none { it is ProjectStaffingRoutine }) {
            listOfNotNull(gState.places[workplace]).filter { it.workplaceParty?.overseer == name }.forEach { managed ->
                val staffing = projectStaffingAction(gState, name, managed) ?: return@forEach
                if (gState.places[place]!!.shortestPathAndTimeTo(managed.name, name) == null) return@forEach
                candidates += Pair({
                    projectStaffingTimer = gState.time
                    ProjectStaffingRoutine(managed.name, staffing.apparatusID, staffing.workers)
                }, PRIORITY_WORK + 450)
            }
        }

        //7. Supply resources for managed workplaces.
        if (managedPlaces.isNotEmpty() && gState.time - transferResourceTimer > 60) {
            var supplyFactory: (() -> Routine)? = null
            var supplyUrgency = 0
            managedPlaces.forEach { place1 ->
                place1.apparatuses.forEach { apparatus ->
                    val res = if (apparatus.engineeringProject != null) {
                        apparatus.hourlyOperationResource.keys.firstOrNull {
                            it != "energy" && place1.resources[it] < apparatus.hourlyOperationResource[it] * ReadOnly.S_PER_HR
                        }
                    } else transferableResourceShortage(place1, apparatus)
                    if (res == null) return@forEach
                    val resplace = gState.places.values.filter {
                        it.name != place1.name && it.workplaceParty?.treasurer != null &&
                            it.workplaceParty?.treasurer != name &&
                            it.shortestPathAndTimeTo(place1.name, name) != null
                    }.maxByOrNull { it.resources[res] }
                    if (resplace != null) {
                        if (gState.requests.values.none {
                                !it.completed && name in it.issuedBy && it.action.let {
                                    it is OfficialResourceTransfer && it.toWhere == place1.name
                                }
                            }) {
                            val hourlyDemand = apparatus.hourlyOperationResource[res] * ReadOnly.S_PER_HR
                            if (resplace.resources[res] > hourlyDemand * 10) {
                                // Urgency rises as the apparatus runs lower on resources.
                                // Use a large sentinel when consumption is zero (effectively infinite hours left).
                                val infiniteHoursLeftSentinel = 1000.0
                                val hoursLeft =
                                    if (hourlyDemand > 0)
                                        place1.resources[res] / hourlyDemand
                                    else infiniteHoursLeftSentinel
                                val urgency = PRIORITY_WORK + 100 + maxOf(0, (100 - hoursLeft.toInt())).coerceAtMost(99)
                                if (urgency > supplyUrgency) {
                                    supplyUrgency = urgency
                                    val capturedResplace = resplace
                                    val capturedTreasurer = resplace.workplaceParty!!.treasurer!!
                                    val capturedPlace1 = place1
                                    val capturedRes = res
                                    val capturedApparatus = apparatus
                                    supplyFactory = {
                                        transferResourceTimer = gState.time
                                        AttendPrivateMeetingRoutine(
                                            capturedTreasurer,
                                            MeetingAgenda(
                                                AgendaType.REQUEST, name, attachedRequest = Request(
                                                    OfficialResourceTransfer(
                                                        capturedTreasurer, capturedResplace.name,
                                                        capturedPlace1.name, Resources(
                                                            capturedRes to max(
                                                                capturedApparatus.hourlyOperationResource[capturedRes] * ReadOnly.S_PER_HR * 10,
                                                                capturedResplace.resources[capturedRes] * 0.3
                                                            )
                                                        ), gState
                                                    ),
                                                    issuedTo = hashSetOf(capturedTreasurer),
                                                    issuedBy = hashSetOf(name),
                                                    origin = "routine.WorkRoutine.resource_transfer"
                                                )
                                            )
                                        )
                                    }
                                }
                            } else {
                                val hourlyDemand = max(
                                    apparatus.hourlyOperationResource[res] * ReadOnly.S_PER_HR,
                                    1.0
                                )
                                val deficit = max(hourlyDemand * 10 - place1.resources[res], hourlyDemand)
                                if (subroutines.none { it is BuyRoutine } &&
                                    gState.requests.values.none {
                                        !it.completed && name in it.issuedBy &&
                                            (it.action as? UnofficialResourceTransfer)?.resources?.containsKey(res) == true
                                    }
                                ) {
                                    val urgency = PRIORITY_WORK + 150 +
                                        maxOf(0, (100 - place1.resources[res] / hourlyDemand.toDouble().coerceAtLeast(1.0)).toInt())
                                            .coerceAtMost(99)
                                    val capturedPlace = place1.name
                                    val capturedResource = res
                                    val capturedDeficit = deficit
                                    candidates += Pair({
                                        transferResourceTimer = gState.time
                                        BuyRoutine(
                                            capturedResource,
                                            capturedDeficit,
                                            destinationPlace = capturedPlace,
                                            reason = "project_or_operation"
                                        )
                                    }, urgency)
                                }
                            }
                        }
                    }
                }
            }
            supplyFactory?.let { factory -> candidates += Pair(factory, supplyUrgency) }
        }

        //8. Repair apparatus at managed workplaces.
        if (managedPlaces.isNotEmpty() && gState.time - repairApparatusTimer > 60) {
            var repairFactory: (() -> Routine)? = null
            var repairUrgency = 0
            managedPlaces.forEach { place1 ->
                place1.apparatuses.forEach { apparatus ->
                    if (apparatus.engineeringProject == null && apparatus.durability < 70f &&
                        Repair.checkRepairLevel(apparatus).first in apparatus.requiredResourcePerRepair.indices &&
                        place1.workplaceParty != null && !place1.workers.isNullOrEmpty()) {
                        // Urgency rises as durability drops further below the threshold.
                        val urgency = PRIORITY_WORK + 300 + (70 - apparatus.durability).toInt()
                        val repairLevel = Repair.checkRepairLevel(apparatus).first
                        apparatus.requiredResourcePerRepair.getOrNull(repairLevel)?.forEach { (resource, required) ->
                            if (resource != "energy") {
                                val deficit = (required - place1.resources[resource]).coerceAtLeast(0.0)
                                if (deficit > 1e-6 && subroutines.none { it is BuyRoutine } &&
                                    gState.requests.values.none {
                                        !it.completed && name in it.issuedBy &&
                                            (it.action as? UnofficialResourceTransfer)?.resources?.containsKey(resource) == true
                                    }
                                ) {
                                    val capturedResource = resource
                                    val capturedDeficit = deficit
                                    val capturedPlace = place1.name
                                    candidates += Pair({
                                        repairApparatusTimer = gState.time
                                        BuyRoutine(
                                            capturedResource,
                                            capturedDeficit,
                                            destinationPlace = capturedPlace,
                                            reason = "anticipate_repair"
                                        )
                                    }, urgency)
                                }
                            }
                        }
                        if (urgency > repairUrgency) {
                            val capturedApparatus = apparatus
                            val capturedPlace1 = place1
                            val candidate: (() -> Routine)? = if ("engineer" in character.trait &&
                                character.place.shortestPathAndTimeTo(place1.name, name) != null) {
                                {
                                    repairApparatusTimer = gState.time
                                    RepairApparatusRoutine(capturedApparatus.ID)
                                }
                            } else {
                                val engineer = gState.activeCharacters.values.filter {
                                    "engineer" in it.trait && it.name != name && !it.isUnconscious &&
                                        it.place.shortestPathAndTimeTo(place1.name, it.name) != null &&
                                        gState.places[place]!!.shortestPathAndTimeTo(it.place.name, name) != null
                                }.maxByOrNull { gState.getMutuality(name, it.name) }
                                if (engineer != null && gState.requests.values.none {
                                        !it.completed && name in it.issuedBy && it.action.let {
                                            it is Repair && it.apparatusID == capturedApparatus.ID
                                        }
                                    }) {
                                    val capturedEngineer = engineer
                                    {
                                        repairApparatusTimer = gState.time
                                        AttendPrivateMeetingRoutine(
                                            capturedEngineer.name,
                                            MeetingAgenda(
                                                AgendaType.REQUEST, name, attachedRequest = Request(
                                                    Repair(
                                                        capturedEngineer.name, capturedPlace1.name,
                                                        capturedApparatus.ID, gState
                                                    ),
                                                    issuedTo = hashSetOf(capturedEngineer.name),
                                                    issuedBy = hashSetOf(name),
                                                    origin = "routine.WorkRoutine.repair"
                                                )
                                            )
                                        )
                                    }
                                } else null
                            }
                            if (candidate != null) {
                                repairUrgency = urgency
                                repairFactory = candidate
                            }
                        }
                    }
                }
            }
            repairFactory?.let { factory -> candidates += Pair(factory, repairUrgency) }
        }

        if (("ambitious" in character.trait || character.stats.pathos > 13) &&
            gState.time - constructionTimer > 60 &&
            subroutines.none { it is StartConstructionRoutine }
        ) {
            managedPlaces.forEach { managed ->
                if (managed.manager != name) return@forEach
                if (managed.apparatuses.any { it.engineeringProject != null }) return@forEach
                val template = managed.apparatuses.sortedBy { it.ID }.firstOrNull { app ->
                    ConstructionProject.isSupportedApparatus(app.name) &&
                        managed.apparatuses.count { it.name == app.name } < 2 &&
                        app.isTransportInfrastructure == managed.name.contains("corridor") &&
                        app.requiredResourcePerRepair.isNotEmpty() &&
                        (managed.availableSpace == null || managed.availableSpace!! >= app.spaceConsumption)
                } ?: return@forEach
                val engineer = if ("engineer" in character.trait) character else
                    gState.activeCharacters.values.filter {
                        it.name != name && "engineer" in it.trait && !it.isUnconscious &&
                            it.place.shortestPathAndTimeTo(managed.name, it.name) != null &&
                            gState.places[place]!!.shortestPathAndTimeTo(it.place.name, name) != null
                    }.maxByOrNull { gState.getMutuality(name, it.name) } ?: return@forEach
                val construction = ConstructionProject(engineer.name, managed.name, template.name, hashMapOf(), gState)
                if (!construction.isValid() || gState.requests.values.any {
                        !it.completed && name in it.issuedBy &&
                            (it.action as? ConstructionProject)?.let { action ->
                                action.tgtPlace == managed.name && action.apparatusName == template.name
                            } == true
                    }) return@forEach
                template.requiredResourcePerRepair.lastOrNull()?.forEach { (resource, required) ->
                    if (resource != "energy") {
                        val deficit = (required * 10.0 - managed.resources[resource]).coerceAtLeast(0.0)
                        if (deficit > 1e-6 && subroutines.none { it is BuyRoutine } &&
                            gState.requests.values.none {
                                !it.completed && name in it.issuedBy &&
                                    (it.action as? UnofficialResourceTransfer)?.resources?.containsKey(resource) == true
                            }
                        ) {
                            val capturedResource = resource
                            val capturedDeficit = deficit
                            val capturedPlace = managed.name
                            candidates += Pair({
                                constructionTimer = gState.time
                                BuyRoutine(
                                    capturedResource,
                                    capturedDeficit,
                                    destinationPlace = capturedPlace,
                                    reason = "anticipate_construction"
                                )
                            }, PRIORITY_WORK + 200)
                        }
                    }
                }
                candidates += Pair({
                    constructionTimer = gState.time
                    if (engineer.name == name) StartConstructionRoutine(managed.name, template.name)
                    else AttendPrivateMeetingRoutine(
                        engineer.name,
                        MeetingAgenda(
                            AgendaType.REQUEST, name, attachedRequest = Request(
                                construction, issuedTo = hashSetOf(engineer.name), issuedBy = hashSetOf(name),
                                origin = "routine.WorkRoutine.construction"
                            )
                        )
                    )
                }, PRIORITY_WORK + 210)
            }
        }

        //9.0 Announce Information - only if I am cabinet member.
        if (character.name in gState.parties["cabinet"]!!.members && gState.time - announceInfoTimer > 60) {
            if (!failedSubroutineTypes.contains(AnnounceInfoRoutine::class.java.simpleName)) {
                gState.informations.values.firstOrNull {
                    character.name in it.knownTo && AnnounceInfo.isAnnounceable(it)
                }?.let { info ->
                    if (character.name in gState.parties["interior"]!!.directorMembers) {
                        candidates += Pair(
                            {
                                announceInfoTimer = gState.time
                                AnnounceInfoRoutine(info.name)
                            },
                            PRIORITY_WORK + 80
                        )
                    } else {
                        gState.characters.values.filter {
                            it.name in gState.parties["interior"]!!.directorMembers
                        }.maxByOrNull { gState.getMutuality(name, it.name) }?.run {
                            if (gState.requests.values.none {
                                    !it.completed && name in it.issuedBy && it.action.let {
                                        it is AnnounceInfo && it.infoKey == info.name
                                    }
                                }) {
                                AnnounceInfoRoutine.nearestPlaceWithApparatus(place, gState)?.let { announcePl ->
                                    val announcer = this
                                    candidates += Pair(
                                        {
                                            announceInfoTimer = gState.time
                                            AttendPrivateMeetingRoutine(
                                                announcer.name,
                                                MeetingAgenda(
                                                    AgendaType.REQUEST, name, attachedRequest = Request(
                                                        AnnounceInfo(announcer.name, announcePl, info.name, gState),
                                                        issuedTo = hashSetOf(announcer.name),
                                                        issuedBy = hashSetOf(name),
                                                        origin = "routine.WorkRoutine.announce_information"
                                                    )
                                                )
                                            )
                                        },
                                        PRIORITY_WORK + 80
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        //9. Collect evidence that a report can use for a likely upcoming agenda.
        val shouldCollectAgendaEvidence = subroutines.none { it is CollectAgendaEvidenceRoutine } &&
            !failedSubroutineTypes.contains(CollectAgendaEvidenceRoutine::class.java.simpleName)
        val shouldEvaluatePreparation = subroutines.none { it is PrepareInfoRoutine }
        val agendaPredictions = if (shouldCollectAgendaEvidence || shouldEvaluatePreparation) {
            AgendaSupportPlanner.predictFor(gState, name)
        } else {
            emptyList()
        }
        val privateAgendaPredictions = if (shouldCollectAgendaEvidence || shouldEvaluatePreparation) {
            PrivateMeetingAgendaSupportPlanner.predictFor(gState, name)
        } else {
            emptyList()
        }
        val imminentStaffing = agendaPredictions.filter {
            it.agenda.author == name &&
                it.agenda.attachedRequest?.origin == "routine.LeadDivisionMeetingRoutine.project_staffing" &&
                it.meeting.time - gState.time in 0..(4 * ReadOnly.IDTH)
        }
        val home = gState.places["home_$name"]
        fun canPrepareBeforeMeeting(meeting: Meeting, evidencePlace: String? = null): Boolean {
            val homePlace = home ?: return false
            val start = gState.places[place] ?: return false
            val evidence = evidencePlace?.let { gState.places[it] ?: return false }
            val first = evidence ?: homePlace
            val toFirst = start.shortestPathAndTimeTo(first.name, name)?.second ?: return false
            val toHome = if (evidence != null)
                evidence.shortestPathAndTimeTo(homePlace.name, name)?.second ?: return false
            else 0
            val toMeeting = homePlace.shortestPathAndTimeTo(meeting.place, name)?.second ?: return false
            val actionTime = ReadOnly.constInt("PrepareInfoDuration") +
                if (evidence != null) ReadOnly.constInt("ExamineDuration") else 0
            return gState.time + toFirst + toHome + actionTime + toMeeting <=
                meeting.time + ReadOnly.constInt("MeetingStartTolerance")
        }
        val urgentCollectionNeed = imminentStaffing.firstNotNullOfOrNull { prediction ->
            val need = AgendaSupportPlanner.nextInformationNeed(gState, name, listOf(prediction))
            need?.takeIf { canPrepareBeforeMeeting(prediction.meeting, it.targetPlace) }
        }

        if (shouldCollectAgendaEvidence) {
            val need = urgentCollectionNeed
                ?: AgendaSupportPlanner.nextInformationNeed(gState, name, agendaPredictions)
                ?: PrivateMeetingAgendaSupportPlanner.nextInformationNeed(
                    gState,
                    name,
                    privateAgendaPredictions
                )
            need?.let {
                val urgency = PRIORITY_WORK + if (need == urgentCollectionNeed) 490 else 120
                candidates += Pair(
                    {
                        CollectAgendaEvidenceRoutine(need.targetPlace, need.informationType).apply {
                            priority = urgency
                        }
                    },
                    urgency
                )
            }
        }

        //10. Prepare likely agenda evidence before an upcoming meeting.
        if (shouldEvaluatePreparation) {
            val predictedInfoKeys = linkedSetOf<String>().apply {
                addAll(
                    AgendaSupportPlanner.recommendInformationKeys(
                        gState,
                        name,
                        agendaPredictions
                    )
                )
                addAll(
                    PrivateMeetingAgendaSupportPlanner.recommendInformationKeys(
                        gState,
                        name,
                        privateAgendaPredictions
                    )
                )
            }
            val agendaEvidenceNeedsPreparation =
                predictedInfoKeys.any { it !in character.preparedInfoKeys }
            val urgentStaffingPreparation = imminentStaffing.any { prediction ->
                canPrepareBeforeMeeting(prediction.meeting) &&
                    AgendaSupportPlanner.recommendInformationKeys(gState, name, listOf(prediction))
                        .any { it !in character.preparedInfoKeys }
            }
            val lastPreparedAt = gState.informations.values
                .asSequence()
                .filter {
                    it.author == character.name &&
                        it.type == InformationType.ACTION &&
                        it.action is PrepareInfo
                }
                .maxOfOrNull { it.creationTime }
            val periodicPreparationDue = lastPreparedAt == null ||
                gState.time - lastPreparedAt >= 2 * ReadOnly.constInt("lengthOfDay")
            val meetingIsStarting = gState.scheduledMeetings.values.any {
                if (name !in it.scheduledCharacters) return@any false
                val eta = gState.places[it.place]!!.shortestPathAndTimeTo(place, name)?.second
                    ?: return@any false
                it.isValidTimeToStart(gState.time + eta)
            }
            val shouldPrepare = agendaEvidenceNeedsPreparation ||
                (periodicPreparationDue && !meetingIsStarting && try_prepare_info == 0)

            if (shouldPrepare &&
                !failedSubroutineTypes.contains(PrepareInfoRoutine::class.java.simpleName)
            ) {
                val urgency = PRIORITY_WORK + if (urgentStaffingPreparation) 490 else 70
                candidates += Pair(
                    {
                        try_prepare_info += 1
                        PrepareInfoRoutine(includePrivateMeetingAgendas = true).apply { priority = urgency }
                    },
                    urgency
                )
            }
        }

        //10. Campaign for election if one is scheduled for the character's division and their stats support it.
        character.division?.let { division ->
            if (gState.scheduledMeetings.values.any {
                    it.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION && it.involvedParty == division.name
                }
            ) {
                val campaignScore = character.stats.pScale + character.stats.rScale
                if ((campaignScore > 1.5 || "charismatic" in character.trait) &&
                    subroutines.none { it is CampaignRoutine } &&
                    !failedSubroutineTypes.contains(CampaignRoutine::class.java.simpleName)
                ) {
                    candidates += Pair({ CampaignRoutine(division.name) }, PRIORITY_WORK + 60)
                }
            }
        }

        //11. Hire a new employee if there is a vacancy in the party.
        if (!failedSubroutineTypes.contains(HireRoutine::class.java.simpleName)) {
            gState.parties.values.filter { party ->
                party.leader == name
            }.forEach { party ->
                when (party.type) {
                    Party.Type.WORKPLACE -> {
                        party.vacancyRole()?.let { role ->
                            if (subroutines.none { it is HireRoutine }) {
                                candidates += Pair(
                                    { HireRoutine(party = party.name, role = role, null) },
                                    PRIORITY_WORK + 50
                                )
                            }
                        }
                    }

                    Party.Type.DIVISION -> {
                        party.divisionPlaces.firstOrNull {
                            it.manager == null
                        }?.let { vacantPlace ->
                            if (subroutines.none { it is HireRoutine }) {
                                candidates += Pair(
                                    { HireRoutine(party = party.name, role = null, vacantPlace.name) },
                                    PRIORITY_WORK + 50
                                )
                            }
                        }
                    }
                    //Cabinet members are not hired, they are elected within their division.
                    else -> {}
                }
            }
        }

        // Select and invoke the highest-urgency candidate.
        return candidates.maxByOrNull { it.second }?.first?.invoke()
    }

    //TODO: move name to class parameter
    private fun pickMeetingRoutine(name: String, conf: Meeting): MeetingRoutine {
        meetingsAttended += gState.meetingName(conf)
        when (conf.type) {
            Meeting.MeetingType.DIVISION_DAILY_CONFERENCE -> {
                if (name != gState.parties[conf.involvedParty]!!.leader) {
                    return AttendDivisionMeetingRoutine(gState.meetingName(conf))
                } else {
                    return LeadDivisionMeetingRoutine(gState.meetingName(conf))
                }
            }

            Meeting.MeetingType.DIVISION_LEADER_ELECTION -> {
                if (name != "ctrler") {
                    return AttendDivisionElectionRoutine(gState.meetingName(conf))
                } else {
                    return LeadDivisionElectionRoutine(gState.meetingName(conf))
                }
            }

            Meeting.MeetingType.TALK -> {
                return AttendPrivateMeetingRoutine(scheduledMeetingName = gState.meetingName(conf))
            }

            Meeting.MeetingType.CABINET_DAILY_CONFERENCE -> {
                if (name != gState.parties["cabinet"]!!.leader) {
                    return AttendCabinetMeetingRoutine(gState.meetingName(conf))
                } else {
                    return LeadCabinetMeetingRoutine(gState.meetingName(conf))
                }
            }

            Meeting.MeetingType.TRIUMVIRATE_DAILY_CONFERENCE -> {
                return AttendTriumvirateRoutine(gState.meetingName(conf))
            }

            Meeting.MeetingType.BUDGET_PROPOSAL -> {
                return AttendDivisionBudgetProposalRoutine(gState.meetingName(conf))
            }

            else -> {
                TODO(conf.type.toString())
            }
        }
    }

    override fun execute(name: String, place: String): GameAction {
        val character = gState.characters[name]!!
        if (place == workplace && gState.places[place]!!.workplaceParty?.treasurer == name) {
            return Examine(name, place, InformationType.RESOURCES, gState)
        }
        //7.0 If I am an employee, examine stuff in the workplace.
        if (character.type == Character.Type.EMPLOYEE) {
            if (place == workplace) {
                when (gState.places[place]!!.workplaceParty?.getRole(name)) {
                    Party.Role.OVERSEER -> {
                        //Examine the human resources
                        return Examine(name, place, InformationType.HUMAN_RESOURCES, gState)
                    }

                    else -> {}
                }
            }
        }
        //7.1 If I am an engineer, examine apparatus in the workplace.
        if ("engineer" in character.trait) {
            if (place == workplace) {
                //Examine apparatus
                return Examine(name, place, InformationType.APPARATUS, gState)
            }
        }

        //Wait until there is some routine available above.
        return Wait(name, place) //If no subroutine is found, wait at the current place.
    }

    override fun onSubroutineFail(subroutine: Routine) {
        if (subroutine.ID == interruptedForMeeting) {
            interruptedForMeeting = null
            return
        }
        when (subroutine) {
            is ExecuteRequestRoutine -> {
                // Track the specific failed request so other requests can still be executed.
                val requestName = subroutine.variables["request"]!!
                failedRequests += requestName
            }
            is MeetingRoutine -> {
                meetingsAttended.remove(subroutine.meetingName)
                failedMeetingAt[subroutine.meetingName] = gState.time
            }
            is TransferResourceRoutine -> {}
            else -> {
                // For all other subroutine types, record the failure so WorkRoutine does not retry
                // them for its lifetime.
                failedSubroutineTypes += subroutine::class.java.simpleName
            }
        }
        //Never fail the work routine itself.
    }
}
