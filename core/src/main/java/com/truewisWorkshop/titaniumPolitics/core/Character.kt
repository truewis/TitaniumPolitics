package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.ReadOnly.const
import com.titaniumPolitics.game.core.gameActions.Arrest
import com.titaniumPolitics.game.core.gameActions.BlockAccess
import com.titaniumPolitics.game.core.gameActions.ClearAccidentScene
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.InvestigateAccidentScene
import com.titaniumPolitics.game.core.gameActions.NewAgenda
import com.titaniumPolitics.game.core.gameActions.OfficialResourceTransfer
import com.titaniumPolitics.game.core.gameActions.Repair
import com.titaniumPolitics.game.core.gameActions.ShareInformation
import com.titaniumPolitics.game.core.gameActions.Suicide
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import com.titaniumPolitics.game.debugTools.Logger
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs

@Serializable
class Character : GameStateElement() {
    @Serializable
    enum class Type {
        DIRECTOR, EMPLOYEE, ANON
    }

    /**
     * The will of the character to do something.
     * It is calculated based on the mutuality with the character.
     * Do not set it here,  as it has to be set with reasonKey with setMutuality() function.
     */
    val will: Double
        get() = parent.getMutuality(name)
    private var _name: String? = null
    override val name: String
        get() = _name ?: parent.characters.filter { it.value == this }.keys.first().also { _name = it }
    var alive = true
        private set
    val isUnconscious: Boolean
        get() = health <= 0 && alive
    var trait = hashSetOf<String>()
    var type = Type.DIRECTOR

    val resources: Resources
        get() =
            parent.places["home_$name"]!!.resources

    /**Information that can be presented in meetings. Note that preparing the information prevents it from expiring.*/
    var preparedInfoKeys =
        arrayListOf<String>()

    var stats = Stat() //Stats of the character. Used to calculate the effectiveness of actions.
    var age = 30
    var health = .0
        set(value) {
            field = if (value < const("HealthMax")) value else const("HealthMax")//Max health is 100.
            if (field <= 0.0 && alive) {
                Logger.write("$name has fallen unconscious.", Logger.LogLevel.INFO)
                turnUnconscious()
            }
        }

    fun turnUnconscious() {
        //get removed from all meetings.
        parent.ongoingMeetings.values.forEach { meeting ->
            if (meeting.currentCharacters.contains(name)) {
                meeting.currentCharacters -= name
                Logger.write(
                    "$name has been removed from meeting ${meeting} due to unconsciousness.",
                    Logger.LogLevel.INFO
                )
            }
        }

    }

    var hunger = .0
        set(value) {
            field = when {
                value < .0 -> .0
                value > const("HungerMax") -> const("HungerMax")
                else -> value
            }//Max hunger is 100.
        }
    var thirst = .0
        set(value) {
            field = when {
                value < .0 -> .0
                value > const("ThirstMax") -> const("ThirstMax")
                else -> value
            }//Max thirst is 100.
        }

    /**Characters that this character is responsible for. If they die, this character will be sad. They consume water and ration every day. Always bigger or equal to 1*/
    var reliant =
        1
    val scheduledMeetings: HashMap<String, Meeting>
        get() = parent.scheduledMeetings.filter { it.value.scheduledCharacters.contains(name) } as HashMap<String, Meeting>
    var livingBy = ""
    var frozen = 0

    val place
        get() = parent.places.values.first { it.characters.contains(name) }

    fun forceMoveToPlace(placeName: String) {
        Logger.write("$name is force moved from ${place.name} to $placeName.", Logger.LogLevel.WARNING)
        val oldPlace = place
        oldPlace.characters -= name
        parent.places[placeName]!!.characters += name
    }

    val currentMeeting
        get() = parent.ongoingMeetings.values.firstOrNull { it.currentCharacters.contains(name) }
    val division
        get() = parent.parties.values.find { it.members.contains(name) && it.type == Party.Type.DIVISION }
    var assistants =
        hashSetOf<String>()//TODO: Think about utilizing assistants. How do we pay them? How is it different from requests between free individuals?

    //They improve resource transfer speed and prepare information speed.
    //You can hire specialists to write you various reports, which appears as separate UIs as well.
    var mercenaries = hashSetOf<String>()

    /*
    History of actions made by this character. Used for dialogue generation.
    Format: "[actionName];[time] at [place]
     */
    val history = arrayListOf<String>()
    val onSpeech = arrayListOf<(String, Double) -> Unit>()

    /**Requests that this character thinks are finished. The recipient of the request may not be aware of this yet. This is handled in Request.refresh().*/
    val executedRequests =
        HashSet<String>()

