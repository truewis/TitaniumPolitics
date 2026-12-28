package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.AgendaSupportPlanner
import com.titaniumPolitics.game.core.AgendaEvidenceNeed
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.CharacterGenerator
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.Party
import com.titaniumPolitics.game.core.PredictedAgendaSupport
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.Request
import com.titaniumPolitics.game.core.NPCRoutines.AddInfoToAgendaRoutine
import com.titaniumPolitics.game.core.NPCRoutines.AttendDivisionMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.leaderNextSpeaker
import com.titaniumPolitics.game.core.gameActions.EndSpeech
import com.titaniumPolitics.game.core.gameActions.Examine
import com.titaniumPolitics.game.core.gameActions.PrepareInfo
import com.titaniumPolitics.game.core.gameActions.SetWorkers
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals

class AgendaSupportPlannerTest {
    @Test
    fun predictsBossEvidenceRequestsAndPreparesEvidenceForTheRelationship() =
        withInitializedGameState { state ->
            val party = state.parties.values.first {
                it.type == Party.Type.WORKPLACE &&
                    it.leader != null &&
                    it.members.size >= 3
            }
            val leader = party.leader!!
            val report = party.treasurer
                ?.takeIf { it != leader }
                ?: party.members.first { it != leader }
            if (party.treasurer != report) {
                party.addMember(report, Party.Role.TREASURER)
            }
            val workplace = party.workplace
            party.isSalaryPaid = true
            state.setMutuality(
                report,
                leader,
                ReadOnly.const("mutualityMax") - state.getMutuality(report, leader)
            )
            state.informations.values
                .filter { it.tgtPlace == workplace.name && it.type == InformationType.RESOURCES }
                .forEach {
                    it.knownTo.remove(leader)
                }
            state.informations.values.forEach { it.knownTo.remove(report) }

            val meeting = upcomingMeeting(state, party)
            state.addScheduledMeeting(meeting)
            val positivePredictions = AgendaSupportPlanner.predictFor(state, report)

            val info = Information(
                author = null,
                creationTime = state.time,
                type = InformationType.RESOURCES,
                tgtTime = state.time,
                tgtPlace = workplace.name,
                resources = Resources()
            ).apply {
                life = 0.0
                knownTo.add(report)
            }
            state.addInformation(info)
            val reportCharacter = state.characters[report]!!
            reportCharacter.stats.ethos = 10
            reportCharacter.stats.pathos = 10
            positivePredictions.forEach { prediction ->
                assertEquals(
                    prediction.agenda.effectivityEvaluation(
                        state,
                        prediction.meeting,
                        info,
                        reportCharacter
                    ).effectivity,
                    prediction.agenda.effectivityScore(
                        state,
                        prediction.meeting,
                        info,
                        reportCharacter
                    )
                )
            }

            val positivePrediction = positivePredictions
                .firstOrNull {
                    it.agenda.type == AgendaType.REQUEST &&
                        (it.agenda.attachedRequest?.action as? Examine)?.let { examine ->
                            examine.tgtPlace == workplace.name &&
                                examine.what == InformationType.RESOURCES
                        } == true
                }
            assertNotNull(positivePrediction)
            assertTrue(positivePrediction!!.support)
            info.life = ReadOnly.const("InfoLifetime") * 0.2
            val weakRaw = positivePrediction.agenda.mutualityEffectivity(
                state, positivePrediction.meeting, info, reportCharacter
            )
            assertTrue(kotlin.math.abs(weakRaw) in 0.001..<2.0)
            positivePrediction.meeting.currentAttention = 4
            reportCharacter.preparedInfoKeys.add(info.name)
            assertEquals(0, positivePrediction.agenda.effectivityScore(
                state, positivePrediction.meeting, info, reportCharacter
            ))
            assertTrue(AgendaSupportPlanner.recommendInformationKeys(state, report, listOf(positivePrediction)).isEmpty())
            reportCharacter.preparedInfoKeys.remove(info.name)
            positivePrediction.meeting.currentAttention = 0
            info.life = 0.0
            assertEquals(
                AgendaSupportPlanner.recommendInformationKeys(state, report),
                AgendaSupportPlanner.recommendInformationKeys(state, report, positivePredictions)
            )
            assertEquals(
                AgendaSupportPlanner.nextInformationNeed(state, report),
                AgendaSupportPlanner.nextInformationNeed(state, report, positivePredictions)
            )
            assertTrue(
                info.name in AgendaSupportPlanner.recommendInformationKeys(state, report),
                "Known stale workplace evidence should be prepared to support the boss's request."
            )
            val preparation = PrepareInfo(report, workplace.name, state)
            preparation.recommendKeys()
            assertTrue(info.name in preparation.newSetOfPrepInfoKeys)

            state.setMutuality(
                report,
                leader,
                ReadOnly.const("mutualityMin") - state.getMutuality(report, leader)
            )
            info.life = ReadOnly.const("InfoLifetime") * 0.9

            val negativePredictions = AgendaSupportPlanner.predictFor(state, report)
            val negativePrediction = negativePredictions
                .firstOrNull {
                    it.agenda.type == AgendaType.REQUEST &&
                        (it.agenda.attachedRequest?.action as? Examine)?.let { examine ->
                            examine.tgtPlace == workplace.name &&
                                examine.what == InformationType.RESOURCES
                        } == true
                }
            assertNotNull(negativePrediction)
            assertFalse(negativePrediction!!.support)
            assertEquals(
                AgendaSupportPlanner.recommendInformationKeys(state, report),
                AgendaSupportPlanner.recommendInformationKeys(state, report, negativePredictions)
            )
            assertTrue(
                info.name in AgendaSupportPlanner.recommendInformationKeys(state, report),
                "Fresh evidence should be prepared to oppose a boss request the report rejects."
            )

            state.informations.values
                .filter {
                    it.tgtPlace == workplace.name &&
                        it.type == InformationType.RESOURCES &&
                        report in it.knownTo
                }
                .forEach { it.knownTo.remove(report) }
            assertTrue(
                AgendaSupportPlanner.nextInformationNeed(state, report) == AgendaEvidenceNeed(
                    workplace.name,
                    InformationType.RESOURCES
                ),
                "An authorized report should be offered a targeted Examine action to collect counter-evidence."
            )

            meeting.currentCharacters = party.members.toHashSet()
            meeting.currentSpeaker = report
            meeting.currentAttention = 500
            meeting.startTime = state.time
            val requestAgenda = com.titaniumPolitics.game.core.MeetingAgenda(
                AgendaType.REQUEST,
                leader,
                attachedRequest = Request(
                    Examine(leader, workplace.name, InformationType.RESOURCES),
                    issuedTo = hashSetOf(report),
                    issuedBy = hashSetOf(leader),
                    executeTime = meeting.time
                )
            )
            meeting.agendas += requestAgenda
            meeting.setCurrentAgenda(requestAgenda)
            state.removeScheduledMeeting(meeting.ID)
            state.addOngoingMeeting(meeting)

            state.setMutuality(report, leader, 47.5 - state.getMutuality(report, leader))
            val neutralResponse = AttendDivisionMeetingRoutine(meeting.ID).also {
                it.injectParent(state)
            }.newIMeetingRoutineCondition(report, meeting.place, emptyList())
            assertTrue(neutralResponse is AddInfoToAgendaRoutine && neutralResponse.support)
            state.setMutuality(report, leader, 25.0 - state.getMutuality(report, leader))
            val response = AttendDivisionMeetingRoutine(state.meetingName(meeting)).also {
                it.injectParent(state)
            }.newIMeetingRoutineCondition(report, meeting.place, emptyList())
            assertTrue(
                response is AddInfoToAgendaRoutine && !response.support,
                "A report with a hostile relationship to the leader should oppose the leader's request."
            )
            state.removeOngoingMeeting(meeting.ID)
        }

