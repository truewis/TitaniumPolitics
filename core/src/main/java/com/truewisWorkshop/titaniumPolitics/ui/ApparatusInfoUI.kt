package com.titaniumPolitics.game.ui


import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.scenes.scene2d.ui.*
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable

import com.badlogic.gdx.utils.Align
import com.rafaskoberg.gdx.typinglabel.TypingLabel

import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.debugTools.Logger
import com.titaniumPolitics.game.ui.widget.DescriptionLabel
import com.titaniumPolitics.game.ui.widget.InformationSourceUI
import com.titaniumPolitics.game.ui.widget.WindowUI
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

import ktx.scene2d.*


class ApparatusInfoUI : WindowUI("ApparatusInfoTitle") {
    private val dataTable = scene2d.table()

    init {
        isVisible = false
        instance = this
        val informationPane = ScrollPane(dataTable)
        informationPane.setScrollingDisabled(false, false)
        content.add(informationPane).grow()


    }

    fun display(information: Information) {
        isVisible = true
        dataTable.clear()
        dataTable.apply {
            image("CogGrunge") {
                it.size(200f, 200f)
                try {
                    drawable = TextureRegionDrawable(
                        CapsuleStage.instance.assetManager.get( //TODO: Temporary solution for portrait image loading. PortraitUI does not have a stage.
                            ReadOnly.appJson[information.tgtApparatusName]!!.jsonObject["image"]!!.jsonPrimitive.content,
                            Texture::class.java
                        )!!
                    )
                } catch (e: Exception) {
                    Logger.write("Portrait Image Error: ${information.tgtApparatusName}", Logger.LogLevel.INFO)
                }
            }
            row()


            label(ReadOnly.appProp(information.tgtApparatusName!!), "description") {
                setAlignment(Align.center)
                setFontScale(0.5f)
            }
            row()
            add(DescriptionLabel(ReadOnly.appProp(information.tgtApparatusName!! + "-desc"))).size(400f, 100f).fill()
            row()
            information.variables["projectRequiredManHours"]?.let { required ->
                val completed = information.variables["projectCompletedManHours"] ?: 0.0
                val kind = if (information.variables["projectConstruction"] == 1.0)
                    ReadOnly.prop("EngineeringUI-Construction") else ReadOnly.prop("EngineeringUI-Repair")
                val materials = information.resources.toHashMap().entries
                    .filter { it.value > 1e-9 }
                    .sortedBy { it.key }
                    .joinToString("\n") { "${ReadOnly.itemProp(it.key)}: %.2f".format(it.value) }
                val summary = ReadOnly.prop("EngineeringUI-Progress").format(
                    kind, completed, required, information.variables["plannedWorker"]?.toInt() ?: 0,
                    information.variables["currentWorker"]?.toInt() ?: 0,
                    information.variables["idealWorker"]?.toInt() ?: 0
                ) + "\n" + (information.description?.let { ReadOnly.prop("EngineeringUI-status-$it") } ?: "") +
                    "\n" + ReadOnly.prop("EngineeringUI-RemainingMaterials") + "\n" + materials
                add(DescriptionLabel(summary)).width(600f).minHeight(160f).fillX()
                row()
            }
            add(TypingLabel("", Scene2DSkin.defaultSkin, "description").apply {
                val text1 = if (information.variables.containsKey("projectRequiredManHours")) {
                    ReadOnly.prop("EngineeringUI-InProgress")
                } else if ((information.variables["durability"] ?: 1.0) > .0) {
                    ReadOnly.appProp("status-running")
                        .format(
                            ReadOnly.appProp(information.tgtApparatusName ?: ReadOnly.appProp("unknownApparatus")),
                            information.variables["durability"]
                        )
                } else {
                    ReadOnly.appProp("status-broken")
                }
                val text2 = if ((information.variables["temperature"] ?: 300.0) > (information.variables["maxTemp"]
                        ?: Double.POSITIVE_INFINITY)
                ) ReadOnly.appProp("status-highTemp").format(
                    information.variables["maxTemp"] ?: Double.POSITIVE_INFINITY,
                    information.variables["temperature"]
                )
                else if ((information.variables["temperature"] ?: 300.0) < (information.variables["minTemp"]
                        ?: .0)
                ) ReadOnly.appProp("status-lowTemp").format(
                    information.variables["minTemp"] ?: 0.0,
                    information.variables["temperature"]
                )
                else ""
                val text3 =
                    ReadOnly.appProp("status-worker")
                        .format(
                            (information.variables["efficiency"] ?: .0) * 100,
                            information.variables["currentWorker"]?.toInt() ?: 0
                        )
                val text4 = if ((information.variables["currentWorker"]?.toInt()
                        ?: 0) > (information.variables["idealWorker"]?.toInt() ?: 0)
                )
                    ReadOnly.appProp("status-overWorked")
                else if ((information.variables["currentWorker"]?.toInt()
                        ?: 0) < (information.variables["idealWorker"]?.toInt() ?: 0)
                ) ReadOnly.appProp("status-underWorked")
                else ""
                val text5 = if ((information.variables["graveDanger"] ?: 0.0) > 0.0) {
                    ReadOnly.appProp("status-highDanger")
                } else if ((information.variables["danger"] ?: 0.0) > 0.0) {
                    ReadOnly.appProp("status-mediumDanger")
                } else ReadOnly.appProp("status-minimumDanger")
                setText(
                    text1 + "\n" + text2 + "\n" + text3 + "\n" + text4 + "\n" + text5
                )
                setAlignment(Align.left)
                setFontScale(0.2f)
                skipToTheEnd() //Skip the typing effect for this label.
            }).padTop(100f)

            row()
            add(InformationSourceUI(information)).fill()

            // Safety Data Sheet section
            row()
            label(ReadOnly.appProp("sds-title"), "description") {
                setAlignment(Align.center)
                setFontScale(0.5f)
            }
            row()
            val accidentTypes = ReadOnly.appJson[information.tgtApparatusName]
                ?.jsonObject?.get("accidentType")?.jsonArray
                ?.map { it.jsonPrimitive.content }
                ?: emptyList()

            label(ReadOnly.appProp("sds-section-hazards"), "description") {
                setAlignment(Align.left)
                setFontScale(0.3f)
            }
            row()
            if (accidentTypes.isEmpty()) {
                add(DescriptionLabel(ReadOnly.appProp("sds-noHazard"))).size(400f, 60f).fill()
            } else {
                val hazardText = accidentTypes.joinToString("\n\n") { ReadOnly.appProp("sds-hazard-$it") }
                add(DescriptionLabel(hazardText)).size(400f, (accidentTypes.size * 60).toFloat()).fill()
            }
            row()
            label(ReadOnly.appProp("sds-section-prevention"), "description") {
                setAlignment(Align.left)
                setFontScale(0.3f)
            }
            row()
            val preventionText = buildString {
                append(ReadOnly.appProp("sds-prevention-general"))
                accidentTypes.forEach { append("\n\n").append(ReadOnly.appProp("sds-prevention-$it")) }
            }
            add(DescriptionLabel(preventionText)).size(400f, ((accidentTypes.size + 1) * 60).toFloat()).fill()
        }

    }

    companion object {
        //Singleton
        lateinit var instance: ApparatusInfoUI
    }


}