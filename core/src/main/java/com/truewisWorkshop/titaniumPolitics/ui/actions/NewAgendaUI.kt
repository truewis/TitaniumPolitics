package com.titaniumPolitics.game.ui.actions


import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.ui.Stack
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.badlogic.gdx.scenes.scene2d.ui.Tooltip
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Array
import com.titaniumPolitics.game.core.*
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.Intercept
import com.titaniumPolitics.game.ui.meeting.AgendaPresentation
import com.titaniumPolitics.game.ui.widget.ActionSelectButton
import com.titaniumPolitics.game.ui.widget.ActionSheetUI
import com.titaniumPolitics.game.ui.widget.AttentionChangePreviewUI
import com.titaniumPolitics.game.ui.widget.CharacterSelectButton
import com.titaniumPolitics.game.ui.widget.PlaceSelectButton
import com.titaniumPolitics.game.ui.widget.TitleLabel
import ktx.scene2d.*
import ktx.scene2d.Scene2DSkin.defaultSkin
import kotlin.collections.get


class NewAgendaUI(val gameState: GameState, actionCallback: (GameAction) -> Unit, val interceptMode: Boolean = false) :
    ActionSheetUI(if (interceptMode) "Intercept" else "NewAgendaTitle", gameState, actionCallback) {
    val sbjChar = gameState.characters[subject]!!
    private val attentionPreview = AttentionChangePreviewUI(Color.BLACK)
    var agenda: MeetingAgenda? = null
        set(value) {
            field = value
            if (value != null) {
                submitButton.refresh(if (interceptMode) {
                    Intercept(subject, tgtPlace, gameState).apply { newAgenda = value }
                } else {
                    NewAgenda(subject, tgtPlace, gameState).apply { agenda = value }
                })
            }
            val meeting = sbjChar.currentMeeting
            attentionPreview.setPreview(if (value != null && meeting != null) {
                MeetingAttention.agendaPreview(meeting.currentAttention, value.type, interceptMode)
            } else null)
        }
    private var availableAgendas = arrayOf<AgendaType>()
    private val existingAgendaTable = scene2d.table {}
    private val nominationTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-nominate"))).growX()
        row()
        add(CharacterSelectButton(
            this@NewAgendaUI.sbjChar.currentMeeting!!.scheduledCharacters.intersect(
                this@NewAgendaUI.gameState.parties[this@NewAgendaUI.sbjChar.currentMeeting!!.involvedParty]?.members ?: emptySet()
            )
        ) { character ->
            this@NewAgendaUI.agenda = MeetingAgenda(AgendaType.NOMINATE, this@NewAgendaUI.subject, hashMapOf("character" to character))
        }).size(180f)
    }
    val agendaDetailStack: Stack
    private val actionSelButton = ActionSelectButton(this::setRequestAction)
    fun setRequestAction(action: GameAction) {
        agenda = MeetingAgenda(AgendaType.REQUEST, subject).apply {
            attachedRequest = Request(action, hashSetOf(action.sbjCharacter), hashSetOf(subject))
        }
    }

    private val promiseSelButton = ActionSelectButton(this::setPromiseAction)
    fun setPromiseAction(action: GameAction) {
        // For a PROMISE: issuedTo = {author} (the promiser commits to performing the action),
        // issuedBy = the audience (meeting participants who witness and benefit from the promise).
        agenda = MeetingAgenda(AgendaType.PROMISE, subject).apply {
            attachedRequest = Request(
                action.copyRef(subject, action.tgtPlace),
                issuedTo = hashSetOf(subject),
                issuedBy = sbjChar.currentMeeting?.currentCharacters?.filter { it != subject }?.toHashSet()
                    ?: hashSetOf()
            )
        }
    }

    private var agendaSelectBox: Table
    private val proofOfWorkTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-proofOfWork"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-proofOfWork-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        selectBox<String> {
            items =
                Array(this@NewAgendaUI.gameState.requests.filter { !it.value.completed && this@NewAgendaUI.subject in it.value.issuedBy }.keys.toTypedArray())
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent?, actor: Actor?) {
                    this@NewAgendaUI.agenda =
                        MeetingAgenda(AgendaType.PROOF_OF_WORK, this@NewAgendaUI.subject).also {
                            it.attachedRequest = this@NewAgendaUI.gameState.requests[selected]
                        }
                }
            })
        }.inCell.size(300f, 70f)
    }
    private val praisableCharacters = gameState.characters.filter {
        it.value.type == Character.Type.DIRECTOR || gameState.parties[sbjChar.currentMeeting?.involvedParty]?.members?.contains(
            it.value.name
        ) == true
    }.map { it.value.name }.toSet()
    private val praiseTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-praise"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-praise-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        add(CharacterSelectButton(this@NewAgendaUI.praisableCharacters) { char ->
            this@NewAgendaUI.agenda =
                MeetingAgenda(AgendaType.PRAISE, this@NewAgendaUI.subject, hashMapOf("character" to char))
        }).size(180f)
    }
    private val denounceTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-denounce"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-denounce-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        add(CharacterSelectButton(this@NewAgendaUI.praisableCharacters) { char ->
            this@NewAgendaUI.agenda =
                MeetingAgenda(AgendaType.DENOUNCE, this@NewAgendaUI.subject, hashMapOf("character" to char))
        }).size(180f)
    }
    private val praisableParty = gameState.parties.filter {
        it.value.type == Party.Type.DIVISION ||
                (it.value.type == Party.Type.WORKPLACE && it.value.workplace.responsibleDivision?.let { it == sbjChar.division?.name } ?: false) ||
                (it.value.type == Party.Type.QUALIFICATION)
    }.keys.toSet()
    private val praisePartyTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-praiseParty"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-praiseParty-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        selectBox<String> {
            items = Array(this@NewAgendaUI.praisableParty.toTypedArray())
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent?, actor: Actor?) {
                    this@NewAgendaUI.agenda =
                        MeetingAgenda(AgendaType.PRAISE_PARTY, this@NewAgendaUI.subject, hashMapOf("party" to selected))
                }
            })
        }.inCell.size(300f, 70f)
    }
    private val denouncePartyTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-denounceParty"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-denounceParty-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        selectBox<String> {
            items = Array(this@NewAgendaUI.praisableParty.toTypedArray())
            addListener(object : ChangeListener() {
                override fun changed(event: ChangeEvent?, actor: Actor?) {
                    this@NewAgendaUI.agenda =
                        MeetingAgenda(
                            AgendaType.DENOUNCE_PARTY,
                            this@NewAgendaUI.subject,
                            hashMapOf("party" to selected)
                        )
                }
            })
        }.inCell.size(300f, 70f)
    }

    private val requestTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-request"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-request-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        table {
            val csButton =
                CharacterSelectButton(this@NewAgendaUI.sbjChar.currentMeeting!!.currentCharacters.filter { it != this@NewAgendaUI.subject }
                    .toSet()//TODO: this only works because we don't have to refresh the character list, because everything happens in the same turn.
                ) { char ->
                    this@NewAgendaUI.actionSelButton.changeSubject(char)
                }
            add(csButton).size(180f)
            add(PlaceSelectButton({
                this@NewAgendaUI.actionSelButton.changeTgtPlace(it)
            })).size(300f, 150f)
        }
        row()
        //Select Action
        add(this@NewAgendaUI.actionSelButton).size(300f, 150f)
    }
    private val promiseTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-promise"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-promise-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        add(PlaceSelectButton({
            this@NewAgendaUI.promiseSelButton.changeTgtPlace(it)
        })).size(300f, 150f)
        row()
        //Select Action to promise to perform.
        add(this@NewAgendaUI.promiseSelButton).size(300f, 150f)
    }
    private val fireTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-fireManager"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-fireManager-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        add(CharacterSelectButton(this@NewAgendaUI.sbjChar.currentMeeting!!.involvedParty?.let { partyName ->
            (this@NewAgendaUI.gameState.parties[partyName]!!.members - this@NewAgendaUI.sbjChar.name).toSet()
        }) { char ->
            this@NewAgendaUI.agenda =
                MeetingAgenda(AgendaType.FIRE_MANAGER, this@NewAgendaUI.subject, hashMapOf("character" to char))
        }).size(180f)
    }
    private val budgetProposalTable = scene2d.table {
        label(ReadOnly.prop("NewAgendaUI-budgetProposal"), "docTitle") {
            color = Color.BLACK
        }
        row()
        label(ReadOnly.prop("NewAgendaUI-budgetProposal-desc"), "docTitle") {
            color = Color.BLACK; setFontScale(0.3f); wrap = true; it.fill()
        }
        row()
        add(CharacterSelectButton(this@NewAgendaUI.sbjChar.currentMeeting!!.involvedParty?.let { partyName ->
            (this@NewAgendaUI.gameState.parties[partyName]!!.members - this@NewAgendaUI.sbjChar.name).toSet()
        }) { char ->
            this@NewAgendaUI.agenda =
                MeetingAgenda(AgendaType.FIRE_MANAGER, this@NewAgendaUI.subject, hashMapOf("character" to char))
        }).size(180f)
    }
    private val policyCategoryTabs = scene2d.buttonGroup(1, 1)
    private val policyOptionsTable = Table()
    private val policyOptionsPane = ScrollPane(policyOptionsTable)
    private val policyChangeTable = scene2d.table {
        add(TitleLabel(ReadOnly.prop("NewAgendaUI-policyChange"))).growX()
        row()
        label(ReadOnly.prop("NewAgendaUI-policyChange-desc"), "docTitle") {
            color = Color.BLACK
            setFontScale(0.3f)
            wrap = true
            it.fill()
        }
        row()
        val categoryTabPane = ScrollPane(this@NewAgendaUI.policyCategoryTabs).apply {
            setScrollingDisabled(false, true)
        }
        add(categoryTabPane).fillX().height(80f)
        row()
        add(this@NewAgendaUI.policyOptionsPane).grow()
    }

    private val meetingParty: Party?
        get() = sbjChar.currentMeeting?.involvedParty?.let { gameState.parties[it] }

    val st = scene2d.stack {
        table {
            if (this@NewAgendaUI.interceptMode) {
                add(ScrollPane(this@NewAgendaUI.existingAgendaTable).apply {
                    setScrollingDisabled(true, false)
                }).width(500f).height(140f)
                row()
                label(ReadOnly.prop("intercept-newAgenda"), "docTitle") {
                    setFontScale(0.3f)
                    color = Color.BLACK
                }
                row()
            }
            this@NewAgendaUI.agendaSelectBox = buttonGroup(1, 1).also {
                it.inCell.size(500f, 100f)
            }

            row()
            //Fill in agenda details.
            this@NewAgendaUI.agendaDetailStack = stack {
                it.grow()
                add(this@NewAgendaUI.proofOfWorkTable)
                add(this@NewAgendaUI.praiseTable)
                add(this@NewAgendaUI.denounceTable)
                add(this@NewAgendaUI.praisePartyTable)
                add(this@NewAgendaUI.denouncePartyTable)
                add(this@NewAgendaUI.requestTable)
                add(this@NewAgendaUI.promiseTable)
                add(this@NewAgendaUI.fireTable)
                add(this@NewAgendaUI.budgetProposalTable)
                add(this@NewAgendaUI.policyChangeTable)
                add(this@NewAgendaUI.nominationTable)
                //TODO: also make changes to NewAgenda.kt.
            }
            row()
            add(this@NewAgendaUI.attentionPreview).center().padBottom(4f)
            row()
            add(this@NewAgendaUI.submitButton).size(200f, 75f).fill()
//            button {
//                it.fill().size(300f, 100f)
//                label("Cancel") {
//                    setFontScale(3f)
//                    setAlignment(Align.center)
//
//                }
//                addListener(object : ClickListener()
//                {
//                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float)
//                    {
//                        this@NewAgendaUI.isVisible = false
//                    }
//                })
//            }
        }
    }

    init {

        content.add(st).grow()
        hideAllAgendaDetailsTable()


    }

    fun hideAllAgendaDetailsTable() {
        proofOfWorkTable.isVisible = false
        praiseTable.isVisible = false
        denounceTable.isVisible = false
        praisePartyTable.isVisible = false
        denouncePartyTable.isVisible = false
        requestTable.isVisible = false
        promiseTable.isVisible = false
        fireTable.isVisible = false
        budgetProposalTable.isVisible = false
        policyChangeTable.isVisible = false
        nominationTable.isVisible = false
        agenda = null
        submitButton.clearAction()
    }


    fun refresh(gameState: GameState) {
        hideAllAgendaDetailsTable()
        agendaSelectBox.clear()
        existingAgendaTable.clear()
        if (interceptMode) {
            val meeting = sbjChar.currentMeeting!!
            existingAgendaTable.label(ReadOnly.prop("intercept-existingAgenda"), "docTitle") {
                setFontScale(0.3f)
                color = Color.BLACK
            }
            existingAgendaTable.row()
            meeting.agendas.forEachIndexed { index, existing ->
                if (existing !== meeting.currentAgenda) {
                    existingAgendaTable.button("default") {
                        label(
                            listOfNotNull(AgendaPresentation.title(existing), AgendaPresentation.subject(existing),
                                ReadOnly.charProp(existing.author)).joinToString(" - "),
                            "docTitle"
                        ) {
                            setFontScale(0.2f)
                            wrap = true
                            it.width(450f)
                        }
                        addListener(object : ClickListener() {
                            override fun clicked(event: InputEvent?, x: Float, y: Float) {
                                this@NewAgendaUI.hideAllAgendaDetailsTable()
                                this@NewAgendaUI.submitButton.refresh(
                                    Intercept(this@NewAgendaUI.subject, this@NewAgendaUI.tgtPlace, gameState).apply { agendaIndex = index }
                                )
                                this@NewAgendaUI.attentionPreview.setPreview(
                                    MeetingAttention.agendaPreview(meeting.currentAttention, null, intercept = true)
                                )
                            }
                        })
                    }.inCell.growX().height(60f)
                    existingAgendaTable.row()
                }
            }
        }
        refreshAvailableAgendaList(gameState)
        refreshPolicyCategories()
        // Maps requestable action names to the progression required to unlock them.
        // "Repair" is intentionally ungated: it is a basic engineering duty always available to request.
        val requestProgressionGates = mapOf(
            "UnofficialResourceTransfer" to "UnofficialResourceTransfer",
            "OfficialResourceTransfer" to "OfficialResourceTransfer",
            "Salary" to "Management",
            "SetWorkers" to "Management",
            "SetWorkHours" to "Management",
            "ConstructionProject" to "ConstructionProject",
            "InvestigateAccidentScene" to "InvestigateAccident",
            "ClearAccidentScene" to "InvestigateAccident",
        )
        val unlockedRequestActions = listOf(
            "Examine",
            "UnofficialResourceTransfer",
            "OfficialResourceTransfer",
            "Repair",
            "ConstructionProject",
            "Salary",
            "SetWorkers",
            "SetWorkHours",
            "InvestigateAccidentScene",
            "ClearAccidentScene"
        ).filter { action ->
            if (action == "Examine") {
                gameState.progression.any { it in ProgressionKeys.EXAMINE_ANY }
            } else {
                val required = requestProgressionGates[action]
                required == null || gameState.progression.contains(required)
            }
        }
        actionSelButton.refreshList(unlockedRequestActions)
        promiseSelButton.also {
            it.changeSubject(subject)
            it.refreshList(unlockedRequestActions)
        }
        availableAgendas.forEach { tobj ->
            val t = scene2d.button("check") {
                //TODO:Agenda Tooltip addListener(ActionTooltipUI(tobj))
                container {
                    it.size(80f)
                    it.fill(0.66f, 0.66f)
                    it.align(Align.center)
                    image("Help") {


                        when (tobj) {
                            //TODO: also make changes to NewAgendaUI.kt.
                            AgendaType.PROOF_OF_WORK -> {
                                this.setDrawable(defaultSkin, "icon_app_147")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.proofOfWorkTable.isVisible = true
                                        this@NewAgendaUI.agenda = MeetingAgenda(
                                            AgendaType.PROOF_OF_WORK, this@NewAgendaUI.sbjChar.name
                                        )
                                    }
                                })
                            }

                            AgendaType.NOMINATE -> {
                                this.setDrawable(defaultSkin, "icon_app_8")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.nominationTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.REQUEST -> {
                                this.setDrawable(defaultSkin, "icon_gesture_58")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.requestTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.PRAISE -> {
                                this.setDrawable(defaultSkin, "icon_gesture_1")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.praiseTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.DENOUNCE -> {
                                this.setDrawable(defaultSkin, "icon_gesture_2")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.denounceTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.PRAISE_PARTY -> {
                                this.setDrawable(defaultSkin, "icon_gesture_1")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.praisePartyTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.DENOUNCE_PARTY -> {
                                this.setDrawable(defaultSkin, "icon_gesture_2")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.denouncePartyTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.BUDGET_PROPOSAL -> {
                                this.setDrawable(defaultSkin, "icon_app_104")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                    }
                                })
                            }

                            AgendaType.APPOINT_MEETING -> {
                                this.setDrawable(defaultSkin, "icon_app_18")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                    }
                                })
                            }

                            AgendaType.POLICY_CHANGE -> {
                                this.setDrawable(defaultSkin, "icon_app_18")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.policyChangeTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.FIRE_MANAGER -> {
                                this.setDrawable(defaultSkin, "icon_app_7")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.fireTable.isVisible = true
                                    }
                                })
                            }

                            AgendaType.PROMISE -> {
                                this.setDrawable(defaultSkin, "icon_gesture_58")
                                this@button.addListener(object : ClickListener() {
                                    override fun clicked(
                                        event: InputEvent?,
                                        x: Float,
                                        y: Float
                                    ) {
                                        this@NewAgendaUI.hideAllAgendaDetailsTable()
                                        this@NewAgendaUI.promiseTable.isVisible = true
                                    }
                                })
                            }

                            else -> {
                                this.setDrawable(defaultSkin, "Help")

                            }
                        }

                    }
                }
            }
            agendaSelectBox.add(t).size(100f).fill()
        }
    }

    fun refreshAvailableAgendaList(gameState: GameState) {
        // Start with PRAISE, then unlock others based on player progression.
        availableAgendas = arrayOf(AgendaType.PRAISE)
        val hasProgression = { key: String -> gameState.progression.contains(key) }
        if (gameState.progression.contains("Management")) {
            availableAgendas += AgendaType.REQUEST
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_PROOF_OF_WORK)) {
            availableAgendas += AgendaType.PROOF_OF_WORK
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_DENOUNCE)) {
            availableAgendas += AgendaType.DENOUNCE
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_PRAISE_PARTY)) {
            availableAgendas += AgendaType.PRAISE_PARTY
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_DENOUNCE_PARTY)) {
            availableAgendas += AgendaType.DENOUNCE_PARTY
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_PROMISE)) {
            availableAgendas += AgendaType.PROMISE
        }
        if (hasProgression(ProgressionKeys.NEW_AGENDA_APPOINT_MEETING)) {
            availableAgendas += AgendaType.APPOINT_MEETING
        }
        if (this@NewAgendaUI.sbjChar.currentMeeting == null)
            throw Exception("Player is not in a meeting.")
        val mt = this@NewAgendaUI.sbjChar.currentMeeting!!

        val party = gameState.parties[mt.involvedParty]
        if (mt.type == Meeting.MeetingType.DIVISION_LEADER_ELECTION &&
            hasProgression(ProgressionKeys.NEW_AGENDA_NOMINATE)
        )
            availableAgendas += AgendaType.NOMINATE
        if (mt.involvedParty in listOf("cabinet", "division") && !party!!.isBudgetProposed && gameState.progression.contains("Management"))
            availableAgendas += AgendaType.BUDGET_PROPOSAL
        if (mt.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE &&
            party?.let { it.type in setOf(Party.Type.DIVISION, Party.Type.WORKPLACE) && it.leader == subject } == true &&
            hasProgression(ProgressionKeys.NEW_AGENDA_POLICY_CHANGE)
        ) {
            availableAgendas += AgendaType.POLICY_CHANGE
        }
        //If the player is a division leader, they can fire managers.
        if (mt.type == Meeting.MeetingType.DIVISION_DAILY_CONFERENCE && gameState.parties[mt.involvedParty]!!.leader == subject && gameState.progression.contains("Management"))
            availableAgendas += AgendaType.FIRE_MANAGER
        //TODO: Also update NewAgenda.kt
    }

    private fun refreshPolicyCategories() {
        policyCategoryTabs.clear()
        policyOptionsTable.clear()
        val party = meetingParty ?: return
        val categories = PolicyCatalog.categoriesFor(party.type)
        val firstCategory = categories.keys.firstOrNull() ?: return
        categories.forEach { (category, _) ->
            policyCategoryTabs.button("check") {
                isChecked = category == firstCategory
                label(ReadOnly.prop("policy-category-$category"), "docTitle") {
                    color = Color.WHITE
                    setFontScale(0.3f)
                    setAlignment(Align.center)
                }
                addListener(object : ClickListener() {
                    override fun clicked(event: InputEvent?, x: Float, y: Float) {
                        this@NewAgendaUI.refreshPolicyOptions(category)
                    }
                })
            }.inCell.size(160f, 60f)
        }
        refreshPolicyOptions(firstCategory)
    }

    private fun refreshPolicyOptions(category: String) {
        policyOptionsTable.clear()
        val party = meetingParty ?: return
        val policies = PolicyCatalog.categoriesFor(party.type)[category] ?: return
        policyOptionsPane.setScrollingDisabled(true, false)
        policyOptionsTable.add(buttonGroup(0, 1) {
            policies.forEach { policy ->
                button("check") {
                    it.fillX().height(80f).pad(2f)
                    isChecked = policy in party.policies
                    isDisabled = isChecked
                    label(ReadOnly.prop("policy-$policy"), "docTitle") {
                        it.growX().padLeft(10f)
                        color = Color.WHITE
                        setFontScale(0.3f)
                        setAlignment(Align.left)
                    }

                    val (positiveList, negativeList) =
                        PolicyCatalog.affectedCharacters(party, policy)
                    val tooltipTable = scene2d.table {
                        background = Scene2DSkin.defaultSkin.getDrawable("BlackPx")
                        pad(10f)
                        label(ReadOnly.prop("policy-$policy-description"), "docTitle") {
                            it.width(280f).growX()
                            color = Color.WHITE
                            setFontScale(0.25f)
                            wrap = true
                            setAlignment(Align.topLeft)
                        }
                        if (positiveList.isNotEmpty()) {
                            row()
                            label(
                                ReadOnly.prop("policy-tooltip-positive") + ": " +
                                        positiveList.joinToString(", ") { name -> ReadOnly.charProp(name) },
                                "docTitle"
                            ) {
                                it.width(280f).growX()
                                color = Color.GREEN
                                setFontScale(0.25f)
                                wrap = true
                            }
                        }
                        if (negativeList.isNotEmpty()) {
                            row()
                            label(
                                ReadOnly.prop("policy-tooltip-negative") + ": " +
                                        negativeList.joinToString(", ") { name -> ReadOnly.charProp(name) },
                                "docTitle"
                            ) {
                                it.width(280f).growX()
                                color = Color.RED
                                setFontScale(0.25f)
                                wrap = true
                            }
                        }
                    }
                    addListener(Tooltip(tooltipTable))
                    addListener(object : ClickListener() {
                        override fun clicked(event: InputEvent?, x: Float, y: Float) {
                            this@NewAgendaUI.agenda = MeetingAgenda(
                                AgendaType.POLICY_CHANGE,
                                this@NewAgendaUI.subject,
                                hashMapOf("policy" to policy)
                            )
                        }
                    })
                }
                row()
            }
        }).fillX()
    }

}