    fun hireCost(): Double {
        return 10000.0 / parent.idlePop
    }

    /**Item value is normalized to mutuality.*/
    fun itemValue(resources: Resources): Double {
        var sum = .0
        resources.forEach { (key, value) -> sum += itemValue(key) * value }
        return sum

    }

    fun randomizeTraitAndStats() {
        //Randomly assign a trait to the character.
        val traits = listOf(
            "gourmand",
            "psychopath",
            "charismatic",
            "shy",
            "introvert",
            "extrovert",
            "lazy",
            "hardworking",
            "atheist",
            "artificialist",
            "spiritualist"
        )
        trait.add(traits.random())
        //Everyone is either a thief or a bargainer.
        if ((0..1).random() == 0)
            trait.add("thief")
        else
            trait.add("bargainer")
        //Randomly assign stats to the character.
        stats = Stat(
            logos = (6..15).random(),
            ethos = (6..15).random(),
            pathos = (6..15).random(),
            riskTaking = (6..15).random(),
        )
        age = (20..60).random()
        if (type == Type.EMPLOYEE) {
            reliant = (1..5).random() //Employees have 1 to 5 reliant.
        }
        if (reliant == 0 && type != Type.ANON) {
            //If the character has no reliant, they are more willing to take risks.
            stats.riskTaking += 5
        }
        if ("introvert" in trait) {
            stats.logos = min(stats.logos + 1, 20)
            stats.ethos = max(stats.ethos - 1, 1)
            stats.pathos = max(stats.pathos - 1, 1)
        }
        if ("extrovert" in trait) {
            stats.logos = max(stats.logos - 1, 1)
            stats.ethos = min(stats.ethos + 1, 20)
            stats.pathos = min(stats.pathos + 1, 20)
        }
        if ("miner" in trait) {
            stats.riskTaking = min(stats.riskTaking + 3, 20)
        }
        if ("administrator" in trait) {
            stats.riskTaking = max(stats.riskTaking - 3, 1)
        }
    }

    fun kill() {
        if (!alive)
            Logger.write("${name} is already dead.", Logger.LogLevel.ERROR)
        if (type == Type.ANON)
            Logger.write(
                "${name} is an anon, killing them is not allowed.",
                Logger.LogLevel.ERROR
            )
        Logger.write("${name} died.", Logger.LogLevel.INFO)
        place.resources.plusAssign(Resources("corpse" to 100.0 * reliant)) //Add corpses to the place.
        place.characters -= name //Remove from the place.
        parent.parties.values.forEach {
            it.removeMember(name)
        } //Remove from all parties.
        alive = false
    }

    fun killReliant(num: Int) {
        if (num == 0) return
        if (num >= reliant) throw Exception()
        reliant -= num
        parent.popChanged.forEach { it() }
        hunger = 0.0//This character ate the reliant.
        thirst = 0.0
        resources["corpse"] += num * 100.0 //1 corpse is 100 kg.
        Logger.write(
            "Killed $num reliant of $name at ${place.name}. Now has ${reliant} reliant.",
            Logger.LogLevel.INFO
        )
        if (type != Type.ANON) {
            //The character is sad.
            parent.setMutuality(
                name,
                name,
                -100.0,
                "killReliant"
            )
            //Risk taking decreases if reliant is still greater than 0.
            if (reliant > 0)
                stats.riskTaking = max(stats.riskTaking - 2, 0)
            else
            //Risk taking increases if no reliant is left.
                stats.riskTaking = min(stats.riskTaking + 5, 20)
            //If the character is atheist, they may become religious.
            if ("atheist" in trait) {
                trait.remove("atheist")
                if ((0..1).random() == 0)
                    trait.add("spiritualist")
                else
                    trait.add("artificialist")
            }
        }
        Information.createRumor(parent).apply {
            type = InformationType.CASUALTY
            tgtPlace = place.name
            auxParty = place.responsibleDivision
            amount = num
        }.also {
            it.knownTo += name
        }

    }

    fun itemValueModifier(item: String): Double {
        when (item) {
            "ration" -> return max(
                (reliant) / (resources["ration"] + 1.0),
                1.0
            )//1 kg of ration is enough for 1 people for a day.
            "water" -> return max(
                (reliant) / (resources["water"] + 1.0),
                1.0
            )//1 kg of water is enough for 1 people for a day.
        }
        return 1.0 //TODO: Implement item value modifier based on the character's trait.
    }

