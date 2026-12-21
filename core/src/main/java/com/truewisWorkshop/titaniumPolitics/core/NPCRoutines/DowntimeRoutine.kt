package com.titaniumPolitics.game.core.NPCRoutines

import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.Place
import com.titaniumPolitics.game.core.PrivateMeetingAgendaPlannerInstrumentation
import com.titaniumPolitics.game.core.PrivateMeetingAgendaSupportPlanner
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.core.gameActions.BuyDrink
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class DowntimeRoutine(var workplace: String? = null) : Routine() {
    init {
        priority = PRIORITY_REST
    }

    val triedTalkingRecently = mutableSetOf<String>()

    override fun newRoutineCondition(name: String, place: String, subroutines: List<Routine>): Routine? {
        if (condition(name, place)) {
            PrivateMeetingAgendaPlannerInstrumentation.recordBypass("condition_exit")
            return success()
        }
        //If I am in a talk meeting, engage in the talk.
        gState.characters[name]!!.currentMeeting?.let {
            if (it.type == Meeting.MeetingType.TALK) {
                PrivateMeetingAgendaPlannerInstrumentation.recordBypass("current_talk")
                triedTalkingRecently += it.currentCharacters
                return AttendPrivateMeetingRoutine(scheduledMeetingName = gState.meetingName(it))
            }
        }
        val char = gState.characters[name]!!
        // Campaign for election during downtime if one is scheduled for a party the character belongs to.
        gState.scheduledMeetings.values.firstOrNull {
            it.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION &&
                it.involvedParty != null &&
                gState.parties[it.involvedParty]?.members?.contains(name) == true
        }?.also { election ->
            val campaignDrive = char.stats.pScale + if ("extrovert" in char.trait) 0.5 else 0.0
            if (campaignDrive > 0.8 && subroutines.none { it is CampaignRoutine }) {
                PrivateMeetingAgendaPlannerInstrumentation.recordBypass("campaign_start")
                return CampaignRoutine(election.involvedParty!!)
            }
        }

        if (subroutines.isEmpty()) {
            val predictedAgendas = PrivateMeetingAgendaSupportPlanner.predictFor(gState, name)
            PrivateMeetingAgendaSupportPlanner.nextInformationNeed(
                gState,
                name,
                predictedAgendas
            )?.let { need ->
                PrivateMeetingAgendaPlannerInstrumentation.recordEvaluation(predictedAgendas, need)
                return CollectAgendaEvidenceRoutine(need.targetPlace, need.informationType)
            }
            val recommendedKeys = PrivateMeetingAgendaSupportPlanner.recommendInformationKeys(
                gState,
                name,
                predictedAgendas
            )
            val missingKeys = recommendedKeys.filterNot { it in char.preparedInfoKeys }
            PrivateMeetingAgendaPlannerInstrumentation.recordEvaluation(
                predictedAgendas,
                evidenceNeed = null,
                recommendedKeys = recommendedKeys,
                missingKeys = missingKeys
            )
            if (missingKeys.isNotEmpty()) {
                return PrepareInfoRoutine(includePrivateMeetingAgendas = true)
            }
        } else {
            PrivateMeetingAgendaPlannerInstrumentation.recordBypass("active_subroutine")
        }

        if (char.trait.contains("extrovert")) {
            if (place !in Place.publicPlaces)
                return MoveRoutine((Place.publicPlaces + "tavern").random())//Add a move routine with higher priority.
            else {
                //Engage in a random talk if possible.
                val potentialTalkTargets = gState.places[place]!!.characters.filter {
                    it != name && gState.getMutNorm(name, it) > 0 &&
                            it !in triedTalkingRecently
                }
                if (potentialTalkTargets.isNotEmpty()) {
                    val target = potentialTalkTargets.random()
                    triedTalkingRecently.add(target)
                    return AttendPrivateMeetingRoutine(target, talkOrigin = "downtime")
                }
            }

        } else {
            //Otherwise, go home
            if (place != "home_$name")
                return MoveRoutine("home_$name")//Add a move routine with higher priority.
        }
        return null
    }

    override fun execute(name: String, place: String): GameAction {
        BuyDrink(name, place, gState).also {
            if (it.isValid())
                return it
        }
        Wait(name, place, gState).also {
            if (it.isValid()) {
                gState.setMutuality(name, delta = 10.0) //TODO: Relaxing increases mutuality.
                return it
            }
        }
        throw Exception("No valid action found for DowntimeRoutine")
    }

    private fun condition(name: String, place: String): Boolean {
        //Pay attention to the condition checking order.
        if (gState.characters[name]!!.health < ReadOnly.const("TiredHealth")) return true
        if (gState.characters[name]!!.hunger > ReadOnly.const("hungerThreshold")) return true
        if (gState.characters[name]!!.thirst > ReadOnly.const("thirstThreshold")) return true
        //Need to take care of life support first.
        if (gState.getMutuality(name) < const("DowntimeWill")) return false
        if (workplace == null)
            return false //Jobless = downtime forever.
        else
            return Routine.isWorkCondition(name, place, workplace!!, gState)
    }
}