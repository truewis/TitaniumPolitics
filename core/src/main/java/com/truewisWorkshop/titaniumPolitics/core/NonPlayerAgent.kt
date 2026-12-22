package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.NPCRoutines.*
import com.titaniumPolitics.game.core.ReadOnly.IDTH
import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.Wait
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable

/*
*  NonPlayerAgent is a character that is not controlled by the player.
* It has a list of routines, which are executed in order of priority.
* The first routine is the current routine.
* When the current routine is finished, the next routine is executed.
* Routines ultimately return GameAction, which is executed by the GameEngine.
* This logic is called by GameEngine.chooseAction(), once per character per turn.
*
* */
@Serializable
class NonPlayerAgent : Agent() {
    /**Routines are sorted by priority. The first element is the current routine. All other routines are executed when the current routine is finished.
     *
     */
    var routines =
        arrayListOf<Routine>()

    override fun printStatus(): String {
        return "Routines: $routines"
    }

    /**
     * Routines that are to be removed after the current routine is executed.
     */
    private val removeList =
        arrayListOf<Routine>()

    /**
     * Routines that are to be added after the current routine is executed.
     */
    private val addList =
        arrayListOf<Routine>()

    override fun chooseAction(): GameAction {
        val currentMeeting = character.currentMeeting
        if (currentMeeting?.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION && name in currentMeeting.currentCharacters) {
            ensureElectionMeetingRoutine(currentMeeting)
        } else {
            //1. High priority routine change
            selectRoutine()
        }
        //2. Execute action according to the current routine. This includes low priority switching routines.
        return executeRoutine()
    }

    internal fun ensureElectionMeetingRoutine(meeting: Meeting) {
        if (meeting.type != Meeting.MeetingType.DIVISION_LEADER_ELECTION ||
            name !in meeting.scheduledCharacters ||
            name !in meeting.currentCharacters
        ) return

        val meetingName = parent.meetingName(meeting)
        val isController = name == "ctrler"
        if (routines.any {
                val correctRole = if (isController) it is LeadDivisionElectionRoutine else it is AttendDivisionElectionRoutine
                correctRole && it is MeetingRoutine && it.meetingName == meetingName && !it.failed && !it.success
            }) return

        routines.clear()
        val routine = if (isController) LeadDivisionElectionRoutine(meetingName)
            else AttendDivisionElectionRoutine(meetingName)
        routines.add(routine.apply {
            routineStartTime = parent.time
        })
    }

    //Also Check AnonAgent.kt
    private fun selectRoutine() {
        var pri = 10
        routines.sortByDescending { it.priority }

        if (!routines.isEmpty())
            pri = routines[0].priority + 10
        //If there is almost no food or water, stop all activities and try to get some. ----------------------------------------------------------------------------
        if (character.resources["ration"] <= (character.reliant) || character.resources["water"] <= (character.reliant)
        ) {
            val wantedResource =
                if (character.resources["ration"] <= (character.reliant)
                ) "ration" else "water"
            if (character.trait.contains("thief")) {
                //Find a place within my division with maximum res.
                if (routines.none { it is StealRoutine }) {
                    routines.clear()
                    routines.add(
                        StealRoutine(
                            wantedResource,
                            (character.reliant + 1/*Numerically incorrect for anon agents, but ensure non zero value.*/) * const(
                                "StealAmountMultiplier"
                            )
                        ).apply {
                            priority = PRIORITY_LIFE_SUPPORT
                            routineStartTime = parent.time
                        })//Add a routine, priority higher than work.
                    return
                }

            } else if (character.trait.contains("bargainer")) {
                if (routines.none { it is BuyRoutine }) {
                    routines.clear()
                    routines.add(BuyRoutine(wantedResource, character.reliant * 10.0).apply {
                        priority = PRIORITY_LIFE_SUPPORT
                        routineStartTime = parent.time
                    })//Add a routine, priority higher than work.
                    return
                }
            }
        }
        //If health is low, rest
        if (character.health < const("TiredHealth") ||
            (character.hunger > const("hungerThreshold")) ||
            (character.thirst > const("thirstThreshold"))
        ) {
            if (routines.none { it is RestRoutine }) {
                routines.clear()
                routines.add(RestRoutine(parent.getWorkplace(name)?.name).apply {
                    priority = pri
                    routineStartTime = parent.time
                })//Add a routine, priority higher than work.
                return
            }
        }

        //If will is low, downTime.
        if (parent.getMutuality(name) < const("DowntimeWill")) {
            if (routines.none { it is DowntimeRoutine }) {
                routines.clear()
                routines.add(DowntimeRoutine(parent.getWorkplace(name)?.name).apply {

                    priority = pri
                    routineStartTime = parent.time
                })//Add a routine, priority higher than work.
                return
            }
        }

    }