    /**Item value is normalized to mutuality.*/
    //TODO: value may be affected by power dynamics.
    fun itemValue(item: String): Double {
        val ret = parent.getMarketPrice(item)
        return ret * itemValueModifier(item)

    }

    /** Value an information item as a barter asset, normalized to mutuality units. */
    fun infoValue(info: Information): Double {
        val freshness = (info.life / const("InfoLifetime")).coerceIn(0.0, 1.0)
        if (freshness <= 0.0) return 0.0

        var value = when (info.type) {
            InformationType.RESOURCES -> itemValue(info.resources)
                .coerceAtMost(const("mutualityMax").toDouble())
            InformationType.APPARATUS -> {
                val durability = info.variables["durability"] ?: return 0.0
                val urgency = ((const("DurabilityMax") - durability) / const("DurabilityMax")).coerceIn(0.0, 1.0)
                8.0 * urgency
            }
            InformationType.HUMAN_RESOURCES -> info.amount / max(reliant.toDouble(), 1.0) * 10.0
            InformationType.CASUALTY, InformationType.ACCIDENT, InformationType.SOUND ->
                (info.amount.coerceAtLeast(1).toDouble()).coerceAtMost(20.0)
            InformationType.MUTUALITY -> abs(
                (2.0 * info.amount - const("mutualityMax") - const("mutualityMin")) /
                    (const("mutualityMax") - const("mutualityMin"))
            ) * 12.0
            InformationType.PARTY_MUTUALITY -> 10.0
            InformationType.TRAIT -> 6.0
            InformationType.ACTION -> {
                val action = info.action
                if (action != null) {
                    val actionValue = abs(actionValue(action))
                    val illegalPenalty = when (action) {
                        is Arrest, is BlockAccess, is Suicide -> 15.0
                        is UnofficialResourceTransfer -> if (!action.fromHome) 12.0 else 3.0
                        else -> 0.0
                    }
                    max(actionValue, illegalPenalty)
                } else 4.0
            }
        }
        value *= freshness
        if (info.author != null && info.author != name) {
            val trust = parent.getMutNorm(name, info.author!!)
            value *= (0.5 + (trust.coerceIn(-1.0, 1.0) + 1.0) * 0.25)
        }
        return value.coerceIn(0.0, const("mutualityMax").toDouble())
    }

