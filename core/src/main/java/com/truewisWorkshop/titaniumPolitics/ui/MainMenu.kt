package com.titaniumPolitics.game.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.assets.AssetManager
import com.badlogic.gdx.assets.loaders.TextureLoader
import com.badlogic.gdx.assets.loaders.resolvers.InternalFileHandleResolver
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import com.badlogic.gdx.scenes.scene2d.actions.AlphaAction
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.viewport.FitViewport
import com.titaniumPolitics.game.EntryClass
import com.titaniumPolitics.game.GameEngineThreadHandler
import com.titaniumPolitics.game.core.GameEngine
import com.titaniumPolitics.game.core.GameSaveStorage
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import ktx.scene2d.label
import ktx.scene2d.scene2d
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class MainMenu(val entry: EntryClass) : Stage(FitViewport(1920F, 1080F)) {
    var background = Image()

    val rootStack = Stack()
    val menu = Table()
    val assetManager = AssetManager()
    val music = Gdx.audio.newMusic(Gdx.files.internal("data/music/mainMenu.mp3"))
    val startbutton = scene2d.label("Start Game", "trnsprtConsole") {
        addAction(
            Actions.forever(
                Actions.sequence(
                    Actions.delay(0.5f),
                    AlphaAction().apply {
                        duration = 0.2f
                        alpha = 0f
                    },
                    AlphaAction().apply {
                        duration = 0.2f
                        alpha = 1f
                    }
                )))
        setFontScale(3f)
        setAlignment(Align.bottomRight, Align.bottomRight)
        addListener(object : ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                startGame()
            }
        })
    }

    init {

        instance = this
        val resolver = InternalFileHandleResolver()
        assetManager.setLoader(
            Texture::class.java, TextureLoader(resolver)
        )

        rootStack.setFillParent(true)
        rootStack.add(background)
        rootStack.add(menu)
        background.setFillParent(true)



        menu.add(startbutton).pad(100f).align(Align.bottomRight).grow()

        addActor(rootStack)
        assetManager.load("data/MainMenu.png", Texture::class.java)
        assetManager.finishLoading()
        background.drawable = TextureRegionDrawable(
            assetManager.get(
                "data/MainMenu.png",
                Texture::class.java
            )!!
        )
        playMusic()
        //Temporary fix
        Gdx.app.postRunnable {
            startGame()
        }
    }

    fun playMusic() {

        music.isLooping = true
        music.play()

    }

    override fun keyTyped(character: Char): Boolean {

        return super.keyTyped(character)
    }

    fun startGame() {
        val gameStarted = System.nanoTime()
        music.stop()
        val savedGamePath = System.getenv("SAVED_GAME")
        val initGamePath = System.getenv("INIT_GAME") ?: "json/init.json"
        val debugDisableProgressionCheck =
            System.getenv("DEBUG_DISABLE_PROGRESSION_CHECK")?.equals("true", ignoreCase = true) == true
        var newGame: GameState
        startbutton.setText("Loading...")
        if (savedGamePath == null) {
            println("Loading init.json...")
            newGame = Json.decodeFromString(
                GameState.serializer(),
                Gdx.files.internal(initGamePath).readString()
            ).also {
                it.workingDirectory = GameSaveStorage.newWorkingDirectory()
                Logger.gState = it
                Logger.init()
                println("Loading complete.")
                it.debugDisableProgressionCheck = debugDisableProgressionCheck
                //ReadOnly.setLocale(Locale.KOREAN)
                val initializationStarted = System.nanoTime()
                it.initialize()
                entry.logStartupPhase("Game initialization", initializationStarted)
                val stageStarted = System.nanoTime()
                entry.stage = CapsuleStage(it, entry::logStartupPhase)
                entry.logStartupPhase("Game stage", stageStarted)
                Gdx.input.inputProcessor = entry.stage
            }
            newGame.onStart.forEach { it() }
        } else {
            //TODO: Check QuickLoad for the same logic.
            println("Loading saved game from $savedGamePath...")
            val savedState = try {
                GameSaveStorage.decodeSavedGame(GameSaveStorage.readInternalOrExternal(savedGamePath))
            } catch (e: GameSaveStorage.LegacyActiveMeetingException) {
                startbutton.clearActions()
                startbutton.color.a = 1f
                startbutton.setFontScale(0.8f)
                startbutton.setText(ReadOnly.prop("BlockingWarningUI-legacyMeeting-desc"))
                playMusic()
                println(e.message)
                return
            }
            newGame = savedState.also {
                it.workingDirectory = GameSaveStorage.newWorkingDirectory()
                Logger.gState = it
                Logger.init()
                it.debugDisableProgressionCheck = debugDisableProgressionCheck
                val initializationStarted = System.nanoTime()
                it.injectDependency()
                entry.logStartupPhase("Save dependency injection", initializationStarted)
                println("Loading complete.")
                val stageStarted = System.nanoTime()
                entry.stage = CapsuleStage(it, entry::logStartupPhase)
                entry.logStartupPhase("Game stage", stageStarted)
                Gdx.input.inputProcessor = entry.stage
            }
        }
        println("Starting game engine.")
        GameEngineThreadHandler.startEngine(newGame)
        entry.logStartupPhase("Start game", gameStarted)
    }


    companion object {
        lateinit var instance: MainMenu
    }


}
