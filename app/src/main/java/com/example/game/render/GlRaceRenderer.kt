package com.example.game.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.assets.AssetSlot
import com.example.game.assets.LoadedAssetSnapshot
import com.example.game.model.CarCatalog
import com.example.game.model.CarRenderState
import com.example.game.model.ProceduralCarBlueprint
import com.example.game.model.ProceduralCarBlueprints
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
import com.example.game.model.ShaderTier
import com.example.game.model.TrackBiome
import com.example.game.model.TrackId
import com.example.game.model.colorArgbToFloats
import com.example.game.model.shortestAngleDiffRad
import com.example.game.track.TrackGenerator
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

data class RenderDistanceParams(
    val farClip: Float,
    val fogStart: Float,
    val fogEnd: Float,
    val drawHorizonRing: Boolean
)

object RenderDistanceMath {
    fun compute(
        baseFarClip: Float,
        biomeFogStart: Float,
        biomeFogEnd: Float,
        renderDistanceScale: Float,
        isSandbox: Boolean
    ): RenderDistanceParams {
        val scale = renderDistanceScale.coerceIn(0.35f, 1.0f)
        val minFar = if (isSandbox) 220f else 140f
        val farClip = (baseFarClip * scale).coerceIn(minFar, baseFarClip.coerceAtLeast(minFar))
        val effectiveFogEnd = minOf(farClip * 0.94f, biomeFogEnd * (0.45f + scale * 0.55f)).coerceAtLeast(minFar * 0.72f)
        val effectiveFogStart = minOf(effectiveFogEnd - 25f, biomeFogStart * scale).coerceAtLeast(24f)
        return RenderDistanceParams(
            farClip = farClip,
            fogStart = effectiveFogStart,
            fogEnd = effectiveFogEnd,
            drawHorizonRing = scale >= 0.55f
        )
    }
}

data class RendererTelemetrySample(
    val fps: Int,
    val frameTimeMs: Float,
    val glRenderer: String,
    val maxMsaaSamples: Int,
    val activeMsaaSamples: Int,
    val msaaFallbackActive: Boolean,
    val renderWidthPx: Int,
    val renderHeightPx: Int,
    val farClipM: Float,
    val fogStartM: Float,
    val fogEndM: Float,
    val horizonRingDrawn: Boolean,
    val shaderTier: ShaderTier
)

