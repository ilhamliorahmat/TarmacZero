package com.matrix.raceforge.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.matrix.raceforge.app.state.BuilderUiState
import com.matrix.raceforge.app.state.BuilderViewModel
import com.matrix.raceforge.app.ui.theme.AsphaltWhite
import com.matrix.raceforge.app.ui.theme.FlameOrange
import com.matrix.raceforge.app.ui.theme.SlateMuted
import com.matrix.raceforge.app.ui.theme.TarmacBorder
import com.matrix.raceforge.app.ui.theme.TarmacSurfaceHigh
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.modeler.ModelLoadMode
import com.matrix.raceforge.core.modeler.MrfPrimitiveKind
import com.matrix.raceforge.core.modeler.MrfSceneTemplate

@Composable
fun ModelerPanel(
    state: BuilderUiState,
    vm: BuilderViewModel,
    onPickProjectFile: () -> Unit
) {
    val doc = state.sceneDoc
    val selectedPart = doc.parts.firstOrNull { it.id == state.selectedPartId } ?: doc.parts.firstOrNull()
    val selectedSocket = doc.sockets.firstOrNull { it.id == state.selectedSocketId } ?: doc.sockets.firstOrNull()

    // 1. New Model / Active Project header
    StudioCard(title = "New Custom Model (${state.activeLoadMode.label})") {
        state.activeCompatNotice?.let { notice ->
            Text(text = notice, style = MaterialTheme.typography.labelSmall, color = FlameOrange)
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MrfSceneTemplate.entries.forEach { tpl ->
                StudioChip(
                    label = tpl.label,
                    selected = state.newModelTemplate == tpl,
                    onClick = { vm.selectNewModelTemplate(tpl) },
                    testTag = "model_tpl_${tpl.key}"
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.newModelName,
                onValueChange = { vm.updateNewModelName(it) },
                label = { Text("New Model Name") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("new_model_name_input"),
                colors = modelerFieldColors()
            )
            StudioPrimaryButton(
                text = "Create",
                onClick = { vm.createNewModel() },
                testTag = "new_model_create_btn"
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioSecondaryButton(
                text = "Undo",
                onClick = { vm.undoScene() },
                testTag = "model_undo_btn",
                enabled = state.canUndo,
                modifier = Modifier.weight(1f)
            )
            StudioSecondaryButton(
                text = "Redo",
                onClick = { vm.redoScene() },
                testTag = "model_redo_btn",
                enabled = state.canRedo,
                modifier = Modifier.weight(1f)
            )
            StudioPrimaryButton(
                text = "Save + Bake",
                onClick = { vm.saveModelProjectAndMrf() },
                testTag = "model_save_proj_btn",
                modifier = Modifier.weight(1.3f)
            )
        }
        OutlinedTextField(
            value = doc.name,
            onValueChange = { vm.renameActiveModel(it) },
            label = { Text("Active Model (id: ${doc.id})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("active_model_name_input"),
            colors = modelerFieldColors()
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(MrfAssetKind.ENV_PROP, MrfAssetKind.VEHICLE, MrfAssetKind.WORLD_MAP).forEach { kind ->
                StudioChip(
                    label = kind.label,
                    selected = doc.kind == kind,
                    onClick = { vm.setActiveModelKind(kind) },
                    testTag = "model_kind_${kind.name.lowercase()}"
                )
            }
        }
    }

    // 2. Add Primitives & Part Hierarchy
    StudioCard(title = "Parts (${doc.parts.size})  Tap Shape to Add") {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MrfPrimitiveKind.entries.forEach { prim ->
                StudioChip(
                    label = "+ ${prim.label}",
                    selected = false,
                    onClick = { vm.addPart(prim) },
                    testTag = "add_prim_${prim.key}"
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            doc.parts.forEach { p ->
                val suffix = buildString {
                    if (p.mirrorX) append(" [2x]")
                    if (!p.visible) append(" [H]")
                }
                StudioChip(
                    label = "${p.name}$suffix",
                    selected = p.id == selectedPart?.id,
                    onClick = { vm.selectPart(p.id) },
                    testTag = "select_part_${p.id}"
                )
            }
        }
        if (selectedPart != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioSecondaryButton("Dup", { vm.duplicateSelectedPart() }, "part_dup_btn", Modifier.weight(1f))
                StudioSecondaryButton(if (selectedPart.mirrorX) "Mirror ON" else "Mirror X", { vm.togglePartMirrorX() }, "part_mirror_btn", Modifier.weight(1.2f))
                StudioSecondaryButton(if (selectedPart.visible) "Hide" else "Show", { vm.togglePartVisibility() }, "part_vis_btn", Modifier.weight(1f))
                StudioSecondaryButton("Del", { vm.deleteSelectedPart() }, "part_del_btn", Modifier.weight(0.9f))
            }
        }
    }

    // 3. Selected Part Transform + Shape + PBR Material
    if (selectedPart != null) {
        val tr = selectedPart.transform
        val mt = selectedPart.material
        StudioCard(title = "Inspector: ${selectedPart.name}") {
            OutlinedTextField(
                value = selectedPart.name,
                onValueChange = { vm.renameSelectedPart(it) },
                label = { Text("Part Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("part_label_input"),
                colors = modelerFieldColors()
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MrfPrimitiveKind.entries.forEach { prim ->
                    StudioChip(
                        label = prim.label,
                        selected = selectedPart.primitive == prim,
                        onClick = { vm.setSelectedPartPrimitive(prim) },
                        testTag = "part_shape_${prim.key}"
                    )
                }
            }
            StudioSliderRow("Pos X", fmt(tr.posX), tr.posX, -6f..6f, { vm.updateSelectedPartTransform(tr.copy(posX = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Pos Y", fmt(tr.posY), tr.posY, -1f..8f, { vm.updateSelectedPartTransform(tr.copy(posY = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Pos Z", fmt(tr.posZ), tr.posZ, -6f..6f, { vm.updateSelectedPartTransform(tr.copy(posZ = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Rot X", "${tr.rotXDeg.toInt()} deg", tr.rotXDeg, -180f..180f, { vm.updateSelectedPartTransform(tr.copy(rotXDeg = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Rot Y", "${tr.rotYDeg.toInt()} deg", tr.rotYDeg, -180f..180f, { vm.updateSelectedPartTransform(tr.copy(rotYDeg = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Rot Z", "${tr.rotZDeg.toInt()} deg", tr.rotZDeg, -180f..180f, { vm.updateSelectedPartTransform(tr.copy(rotZDeg = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Scale X", fmt(tr.scaleX), tr.scaleX, 0.08f..14f, { vm.updateSelectedPartTransform(tr.copy(scaleX = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Scale Y", fmt(tr.scaleY), tr.scaleY, 0.08f..8f, { vm.updateSelectedPartTransform(tr.copy(scaleY = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Scale Z", fmt(tr.scaleZ), tr.scaleZ, 0.08f..10f, { vm.updateSelectedPartTransform(tr.copy(scaleZ = it)) }, { vm.commitPartDrag() })

            Text("PBR MATERIAL", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            val swatches = listOf(
                "Orange" to 0xFFFF6B1A.toInt(),
                "Red" to 0xFFD92B2B.toInt(),
                "Blue" to 0xFF1E6BD6.toInt(),
                "Green" to 0xFF1B9E6B.toInt(),
                "Amber" to 0xFFFFB020.toInt(),
                "Slate" to 0xFF475569.toInt(),
                "White" to 0xFFE8EDF2.toInt(),
                "Black" to 0xFF171D23.toInt()
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                swatches.forEach { (label, argb) ->
                    StudioChip(
                        label = label,
                        selected = mt.colorArgb == argb,
                        onClick = { vm.updateSelectedPartMaterial(mt.copy(colorArgb = argb), recordUndo = true) },
                        testTag = "part_color_${label.lowercase()}"
                    )
                }
            }
            StudioSliderRow("Roughness", fmt(mt.roughness), mt.roughness, 0.08f..0.98f, { vm.updateSelectedPartMaterial(mt.copy(roughness = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Metallic", fmt(mt.metallic), mt.metallic, 0f..1f, { vm.updateSelectedPartMaterial(mt.copy(metallic = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Emissive", fmt(mt.emissiveStrength), mt.emissiveStrength, 0f..2.5f, { vm.updateSelectedPartMaterial(mt.copy(emissiveStrength = it)) }, { vm.commitPartDrag() })
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Symmetry Mirror X", style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                Switch(
                    checked = selectedPart.mirrorX,
                    onCheckedChange = { vm.togglePartMirrorX() },
                    colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange),
                    modifier = Modifier.testTag("part_mirror_switch")
                )
            }
        }
    }

    // 4. Socket Placer
    StudioCard(title = "Sockets (${doc.sockets.size})") {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                MrfSocketKind.WHEEL_FL, MrfSocketKind.WHEEL_FR, MrfSocketKind.WHEEL_RL,
                MrfSocketKind.WHEEL_RR, MrfSocketKind.SPAWN, MrfSocketKind.DRIVER_EYE,
                MrfSocketKind.CHECKPOINT, MrfSocketKind.PROP_ANCHOR
            ).forEach { kind ->
                StudioChip(
                    label = "+ ${kind.label}",
                    selected = false,
                    onClick = { vm.addSocket(kind) },
                    testTag = "add_sock_${kind.name.lowercase()}"
                )
            }
        }
        if (doc.sockets.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                doc.sockets.forEach { s ->
                    StudioChip(
                        label = s.label,
                        selected = s.id == selectedSocket?.id,
                        onClick = { vm.selectSocket(s.id) },
                        testTag = "select_sock_${s.id}"
                    )
                }
            }
        }
        if (selectedSocket != null) {
            val pos = selectedSocket.position
            StudioSliderRow("Socket X", fmt(pos.x), pos.x, -6f..6f, { vm.updateSelectedSocketPosition(pos.copy(x = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Socket Y", fmt(pos.y), pos.y, -1f..8f, { vm.updateSelectedSocketPosition(pos.copy(y = it)) }, { vm.commitPartDrag() })
            StudioSliderRow("Socket Z", fmt(pos.z), pos.z, -6f..6f, { vm.updateSelectedSocketPosition(pos.copy(z = it)) }, { vm.commitPartDrag() })
            StudioSecondaryButton("Delete Socket", { vm.deleteSelectedSocket() }, "sock_del_btn", Modifier.fillMaxWidth())
        }
    }

    // 5. Saved Editable Projects (.mrfproj.json)
    StudioCard(title = "Saved Editable Projects (${state.projects.size})") {
        StudioSecondaryButton("Open .mrfproj.json File", onPickProjectFile, "proj_open_file_btn", Modifier.fillMaxWidth())
        if (state.projects.isEmpty()) {
            Text(
                text = "Tap Save + Bake above to keep an editable project file alongside your .mrf binary.",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        } else {
            state.projects.forEach { rec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TarmacSurfaceHigh, RoundedCornerShape(6.dp))
                        .border(1.dp, TarmacBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(rec.name, style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                            CompatModeBadge(
                                isLegacy = rec.loadMode == ModelLoadMode.LEGACY,
                                label = if (rec.loadMode == ModelLoadMode.LEGACY) "LEGACY v${rec.schemaVersion}" else "v${rec.schemaVersion}"
                            )
                        }
                        Text(
                            text = "${rec.kind.label}  ${rec.partCount} parts  id:${rec.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    StudioChip("Open", false, { vm.loadProject(rec) }, "proj_open_${rec.id}")
                    StudioChip("Del", false, { vm.deleteProject(rec) }, "proj_del_${rec.id}")
                }
            }
        }
    }
}

private fun fmt(v: Float): String = String.format("%.2f", v)

@Composable
private fun modelerFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AsphaltWhite,
    unfocusedTextColor = AsphaltWhite,
    focusedBorderColor = FlameOrange,
    unfocusedBorderColor = TarmacBorder,
    focusedLabelColor = FlameOrange,
    unfocusedLabelColor = SlateMuted
)
