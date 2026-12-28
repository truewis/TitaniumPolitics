package com.titaniumPolitics.game.core

import com.badlogic.gdx.Gdx
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object GameSaveStorage {
    class LegacyActiveMeetingException : IllegalStateException("Legacy saves with active meetings are unsupported.")

    fun decodeSavedGame(serialized: String): GameState {
        val root = Json.parseToJsonElement(serialized).jsonObject
        val meetings = root["_ongoingMeetings"]?.jsonObject
        if (meetings?.values?.any {
                it.jsonObject["agendaRulesVersion"]?.jsonPrimitive?.intOrNull != 2
            } == true) throw LegacyActiveMeetingException()
        return Json.decodeFromJsonElement(GameState.serializer(), root)
    }

    fun readInternalOrExternal(path: String): String {
        val file = File(path)
        if (file.isFile) return file.readText()
        return Gdx.files?.internal(path)?.readString() ?: file.readText()
    }

    fun newWorkingDirectory(): String {
        val directory = Gdx.files.local("TitaniumPolitics/data${System.currentTimeMillis()}").file()
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IllegalStateException("Could not create game data directory: ${directory.absolutePath}")
        }
        return directory.absolutePath
    }
}
