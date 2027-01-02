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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import com.matrix.raceforge.app.state.StudioTab
import com.matrix.raceforge.app.ui.theme.AsphaltWhite
import com.matrix.raceforge.app.ui.theme.DangerRed
import com.matrix.raceforge.app.ui.theme.FlameOrange
import com.matrix.raceforge.app.ui.theme.RacingGreen
import com.matrix.raceforge.app.ui.theme.SlateMuted
import com.matrix.raceforge.app.ui.theme.TarmacBorder
import com.matrix.raceforge.app.ui.theme.TarmacSurfaceHigh
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.world.CpuTexturePreset
import com.matrix.raceforge.core.world.PropArchetype

@Composable
fun StudioActivePanel(
    state: BuilderUiState,
    vm: BuilderViewModel,
    onPickModelFile: () -> Unit,
    onPickProjectFile: () -> Unit,
    onPickTextureFile: () -> Unit,
    onPickLegacyJson: () -> Unit,
    onExportSingleMrf: () -> Unit,
    onExportPak: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (state.activeTab) {
            StudioTab.MODELER -> ModelerPanel(state, vm, onPickProjectFile)
            StudioTab.WORLD -> WorldPanel(state, vm)
            StudioTab.VEHICLE -> VehiclePanel(state, vm)
            StudioTab.PROP -> PropPanel(state, vm)
            StudioTab.TEXTURE -> TexturePanel(state, vm, onPickTextureFile)
            StudioTab.IMPORT -> ImportPanel(state, vm, onPickModelFile)
            StudioTab.LEGACY -> LegacyPanel(state, vm, onPickLegacyJson)
            StudioTab.EXPORT -> ExportPanel(state, vm, onExportSingleMrf, onExportPak)
        }
        ValidationReportCard(state.report)
    }
}