    fun actionValue(action: GameAction): Double {
        //TODO: the value of the action should be calculated based on the expected outcome.

        when (action) {
            is UnofficialResourceTransfer -> {
                //Action value of unofficial resource transfer from me is equal to the value of the resources transferred.
                if (action.sbjCharacter == name && action.fromHome) {
                    val ret = -itemValue(action.resources)
                    onSpeech.forEach {
                        it("ActionValue-UnofficialResourceTransfer", ret)
                    }
                    return ret
                }
                if (action.toWhere == "home_$name") {
                    val ret = itemValue(action.resources)
                    onSpeech.forEach {
                        it("ActionValue-UnofficialResourceTransfer", ret)
                    }
                    return ret
                }
            }

            is ShareInformation -> {
                val information = parent.informations[action.infoKey]
                if (action.sbjCharacter == name && information != null) {
                    val ret = -infoValue(information)
                    onSpeech.forEach { it("ActionValue-ShareInformation", ret) }
                    return ret
                }
                if (action.recipient == name && information != null) {
                    val ret = infoValue(information)
                    onSpeech.forEach { it("ActionValue-ShareInformation", ret) }
                    return ret
                }
            }

            is OfficialResourceTransfer -> {
                //Action value of official resource transfer depends on the division integrity.
                //for not, set it to 0.
                return .0
            }

            is Repair -> {
                //Fixing the apparatus where I am the manager is more valuable.
                //This scales with division integrity.
                val div =
                    parent.parties.filter { name in it.value.members && it.value.type == Party.Type.DIVISION }.keys.firstOrNull()
                        ?: return 0.0
                val factor = if (place.manager == name) 2.0 else 1.0
                val urgency =
                    1.0 - parent.places[action.tgtPlace]!!.apparatuses.sumOf { it.durability } / parent.places[action.tgtPlace]!!.apparatuses.size / 100.0
                if (parent.places[action.tgtPlace]!!.responsibleDivision == div) {
                    val ret = urgency * parent.getPartyMutuality(div) * factor
                    onSpeech.forEach {
                        it("ActionValue-Repair", ret)
                    }
                    return ret
                }
                //Otherwise, the action value is 0.
                return 0.0
            }

            is ClearAccidentScene -> {
                //Clearing the accident scene is more valuable if I am the manager of the place.
                if (parent.places[action.tgtPlace]!!.responsibleDivision == division?.name) {
                    val factor = if (place.manager == name) 2.0 else 1.0
                    val ret = factor * parent.getPartyMutuality(division!!.name)
                    onSpeech.forEach {
                        it("ActionValue-ClearAccidentScene", ret)
                    }
                    return ret
                }
                return 0.0
            }

            is InvestigateAccidentScene -> {
                //I hate someone investigating the accident scene where I am the manager.
                if (parent.places[action.tgtPlace]!!.responsibleDivision == division?.name) {
                    if (place.manager == name && action.sbjCharacter != name) {
                        val ret = (const("mutualityMax") - parent.getPartyMutuality(division!!.name)) * 0.5
                        onSpeech.forEach {
                            it("ActionValue-InvestigateAccidentScene", ret)
                        }
                        return ret
                    }
                }
                return 0.0
            }

            is NewAgenda -> {
                when (action.agenda.type) {
                    AgendaType.PROOF_OF_WORK -> return 0.0 //TODO()
                    AgendaType.NOMINATE -> {
                        //If it is someone else nominating me, like. If it is nominating someone else, dislike. Neutral if it is not my division.
                        if (action.agenda.subjectParams["character"] == name)
                            return 20.0
                        else if (action.agenda.subjectParams["party"] == division?.name)
                            return -10.0
                        return 0.0
                    }


                    AgendaType.REQUEST -> return 0.0 // Prevent nested request!
                    AgendaType.PRAISE -> {
                        //Based on the mutuality.
                        val ret = parent.getMutNorm(name, action.agenda.subjectParams["character"]!!) * 5.0
                        onSpeech.forEach {
                            it("ActionValue-Praise", ret)
                        }
                        return ret
                    }

                    AgendaType.DENOUNCE -> {
                        //Based on the mutuality.
                        val ret = parent.getMutNorm(name, action.agenda.subjectParams["character"]!!) * -7.0
                        onSpeech.forEach {
                            it("ActionValue-Denounce", ret)
                        }
                        return ret
                    }

                    AgendaType.PRAISE_PARTY -> {
                        //Based on the party's mutuality.
                        return parent.getMutNorm(
                            name, parent.parties[action.agenda.subjectParams["party"]!!
                            ]!!.leader
                        ) * 3.0
                    }

                    AgendaType.DENOUNCE_PARTY -> {
                        //Based on the party's friendliness.
                        return parent.getMutNorm(
                            name, parent.parties[action.agenda.subjectParams["party"]!!
                            ]!!.leader
                        ) * -5.0
                    }

                    AgendaType.BUDGET_PROPOSAL -> return 0.0 // TODO()
                    AgendaType.POLICY_CHANGE -> return 0.0
                    AgendaType.APPOINT_MEETING -> return 0.0// TODO()
                    AgendaType.FIRE_MANAGER -> {
                        //If firing me, heavy dislike.
                        if (action.agenda.subjectParams["character"] == name)
                            return -30.0
                        //Otherwise, if firing my friend, dislike.
                        else return parent.getMutNorm(name, action.agenda.subjectParams["character"]!!) * -20.0
                    }
                    AgendaType.PROMISE -> return 0.0 // Promises made by others have neutral action value
                }
            }

            else -> {

            }
        }


        //TODO: Action to remove rivals is more valuable.

        return .0
    }