    @Test
    fun neutralReportsPredictSupportAndNonEngineersCanExamineApparatus() =
        withInitializedGameState { state ->
            val party = state.parties.values.first { party ->
                party.type == Party.Type.WORKPLACE && party.leader != null &&
                    party.workplace.responsibleDivision != null &&
                    party.members.any {
                        it != party.leader &&
                            state.characters[it]?.division?.name == party.workplace.responsibleDivision
                    }
            }
            val leader = party.leader!!
            val report = party.members.first {
                it != leader && state.characters[it]?.division?.name == party.workplace.responsibleDivision
            }
            val character = state.characters.getValue(report)
            character.trait.remove("engineer")
            state.setMutuality(report, leader, 47.5 - state.getMutuality(report, leader))
            state.informations.values.filter {
                it.tgtPlace == party.workplace.name && it.type == InformationType.APPARATUS
            }.forEach { it.knownTo.remove(leader) }
            val meeting = upcomingMeeting(state, party)
            state.addScheduledMeeting(meeting)
            val prediction = AgendaSupportPlanner.predictFor(state, report).firstOrNull {
                (it.agenda.attachedRequest?.action as? Examine)?.let { action ->
                    action.tgtPlace == party.workplace.name && action.what == InformationType.APPARATUS
                } == true
            }
            assertNotNull(prediction)
            assertTrue(prediction!!.support)
            assertTrue(Examine(report, party.workplace.name, InformationType.APPARATUS).apply {
                injectParent(state)
            }.isValid())
            state.informations.values.filter {
                it.tgtPlace == party.workplace.name && it.type == InformationType.APPARATUS
            }.forEach { it.knownTo.remove(report) }
            val apparatus = party.workplace.apparatuses.first()
            val staffing = PredictedAgendaSupport(
                meeting,
                MeetingAgenda(
                    AgendaType.REQUEST, leader,
                    attachedRequest = Request(
                        SetWorkers(report, party.workplace.name, 1, apparatus.ID),
                        hashSetOf(report), hashSetOf(leader)
                    )
                ),
                support = true
            )
            assertEquals(
                AgendaEvidenceNeed(party.workplace.name, InformationType.APPARATUS),
                AgendaSupportPlanner.nextInformationNeed(state, report, listOf(staffing))
            )
            state.setMutuality(report, leader, 44.0 - state.getMutuality(report, leader))
            assertFalse(AgendaSupportPlanner.predictFor(state, report).first {
                (it.agenda.attachedRequest?.action as? Examine)?.what == InformationType.APPARATUS
            }.support)
        }