    //This is a recursive function. It returns the action to be executed.
    private fun executeRoutine(): GameAction {
        var routineSettled = false
        var loopCounter = 0
        var maxLoopCounter = 20
        var routineFailedThisDecision = false
        while (!routineSettled) {
            loopCounter++
            if (loopCounter == maxLoopCounter) {
                Logger.write(
                    "//////////////////////Routine loop counter exceeded for $name. Collecting Trace.//////////////////////",
                    Logger.LogLevel.INFO
                )
            }
            if (loopCounter > maxLoopCounter + 10) {
                throw RuntimeException("Routine loop counter exceeded for $name.")
            }
            routineSettled = true
            sortRoutine()
            routines.forEach {
                it.injectParent(parent)
            }
            run {
                routines.forEach {
                    it.newRoutineCondition(name, place, it.subroutines.map { routines.first { rt -> rt.ID == it } })
                        ?.let { v ->
                            if (!it.subroutines.isEmpty()) return@let//Only support one subroutine for now.
                            v.routineStartTime = parent.time
                            v.priority = it.priority + 10 //Set the priority to be higher than the current routine.
                            it.subroutines += v.ID
                            addList += v
                            if (loopCounter > maxLoopCounter)
                                Logger.write("Adding new routine $v from $it", Logger.LogLevel.INFO)
                            routineSettled = false
                        }
                    if (it.success || it.failed) return@run
                }
            }
            routines += addList
            addList.clear()
            routines.forEach {
                if (it.success) {
                    routineSettled = false
                    endRoutine(it)
                }
            }
            routines.forEach {
                if (it.failed) {
                    routineFailedThisDecision = true
                    routineSettled = false
                    failRoutine(it)
                }
            }
            //////////////////////////////////
            if (loopCounter > maxLoopCounter)
                Logger.write("Routines $removeList is being removed.", Logger.LogLevel.INFO)
            routines.removeAll(removeList)
            routines.forEach { routine -> routine.subroutines.removeIf { s -> routines.none { it.ID == s } } } //Remove the subroutines that were removed.
            removeList.clear()
            //////////////////////////////////
            if (routines.isEmpty()) {
                if (routineFailedThisDecision) {
                    Logger.write(
                        "No routine remains for $name after a routine failure; waiting for the next turn.",
                        Logger.LogLevel.CONDITION_VERBOSE
                    )
                    return Wait(name, place)
                }
                routineSettled = false
                whenIdle()
                if (routines.isEmpty()) {
                    Logger.write("There is truly nothing to do for $name. This is likely a bug.")
                    return Wait(name, place)
                }
            }
        }

        routines.forEach {
            it.injectParent(parent)
        }
        sortRoutine()
        blockExecution(routines)?.also { return it }
        return routines.last().execute(name, place) //The last routine is the smallest subroutine.

    }

    fun sortRoutine() {
        // Sort by subroutine chain: root routine first, then descendants (shallowest first).
        routines.sortWith(Comparator { a, b ->
            fun rootAndDepth(r: Routine): Pair<String, Int> {
                var cur = r
                var depthUp = 0
                while (true) {
                    val parent = routines.firstOrNull { p -> p.subroutines.contains(cur.ID) } ?: break
                    cur = parent
                    depthUp++
                }
                return Pair(cur.ID, depthUp)
            }
            val (rootA, depthA) = rootAndDepth(a)
            val (rootB, depthB) = rootAndDepth(b)
            val rootCmp = rootA.compareTo(rootB)
            if (rootCmp != 0) return@Comparator rootCmp
            if (depthA != depthB) return@Comparator depthA - depthB
            return@Comparator b.priority - a.priority
        })
    }

    /**Recursively stop the routine and all its subroutines.
     *
     */
    fun endRoutine(routine: Routine) {
        routine.subroutines.forEach { id -> routines.firstOrNull { it.ID == id }?.let { endRoutine(it) } }
        removeList += (routine)
    }

    /**Recursively stop the routine and all its subroutines.
     * Also call the parent routine's onSubroutineFail if exists.
     */
    fun failRoutine(routine: Routine) {
        routine.subroutines.forEach { id -> routines.firstOrNull { it.ID == id }?.let { endRoutine(it) } }
        removeList += (routine)
        //Call parent routine's onSubroutineFail if exists.
        routines.filter { it.subroutines.contains(routine.ID) }.forEach { it.onSubroutineFail(routine) }
    }