    /**The character's preference of this information spreading. -100 is hate, 0 is neutral, 100 is like.*/
    //TODO: preference depend on the trait of the character. When other characters use this function, the trait must be not reflected since they don't know the trait.
    fun infoPreference(info: Information): Double {
        var ret = .0
        //Is the information about the character itself?
        if (info.tgtCharacter == name) {
            //The character don't like information about its wrongdoings.
            //Stole resource
            if (info.type == InformationType.ACTION && info.action is UnofficialResourceTransfer && !(info.action as UnofficialResourceTransfer).fromHome /*If not from any homes, it is probably stolen. We don't care about the destination.*/)
                ret = -1e-1 * stats.pScale
            //Stayed in home during work hours?
            //Did their job well
            if (info.type == InformationType.ACTION && info.action is OfficialResourceTransfer)
                ret = 5e-2
            if (info.type == InformationType.ACTION && info.action is InvestigateAccidentScene)
                ret = 1e-1
            if (info.type == InformationType.ACTION && info.action is ClearAccidentScene)
                ret = 1e-1

            //Depends on their party
            parent.parties.filter { it.value.members.contains(name) }.forEach { party ->
                when (party.key) {
                    "infrastructure" -> {
                        if (info.type == InformationType.ACTION && info.action is Repair)
                            ret = 1e-1
                    }

                    "safety" -> {
                        if (info.type == InformationType.ACTION && info.action is BlockAccess)
                            ret = 1e-1
                        if (info.type == InformationType.ACTION && info.action is Arrest)
                            ret = 1e-1
                    }
                }
            }

        } else {
            when (info.type) {
                //If the information is about casualties in a place I manage or my division manages, I don't like it.
                //Otherwise, I like it.
                InformationType.CASUALTY, InformationType.ACCIDENT, InformationType.SOUND -> {
                    val plObj = parent.places[info.tgtPlace]!!
                    if (plObj.workplaceParty?.leader == name || parent.parties[plObj.responsibleDivision]?.leader == name) {
                        ret = -1e-1 * stats.lScale
                    } else
                        ret = 3e-2 * stats.lScale
                }

                InformationType.ACTION -> {
                    //I don't like unresolved requests that are given to me.
                    if ((info.action is NewAgenda) && (info.action as NewAgenda).agenda.type == AgendaType.REQUEST
                        && (info.action as NewAgenda).agenda.attachedRequest!!.issuedTo.contains(name) && !(info.action as NewAgenda).agenda.attachedRequest!!.completed
                    ) {
                        ret = -1e-1 * (1 - (info.action as NewAgenda).agenda.attachedRequest!!.issuedBy.sumOf {
                            parent.getMutNorm(
                                name,
                                it
                            )
                        } / (info.action as NewAgenda).agenda.attachedRequest!!.issuedBy.size) * stats.pScale
                        //If I hate the issuers, I hate this information even more. If I like the issuers, I don't hate this information as much.
                    }
                }

                InformationType.APPARATUS -> {
                    //If the information is about the apparatus of a place I manage or my division manages, I like it depends on the condition of the apparatus.
                    val plObj = parent.places[info.tgtPlace]!!
                    if (plObj.manager == name || parent.parties[plObj.responsibleDivision]?.leader == name) {
                        ret =
                            1e-1 * stats.eScale * (parent.getApparatus(info.tgtApparatusID!!).durability / 100.0 - 0.7)
                    }
                }

                InformationType.HUMAN_RESOURCES, InformationType.RESOURCES -> {
                    //I generally don't like information about resources and human resources of places I manage or my division manages.
                    val plObj = parent.places[info.tgtPlace]!!
                    if (plObj.manager == name || parent.parties[plObj.responsibleDivision]?.leader == name) {
                        ret = -5e-2 * stats.pScale
                    }
                }

                else -> {
                    //Otherwise, if the information is about some other people, the character's preference depends on their relationship with the target.
                    //The target character's preference is reflected.
                    info.tgtCharacter?.run {
                        ret =
                            parent.characters[this]!!.infoPreference(info) / const("mutualityMax") * parent.getMutNorm(
                                name,
                                this
                            ) * stats.eScale
                    }
                }
            }


            //Mutuality and Party Mutuality information are only used as decisions, not gossips.
            //For gossips, characters can share actual actions and casualties.

        }


        //Otherwise, the character is neutral to the information.
        return ret * const("mutualityMax")
    }

    fun generatePositionText(): String {
        var position = ""
        if (this.name == "ctrler")
            return ReadOnly.prop("ctrler")
        if (this.name == "observer")
            return ReadOnly.prop("observer")
        val leadingParties = parent.parties.values.filter { it.leader == this.name }
        if (leadingParties.isEmpty()) {
            val workplaceParty =
                parent.parties.values.firstOrNull { this.name in it.members && it.type == Party.Type.WORKPLACE }
            if (workplaceParty != null) {
                position = ReadOnly.prop(workplaceParty.getRole(this.name).toString() + "-dialogue")
                    .format(ReadOnly.placeProp(workplaceParty.home!!))
            }
        } else {
            //Check if char leads cabinet, division, or workplace party
            if (leadingParties.any { it.type == Party.Type.CABINET }) {
                position = ReadOnly.prop("mechanic")
            } else if (leadingParties.any { it.type == Party.Type.DIVISION }) {
                val divisionParty = leadingParties.first { it.type == Party.Type.DIVISION }
                position = ReadOnly.prop("divisionLeader-dialogue").format(ReadOnly.prop(divisionParty.name))
            } else if (leadingParties.any { it.type == Party.Type.WORKPLACE }) {
                val workplaceParty = leadingParties.first { it.type == Party.Type.WORKPLACE }
                position = ReadOnly.prop("director-dialogue").format(ReadOnly.placeProp(workplaceParty.home!!))
            }
        }
        return position
    }
}
