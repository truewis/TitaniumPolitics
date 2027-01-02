package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.*
import com.titaniumPolitics.game.core.NPCRoutines.*
import com.titaniumPolitics.game.core.gameActions.*
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator
import java.util.Locale

class BuyRoutineTest {
    @Test
    fun waterAndAllConfiguredResourcesUseGeneralMarketAndScarcityValues() = withState { state ->
        val buyer = state.player
        buyer.reliant = 2
        buyer.resources["water"] = 0.0
        buyer.resources["ration"] = 0.0
        assertTrue(buyer.itemValueModifier("water") > 1.0)
        assertTrue(buyer.itemValueModifier("ration") > 1.0)
        assertTrue(buyer.itemValue("water") > 0.0)
        assertTrue(buyer.itemValue("fineFood") >= 0.0)

        val waterRoutine = BuyRoutine("water", 3.0).apply {
            injectParent(state)
            tradeCharacter = state.activeCharacters.values
                .first { it.name != buyer.name && it.type != Character.Type.ANON }.name
        }
        assertEquals("water", waterRoutine.buyResource)
        assertEquals(3.0, waterRoutine.buyAmount, 1e-8)
    }

    @Test
    fun illegalActionInformationIsValuedMoreThanOrdinaryActionInformation() = withState { state ->
        val character = state.player
        val ordinary = Information(
            type = InformationType.ACTION,
            action = Repair(character.name, "squareNorth", "0", state)
        )
        val illegal = Information(
            type = InformationType.ACTION,
            action = UnofficialResourceTransfer(
                character.name, "squareNorth", "home_${character.name}",
                false, Resources("ration" to 5.0)
            )
        )
        assertTrue(character.infoValue(illegal) > character.infoValue(ordinary))

        val resources = Information(
            type = InformationType.RESOURCES,
            resources = Resources("ration" to 50.0)
        )
        assertTrue(character.infoValue(resources) > 0.0)
    }

    @Test
    fun shareInformationActionTransfersKnowledgeAndHasActionValueForBothSides() = withState { state ->
        val buyer = state.player
        val seller = state.activeCharacters.values
            .first { it.name != buyer.name && it.type != Character.Type.ANON }
        val info = Information(
            type = InformationType.RESOURCES,
            tgtCharacter = seller.name,
            tgtPlace = seller.place.name,
            resources = Resources("diamond" to 2.0)
        ).apply {
            knownTo.add(seller.name)
        }
        state.addInformation(info)

        val share = ShareInformation(
            seller.name,
            seller.place.name,
            info.name,
            buyer.name,
            state
        )
        assertTrue(share.isValid())
        assertTrue(seller.actionValue(share) < 0.0)
        assertTrue(buyer.actionValue(share) > 0.0)
        share.execute()
        assertTrue(buyer.name in info.knownTo)
    }