    private fun whenIdle() {
        //If life support is needed, do it first.
        if (character.health < const("TiredHealth") ||
            (character.hunger > const("hungerThreshold")) ||
            (character.thirst > const("thirstThreshold"))
        ) {
            routines.add(RestRoutine(parent.getWorkplace(name)?.name).also {
                it.routineStartTime = parent.time
            })
            return
        }
        //When work hours, work
        parent.getWorkplace(name)?.let { wkplace ->
            if (Routine.isWorkCondition(name, place, wkplace.name, parent)) {
                if (name.contains("Anon")) {
                    routines.add(WorkAnonRoutine(wkplace.name).also {
                        it.routineStartTime = parent.time
                    })
                } else {
                    routines.add(WorkRoutine(wkplace.name).also {
                        it.routineStartTime = parent.time
                    })
                }
                return
            }
        }

        //When no work and no life support, play
        routines.add(DowntimeRoutine(parent.getWorkplace(name)?.name).also {
            it.routineStartTime = parent.time
        })

    }

    @Deprecated("This function is not used anymore because we don't have trade action anymore.")
    fun decideTrade(
        who: String,
        value: Double /*value of the items I am giving away*/,
        value2: Double/*value of the items I will receive*/,
        valuea: Double,
        valuea2: Double
    ): Boolean {
        val friendlinessFactor =
            0.5//TODO: this should be determined by the character's trait. More friendly characters are more likely to accept the trade which benefits the other character.
        return value >= value2 + (parent.getMutuality(
            name,
            who
        ) - 50) * (valuea - valuea2) * friendlinessFactor / 100
    }

    companion object LuxuryResources {
        /**
         * Defines a luxury resource that can be given as a present.
         *
         * @param resourceName The resource key used in [Resources].
         * @param traitBonuses Map of character trait to score bonus.  Higher score = stronger preference.
         * @param giftAmount The amount of this resource that constitutes one gift unit (kg).
         *                   This is the "weight" used for tie-breaking: smaller value is preferred.
         */
        data class LuxuryResourceDef(
            val resourceName: String,
            val traitBonuses: Map<String, Double>,
            val giftAmount: Double
        )

        /**
         * Ordered list of all luxury resources.
         * Trait preferences determine which resource a character naturally wants to give.
         * Gift amount (weight) is the tiebreaker when trait preferences are equal.
         */
        val ALL_LUXURY_RESOURCES: List<LuxuryResourceDef> = listOf(
            LuxuryResourceDef(
                "fineFood",
                mapOf("gourmand" to 1.0, "charismatic" to 0.5, "extrovert" to 0.3),
                1.0
            ),
            LuxuryResourceDef(
                "wine",
                mapOf("gourmand" to 0.8, "charismatic" to 0.8, "extrovert" to 0.5),
                0.75
            ),
            LuxuryResourceDef(
                "clover",
                mapOf("spiritualist" to 1.0, "psychopath" to 0.6, "introvert" to 0.4),
                0.1
            ),
            LuxuryResourceDef(
                "diamond",
                mapOf("artificialist" to 1.0, "psychopath" to 0.4),
                0.01
            ),
            LuxuryResourceDef(
                "phosphorus",
                mapOf(),
                0.1
            ),
            LuxuryResourceDef(
                "cottonClothes",
                mapOf("artificialist" to 0.6, "introvert" to 0.3),
                1.0
            )
        )

        /**
         * Selects the best luxury resource for a character to give as a present.
         *
         * Selection priority:
         * 1. Availability — resources for which [isAvailable] returns true are preferred.
         * 2. Trait preference — highest sum of trait bonuses for the character's traits wins.
         * 3. Smallest gift amount (weight) — lighter resources are preferred as a tiebreaker.
         * 4. Random — final tiebreaker among resources with identical preference and weight.
         *
         * @param character The character choosing a resource.
         * @param isAvailable Predicate returning true if the resource can be obtained or is already held.
         * @return The chosen [LuxuryResourceDef], or null if the list is empty.
         */
        fun chooseLuxuryResource(
            character: Character,
            isAvailable: (String) -> Boolean
        ): LuxuryResourceDef? {
            val available = ALL_LUXURY_RESOURCES.filter { isAvailable(it.resourceName) }
            val candidates = available.ifEmpty { ALL_LUXURY_RESOURCES }
            return candidates
                .shuffled() // random final tiebreaker (stable sort preserves shuffle order within ties)
                .sortedWith(
                    compareByDescending<LuxuryResourceDef> { def ->
                        def.traitBonuses.entries.sumOf { (trait, bonus) ->
                            if (trait in character.trait) bonus else 0.0
                        }
                    }.thenBy { it.giftAmount }
                )
                .firstOrNull()
        }
    }

}