class GlRaceRenderer(
    private val onAdvanceFrame: (Float) -> RenderSnapshot,
    private val onTelemetrySample: (RendererTelemetrySample) -> Unit = {}
) : GLSurfaceView.Renderer {

    private var shader: ShaderProgram? = null
    private val carMeshesById = mutableMapOf<String, CarMeshSet>()
    private var lastCarBlueprintRevision: Int = -1
    private var activeCarBlueprints: Map<String, ProceduralCarBlueprint> = emptyMap()
    private var garagePlatform: GlMesh? = null
    private val trackMeshes = mutableMapOf<Triple<TrackId, TrackBiome, Int>, TrackMeshBundle>()
    private val offscreenTarget = OffscreenRenderTarget()
    private val weatherRenderer = WeatherEffectRenderer()
    private var importedAssets: ImportedAssetGpuSet? = null
    private var weatherTimeSec = 0f

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val wheelModelMatrix = FloatArray(16)
    private val propModelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Smooth heading-locked camera state (GL thread only)
    private var camYaw = 0f
    private var camY = 4.35f
    private var camDist = 9.4f
    private var camPosX = 0f
    private var camPosY = 4.35f
    private var camPosZ = -9.4f
    private var camInitialized = false
    private var lastMode: RenderMode? = null
    private var lastFocusX = 0f
    private var lastFocusZ = 0f
    private var lastFrameTimeNanos: Long = 0L
    private var aspectRatio = 16f / 9f
    private var surfaceWidth = 1280
    private var surfaceHeight = 720
    private var glRendererName = "Unknown"

    // Rolling FPS sampler
    private var fpsAccumSec = 0f
    private var fpsFrameCount = 0
    private var lastReportedFps = 60
    private var lastReportedFrameMs = 16.6f
    private var lastFarClip = 680f
    private var lastFogStart = 120f
    private var lastFogEnd = 460f
    private var lastHorizonDrawn = true

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        glRendererName = GLES30.glGetString(GLES30.GL_RENDERER)?.take(42) ?: "Unknown"
        offscreenTarget.resetForNewContext()
        offscreenTarget.queryHardwareCapabilities()

        shader = ShaderProgram()
        weatherRenderer.initGl()
        carMeshesById.values.forEach { it.release() }
        carMeshesById.clear()
        lastCarBlueprintRevision = -1
        garagePlatform = ProceduralGeometryFactory.buildGaragePlatform()
        importedAssets?.release()
        importedAssets = null
        trackMeshes.values.forEach { it.release() }
        trackMeshes.clear()
        val initialTrack = TrackId.HIGHLAND
        val initialBiome = initialTrack.defaultBiome
        trackMeshes[Triple(initialTrack, initialBiome, -1)] = ProceduralGeometryFactory.buildTrackMesh(
            TrackGenerator.getTrack(initialTrack),
            initialBiome
        )
        camInitialized = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        aspectRatio = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 56f, aspectRatio, 0.35f, 680f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNanos = System.nanoTime()
        val frameDt = if (lastFrameTimeNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastFrameTimeNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameTimeNanos = nowNanos

        val snap = onAdvanceFrame(frameDt)
        val s = shader ?: return
        if (!s.isValid) return
        val gfx = snap.graphics

        syncImportedAssetsIfNeeded(snap.assets)

        if (lastMode != snap.mode) {
            camInitialized = false
            lastMode = snap.mode
        }

        offscreenTarget.prepareAndBind(
            surfW = surfaceWidth,
            surfH = surfaceHeight,
            resolutionScale = gfx.resolutionScale,
            requestedSamples = gfx.msaaLevel.samples
        )

        s.use()
        GLES30.glUniform1f(s.uShaderTier, gfx.shaderTier.index.toFloat())
        GLES30.glUniform1f(s.uFogEnabled, if (gfx.fogEnabled) 1f else 0f)
        GLES30.glUniform1f(s.uGlowEnabled, if (gfx.glowEffectsEnabled) 1f else 0f)

        when (snap.mode) {
            RenderMode.GARAGE_PREVIEW -> drawGarage(s, snap)
            RenderMode.MENU_ORBIT -> drawWorldScene(s, snap, isMenuOrbit = true, frameDt = frameDt)
            RenderMode.RACE_CHASE -> drawWorldScene(s, snap, isMenuOrbit = false, frameDt = frameDt)
        }

        offscreenTarget.finishAndBlitToScreen()

        // Report rolling telemetry roughly twice per second
        fpsAccumSec += frameDt
        fpsFrameCount++
        if (fpsAccumSec >= 0.45f) {
            lastReportedFps = (fpsFrameCount / fpsAccumSec).toInt().coerceAtLeast(1)
            lastReportedFrameMs = (fpsAccumSec / fpsFrameCount) * 1000f
            fpsAccumSec = 0f
            fpsFrameCount = 0
            onTelemetrySample(
                RendererTelemetrySample(
                    fps = lastReportedFps,
                    frameTimeMs = lastReportedFrameMs,
                    glRenderer = glRendererName,
                    maxMsaaSamples = offscreenTarget.maxSupportedSamples,
                    activeMsaaSamples = offscreenTarget.activeSamples,
                    msaaFallbackActive = offscreenTarget.msaaFallbackActive,
                    renderWidthPx = offscreenTarget.renderWidth,
                    renderHeightPx = offscreenTarget.renderHeight,
                    farClipM = lastFarClip,
                    fogStartM = lastFogStart,
                    fogEndM = lastFogEnd,
                    horizonRingDrawn = lastHorizonDrawn,
                    shaderTier = gfx.shaderTier
                )
            )
        }
    }

    private fun ensureTrackMesh(
        trackId: TrackId,
        biome: TrackBiome,
        dlcRecipes: Map<String, com.example.game.model.TrackRecipe>,
        slopePct: Float?
    ): TrackMeshBundle {
        val slopeKey = slopePct?.let { (it.coerceIn(5f, 40f) * 10f).toInt() } ?: -1
        return trackMeshes.getOrPut(Triple(trackId, biome, slopeKey)) {
            ProceduralGeometryFactory.buildTrackMesh(
                TrackGenerator.getTrack(trackId, dlcRecipes, slopePct),
                biome
            )
        }
    }

    private fun syncImportedAssetsIfNeeded(snapshot: LoadedAssetSnapshot) {
        val currentRev = importedAssets?.revision ?: -1
        if (snapshot.revision != currentRev) {
            importedAssets?.release()
            importedAssets = if (snapshot.textures.isEmpty()) {
                ImportedAssetGpuSet(snapshot.revision, emptyMap())
            } else {
                ImportedAssetGpuSet.upload(snapshot)
            }
        }
        if (snapshot.revision != lastCarBlueprintRevision) {
            carMeshesById.values.forEach { it.release() }
            carMeshesById.clear()
            // Also evict non-built-in track meshes when DLC packs reload
            val iter = trackMeshes.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (!entry.key.first.isBuiltIn) {
                    entry.value.release()
                    iter.remove()
                }
            }
            activeCarBlueprints = snapshot.carBlueprintsById
            lastCarBlueprintRevision = snapshot.revision
        }
    }

    private fun carMeshFor(carId: String): Pair<CarMeshSet, ProceduralCarBlueprint> {
        val bp = ProceduralCarBlueprints.forCar(carId, activeCarBlueprints)
        val mesh = carMeshesById.getOrPut(carId) {
            ProceduralCarBuilder.buildRaw(bp).toGlMeshSet()
        }
        return mesh to bp
    }

    private fun drawGarage(s: ShaderProgram, snap: RenderSnapshot) {
        GLES30.glClearColor(0.06f, 0.085f, 0.115f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.perspectiveM(projMatrix, 0, 42f, aspectRatio, 0.35f, 120f)
        camPosX = 0f
        camPosY = 2.55f
        camPosZ = 6.45f
        Matrix.setLookAtM(
            viewMatrix, 0,
            camPosX, camPosY, camPosZ,
            0f, 0.65f, 0f,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUniform3f(s.uLightDir, 0.48f, 0.80f, 0.56f)
        GLES30.glUniform3f(s.uCameraPos, camPosX, camPosY, camPosZ)
        GLES30.glUniform3f(s.uFogColor, 0.06f, 0.085f, 0.115f)
        GLES30.glUniform1f(s.uFogStart, 20f)
        GLES30.glUniform1f(s.uFogEnd, 65f)
        lastFarClip = 120f
        lastFogStart = 20f
        lastFogEnd = 65f
        lastHorizonDrawn = false

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, snap.garageYawDeg, 0f, 1f, 0f)
        drawMesh(s, garagePlatform ?: return, modelMatrix, tintArgb = null, brakeGlow = 0f)

        val previewCar = CarRenderState(
            id = 0,
            name = "Preview",
            bodyColorArgb = snap.garageBodyColorArgb,
            accentColorArgb = snap.garageAccentColorArgb,
            x = 0f,
            y = 0f,
            z = 0f,
            headingYaw = Math.toRadians(snap.garageYawDeg.toDouble()).toFloat(),
            pitch = 0f,
            roll = 0f,
            wheelSteer = 0.22f,
            wheelSpin = 0f,
            speedMps = 0f,
            braking = false,
            drifting = false,
            isLocalPlayer = true,
            isRemote = false,
            lap = 1,
            raceProgress = 0f,
            skinId = snap.garageCarId,
            tintArgb = snap.garageTintArgb
        )
        drawCar(s, previewCar)
    }

    private fun drawWorldScene(
        s: ShaderProgram,
        snap: RenderSnapshot,
        isMenuOrbit: Boolean,
        frameDt: Float
    ) {
        val biome = snap.biome
        val sky = biome.sky
        val gfx = snap.graphics
        GLES30.glClearColor(sky.r, sky.g, sky.b, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val trackBundle = ensureTrackMesh(snap.trackId, biome, snap.assets.mapRecipesById, snap.slopePct)
        val weather = snap.weather
        val distParams = RenderDistanceMath.compute(
            baseFarClip = trackBundle.recommendedFarClip,
            biomeFogStart = biome.fogStart * weather.fogStartScale,
            biomeFogEnd = biome.fogEnd * weather.fogEndScale,
            renderDistanceScale = gfx.renderDistance,
            isSandbox = snap.trackId.isSandbox
        )
        lastFarClip = distParams.farClip
        lastFogStart = distParams.fogStart
        lastFogEnd = distParams.fogEnd
        lastHorizonDrawn = distParams.drawHorizonRing

        val focusCar = snap.cars.firstOrNull { it.id == snap.focusCarId } ?: snap.cars.firstOrNull()
        val fov = if (isMenuOrbit || focusCar == null) {
            50f
        } else if (gfx.speedFovEnabled) {
            (54f + (kotlin.math.abs(focusCar.speedMps) / 55f) * 10f).coerceIn(54f, 65f)
        } else {
            55f
        }
        Matrix.perspectiveM(projMatrix, 0, fov, aspectRatio, 0.35f, distParams.farClip)

        if (isMenuOrbit) {
            val track = TrackGenerator.getTrack(snap.trackId, snap.assets.mapRecipesById, snap.slopePct)
            val anchor = track.sampleAt(0).position
            val orbitAngle = snap.menuTimeSec * 0.28f
            camPosX = anchor.x + sin(orbitAngle) * 12.5f
            camPosZ = anchor.z + cos(orbitAngle) * 12.5f - 6.0f
            camPosY = anchor.y + 4.8f
            Matrix.setLookAtM(viewMatrix, 0, camPosX, camPosY, camPosZ, anchor.x, anchor.y + 0.9f, anchor.z - 5.5f, 0f, 1f, 0f)
        } else if (focusCar != null) {
            val dxJump = focusCar.x - lastFocusX
            val dzJump = focusCar.z - lastFocusZ
            val teleported = dxJump * dxJump + dzJump * dzJump > 25f
            lastFocusX = focusCar.x
            lastFocusZ = focusCar.z

            val speedRatio = (kotlin.math.abs(focusCar.speedMps) / 55f).coerceIn(0f, 1f)
            val desiredDist = 9.0f + speedRatio * 1.45f
            val desiredY = focusCar.y + 4.25f

            if (!camInitialized || teleported) {
                camYaw = focusCar.headingYaw
                camY = desiredY
                camDist = desiredDist
                camInitialized = true
            } else {
                val yawAlpha = 1f - exp(-9.0f * frameDt)
                val heightAlpha = 1f - exp(-10.0f * frameDt)
                val distAlpha = 1f - exp(-5.0f * frameDt)
                camYaw += shortestAngleDiffRad(camYaw, focusCar.headingYaw) * yawAlpha
                camY += (desiredY - camY) * heightAlpha
                camDist += (desiredDist - camDist) * distAlpha
            }

            camPosX = focusCar.x - sin(camYaw) * camDist
            camPosY = camY
            camPosZ = focusCar.z - cos(camYaw) * camDist
            val lookX = focusCar.x + sin(camYaw) * 6.5f
            val lookY = focusCar.y + 1.15f
            val lookZ = focusCar.z + cos(camYaw) * 6.5f
            Matrix.setLookAtM(viewMatrix, 0, camPosX, camPosY, camPosZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            camPosX = 0f
            camPosY = 8f
            camPosZ = -16f
            Matrix.setLookAtM(viewMatrix, 0, camPosX, camPosY, camPosZ, 0f, 0f, 10f, 0f, 1f, 0f)
        }

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUniform3f(s.uLightDir, biome.lightX, biome.lightY, biome.lightZ)
        GLES30.glUniform3f(s.uCameraPos, camPosX, camPosY, camPosZ)
        GLES30.glUniform3f(s.uFogColor, sky.r, sky.g, sky.b)
        GLES30.glUniform1f(s.uFogStart, distParams.fogStart)
        GLES30.glUniform1f(s.uFogEnd, distParams.fogEnd)

        // Distance-culled chunked road & track geometry
        Matrix.setIdentityM(modelMatrix, 0)
        val asphaltTex = importedAssets?.textures?.get(AssetSlot.ASPHALT_TEX)
        val chunkFar = distParams.farClip
        for (chunk in trackBundle.roadChunks) {
            val dx = chunk.centerX - camPosX
            val dz = chunk.centerZ - camPosZ
            val limit = chunkFar + chunk.radius
            if (dx * dx + dz * dz > limit * limit) continue
            drawMesh(
                s,
                chunk.mesh,
                modelMatrix,
                tintArgb = if (asphaltTex != null && !snap.trackId.isEndurance) 0xFFFFFFFF.toInt() else null,
                brakeGlow = 0f,
                texture = if (snap.trackId.isEndurance) null else asphaltTex
            )
        }

        // Ground slab (snapped in UV-tile multiples around camera on huge loops so texture never swims)
        val groundTex = importedAssets?.textures?.get(AssetSlot.GROUND_TEX)
        Matrix.setIdentityM(modelMatrix, 0)
        if (trackBundle.isLargeLoop) {
            val tile = 28f
            val snapX = kotlin.math.floor((camPosX / tile).toDouble()).toFloat() * tile
            val snapZ = kotlin.math.floor((camPosZ / tile).toDouble()).toFloat() * tile
            Matrix.translateM(modelMatrix, 0, snapX, 0f, snapZ)
        }
        drawMesh(
            s,
            trackBundle.groundMesh,
            modelMatrix,
            tintArgb = if (groundTex != null) 0xFFD8DDD6.toInt() else null,
            brakeGlow = 0f,
            texture = groundTex
        )

        Matrix.setIdentityM(modelMatrix, 0)
        for (chunk in trackBundle.mainChunks) {
            val dx = chunk.centerX - camPosX
            val dz = chunk.centerZ - camPosZ
            val limit = chunkFar + chunk.radius
            if (dx * dx + dz * dz > limit * limit) continue
            drawMesh(s, chunk.mesh, modelMatrix, tintArgb = null, brakeGlow = 0f)
        }

        // Distance-culled trackside procedural props
        val propLimit = (distParams.fogEnd + 85f).coerceAtMost(chunkFar + 40f)
        val propLimitSq = propLimit * propLimit
        for (anchor in trackBundle.propAnchors) {
            val dx = anchor.x - camPosX
            val dz = anchor.z - camPosZ
            if (dx * dx + dz * dz > propLimitSq) continue
            Matrix.setIdentityM(propModelMatrix, 0)
            Matrix.translateM(propModelMatrix, 0, anchor.x, anchor.y, anchor.z)
            Matrix.rotateM(propModelMatrix, 0, anchor.yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(propModelMatrix, 0, anchor.scale, anchor.scale, anchor.scale)

            val propMesh = when (anchor.slot) {
                AssetSlot.TREE -> trackBundle.treeFallbackMesh
                AssetSlot.ROCK -> trackBundle.rockFallbackMesh
                AssetSlot.PYLON -> trackBundle.pylonFallbackMesh
                AssetSlot.GRANDSTAND -> trackBundle.grandstandFallbackMesh
                else -> null
            }
            if (propMesh != null) {
                drawMesh(s, propMesh, propModelMatrix, tintArgb = null, brakeGlow = 0f)
            }
        }

        // Distant mountain ring (camera-centered on huge endurance loops)
        if (distParams.drawHorizonRing) {
            Matrix.setIdentityM(modelMatrix, 0)
            if (trackBundle.isLargeLoop) {
                Matrix.translateM(modelMatrix, 0, camPosX, 0f, camPosZ)
            }
            drawMesh(s, trackBundle.horizonRingMesh, modelMatrix, tintArgb = null, brakeGlow = 0f)
        }

        for (car in snap.cars) {
            drawCar(s, car)
        }

        weatherTimeSec += frameDt
        if (weatherTimeSec > 10_000f) weatherTimeSec -= 10_000f
        weatherRenderer.draw(vpMatrix, camPosX, camPosY, camPosZ, weather, weatherTimeSec)
    }

    private fun drawCar(s: ShaderProgram, car: CarRenderState) {
        val (meshes, bp) = carMeshFor(car.skinId)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, car.x, car.y + 0.04f, car.z)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.headingYaw.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.pitch.toDouble()).toFloat(), 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.roll.toDouble()).toFloat(), 0f, 0f, 1f)

        val bodyColor = if (car.skinId == CarCatalog.STARTER_CAR_ID) {
            car.bodyColorArgb
        } else {
            car.tintArgb ?: car.bodyColorArgb
        }
        drawMesh(s, meshes.bodyMesh, modelMatrix, tintArgb = bodyColor, brakeGlow = 0f)
        drawMesh(s, meshes.accentMesh, modelMatrix, tintArgb = car.accentColorArgb, brakeGlow = 0f)
        drawMesh(s, meshes.trimMesh, modelMatrix, tintArgb = null, brakeGlow = 0f)
        drawMesh(
            s,
            meshes.brakeLightMesh,
            modelMatrix,
            tintArgb = null,
            brakeGlow = if (car.braking) 0.85f else 0.06f
        )

        val wheelSteerDeg = Math.toDegrees(car.wheelSteer.toDouble()).toFloat()
        val wheelSpinDeg = Math.toDegrees(car.wheelSpin.toDouble()).toFloat()
        for (a in bp.wheelAnchors()) {
            Matrix.translateM(wheelModelMatrix, 0, modelMatrix, 0, a.x, a.y, a.z)
            if (a.isFront) {
                Matrix.rotateM(wheelModelMatrix, 0, wheelSteerDeg, 0f, 1f, 0f)
            }
            Matrix.rotateM(wheelModelMatrix, 0, wheelSpinDeg, 1f, 0f, 0f)
            drawMesh(s, meshes.wheelMesh, wheelModelMatrix, tintArgb = null, brakeGlow = 0f)
        }
    }

    private fun drawMesh(
        s: ShaderProgram,
        mesh: GlMesh,
        model: FloatArray,
        tintArgb: Int?,
        brakeGlow: Float,
        texture: GlTexture2D? = null,
        roughness: Float = 0.55f,
        metallic: Float = 0.08f,
        tintStrength: Float = 1f
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        GLES30.glUniformMatrix4fv(s.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(s.uModelMatrix, 1, false, model, 0)
        if (tintArgb != null && tintStrength > 0.001f) {
            val c = colorArgbToFloats(tintArgb)
            GLES30.glUniform4f(s.uTintColor, c[0], c[1], c[2], 1f)
            GLES30.glUniform1f(s.uUseTint, tintStrength.coerceIn(0f, 1f))
        } else {
            GLES30.glUniform1f(s.uUseTint, 0f)
        }
        if (texture != null) {
            texture.bind(0)
            GLES30.glUniform1f(s.uUseTexture, 1f)
        } else {
            GLES30.glUniform1f(s.uUseTexture, 0f)
        }
        GLES30.glUniform1f(s.uRoughness, roughness)
        GLES30.glUniform1f(s.uMetallic, metallic)
        GLES30.glUniform1f(s.uBrakeGlow, brakeGlow)
        mesh.draw()
    }
}
