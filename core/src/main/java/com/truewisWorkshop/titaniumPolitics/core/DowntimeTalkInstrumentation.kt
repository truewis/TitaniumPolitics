package com.titaniumPolitics.game.core

import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

object DowntimeTalkInstrumentation {
    private data class Event(
        val event: String,
        val time: Int,
        val meetingType: String,
        val place: String,
        val speaker: String,
        val listener: String,
        val information: String = "",
        val newlyInformed: String = ""
    )

    private val lock = Any()
    private val downtimeMeetings = Collections.newSetFromMap(IdentityHashMap<Meeting, Boolean>())
    private val events = arrayListOf<Event>()
    @Volatile
    private var collecting = false

    fun start() {
        synchronized(lock) {
            downtimeMeetings.clear()
            events.clear()
            collecting = true
        }
    }

    fun recordTalk(
        time: Int,
        meeting: Meeting,
        speaker: String,
        listener: String,
        isDowntimeTalk: Boolean
    ) {
        synchronized(lock) {
            if (!collecting) return
            if (isDowntimeTalk && meeting.type == Meeting.MeetingType.TALK) {
                downtimeMeetings.add(meeting)
            }
            events.add(
                Event(
                    event = if (isDowntimeTalk && meeting.type == Meeting.MeetingType.TALK) {
                        "downtime_talk"
                    } else {
                        "talk_action"
                    },
                    time = time,
                    meetingType = meeting.type.name,
                    place = meeting.place,
                    speaker = speaker,
                    listener = listener
                )
            )
        }
    }

    fun recordSharedInformation(
        time: Int,
        meeting: Meeting,
        speaker: String,
        information: String,
        newlyInformed: Collection<String>
    ) {
        synchronized(lock) {
            if (!collecting || meeting !in downtimeMeetings) return
            events.add(
                Event(
                    event = "downtime_information_shared",
                    time = time,
                    meetingType = meeting.type.name,
                    place = meeting.place,
                    speaker = speaker,
                    listener = meeting.currentCharacters.sorted().joinToString("|"),
                    information = information,
                    newlyInformed = newlyInformed.sorted().joinToString("|")
                )
            )
        }
    }

    fun writeReport(directory: File): File {
        val snapshot = synchronized(lock) {
            collecting = false
            events.toList()
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create downtime talk telemetry directory: $directory")
        }
        val report = File(directory, "downtime_talk_telemetry.csv")
        report.bufferedWriter().use { writer ->
            writer.appendLine("event,time,meeting_type,place,speaker,listener,information,newly_informed")
            snapshot.forEach { event ->
                writer.appendLine(
                    listOf(
                        event.event,
                        event.time.toString(),
                        event.meetingType,
                        event.place,
                        event.speaker,
                        event.listener,
                        event.information,
                        event.newlyInformed
                    ).joinToString(",") { csv(it) }
                )
            }
        }

        val talkActions = snapshot.count { it.event == "talk_action" || it.event == "downtime_talk" }
        val downtimeTalks = snapshot.count { it.event == "downtime_talk" }
        val informationShares = snapshot.filter { it.event == "downtime_information_shared" }
        val distinctInformation = informationShares.map { it.information }.distinct().size
        val newlyInformedCount = informationShares.sumOf {
            it.newlyInformed.split('|').count(String::isNotEmpty)
        }
        println(
            "Downtime talk metrics: TalkActions=$talkActions, downtimeTalks=$downtimeTalks, " +
                "downtimeTalksWithInformation=${informationShares.size}, " +
                "distinctInformationShared=$distinctInformation, " +
                "newlyInformedCharacters=$newlyInformedCount"
        )
        println("Downtime talk telemetry CSV: ${report.absolutePath}")
        return report
    }

    private fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
