package com.titaniumPolitics.game.core

import com.badlogic.gdx.Gdx
import java.io.File

object GameSaveStorage {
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