@Composable
private fun WorldPanel(state: BuilderUiState, vm: BuilderViewModel) {
    val p = state.worldParams
    StudioCard(title = "Watertight World Sculptor") {
        OutlinedTextField(
            value = p.name,
            onValueChange = { vm.updateWorldParams(p.copy(name = it.take(36))) },
            label = { Text("World Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("world_name_input"),
            colors = fieldColors()
        )
        StudioSliderRow(
            label = "Road Half Width",
            valueText = String.format("%.1f m", p.roadHalfWidth),
            value = p.roadHalfWidth,
            range = 6.5f..16f,
            onValueChange = { vm.updateWorldParams(p.copy(roadHalfWidth = it)) }
        )
        StudioSliderRow(
            label = "Hill Height",
            valueText = String.format("%.1f m", p.hillHeightM),
            value = p.hillHeightM,
            range = 2f..18f,
            onValueChange = { vm.updateWorldParams(p.copy(hillHeightM = it)) }
        )
        StudioSliderRow(
            label = "Max Cliff Slope Cap",
            valueText = "${p.maxSlopeDeg.toInt()} deg",
            value = p.maxSlopeDeg,
            range = 12f..36f,
            onValueChange = { vm.updateWorldParams(p.copy(maxSlopeDeg = it)) }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Solid Bridge Abutment", style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                Text("Integrated into heightfield (zero floating deck)", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
            Switch(
                checked = p.includeSolidBridgeRamp,
                onCheckedChange = { vm.updateWorldParams(p.copy(includeSolidBridgeRamp = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Rebuild World", { vm.rebuildWorld() }, "world_rebuild_btn", Modifier.weight(1f))
            StudioSecondaryButton("Save .mrf", { vm.saveActiveToLibrary() }, "world_save_btn", Modifier.weight(0.75f))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TarmacSurfaceHigh, RoundedCornerShape(6.dp))
                .border(1.dp, TarmacBorder, RoundedCornerShape(6.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("HIGHLAND (.MRF) SEPARATED MAP / PROPS", style = MaterialTheme.typography.labelSmall, color = FlameOrange)
            Text(
                "Terrain + 3 gravel shortcuts only. Trees, ferns, and boulders load as separate instanced .mrf assets.",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioPrimaryButton("Highland (.mrf)", { vm.loadHighlandWorldAndProps() }, "world_highland_btn", Modifier.weight(1f))
                StudioSecondaryButton("Save Bundle", { vm.saveHighlandBundle() }, "world_save_bundle_btn", Modifier.weight(0.85f))
            }
            state.placementSummary?.let { summary ->
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = RacingGreen,
                    modifier = Modifier.testTag("world_placement_summary")
                )
            }
            if (state.missingPropIds.isNotEmpty()) {
                Text(
                    text = "Missing props: ${state.missingPropIds.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DangerRed,
                    modifier = Modifier.testTag("world_missing_props")
                )
            }
        }
    }
}

@Composable
private fun VehiclePanel(state: BuilderUiState, vm: BuilderViewModel) {
    val p = state.vehicleParams
    StudioCard(title = "Vehicle Rig Builder") {
        OutlinedTextField(
            value = p.name,
            onValueChange = { vm.updateVehicleParams(p.copy(name = it.take(32))) },
            label = { Text("Vehicle Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vehicle_name_input"),
            colors = fieldColors()
        )
        StudioSliderRow("Length", String.format("%.2f m", p.lengthM), p.lengthM, 3.4f..5.4f, { vm.updateVehicleParams(p.copy(lengthM = it)) })
        StudioSliderRow("Width", String.format("%.2f m", p.widthM), p.widthM, 1.6f..2.4f, { vm.updateVehicleParams(p.copy(widthM = it)) })
        StudioSliderRow("Wheel Radius", String.format("%.2f m", p.wheelRadiusM), p.wheelRadiusM, 0.25f..0.46f, { vm.updateVehicleParams(p.copy(wheelRadiusM = it)) })
        StudioSliderRow("Spoiler Height", String.format("%.2f m", p.spoilerHeightM), p.spoilerHeightM, 0f..0.55f, { vm.updateVehicleParams(p.copy(spoilerHeightM = it)) })
        val paints = listOf(
            "Orange" to 0xFFFF6B1A.toInt(),
            "Red" to 0xFFD92B2B.toInt(),
            "Blue" to 0xFF1E6BD6.toInt(),
            "Green" to 0xFF1B9E6B.toInt(),
            "White" to 0xFFE8EDF2.toInt()
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            paints.forEach { (label, argb) ->
                StudioChip(label, p.bodyColorArgb == argb, { vm.updateVehicleParams(p.copy(bodyColorArgb = argb)) }, "veh_paint_$label")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Rebuild Car", { vm.rebuildVehicle() }, "veh_rebuild_btn", Modifier.weight(1f))
            StudioSecondaryButton("Save .mrf", { vm.saveActiveToLibrary() }, "veh_save_btn", Modifier.weight(0.75f))
        }
    }
}

@Composable
private fun PropPanel(state: BuilderUiState, vm: BuilderViewModel) {
    StudioCard(title = "Environment Element Builder") {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PropArchetype.entries.forEach { arch ->
                StudioChip(
                    label = arch.label,
                    selected = state.propArchetype == arch,
                    onClick = { vm.updatePropSelection(arch, state.propScale) },
                    testTag = "prop_arch_${arch.key}"
                )
            }
        }
        StudioSliderRow(
            label = "Uniform Scale",
            valueText = String.format("%.2fx", state.propScale),
            value = state.propScale,
            range = 0.5f..3.0f,
            onValueChange = { vm.updatePropSelection(state.propArchetype, it) }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Build Prop", { vm.rebuildProp() }, "prop_build_btn", Modifier.weight(1f))
            StudioSecondaryButton("Save .mrf", { vm.saveActiveToLibrary() }, "prop_save_btn", Modifier.weight(0.75f))
        }
    }
}

@Composable
private fun TexturePanel(state: BuilderUiState, vm: BuilderViewModel, onPickTextureFile: () -> Unit) {
    StudioCard(title = "PBR Texture Lab (GPU + CPU Albedo / Normal)") {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CpuTexturePreset.entries.forEach { preset ->
                StudioChip(
                    label = preset.label,
                    selected = state.texturePreset == preset,
                    onClick = { vm.synthesizeTexture(preset) },
                    testTag = "tex_preset_${preset.key}"
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TexturePreviewTile(state.activeTexture, "ALBEDO")
            TexturePreviewTile(state.normalPreview, "NORMAL")
        }
        state.lastGpuBakeLabel?.let { label ->
            Text(
                text = "Active map: $label",
                style = MaterialTheme.typography.labelSmall,
                color = RacingGreen
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton(
                text = "Bake on GPU (${state.gpuConfig.bakeResolution})",
                onClick = { vm.requestGpuTextureBake(state.texturePreset) },
                testTag = "tex_gpu_bake_btn",
                modifier = Modifier.weight(1.1f)
            )
            StudioSecondaryButton(
                text = "CPU 128",
                onClick = { vm.synthesizeTexture(state.texturePreset) },
                testTag = "tex_cpu_bake_btn",
                modifier = Modifier.weight(0.75f)
            )
        }
        StudioSecondaryButton("Import Image (.png / .jpg)", onPickTextureFile, "tex_import_btn", Modifier.fillMaxWidth())
    }
}

@Composable
private fun ImportPanel(state: BuilderUiState, vm: BuilderViewModel, onPickModelFile: () -> Unit) {
    StudioCard(title = "CPU 3D Asset Scanner (No AI)") {
        Text(
            text = "Parses .glb, .gltf, .obj, and .stl directly on your phone CPU. Strips degenerate triangles, welds vertices, recomputes normals, grounds pivot, generates LODs, and validates geometry.",
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(MrfAssetKind.ENV_PROP, MrfAssetKind.VEHICLE, MrfAssetKind.WORLD_MAP).forEach { kind ->
                StudioChip(
                    label = kind.label,
                    selected = state.importKind == kind,
                    onClick = { vm.setImportKind(kind) },
                    testTag = "import_kind_${kind.name.lowercase()}"
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Scan 3D File", onPickModelFile, "import_scan_btn", Modifier.weight(1f))
            StudioSecondaryButton("Save .mrf", { vm.saveActiveToLibrary() }, "import_save_btn", Modifier.weight(0.75f))
        }
    }
}

@Composable
private fun LegacyPanel(state: BuilderUiState, vm: BuilderViewModel, onPickLegacyJson: () -> Unit) {
    StudioCard(title = "Legacy maps.json Converter") {
        Text(
            text = "Converts legacy TarmacZero procedural map recipes into watertight .mrf worlds with slope caps and solid ramp abutments.",
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Pick maps.json", onPickLegacyJson, "legacy_pick_btn", Modifier.weight(1f))
            StudioSecondaryButton("Harbor Sample", { vm.convertBuiltInLegacySample() }, "legacy_sample_btn", Modifier.weight(0.85f))
        }
        if (state.legacyFixes.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("FIXES APPLIED", style = MaterialTheme.typography.labelSmall, color = RacingGreen)
                state.legacyFixes.forEach { fix ->
                    Text("+ $fix", style = MaterialTheme.typography.labelSmall, color = AsphaltWhite)
                }
            }
        }
        StudioSecondaryButton("Save Converted .mrf", { vm.saveActiveToLibrary() }, "legacy_save_btn", Modifier.fillMaxWidth())
    }
}

@Composable
private fun ExportPanel(
    state: BuilderUiState,
    vm: BuilderViewModel,
    onExportSingleMrf: () -> Unit,
    onExportPak: () -> Unit
) {
    StudioCard(title = "Proprietary Export (.mrf / .mrf.pak)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPrimaryButton("Export .mrf", onExportSingleMrf, "export_mrf_btn", Modifier.weight(1f), enabled = state.activeAsset != null)
            StudioSecondaryButton("Save to Lib", { vm.saveActiveToLibrary() }, "export_save_lib_btn", Modifier.weight(0.85f), enabled = state.activeAsset != null)
        }
        StudioPrimaryButton(
            text = "Export .mrf.pak (${state.selectedPackFilenames.size})",
            onClick = onExportPak,
            testTag = "export_pak_btn",
            modifier = Modifier.fillMaxWidth(),
            enabled = state.selectedPackFilenames.isNotEmpty()
        )
    }

    StudioCard(title = "Local Library (${state.library.size})") {
        if (state.library.isEmpty()) {
            Text(
                text = "Library is empty. Save any built or scanned asset to bundle into a .mrf.pak.",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        } else {
            state.library.forEach { rec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TarmacSurfaceHigh, RoundedCornerShape(6.dp))
                        .border(1.dp, TarmacBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = rec.filename in state.selectedPackFilenames,
                        onCheckedChange = { vm.togglePackSelection(rec.filename) },
                        colors = CheckboxDefaults.colors(checkedColor = FlameOrange)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(rec.name, style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                            CompatModeBadge(
                                isLegacy = rec.loadMode == com.matrix.raceforge.core.modeler.ModelLoadMode.LEGACY,
                                label = if (rec.loadMode == com.matrix.raceforge.core.modeler.ModelLoadMode.LEGACY) "LEGACY v${rec.version}" else "v${rec.version}"
                            )
                        }
                        Text(
                            "${rec.kind.label}  ${rec.sizeBytes / 1024} KB  ${rec.sha256Short}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    StudioChip("Load", false, { vm.loadFromLibrary(rec) }, "lib_load_${rec.id}")
                    StudioChip("Del", false, { vm.deleteFromLibrary(rec) }, "lib_del_${rec.id}")
                }
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AsphaltWhite,
    unfocusedTextColor = AsphaltWhite,
    focusedBorderColor = FlameOrange,
    unfocusedBorderColor = TarmacBorder,
    focusedLabelColor = FlameOrange,
    unfocusedLabelColor = SlateMuted
)

@Composable
fun GpuPipelineDrawerCard(
    state: BuilderUiState,
    vm: BuilderViewModel
) {
    val cfg = state.gpuConfig
    val caps = state.gpuTelemetry.capabilities
    StudioCard(title = "GPU Pipeline (${caps.rendererName})") {
        Text(
            text = "Tier: ${caps.tierLabel}  MaxTex: ${caps.maxTextureSize}  MaxMSAA: ${caps.maxMsaaSamples}x  FloatHDR: ${if (caps.hasFloatColorBuffer) "Yes" else "8-bit fallback"}",
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )

        Text("SHADOW MAP", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            com.matrix.raceforge.core.gpu.GpuShadowQuality.entries.forEach { q ->
                StudioChip(
                    label = q.label,
                    selected = cfg.shadowQuality == q,
                    onClick = { vm.updateGpuConfig(cfg.copy(shadowQuality = q)) },
                    testTag = "gpu_shadow_${q.name.lowercase()}"
                )
            }
        }

        Text("MSAA ANTIALIASING", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            com.matrix.raceforge.core.gpu.GpuMsaaOption.entries.forEach { m ->
                StudioChip(
                    label = m.label,
                    selected = cfg.msaa == m,
                    onClick = { vm.updateGpuConfig(cfg.copy(msaa = m)) },
                    testTag = "gpu_msaa_${m.name.lowercase()}"
                )
            }
        }

        Text("GPU TEXTURE BAKE RES", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(256, 512, 1024).forEach { res ->
                StudioChip(
                    label = "${res}px",
                    selected = cfg.bakeResolution == res,
                    onClick = { vm.updateGpuConfig(cfg.copy(bakeResolution = res)) },
                    testTag = "gpu_bake_$res"
                )
            }
        }

        StudioSliderRow(
            label = "Render Scale",
            valueText = "${(cfg.renderScale * 100).toInt()}%",
            value = cfg.renderScale,
            range = 0.5f..1.0f,
            onValueChange = { vm.updateGpuConfig(cfg.copy(renderScale = it)) }
        )

        StudioSliderRow(
            label = "Instanced Scatter Props",
            valueText = "${cfg.scatterInstances} trees",
            value = cfg.scatterInstances.toFloat(),
            range = 0f..500f,
            onValueChange = { vm.updateGpuConfig(cfg.copy(scatterInstances = it.toInt())) }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("HDR Bloom + ACES", style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
            Switch(
                checked = cfg.bloomEnabled,
                onCheckedChange = { vm.updateGpuConfig(cfg.copy(bloomEnabled = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange),
                modifier = Modifier.testTag("gpu_bloom_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("GLES 3.1 Compute Normals", style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                Text(
                    text = if (caps.hasGles31Compute) "Parallel SSBO dispatch enabled" else "Auto-fallback (device reports GLES 3.0)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            Switch(
                checked = cfg.preferCompute,
                onCheckedChange = { vm.updateGpuConfig(cfg.copy(preferCompute = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange),
                modifier = Modifier.testTag("gpu_compute_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioChip("Grid", cfg.showGrid, { vm.toggleGrid() }, "gpu_toggle_grid")
            StudioChip("Sockets", cfg.showSockets, { vm.toggleSockets() }, "gpu_toggle_sockets")
            StudioChip("Telemetry", cfg.showTelemetry, { vm.toggleTelemetry() }, "gpu_toggle_telemetry")
        }
    }
}

