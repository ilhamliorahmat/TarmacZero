package com.example

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.game.engine.GameEngine
import com.example.game.input.CursorMath
import com.example.game.input.GamepadCursorController
import com.example.game.model.RacePhase
import com.example.game.model.ScreenRoute
import com.example.game.render.GlRaceRenderer
import com.example.ui.components.GamepadCursorOverlay
import com.example.ui.components.TarmacConfirmDialog
import com.example.ui.garage.GarageScreen
import com.example.ui.hud.PauseMenuOverlay
import com.example.ui.hud.PodiumScreenOverlay
import com.example.ui.hud.RaceHudOverlay
import com.example.ui.lobby.LanLobbyScreen
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.CareerScreen
import com.example.ui.screens.FreePlayScreen
import com.example.ui.screens.MainMenuScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacZeroTheme

class MainActivity : ComponentActivity() {

    private lateinit var gameEngine: GameEngine
    private lateinit var cursorController: GamepadCursorController
    private var glSurfaceView: GLSurfaceView? = null
    private var supportsGles3 = false
    private var isDispatchingSyntheticTouch = false
    @Volatile private var exitDialogVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        supportsGles3 = (activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000

        gameEngine = GameEngine(applicationContext)
        cursorController = GamepadCursorController { ev ->
            isDispatchingSyntheticTouch = true
            try {
                super.dispatchTouchEvent(ev)
            } finally {
                isDispatchingSyntheticTouch = false
            }
        }
        gameEngine.inputManager.setOnBackAction {
            val screen = gameEngine.screen.value
            val phase = gameEngine.racePhaseState.value
            val canGoBack = exitDialogVisible ||
                (screen != ScreenRoute.MAIN_MENU &&
                    (screen != ScreenRoute.RACING || phase == RacePhase.PAUSED || phase == RacePhase.FINISHED))
            if (canGoBack) {
                runOnUiThread {
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }

        setContent {
            TarmacZeroTheme {
                TarmacZeroApp(
                    gameEngine = gameEngine,
                    cursorController = cursorController,
                    supportsGles3 = supportsGles3,
                    onGlViewCreated = { glSurfaceView = it },
                    onExitDialogVisibleChanged = { exitDialogVisible = it },
                    onExitApp = {
                        gameEngine.lanManager.leaveSession()
                        finishAffinity()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        glSurfaceView?.onResume()
        gameEngine.onAppResume()
    }

    override fun onPause() {
        super.onPause()
        glSurfaceView?.onPause()
        gameEngine.onAppPause()
        cursorController.cancelActiveGestures()
        gameEngine.inputManager.clearCursorInputs()
        gameEngine.inputManager.clearTouchControls()
    }

    override fun onDestroy() {
        cursorController.cancelActiveGestures()
        gameEngine.inputManager.setOnBackAction(null)
        gameEngine.release()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isDispatchingSyntheticTouch &&
            ev.actionMasked == MotionEvent.ACTION_DOWN &&
            (ev.source and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN
        ) {
            cursorController.cancelActiveGestures()
            gameEngine.inputManager.onRealTouchEvent()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (gameEngine.inputManager.onGenericMotionEvent(event)) {
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (gameEngine.inputManager.onKeyDown(keyCode, event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (gameEngine.inputManager.onKeyUp(keyCode, event)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}

@Composable
private fun TarmacZeroApp(
    gameEngine: GameEngine,
    cursorController: GamepadCursorController,
    supportsGles3: Boolean,
    onGlViewCreated: (GLSurfaceView) -> Unit,
    onExitDialogVisibleChanged: (Boolean) -> Unit,
    onExitApp: () -> Unit
) {
    val screen by gameEngine.screen.collectAsStateWithLifecycle()
    val racePhase by gameEngine.racePhaseState.collectAsStateWithLifecycle()
    val profile by gameEngine.profile.collectAsStateWithLifecycle()
    val lanState by gameEngine.lanState.collectAsStateWithLifecycle()
    val telemetry by gameEngine.telemetry.collectAsStateWithLifecycle()
    val installedPacks by gameEngine.installedPacks.collectAsStateWithLifecycle()
    val remoteCatalog by gameEngine.remoteCatalog.collectAsStateWithLifecycle()
    val hasAssetUpdates by gameEngine.hasAssetUpdates.collectAsStateWithLifecycle()
    val assetSyncState by gameEngine.assetSyncState.collectAsStateWithLifecycle()
    val garagePreviewCarId by gameEngine.garagePreviewCarId.collectAsStateWithLifecycle()
    val loadedPackCarIds by gameEngine.loadedPackCarIds.collectAsStateWithLifecycle()
    val loadedPackMapIds by gameEngine.loadedPackMapIds.collectAsStateWithLifecycle()
    val installedMatrixItems by gameEngine.installedMatrixItems.collectAsStateWithLifecycle()
    val mapRecipesById by gameEngine.mapRecipesById.collectAsStateWithLifecycle()
    val pendingAssetsFilter by gameEngine.pendingAssetsFilter.collectAsStateWithLifecycle()
    val inputMode by gameEngine.inputManager.inputMode.collectAsStateWithLifecycle()
    val gamepadName by gameEngine.inputManager.gamepadName.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density
    var showExitDialog by remember { mutableStateOf(false) }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            gameEngine.importAssetPackZip(uri)
        }
    }
    val mrfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            gameEngine.importMatrixAsset(uri)
        }
    }

    LaunchedEffect(showExitDialog) {
        onExitDialogVisibleChanged(showExitDialog)
    }

    val cursorAllowed = CursorMath.shouldShowCursor(screen, racePhase, inputMode)

    LaunchedEffect(cursorAllowed) {
        gameEngine.inputManager.setCursorModeActive(cursorAllowed)
        if (!cursorAllowed) {
            cursorController.step(0f, gameEngine.inputManager.pollCursorInput(), cursorAllowed = false)
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastNanos = now
            cursorController.step(dt, gameEngine.inputManager.pollCursorInput(), cursorAllowed = true)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            gameEngine.lanManager.leaveSession()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep)
            .onSizeChanged { size ->
                cursorController.updateViewport(
                    widthPx = size.width.toFloat(),
                    heightPx = size.height.toFloat(),
                    density = density
                )
            }
    ) {
        if (supportsGles3) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    GLSurfaceView(ctx).apply {
                        setEGLContextClientVersion(3)
                        setEGLConfigChooser(SafeRgbaConfigChooser())
                        preserveEGLContextOnPause = true
                        setRenderer(
                            GlRaceRenderer(
                                onAdvanceFrame = { dt -> gameEngine.advanceFrame(dt) },
                                onTelemetrySample = { sample -> gameEngine.onRendererTelemetry(sample) }
                            )
                        )
                        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                        onGlViewCreated(this)
                    }
                }
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = "OpenGL ES 3.0 Required",
                        style = MaterialTheme.typography.headlineLarge,
                        color = FlameOrange
                    )
                    Text(
                        text = "This device does not report OpenGL ES 3.0 support needed for 3D rendering.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AsphaltWhite
                    )
                }
            }
        }

        when (screen) {
            ScreenRoute.MAIN_MENU -> {
                MainMenuScreen(
                    profile = profile,
                    inputMode = inputMode,
                    gamepadName = gamepadName,
                    onQuickRace = { gameEngine.startQuickRace() },
                    onOpenFreePlay = { gameEngine.navigateTo(ScreenRoute.FREE_PLAY) },
                    onOpenCareer = { gameEngine.navigateTo(ScreenRoute.CAREER) },
                    onOpenLan = { gameEngine.navigateTo(ScreenRoute.LAN_LOBBY) },
                    onOpenGarage = { gameEngine.navigateTo(ScreenRoute.GARAGE) },
                    onOpenSettings = { gameEngine.navigateTo(ScreenRoute.SETTINGS) },
                    onOpenAbout = { gameEngine.navigateTo(ScreenRoute.ABOUT) },
                    onExitClick = { showExitDialog = true },
                    hasAssetUpdates = hasAssetUpdates
                )
            }
            ScreenRoute.FREE_PLAY -> {
                FreePlayScreen(
                    profile = profile,
                    loadedPackMapIds = loadedPackMapIds,
                    mapRecipesById = mapRecipesById,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onStartFreePlay = { trackId, laps ->
                        gameEngine.startFreePlayRace(trackId, laps)
                    },
                    onOpenMapsDlc = {
                        gameEngine.openAssetsWithFilter(com.example.game.assets.AssetPackCategory.MAPS)
                    }
                )
            }
            ScreenRoute.CAREER -> {
                CareerScreen(
                    profile = profile,
                    loadedPackMapIds = loadedPackMapIds,
                    mapRecipesById = mapRecipesById,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onStartTrack = { trackId ->
                        gameEngine.startSinglePlayerRace(trackId, trackId.defaultBiome)
                    },
                    onUnlockTrack = { gameEngine.unlockTrack(it) },
                    onOpenMapsDlc = {
                        gameEngine.openAssetsWithFilter(com.example.game.assets.AssetPackCategory.MAPS)
                    }
                )
            }
            ScreenRoute.GARAGE -> {
                GarageScreen(
                    profile = profile,
                    previewCarId = garagePreviewCarId,
                    loadedPackCarIds = loadedPackCarIds,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onDragCar = { gameEngine.onGarageDrag(it) },
                    onDragCarEnd = { gameEngine.onGarageDragEnd() },
                    onPreviewCar = { gameEngine.setGaragePreviewCar(it) },
                    onPurchaseCar = { gameEngine.buyCar(it) },
                    onEquipCar = { gameEngine.equipCar(it) },
                    onSelectColors = { body, accent -> gameEngine.setCarColors(body, accent) },
                    onSetCarTint = { carId, tint -> gameEngine.setCarTint(carId, tint) },
                    onPurchaseUpgrade = { carId, type -> gameEngine.buyCarUpgrade(carId, type) },
                    onDowngradeUpgrade = { carId, type -> gameEngine.downgradeCarUpgrade(carId, type) },
                    onOpenCarsDlc = {
                        gameEngine.openAssetsWithFilter(com.example.game.assets.AssetPackCategory.CARS)
                    }
                )
            }
            ScreenRoute.SETTINGS -> {
                SettingsScreen(
                    profile = profile,
                    inputMode = inputMode,
                    gamepadName = gamepadName,
                    hasGyroscope = gameEngine.hasGyroscope,
                    telemetry = telemetry,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onUpdateDriverName = { gameEngine.updateDriverName(it) },
                    onUpdateGraphicsSettings = { gameEngine.updateGraphicsSettings(it) },
                    onUpdateControlSettings = { gameEngine.updateControlSettings(it) },
                    onRescanGamepad = { gameEngine.rescanGamepad() },
                    onRecalibrateSensor = { gameEngine.recalibrateSensorCenter() },
                    onSetShowTelemetryOverlay = { gameEngine.setShowTelemetryOverlay(it) },
                    onStartDevTestTrack = { trackId, biome, slopePct ->
                        gameEngine.startDevTestTrack(trackId, biome, slopePct)
                    },
                    onSetDevCredits = { amount -> gameEngine.setDevCredits(amount) },
                    onLockDevMode = { gameEngine.lockDevMode() },
                    onResetCareerProgress = { gameEngine.resetCareerProgress() },
                    installedPacks = installedPacks,
                    loadedPackMapIds = loadedPackMapIds,
                    remoteCatalog = remoteCatalog,
                    assetSyncState = assetSyncState,
                    hasAssetUpdates = hasAssetUpdates,
                    initialAssetsFilter = pendingAssetsFilter,
                    onConsumeInitialAssetsFilter = { gameEngine.clearPendingAssetsFilter() },
                    onUpdateAudioSettings = { gameEngine.updateAudioSettings(it) },
                    onUpdateAssetSettings = { gameEngine.updateAssetSettings(it) },
                    onCheckAssetCatalog = { primary, mirror -> gameEngine.checkAssetCatalog(primary, mirror, silent = false) },
                    onInstallCatalogPack = { packId -> gameEngine.installCatalogPack(packId) },
                    onInstallBatchPacks = { entries -> gameEngine.installBatchCatalogPacks(entries) },
                    onSyncAssetsRemote = { primary, mirror -> gameEngine.syncAssetsFromRemote(primary, mirror) },
                    onCancelAssetSync = { gameEngine.cancelAssetSync() },
                    onImportAssetZip = {
                        zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    },
                    onTogglePackEnabled = { id, enabled -> gameEngine.setPackEnabled(id, enabled) },
                    onDeletePack = { id -> gameEngine.deleteAssetPack(id) },
                    installedMatrixItems = installedMatrixItems,
                    onImportMatrixAsset = {
                        mrfPickerLauncher.launch(arrayOf("*/*"))
                    },
                    onDeleteMatrixAsset = { filename -> gameEngine.deleteMatrixAsset(filename) },
                    onSetEngineMode = { mode -> gameEngine.setEngineMode(mode) }
                )
            }
            ScreenRoute.ABOUT -> {
                AboutScreen(
                    profile = profile,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onUnlockDevMode = { code -> gameEngine.unlockDevMode(code) }
                )
            }
            ScreenRoute.LAN_LOBBY -> {
                LanLobbyScreen(
                    profile = profile,
                    lanState = lanState,
                    loadedPackMapIds = loadedPackMapIds,
                    onBack = { gameEngine.navigateTo(ScreenRoute.MAIN_MENU) },
                    onHostLobby = { gameEngine.hostLanLobby(it) },
                    onSelectTrack = { gameEngine.lanManager.selectHostTrack(it) },
                    onSetAiFill = { gameEngine.lanManager.setAiFill(it) },
                    onStartDiscovery = { gameEngine.startLanDiscovery() },
                    onJoinDiscovered = { gameEngine.joinDiscoveredHost(it) },
                    onJoinManual = { ip, port -> gameEngine.joinLanByIp(ip, port) },
                    onStartRace = { gameEngine.lanManager.broadcastStartRace() },
                    onLeaveLobby = { gameEngine.lanManager.leaveSession() },
                    onOpenMapsDlc = {
                        gameEngine.openAssetsWithFilter(com.example.game.assets.AssetPackCategory.MAPS)
                    }
                )
            }
            ScreenRoute.RACING -> {
                RaceScreenOverlay(gameEngine = gameEngine)
            }
        }

        if (showExitDialog && screen == ScreenRoute.MAIN_MENU) {
            TarmacConfirmDialog(
                title = stringResource(R.string.exit_dialog_title),
                body = stringResource(R.string.exit_dialog_body),
                confirmText = stringResource(R.string.exit_dialog_confirm),
                dismissText = stringResource(R.string.exit_dialog_stay),
                destructive = true,
                confirmTestTag = "exit_dialog_confirm_button",
                dismissTestTag = "exit_dialog_stay_button",
                onConfirm = {
                    showExitDialog = false
                    onExitApp()
                },
                onDismiss = { showExitDialog = false }
            )
        }

        GamepadCursorOverlay(cursorStateFlow = cursorController.state)
    }
}

@Composable
private fun RaceScreenOverlay(gameEngine: GameEngine) {
    val hud by gameEngine.hud.collectAsStateWithLifecycle()
    val mapRecipesById by gameEngine.mapRecipesById.collectAsStateWithLifecycle()
    com.example.ui.hud.CameraLensWeatherOverlay(
        weather = hud.weather,
        speedRatio = (hud.speedKmh.toFloat() / hud.maxSpeedKmh.coerceAtLeast(1)).coerceIn(0f, 1f)
    )
    RaceHudOverlay(
        hud = hud,
        inputManager = gameEngine.inputManager,
        onPauseClick = { gameEngine.togglePause() },
        onRecenterSensor = { gameEngine.recalibrateSensorCenter() },
        mapRecipesById = mapRecipesById
    )
    if (hud.phase == RacePhase.PAUSED) {
        PauseMenuOverlay(
            isLanRace = hud.isLanRace,
            onResume = { gameEngine.togglePause() },
            onRestart = { gameEngine.restartRace() },
            onExitToMenu = { gameEngine.exitToMenu() }
        )
    } else if (hud.phase == RacePhase.FINISHED) {
        PodiumScreenOverlay(
            hud = hud,
            onRaceAgain = { gameEngine.restartRace() },
            onExitToMenu = { gameEngine.exitToMenu() }
        )
    }
}

private class SafeRgbaConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val es3Bit = 0x0040 // EGL_OPENGL_ES3_BIT_KHR
        val preferred = intArrayOf(
            EGL10.EGL_RENDERABLE_TYPE, es3Bit,
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 16,
            EGL10.EGL_NONE
        )
        val fallback = intArrayOf(
            EGL10.EGL_RENDERABLE_TYPE, es3Bit,
            EGL10.EGL_RED_SIZE, 5,
            EGL10.EGL_GREEN_SIZE, 6,
            EGL10.EGL_BLUE_SIZE, 5,
            EGL10.EGL_DEPTH_SIZE, 16,
            EGL10.EGL_NONE
        )
        return findFirstConfig(egl, display, preferred)
            ?: findFirstConfig(egl, display, fallback)
            ?: findFirstConfig(egl, display, intArrayOf(EGL10.EGL_NONE))
            ?: throw IllegalStateException("No compatible EGL config found")
    }

    private fun findFirstConfig(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
        val count = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, null, 0, count) || count[0] <= 0) {
            return null
        }
        val configs = arrayOfNulls<EGLConfig>(count[0])
        if (!egl.eglChooseConfig(display, attribs, configs, count[0], count)) {
            return null
        }
        return configs.firstOrNull()
    }
}
