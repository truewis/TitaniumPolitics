package com.titaniumPolitics.game.core

import java.io.File

object RequestInstrumentation {
    private data class Event(
        val name: String,
        val time: Int,
        val requestName: String,
        val origin: String,
        val action: String,
        val issuedBy: String,
        val issuedTo: String,
        val actor: String,
        val agendaType: String,
        val meeting: String,
        val detail: String
    )

    private val lock = Any()
    private val events = arrayListOf<Event>()
    @Volatile
    private var collecting = false

    fun start() {
        synchronized(lock) {
            events.clear()
            collecting = true
        }
    }

    fun record(
        name: String,
        time: Int,
        request: Request,
        actor: String = "",
        agendaType: String = "",
        meeting: Meeting? = null,
        detail: String = ""
    ) {
        if (!collecting) return
        val event = Event(
            name = name,
            time = time,
            requestName = request.generateName(),
            origin = request.origin,
            action = request.action.javaClass.simpleName,
            issuedBy = request.issuedBy.sorted().joinToString("|"),
            issuedTo = request.issuedTo.sorted().joinToString("|"),
            actor = actor,
            agendaType = agendaType,
            meeting = meeting?.let {
                listOf(it.type.name, it.involvedParty.orEmpty(), it.time.toString()).joinToString("|")
            }.orEmpty(),
            detail = detail
        )
        synchronized(lock) {
            if (collecting) events.add(event)
        }
    }

    fun writeReport(directory: File): File {
        val snapshot = synchronized(lock) {
            collecting = false
            events.toList()
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create request telemetry directory: $directory")
        }
        val report = File(directory, "request_telemetry.csv")
        report.bufferedWriter().use { writer ->
            writer.appendLine("event,time,request,origin,action,issued_by,issued_to,actor,agenda_type,meeting,detail")
            snapshot.forEach { event ->
                writer.appendLine(
                    listOf(
                        event.name,
                        event.time.toString(),
                        event.requestName,
                        event.origin,
                        event.action,
                        event.issuedBy,
                        event.issuedTo,
                        event.actor,
                        event.agendaType,
                        event.meeting,
                        event.detail
                    ).joinToString(",") { csv(it) }
                )
            }
        }

        val totals = snapshot.groupingBy { it.name }.eachCount().toSortedMap()
        println("Request telemetry: ${totals.entries.joinToString { "${it.key}=${it.value}" }}")
        snapshot.filter { it.name in SUMMARY_EVENTS }
            .groupBy { "${it.name}|${it.origin}|${it.action}|${it.agendaType}" }
            .toSortedMap()
            .forEach { (key, rows) -> println("Request telemetry [$key]=${rows.size}") }
        println("Request telemetry CSV: ${report.absolutePath}")
        return report
    }

    private fun csv(value: String): String =
        "\"${value.replace("\"", "\"\"")}\""

    private val SUMMARY_EVENTS = setOf(
        "proposed",
        "agenda_passed",
        "agenda_rejected",
        "agenda_unresolved",
        "registered",
        "completed",
        "expired",
        "completed_removed",
        "execution_attempt",
        "execution_action_submitted",
        "execution_action_rejected",
        "execution_unreachable"
    )
}