    @Test
    fun leaderHandsSpeechToSupporterInsteadOfSomeoneTheyLikeWhoOpposes() =
        withInitializedGameState { state ->
            val party = state.parties.values.first {
                it.type == Party.Type.WORKPLACE && it.leader != null && it.realMembers.size >= 3
            }
            val leader = party.leader!!
            val (supporter, opponent) = party.realMembers.filter { it != leader }.take(2)
            state.setMutuality(supporter, leader, 50.0 - state.getMutuality(supporter, leader))
            state.setMutuality(opponent, leader, 35.0 - state.getMutuality(opponent, leader))
            state.setMutuality(leader, opponent, 90.0 - state.getMutuality(leader, opponent))
            state.setMutuality(leader, supporter, 40.0 - state.getMutuality(leader, supporter))
            val meeting = Meeting(
                state.time, Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
                hashSetOf(leader, supporter, opponent), party.workplace.name,
                currentCharacters = hashSetOf(leader, supporter, opponent)
            ).apply {
                involvedParty = party.name
                currentSpeaker = leader
                currentAttention = 100
            }
            val agenda = com.titaniumPolitics.game.core.MeetingAgenda(
                AgendaType.REQUEST, leader,
                attachedRequest = Request(
                    Examine(leader, party.workplace.name, InformationType.RESOURCES), hashSetOf(supporter)
                )
            )
            meeting.agendas.add(agenda)
            meeting.setCurrentAgenda(agenda)
            state.addOngoingMeeting(meeting)
            assertEquals(supporter, leaderNextSpeaker(state, meeting, leader))
            val handoff = AddInfoToAgendaRoutine(true, meeting.ID).apply { injectParent(state) }
                .execute(leader, meeting.place)
            assertTrue(handoff is EndSpeech)
            assertEquals(supporter, (handoff as EndSpeech).nextSpeaker)
            assertTrue(handoff.isValid())
            state.setMutuality(opponent, leader, 60.0 - state.getMutuality(opponent, leader))
            val info = Information(
                type = InformationType.RESOURCES, tgtPlace = party.workplace.name,
                creationTime = state.time, tgtTime = state.time
            ).apply {
                life = 0.0
                knownTo.add(supporter)
            }
            state.characters.getValue(supporter).stats.apply { ethos = 10; pathos = 10 }
            state.addInformation(info)
            state.characters.getValue(supporter).preparedInfoKeys.add(info.name)
            assertTrue(agenda.effectivityScore(state, meeting, info, state.characters.getValue(supporter)) > 0)
            assertEquals(supporter, leaderNextSpeaker(state, meeting, leader))
            state.setMutuality(opponent, leader, 35.0 - state.getMutuality(opponent, leader))
            state.setMutuality(supporter, leader, 35.0 - state.getMutuality(supporter, leader))
            assertEquals(opponent, leaderNextSpeaker(state, meeting, leader))
            meeting.currentCharacters.remove(supporter)
            meeting.currentCharacters.remove(opponent)
            assertEquals(null, leaderNextSpeaker(state, meeting, leader))
            state.removeOngoingMeeting(meeting.ID)
        }

    private fun upcomingMeeting(state: GameState, party: Party) = Meeting(
        time = state.time + ReadOnly.constInt("lengthOfDay") / 2,
        type = Meeting.MeetingType.DIVISION_DAILY_CONFERENCE,
        scheduledCharacters = party.members.toHashSet(),
        place = party.home ?: party.workplace.name
    ).apply {
        involvedParty = party.name
    }

    private fun withInitializedGameState(test: (GameState) -> Unit) {
        val workingDirectory = Files.createTempDirectory("agenda-support-planner-test")
        var state: GameState? = null
        CharacterGenerator.generatedNames.clear()
        try {
            val initializedState = Json.decodeFromString(
                GameState.serializer(),
                File("../assets/json/init.json").readText()
            )
            state = initializedState
            initializedState.workingDirectory = workingDirectory.toString()
            Logger.gState = initializedState
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            initializedState.initialize()
            test(initializedState)
        } finally {
            try {
                state?.destroy()
            } finally {
                try {
                    CharacterGenerator.generatedNames.clear()
                } finally {
                    Files.walk(workingDirectory).use { paths ->
                        paths.sorted(Comparator.reverseOrder<Path>())
                            .forEach { Files.deleteIfExists(it) }
                    }
                }
            }
        }
    }
}
