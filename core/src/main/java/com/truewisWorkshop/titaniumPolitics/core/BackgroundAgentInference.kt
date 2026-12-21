package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.debugTools.Logger
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

internal class BackgroundAgentInference(
    private val workerCount: Int = maxOf(1, Runtime.getRuntime().availableProcessors() - 1),
    private val inferAction: (GameState, String) -> GameAction = { state, characterName ->
        state.nonPlayerAgents[characterName]?.chooseAction()
            ?: throw IllegalStateException("No agent for $characterName in inference snapshot.")
    }
) : AutoCloseable {
    private data class Decision(
        val action: GameAction,
        val agent: Agent
    )

    private data class WorkerResult(
        val result: Result<Decision>,
        val writes: List<Logger.Companion.CapturedWrite>,
        val durationNanos: Long
    )

    private data class DecisionTimeStats(
        var estimateSamples: Long = 0,
        var decisions: Long = 0,
        var totalNanos: Long = 0,
        var maxNanos: Long = 0,
        var estimateNanos: Long = 0
    ) {
        val averageNanos: Double
            get() = totalNanos.toDouble() / decisions
    }

    private data class PendingInference(
        val snapshot: GameState,
        val decisions: MutableMap<String, Future<WorkerResult>>
    )

    private val threadNumber = AtomicInteger()
    private val executor = Executors.newFixedThreadPool(workerCount, ThreadFactory { runnable ->
        Thread(runnable, "titanium-npc-inference-${threadNumber.incrementAndGet()}").apply {
            isDaemon = true
        }
    })
    private val decisionTimeStats = mutableMapOf<String, DecisionTimeStats>()
    private var pendingInference: PendingInference? = null
    private var closed = false

    fun schedule(state: GameState) {
        if (closed) return
        clearPendingInference()

        val characterNames = state.characters.values
            .filter { character ->
                character.name != state.playerName &&
                    character.alive &&
                    character.health > 0.0 &&
                    character.frozen <= 1 &&
                    character.currentMeeting == null &&
                    state.nonPlayerAgents[character.name] != null
            }
            .map { it.name }
        if (characterNames.isEmpty()) return

        val snapshot = try {
            state.copyForAgentInference()
        } catch (error: Exception) {
            Logger.write(
                "Could not create NPC inference snapshot; decisions will be computed synchronously.\n" +
                    error.stackTraceToString(),
                Logger.LogLevel.INFO
            )
            return
        }

        val decisions = linkedMapOf<String, Future<WorkerResult>>()
        try {
            characterNames
                .sortedByDescending { decisionTimeStats[it]?.estimateNanos ?: 0L }
                .forEach { characterName ->
                    decisions[characterName] = executor.submit<WorkerResult> {
                        runBackgroundInference(snapshot, characterName)
                    }
                }
        } catch (error: Exception) {
            decisions.values.forEach { it.cancel(true) }
            Logger.write(
                "Could not schedule NPC inference; decisions will be computed synchronously.\n" +
                    error.stackTraceToString(),
                Logger.LogLevel.INFO
            )
            return
        }

        pendingInference = PendingInference(snapshot, decisions)
    }

    fun chooseAction(
        state: GameState,
        characterName: String,
        inferSynchronously: () -> GameAction
    ): GameAction {
        val pending = pendingInference ?: return runSynchronously(inferSynchronously)
        val future = pending.decisions.remove(characterName)
            ?: return runSynchronously(inferSynchronously)
        val character = state.characters[characterName]
        if (character?.currentMeeting != null) {
            future.cancel(true)
            releaseIfConsumed(pending)
            return runSynchronously(inferSynchronously)
        }

        val result = try {
            future.get()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted while waiting for $characterName inference.", interrupted)
        } catch (error: ExecutionException) {
            throw IllegalStateException("Background inference failed for $characterName.", error.cause)
        }
        updateDecisionTimeEstimate(characterName, result.durationNanos)
        Logger.flushCapturedWrites(result.writes)
        val decision = result.result.getOrElse {
            throw IllegalStateException("Background inference failed for $characterName.", it)
        }

        decision.action.injectParent(state)
        if (!decision.action.isValid()) {
            Logger.write(
                "Discarding stale background decision for $characterName; recomputing against live state. " +
                    "Action=${decision.action.javaClass.simpleName}, reason=${decision.action.invalidReason}",
                Logger.LogLevel.INFO
            )
            releaseIfConsumed(pending)
            return runSynchronously(inferSynchronously)
        }

        state.nonPlayerAgents[characterName] = decision.agent
        decision.agent.injectParent(state)
        (decision.agent as? NonPlayerAgent)?.routines?.forEach { it.injectParent(state) }
        releaseIfConsumed(pending)
        return decision.action
    }

    private fun runBackgroundInference(snapshot: GameState, characterName: String): WorkerResult {
        val startedAt = System.nanoTime()
        val captured = Logger.captureWrites {
            val agent = snapshot.nonPlayerAgents[characterName]
                ?: throw IllegalStateException(
                    "No agent for $characterName in inference snapshot."
                )
            Decision(inferAction(snapshot, characterName), agent)
        }
        return WorkerResult(captured.result, captured.writes, System.nanoTime() - startedAt)
    }

    private fun runSynchronously(inferSynchronously: () -> GameAction): GameAction {
        return inferSynchronously()
    }

    private fun updateDecisionTimeEstimate(characterName: String, observedNanos: Long) {
        val stats = decisionTimeStats.getOrPut(characterName) { DecisionTimeStats() }
        if (ENABLE_HEADLESS_PERFORMANCE_PROFILING) {
            stats.decisions++
            stats.totalNanos += observedNanos
            stats.maxNanos = maxOf(stats.maxNanos, observedNanos)
        }
        stats.estimateSamples++
        stats.estimateNanos = if (stats.estimateSamples == 1L) {
            observedNanos
        } else {
            stats.estimateNanos + (observedNanos - stats.estimateNanos) / 4
        }
    }

    fun printDecisionTimingReport(label: String) {
        if (!ENABLE_HEADLESS_PERFORMANCE_PROFILING) return

        val orderedStats = decisionTimeStats.entries.sortedByDescending { it.value.averageNanos }
        println("NPC_TIMING_REPORT label=$label characters=${orderedStats.size}")
        orderedStats.forEach { (characterName, stats) ->
            println(
                "NPC_TIMING character=$characterName decisions=${stats.decisions} " +
                    "totalMs=${stats.totalNanos / 1_000_000.0} " +
                    "avgMs=${stats.averageNanos / 1_000_000.0} " +
                    "maxMs=${stats.maxNanos / 1_000_000.0} " +
                    "emaMs=${stats.estimateNanos / 1_000_000.0}"
            )
        }
    }

    private fun releaseIfConsumed(pending: PendingInference) {
        if (pending.decisions.isEmpty() && pendingInference === pending) {
            pendingInference = null
        }
    }

    private fun clearPendingInference() {
        pendingInference?.decisions?.values?.forEach { it.cancel(true) }
        pendingInference = null
    }

    override fun close() {
        if (closed) return
        closed = true
        clearPendingInference()
        executor.shutdownNow()
    }
}
