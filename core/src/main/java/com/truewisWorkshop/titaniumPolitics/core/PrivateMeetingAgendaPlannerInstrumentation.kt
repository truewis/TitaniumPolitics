package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.gameActions.AnnounceInfo
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Repair
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import java.io.File

object PrivateMeetingAgendaPlannerInstrumentation {
    private val lock = Any()
    private val counters = sortedMapOf<String, Long>()
    private val uniqueForecasts = hashSetOf<String>()
    @Volatile
    private var collecting = false

    fun start() {
        synchronized(lock) {
            counters.clear()
            uniqueForecasts.clear()
            collecting = true
        }
    }

    fun recordBypass(reason: String) {
        synchronized(lock) {
            if (collecting) increment("bypassed_$reason")
        }
    }

    fun recordEvaluation(
        predictions: List<PredictedAgendaSupport>,
        evidenceNeed: AgendaEvidenceNeed?,
        recommendedKeys: List<String>? = null,
        missingKeys: List<String> = emptyList()
    ) {
        synchronized(lock) {
            if (!collecting) return

            increment("evaluations")
            increment(if (predictions.isEmpty()) "evaluations_without_agendas" else "evaluations_with_agendas")
            increment("predicted_agendas", predictions.size.toLong())
            predictions.groupingBy { it.agenda.type.name }.eachCount().forEach { (type, count) ->
                increment("predicted_agendas_$type", count.toLong())
            }
            predictions.forEach { prediction ->
                val subtype = forecastSubtype(prediction)
                increment("predicted_forecasts_$subtype")
                if (uniqueForecasts.add(forecastKey(prediction))) {
                    increment("unique_forecasts_$subtype")
                }
            }

            if (evidenceNeed != null) {
                increment("evidence_needs_found")
                increment("evidence_needs_${evidenceNeed.informationType.name}")
                increment("decision_collect_evidence")
            } else {
                increment("evaluations_without_evidence_need")
                when {
                    recommendedKeys == null -> increment("decision_without_recommendation_evaluation")
                    recommendedKeys.isEmpty() -> increment("decision_no_recommendations")
                    missingKeys.isNotEmpty() -> increment("decision_prepare_information")
                    else -> increment("decision_recommendations_already_prepared")
                }
            }

            if (recommendedKeys != null) {
                increment("recommendation_evaluations")
                increment("recommended_keys", recommendedKeys.size.toLong())
                increment("missing_recommended_keys", missingKeys.size.toLong())
            }
        }
    }

    fun recordEvidenceStatus(prediction: PredictedAgendaSupport, status: String) {
        synchronized(lock) {
            if (collecting) increment("evidence_${forecastSubtype(prediction)}_$status")
        }
    }

    fun recordEvidenceNeed(
        prediction: PredictedAgendaSupport,
        need: AgendaEvidenceNeed,
        status: String
    ) {
        synchronized(lock) {
            if (collecting) {
                increment("evidence_need_${forecastSubtype(prediction)}_${need.informationType.name}_$status")
            }
        }
    }

    fun recordCompletedExamine(type: InformationType) {
        synchronized(lock) {
            if (collecting) increment("completed_private_agenda_examine_${type.name}")
        }
    }

    fun recordFailedExamine(type: InformationType) {
        synchronized(lock) {
            if (collecting) increment("failed_private_agenda_examine_${type.name}")
        }
    }

    fun recordCompletedPreparation(preparedKeyCount: Int) {
        synchronized(lock) {
            if (collecting) {
                increment("completed_private_agenda_preparations")
                increment("prepared_keys_from_private_agenda_preparation", preparedKeyCount.toLong())
            }
        }
    }

    fun writeReport(directory: File): File {
        val snapshot = synchronized(lock) {
            collecting = false
            counters.toSortedMap()
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create private meeting planner telemetry directory: $directory")
        }

        val report = File(directory, "private_meeting_planner_telemetry.csv")
        report.bufferedWriter().use { writer ->
            writer.appendLine("metric,count")
            snapshot.forEach { (metric, count) ->
                writer.appendLine("${csv(metric)},$count")
            }
        }

        println(
            "Private meeting planner metrics: " +
                snapshot.entries.joinToString { "${it.key}=${it.value}" }
        )
        println("Private meeting planner telemetry CSV: ${report.absolutePath}")
        return report
    }

    private fun increment(metric: String, amount: Long = 1) {
        counters[metric] = (counters[metric] ?: 0) + amount
    }

    private fun forecastSubtype(prediction: PredictedAgendaSupport): String {
        val action = prediction.agenda.attachedRequest?.action
        val requestSubtype = when (action) {
            is OfficialResourceTransfer -> "OfficialResourceTransfer"
            is UnofficialResourceTransfer -> "UnofficialResourceTransfer"
            is Repair -> "Repair"
            is AnnounceInfo -> "AnnounceInfo"
            else -> null
        }
        return requestSubtype ?: prediction.agenda.type.name
    }

    private fun forecastKey(prediction: PredictedAgendaSupport): String {
        val agenda = prediction.agenda
        val request = agenda.attachedRequest
        val action = request?.action
        val actionDetails = when (action) {
            is OfficialResourceTransfer ->
                listOf(action.sbjCharacter, action.tgtPlace, action.toWhere, action.resources.keys.sorted())
            is UnofficialResourceTransfer ->
                listOf(action.sbjCharacter, action.tgtPlace, action.toWhere, action.resources.keys.sorted())
            is Repair -> listOf(action.sbjCharacter, action.tgtPlace, action.apparatusID)
            is AnnounceInfo -> listOf(action.sbjCharacter, action.tgtPlace, action.infoKey)
            else -> listOf(agenda.subjectParams.toSortedMap())
        }
        return listOf(
            agenda.type.name,
            forecastSubtype(prediction),
            agenda.author,
            request?.issuedTo?.sorted(),
            actionDetails
        ).joinToString("|")
    }

    private fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
