package com.matrix.raceforge.app

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.matrix.raceforge.app.render.MrfViewportRenderer
import com.matrix.raceforge.app.state.BuilderViewModel
import com.matrix.raceforge.app.state.StudioTab
import com.matrix.raceforge.app.ui.CompatModeBadge
import com.matrix.raceforge.app.ui.GpuPipelineDrawerCard
import com.matrix.raceforge.app.ui.GpuTelemetryPill
import com.matrix.raceforge.app.ui.StudioActivePanel
import com.matrix.raceforge.app.ui.StudioChip
import com.matrix.raceforge.core.modeler.ModelLoadMode
import com.matrix.raceforge.app.ui.theme.AmberGold
import com.matrix.raceforge.app.ui.theme.AsphaltWhite
import com.matrix.raceforge.app.ui.theme.DangerRed
import com.matrix.raceforge.app.ui.theme.FlameOrange
import com.matrix.raceforge.app.ui.theme.MatrixRaceforgeTheme
import com.matrix.raceforge.app.ui.theme.RacingGreen
import com.matrix.raceforge.app.ui.theme.SlateMuted
import com.matrix.raceforge.app.ui.theme.TarmacBorder
import com.matrix.raceforge.app.ui.theme.TarmacDeep
import com.matrix.raceforge.app.ui.theme.TarmacSurface
import com.matrix.raceforge.core.gpu.GpuShadingMode

class MainActivity : ComponentActivity() {
    private val viewModel: BuilderViewModel by viewModels()
    private var glView: GLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val supportsGles3 = (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000

        setContent {
            MatrixRaceforgeTheme {
                MatrixRaceforgeApp(
                    vm = viewModel,
                    supportsGles3 = supportsGles3,
                    onGlCreated = { glView = it }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        glView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        glView?.onPause()
    }
}

@Composable
private fun MatrixRaceforgeApp(
    vm: BuilderViewModel,
    supportsGles3: Boolean,
    onGlCreated: (GLSurfaceView) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val renderer = remember {
        MrfViewportRenderer(
            stateRef = vm.viewportStateRef,
            bakeRequestRef = vm.bakeRequestRef,
            onTextureBaked = { alb, nrm, res, ms -> vm.onGpuTextureBaked(alb, nrm, res, ms) },
            onTelemetry = { sample -> vm.onGpuTelemetry(sample) }
        )
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModelUri(uri)
    }
    val projectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importProjectJsonUri(uri)
    }
    val texturePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importTextureUri(uri)
    }
    val legacyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLegacyJsonUri(uri)
    }
    val exportSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.writePendingExportToUri(uri) else vm.clearPendingExport()
    }

    LaunchedEffect(state.pendingExportFilename) {
        val filename = state.pendingExportFilename
        if (filename != null && state.pendingExportBytes != null) {
            exportSaver.launch(filename)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TarmacSurface, RoundedCornerShape(8.dp))
                .border(1.dp, TarmacBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name).uppercase(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = FlameOrange
                    )
                    if (state.activeLoadMode == ModelLoadMode.LEGACY) {
                        CompatModeBadge(isLegacy = true, label = "LEGACY")
                    }
                }
                Text(
                    text = state.activeAsset?.let { "${it.name} (${it.kind.label}, ${it.totalTriangles} tris)" }
                        ?: "No asset loaded",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioChip("GPU", state.gpuDrawerExpanded, { vm.toggleGpuDrawer() }, "vp_gpu_drawer_btn")
                StudioChip("Grid", state.gpuConfig.showGrid, { vm.toggleGrid() }, "vp_grid_btn")
                StudioChip("Sock", state.gpuConfig.showSockets, { vm.toggleSockets() }, "vp_sock_btn")
            }
        }

        // Busy / status / error banners
        state.busyMessage?.let { msg ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AmberGold.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(1.dp, AmberGold.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = AmberGold)
                    StudioChip("Cancel", false, { vm.cancelActiveJob() }, "cpu_cancel_btn")
                }
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AmberGold)
            }
        }
        state.errorBanner?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = DangerRed,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DangerRed.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(1.dp, DangerRed.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        state.statusBanner?.let { ok ->
            Text(
                text = ok,
                style = MaterialTheme.typography.labelSmall,
                color = RacingGreen,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RacingGreen.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                    .border(1.dp, RacingGreen.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Studio module tab strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioTab.entries.forEach { tab ->
                StudioChip(
                    label = tab.label.uppercase(),
                    selected = state.activeTab == tab,
                    onClick = { vm.selectTab(tab) },
                    testTag = "studio_tab_${tab.name.lowercase()}"
                )
            }
        }

        // Adaptive viewport + inspector split
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val isWide = maxWidth >= 680.dp
            val viewportContent: @Composable (Modifier) -> Unit = { mod ->
                Column(mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .border(1.dp, TarmacBorder, RoundedCornerShape(8.dp))
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    renderer.yawDeg -= pan.x * 0.35f
                                    renderer.pitchDeg = (renderer.pitchDeg + pan.y * 0.25f).coerceIn(6f, 82f)
                                    renderer.zoomScale = (renderer.zoomScale / zoom.coerceIn(0.6f, 1.8f)).coerceIn(0.25f, 3.5f)
                                }
                            }
                    ) {
                        if (supportsGles3) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    GLSurfaceView(ctx).apply {
                                        setEGLContextClientVersion(3)
                                        preserveEGLContextOnPause = true
                                        setRenderer(renderer)
                                        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                        onGlCreated(this)
                                    }
                                }
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                                    Text(stringResource(R.string.gles_required_title), style = MaterialTheme.typography.titleMedium, color = FlameOrange)
                                    Text(stringResource(R.string.gles_required_body), style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                                }
                            }
                        }

                        if (state.gpuConfig.showTelemetry && supportsGles3) {
                            GpuTelemetryPill(
                                telemetry = state.gpuTelemetry,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            )
                        }

                        Text(
                            text = "Drag to orbit  Pinch to zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .background(TarmacDeep.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }

                    // Live GPU Shading Mode strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GpuShadingMode.entries.forEach { mode ->
                            StudioChip(
                                label = mode.label,
                                selected = state.gpuConfig.shadingMode == mode,
                                onClick = { vm.setShadingMode(mode) },
                                testTag = "gpu_mode_${mode.name.lowercase()}"
                            )
                        }
                    }
                }
            }

            val inspectorContent: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    modifier = mod.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedVisibility(visible = state.gpuDrawerExpanded) {
                        GpuPipelineDrawerCard(state = state, vm = vm)
                    }
                    StudioActivePanel(
                        state = state,
                        vm = vm,
                        onPickModelFile = { modelPicker.launch(arrayOf("*/*")) },
                        onPickProjectFile = { projectPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        onPickTextureFile = { texturePicker.launch(arrayOf("image/*")) },
                        onPickLegacyJson = { legacyPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        onExportSingleMrf = { vm.prepareSingleMrfExport() },
                        onExportPak = { vm.preparePakExport() }
                    )
                }
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    viewportContent(Modifier.weight(1.15f).fillMaxHeight())
                    inspectorContent(Modifier.weight(0.85f).fillMaxHeight())
                }
            } else {
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    viewportContent(Modifier.fillMaxWidth().height(300.dp))
                    inspectorContent(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}
