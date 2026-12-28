package com.titaniumPolitics.game.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.EventListener
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.VerticalGroup
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Align
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.events.IQuestEventObject
import com.titaniumPolitics.game.ui.widget.TimeAmountUI
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import ktx.scene2d.*
import ktx.scene2d.Scene2DSkin.defaultSkin

internal const val MAX_VISIBLE_TASKS = 5

internal fun <T> taskWindow(tasks: List<T>, removing: Int): List<T> =
    tasks.take((MAX_VISIBLE_TASKS - removing).coerceIn(0, MAX_VISIBLE_TASKS))

class TasksUI(var gameState: GameState) : Table(defaultSkin) {
    private val docList = VerticalGroup()
    private val overflow = scene2d.label("...", "description") { setFontScale(0.2f) }
    private data class TaskEntry(var quest: Quest, val slot: AnimatedTaskSlot, val container: Table)
    private val entries = arrayListOf<TaskEntry>()
    private var latestQuests = emptyList<Quest>()

    init {
        instance = this
        isVisible = false
        val docScr = ScrollPane(docList)
        docList.grow().left()
        add(scene2d.label(ReadOnly.prop("TasksUI-Tasks"), "description") {
            setAlignment(Align.left)
            setFontScale(0.5f)
            color = Color.WHITE
        }).left()
        row()
        add(docScr).grow()

        gameState.updateUI += { it ->
            refreshDocList(it.eventSystem.activeQuests.toList())
        }
        gameState.eventSystem.onQuestResolved += { quest, success ->
            if (!quest.isImprovised) Gdx.app.postRunnable {
                latestQuests = latestQuests.filterNot { it.event === quest.event }
                entries.firstOrNull { it.quest.event === quest.event }?.slot?.remove(success)
                reconcile()
            }
        }
        refreshDocList(gameState.eventSystem.activeQuests.toList())
    }

    fun refreshDocList(quests: List<Quest>) {
        latestQuests = quests.filter { !it.isImprovised }
        reconcile()
    }

    private fun reconcile() {
        var wanted = taskWindow(latestQuests, entries.count { it.slot.removing })
        entries.filter { entry -> !entry.slot.removing && wanted.none { it.event === entry.quest.event } }
            .forEach { it.slot.remove(null) }
        wanted = taskWindow(latestQuests, entries.count { it.slot.removing })

        wanted.forEach { quest ->
            val existing = entries.firstOrNull { it.quest.event === quest.event }
            if (existing == null && entries.size < MAX_VISIBLE_TASKS) {
                addEntry(quest)
            } else if (existing != null && !existing.slot.removing) {
                existing.quest = quest
                populateEntry(existing)
            }
        }

        val hasOverflow = latestQuests.any { quest ->
            entries.none { !it.slot.removing && it.quest.event === quest.event }
        }
        if (hasOverflow && overflow.parent == null) docList.addActor(overflow)
        if (!hasOverflow && overflow.parent != null) overflow.remove()
        isVisible = entries.isNotEmpty()
    }

    private fun addEntry(quest: Quest) {
        val highlight = Image(defaultSkin.getDrawable("white-pixel")).apply {
            color.a = 0f
            touchable = Touchable.disabled
        }
        val container = Table()
        val stack = Stack().apply {
            add(highlight)
            add(container)
        }
        lateinit var entry: TaskEntry
        val slot = AnimatedTaskSlot(stack, highlight) {
            docList.removeActor(entry.slot)
            entries.remove(entry)
            reconcile()
        }
        entry = TaskEntry(quest, slot, container)
        entries.add(entry)
        populateEntry(entry)
        val index = if (overflow.parent == docList) docList.children.size - 1 else docList.children.size
        docList.addActorAt(index, slot)
    }

    private fun populateEntry(entry: TaskEntry) {
        val quest = entry.quest
        entry.container.clear()
        entry.container.add(scene2d.table {
            left()
            add(QuestMarker(quest).apply { touchable = Touchable.disabled }).size(50f)
            label(quest.name, "description") {
                it.left()
                setAlignment(Align.left)
                setFontScale(0.2f)
            }
            quest.dueTime?.let { dueTime -> add(TimeAmountUI(dueTime - gameState.time)) }
            addListener(object : ClickListener() {
                override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                    openQuestDetail(quest)
                }
            })
            quest.display?.let {
                row()
                val additionalTable = table { }
                it(additionalTable)
            }
            quest.getTooltip()?.let { addListener(it) }
        }).growX()
    }

    override fun act(delta: Float) {
        if (BlockingWarningUI.instance.isVisible || QuestDetailUI.instance.isVisible || DialogueUI.instance.isVisible) return
        super.act(delta)
    }

    private fun openQuestDetail(quest: Quest) {
        QuestDetailUI.instance.refresh(gameState.eventSystem.activeQuests.toList(), quest)
        QuestDetailUI.instance.isVisible = true
        quest.onClick?.invoke()
    }

    class QuestMarker(val quest: Quest, val markerSize: Float = 50f) : Table(defaultSkin), KTable {
        companion object {
            /** Tint of the quest icon; leader lines on the map use the same color. */
            val COLOR = Color(0.6f, 0.3f, 0.3f, 0.5f)
        }

        init {
            stack {
                it.size(this@QuestMarker.markerSize, this@QuestMarker.markerSize)
                image("icon_app_133") {
                    setColor(COLOR) // Semi-transparent red
                }
                label((this@QuestMarker.quest.index).toString(), "docTitle") {
                    setColor(Color.WHITE)
                    setAlignment(Align.center)
                    setFontScale(0.5f * this@QuestMarker.markerSize / 50f)
                }
                addListener(object : ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        this@QuestMarker.quest.onClick?.invoke()
                    }
                })
            }
        }

    }


    companion object {
        lateinit var instance: TasksUI
    }


}

/**
 * A quest assigned to the player.
 * This class is solely for UI representation of quests and should not contain any game state variable.
 * This class is serializable, but active quests are recreated on game load from the event system injectParent function.
 * Only finished quests are saved in the event log.
 * @param name The name key of the quest.
 * @param description The description key of the quest.
 */
@Serializable
data class Quest(
    val name: String,
    val description: String,
    val tgtPlace: String? = null,
    val tgtCharacters: List<String> = listOf(),
    val tgtMeeting: String? = null,
    val dueTime: Int? = null,
    val isImprovised: Boolean = false,
    val meetingId: String? = null,
    /** The agenda type this quest is associated with for the PrepareInfoUI priority agenda system. */
    val agendaType: AgendaType? = null,
    @Transient
    val onClick: (() -> Unit)? = null,
    @Transient
    val display: ((Table) -> Unit)? = null,
    /**
     * Optional tooltip to display when hovering over the quest entry.
     * This is evaluated lazily when the tooltip is requested, which happens in the UI thread while the quest itself is created in the game logic thread.
     */
    @Transient
    val getTooltip: () -> EventListener? = { null }
) {
    @Transient
    lateinit var parent: GameState

    @Transient
    lateinit var event: IQuestEventObject

    //Do not check completion here, use eventObject completion instead.
    val index: Int
        get() = parent.eventSystem.activeQuests.indexOf(this) + 1

    val relatedPlace: String?
        get() = tgtPlace ?: tgtMeeting?.let { parent.scheduledMeetings[it]?.place }

    var completionTime: Int? = null

}

typealias ImprovisedQuest = Quest