    @Test
    fun sellerSelectionUsesKnownInformationAndRemainsStableDuringSearch() = withState { state ->
        val buyer = state.player
        val seller = state.activeCharacters.values.first { it.name != buyer.name && it.type != Character.Type.ANON }
        buyer.stats.ethos = 20
        buyer.forceMoveToPlace("squareNorth")
        seller.forceMoveToPlace("squareSouth")
        seller.resources["ration"] = 0.0
        state.informations.values.forEach { it.knownTo.remove(buyer.name) }
        evidence(state, buyer.name, seller.name, "home_${seller.name}", Resources("ration" to 10.0))
        evidence(state, buyer.name, buyer.name, "home_${buyer.name}", Resources("ration" to 0.0))

        val routine = BuyRoutine("ration", 10.0).apply { injectParent(state) }
        val search = routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as FindCharacterRoutine
        assertEquals(seller.name, search.character)
        val other = state.activeCharacters.values.first { it.name != buyer.name && it.name != seller.name && it.type != Character.Type.ANON }
        evidence(state, buyer.name, other.name, "home_${other.name}", Resources("ration" to 100.0))
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, listOf(search)))
        assertEquals(seller.name, routine.tradeCharacter)

        seller.forceMoveToPlace(buyer.place.name)
        val meeting = routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as AttendPrivateMeetingRoutine
        assertEquals(seller.name, meeting.toWho)
        assertTrue(meeting.agenda!!.attachedRequest!!.executeTime!! > state.time)
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, listOf(meeting)))
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()))
        assertTrue(routine.success)
    }

    @Test
    fun buyerCollectsSupportingEvidenceBeforeStartingMeeting() = withState { state ->
        val buyer = state.player
        val seller = state.activeCharacters.values.first { it.name != buyer.name && it.type != Character.Type.ANON }
        buyer.stats.ethos = 20
        buyer.resources["ration"] = 0.0
        buyer.forceMoveToPlace("squareNorth")
        seller.forceMoveToPlace("squareNorth")
        state.informations.values.forEach { it.knownTo.remove(buyer.name) }
        val routine = BuyRoutine("ration", 10.0).apply {
            injectParent(state)
            tradeCharacter = seller.name
        }

        val collect = routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as CollectAgendaEvidenceRoutine
        collect.injectParent(state)
        buyer.forceMoveToPlace("home_${buyer.name}")
        val examine = collect.execute(buyer.name, buyer.place.name)
        assertTrue(examine is Examine && examine.isValid())
        examine.execute()
        val prepare = routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as PrepareInfoRoutine
        prepare.injectParent(state)
        val prepareAction = prepare.execute(buyer.name, buyer.place.name)
        assertTrue(prepareAction is PrepareInfo && prepareAction.isValid())
        prepareAction.execute()
        buyer.forceMoveToPlace("squareNorth")
        assertTrue(routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) is AttendPrivateMeetingRoutine)
    }

    @Test
    fun newTalkCanProposeAndAcceptAnEquivalentCounteroffer() = withState { state ->
        val context = beginNegotiation(state)
        val buyer = context.buyer
        val seller = context.seller
        val meeting = context.meeting
        val sellerRoutine = AttendPrivateMeetingRoutine(scheduledMeetingName = meeting.ID).apply { injectParent(state) }
        assertNull(sellerRoutine.newRoutineCondition(seller.name, seller.place.name, emptyList()))
        assertTrue(sellerRoutine.hasAttended)
        val counter = sellerRoutine.execute(seller.name, seller.place.name) as NewAgenda
        assertEquals(BuyRoutine.COUNTEROFFER_ORIGIN, counter.agenda.attachedRequest!!.origin)
        assertEquals(
            -seller.actionValue(context.original.attachedRequest!!.action),
            seller.actionValue(counter.agenda.attachedRequest!!.action),
            1e-8
        )
        counter.agenda.attachedRequest!!.origin = "unrelated"
        assertFalse(counter.isValid())
        counter.agenda.attachedRequest!!.origin = BuyRoutine.COUNTEROFFER_ORIGIN
        assertTrue(counter.isValid())
        counter.execute()
        assertEquals(2, meeting.agendas.size)
        val handoff = sellerRoutine.execute(seller.name, seller.place.name) as EndSpeech
        assertEquals(buyer.name, handoff.nextSpeaker)
        handoff.execute()

        val firstSupport = context.routine.execute(buyer.name, buyer.place.name) as AddInfo
        assertEquals("Trade-AcceptCounteroffer", firstSupport.speechKey)
        assertTrue(firstSupport.isValid())
        firstSupport.execute()
        val restored = Json.decodeFromString(
            Routine.serializer(), Json.encodeToString(Routine.serializer(), context.routine)
        ) as AttendPrivateMeetingRoutine
        restored.injectParent(state)
        assertNull(restored.newRoutineCondition(buyer.name, buyer.place.name, emptyList()))
        val secondSupport = restored.execute(buyer.name, buyer.place.name) as AddInfo
        assertTrue(secondSupport.isValid())
        secondSupport.execute()
        assertEquals(
            setOf(BuyRoutine.TRADE_ORIGIN, BuyRoutine.COUNTEROFFER_ORIGIN),
            state.requests.values.map { it.origin }.filter { it.startsWith("routine.BuyRoutine.") }.toSet()
        )
    }

    @Test
    fun buyerRejectsCounterofferWorthMoreThanTheRequestedGoods() = withState { state ->
        val context = beginNegotiation(state)
        val buyer = context.buyer
        val seller = context.seller
        val sellerRoutine = AttendPrivateMeetingRoutine(scheduledMeetingName = context.meeting.ID).apply { injectParent(state) }
        sellerRoutine.newRoutineCondition(seller.name, seller.place.name, emptyList())
        val counter = sellerRoutine.execute(seller.name, seller.place.name) as NewAgenda
        val payment = counter.agenda.attachedRequest!!.action as UnofficialResourceTransfer
        val amount = buyer.actionValue(context.original.attachedRequest!!.action) / buyer.itemValue("water") + 1.0
        assertTrue(amount < buyer.resources["water"])
        payment.resources = Resources("water" to amount)
        assertTrue(counter.isValid())
        counter.execute()
        (sellerRoutine.execute(seller.name, seller.place.name) as EndSpeech).execute()

        val rejection = context.routine.execute(buyer.name, buyer.place.name) as LeaveMeeting
        assertEquals("Trade-RejectCounteroffer", rejection.speechKey)
        rejection.injectParent(state)
        assertTrue(SpeechInterpreter.actionLines(rejection, state, context.meeting).single().text.contains("too much"))
        rejection.execute()
        assertTrue(state.requests.values.none { it.origin.startsWith("routine.BuyRoutine.") })
    }

    @Test
    fun agentDecisionLoopNegotiatesAndSupportsBothRequests() = withState { state ->
        val context = beginNegotiation(state)
        val buyer = context.buyer
        val seller = context.seller
        buyer.trait.removeAll(listOf("bargainer", "thief"))
        seller.trait.removeAll(listOf("bargainer", "thief"))
        seller.resources["water"] = 10.0
        val sellerAgent = state.nonPlayerAgents[seller.name] as NonPlayerAgent
        sellerAgent.routines.clear()
        sellerAgent.routines.add(AttendPrivateMeetingRoutine(scheduledMeetingName = context.meeting.ID))
        val counter = sellerAgent.chooseAction() as NewAgenda
        assertTrue(counter.isValid())
        counter.execute()
        val handoff = sellerAgent.chooseAction() as EndSpeech
        assertTrue(handoff.isValid())
        handoff.execute()

        val buyerAgent = NonPlayerAgent().apply { injectParent(state) }
        state.nonPlayerAgents[buyer.name] = buyerAgent
        buyerAgent.routines.add(context.routine)
        repeat(2) {
            val action = buyerAgent.chooseAction()
            assertTrue(action is AddInfo, "Expected supporting information, got $action")
            assertTrue(action.isValid())
            action.execute()
        }
        assertEquals(
            setOf(BuyRoutine.TRADE_ORIGIN, BuyRoutine.COUNTEROFFER_ORIGIN),
            state.requests.values.map { it.origin }.filter { it.startsWith("routine.BuyRoutine.") }.toSet()
        )
    }

    @Test
    fun buyerCanSupportOriginalRequestWhenSellerHasNoCounteroffer() = withState { state ->
        val context = beginNegotiation(state)
        val buyer = context.buyer
        val seller = context.seller
        buyer.trait.remove("engineer")
        buyer.resources.keys.toList().forEach { buyer.resources[it] = 0.0 }
        val sellerRoutine = AttendPrivateMeetingRoutine(scheduledMeetingName = context.meeting.ID).apply { injectParent(state) }
        assertNull(sellerRoutine.newRoutineCondition(seller.name, seller.place.name, emptyList()))
        val firstAction = sellerRoutine.execute(seller.name, seller.place.name)
        if (firstAction is NewAgenda) {
            assertTrue(firstAction.isValid())
            firstAction.execute()
        }
        val handoff = sellerRoutine.execute(seller.name, seller.place.name) as EndSpeech
        assertEquals(buyer.name, handoff.nextSpeaker)
        handoff.execute()
        val support = context.routine.execute(buyer.name, buyer.place.name) as AddInfo
        assertTrue(support.isValid())
        support.execute()
        assertTrue(state.requests.values.any { it.origin == BuyRoutine.TRADE_ORIGIN })
    }

    @Test
    fun sellerWaitsForTradeHandoffEvenWhenAttentionIsEmpty() = withState { state ->
        val context = beginNegotiation(state)
        context.meeting.currentSpeaker = context.buyer.name
        context.meeting.currentAttention = 0
        val routine = AttendPrivateMeetingRoutine(scheduledMeetingName = context.meeting.ID).apply { injectParent(state) }
        assertNull(routine.newRoutineCondition(context.seller.name, context.seller.place.name, emptyList()))
        assertTrue(routine.execute(context.seller.name, context.seller.place.name) is Wait)
    }

    @Test
    fun buyerFailsRatherThanStartingWithoutSufficientEvidence() = withState { state ->
        val buyer = state.player
        val seller = state.activeCharacters.values.first { it.name != buyer.name && it.type != Character.Type.ANON }
        buyer.stats.ethos = 0
        buyer.resources["ration"] = 0.0
        buyer.forceMoveToPlace("home_${buyer.name}")
        state.informations.values.forEach { it.knownTo.remove(buyer.name) }
        val routine = BuyRoutine("ration", 10.0).apply {
            injectParent(state)
            tradeCharacter = seller.name
        }
        val collect = routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as CollectAgendaEvidenceRoutine
        collect.injectParent(state)
        collect.execute(buyer.name, buyer.place.name).execute()
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()))
        assertTrue(routine.failed)
    }

    @Test
    fun sellerCanSupportCounterofferWhenBuyerLacksSeparateEvidence() = withState { state ->
        val context = beginNegotiation(state)
        val buyer = context.buyer
        val seller = context.seller
        seller.stats.ethos = 20
        state.informations.values.filter { it.tgtCharacter == buyer.name }.forEach { it.knownTo.remove(buyer.name) }
        evidence(state, seller.name, seller.name, "home_${seller.name}", Resources("water" to 0.0))
        val sellerRoutine = AttendPrivateMeetingRoutine(scheduledMeetingName = context.meeting.ID).apply { injectParent(state) }
        sellerRoutine.newRoutineCondition(seller.name, seller.place.name, emptyList())
        val counter = sellerRoutine.execute(seller.name, seller.place.name) as NewAgenda
        counter.execute()
        (sellerRoutine.execute(seller.name, seller.place.name) as EndSpeech).execute()

        val originalSupport = context.routine.execute(buyer.name, buyer.place.name) as AddInfo
        originalSupport.execute()
        assertEquals(BuyRoutine.COUNTEROFFER_ORIGIN, context.meeting.currentAgenda!!.attachedRequest!!.origin)
        val followup = context.routine.execute(buyer.name, buyer.place.name) as EndSpeech
        assertEquals(seller.name, followup.nextSpeaker)
        followup.execute()
        val support = sellerRoutine.newRoutineCondition(seller.name, seller.place.name, emptyList()) as AddInfoToAgendaRoutine
        support.injectParent(state)
        val action = support.execute(seller.name, seller.place.name) as AddInfo
        assertTrue(action.isValid())
        action.execute()
        assertTrue(state.requests.values.any { it.origin == BuyRoutine.COUNTEROFFER_ORIGIN })
    }

    private data class Negotiation(
        val buyer: Character,
        val seller: Character,
        val meeting: Meeting,
        val routine: AttendPrivateMeetingRoutine,
        val original: MeetingAgenda
    )

    private fun beginNegotiation(state: GameState): Negotiation {
        val buyer = state.player
        val seller = state.activeCharacters.values.first { it.name != buyer.name && it.type != Character.Type.ANON }
        buyer.stats.ethos = 20
        buyer.reliant = 2
        seller.reliant = 2
        buyer.resources["ration"] = 0.0
        buyer.resources["water"] = 10000.0
        seller.resources["ration"] = 100.0
        seller.resources["water"] = 0.0
        buyer.forceMoveToPlace("squareNorth")
        seller.forceMoveToPlace("squareNorth")
        state.informations.values.forEach { it.knownTo.remove(buyer.name) }
        evidence(state, buyer.name, seller.name, "home_${seller.name}", Resources("ration" to 100.0, "water" to 0.0))
        evidence(state, buyer.name, buyer.name, "home_${buyer.name}", Resources("ration" to 0.0, "water" to 10000.0))
        val buy = BuyRoutine("ration", 10.0).apply { injectParent(state); tradeCharacter = seller.name }
        var routine = buy.newRoutineCondition(buyer.name, buyer.place.name, emptyList()) as AttendPrivateMeetingRoutine
        routine.injectParent(state)
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()))
        val talk = routine.execute(buyer.name, buyer.place.name) as Talk
        talk.injectParent(state)
        assertTrue(talk.isValid())
        talk.execute()
        val meeting = buyer.currentMeeting!!
        routine = Json.decodeFromString(Routine.serializer(), Json.encodeToString(Routine.serializer(), routine))
            as AttendPrivateMeetingRoutine
        routine.injectParent(state)
        assertNull(routine.newRoutineCondition(buyer.name, buyer.place.name, emptyList()))
        assertFalse(routine.failed)
        val proposal = routine.execute(buyer.name, buyer.place.name) as NewAgenda
        assertTrue(proposal.isValid())
        val original = proposal.agenda
        proposal.execute()
        val question = routine.execute(buyer.name, buyer.place.name) as EndSpeech
        assertEquals(seller.name, question.nextSpeaker)
        assertEquals("Trade-AskCounteroffer", question.speechKey)
        assertTrue(SpeechInterpreter.actionLines(question, state, meeting).single().text.contains("in return"))
        question.execute()
        return Negotiation(buyer, seller, meeting, routine, original)
    }

    private fun evidence(state: GameState, viewer: String, subject: String, place: String, resources: Resources) {
        val info = Information(
            type = InformationType.RESOURCES, tgtCharacter = subject, tgtPlace = place, resources = resources
        ).apply { knownTo.add(viewer) }
        state.addInformation(info)
        state.characters[viewer]!!.preparedInfoKeys.add(info.name)
        info.rememberedBy.add(viewer)
    }

    private fun withState(test: (GameState) -> Unit) {
        val directory = Files.createTempDirectory("buy-routine-test")
        var state: GameState? = null
        CharacterGenerator.generatedNames.clear()
        try {
            state = Json.decodeFromString(GameState.serializer(), File("../assets/json/init.json").readText())
            state.workingDirectory = directory.toString()
            Logger.gState = state
            Logger.init()
            ReadOnly.setLocale(Locale.ENGLISH)
            state.initialize()
            test(state)
        } finally {
            try {
                state?.destroy()
            } finally {
                Files.walk(directory).use { paths ->
                    paths.sorted(Comparator.reverseOrder<Path>()).forEach { Files.deleteIfExists(it) }
                }
                CharacterGenerator.generatedNames.clear()
            }
        }
    }
}
