package com.example.game.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.model.CarRenderState
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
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

class GlRaceRenderer(
    private val onAdvanceFrame: (Float) -> RenderSnapshot
) : GLSurfaceView.Renderer {

    private var shader: ShaderProgram? = null
    private var carMeshes: CarMeshSet? = null
    private var garagePlatform: GlMesh? = null
    private val trackMeshes = mutableMapOf<Pair<TrackId, TrackBiome>, GlMesh>()

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val wheelModelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Smooth heading-locked camera state (GL thread only)
    private var camYaw = 0f
    private var camY = 4.35f
    private var camDist = 9.4f
    private var camInitialized = false
    private var lastMode: RenderMode? = null
    private var lastFocusX = 0f
    private var lastFocusZ = 0f
    private var lastFrameTimeNanos: Long = 0L
    private var aspectRatio = 16f / 9f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        // Rebuild cleanly on context recreation
        shader = ShaderProgram()
        carMeshes = ProceduralGeometryFactory.buildCarMeshes()
        garagePlatform = ProceduralGeometryFactory.buildGaragePlatform()
        trackMeshes.clear()
        val initialTrack = TrackId.SUNLINE_OVAL
        val initialBiome = initialTrack.defaultBiome
        trackMeshes[initialTrack to initialBiome] = ProceduralGeometryFactory.buildTrackMesh(
            TrackGenerator.getTrack(initialTrack),
            initialBiome
        )
        camInitialized = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height.coerceAtLeast(1))
        aspectRatio = width.toFloat() / height.coerceAtLeast(1).toFloat()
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

        // Advance physics synchronously locked to hardware VSync before drawing
        val snap = onAdvanceFrame(frameDt)
        val s = shader ?: return
        val cars = carMeshes ?: return

        if (lastMode != snap.mode) {
            camInitialized = false
            lastMode = snap.mode
        }

        s.use()

        when (snap.mode) {
            RenderMode.GARAGE_PREVIEW -> drawGarage(s, cars, snap)
            RenderMode.MENU_ORBIT -> drawWorldScene(s, cars, snap, isMenuOrbit = true, frameDt = frameDt)
            RenderMode.RACE_CHASE -> drawWorldScene(s, cars, snap, isMenuOrbit = false, frameDt = frameDt)
        }
    }

    private fun ensureTrackMesh(trackId: TrackId, biome: TrackBiome): GlMesh {
        return trackMeshes.getOrPut(trackId to biome) {
            ProceduralGeometryFactory.buildTrackMesh(TrackGenerator.getTrack(trackId), biome)
        }
    }

    private fun drawGarage(s: ShaderProgram, cars: CarMeshSet, snap: RenderSnapshot) {
        GLES30.glClearColor(0.06f, 0.085f, 0.115f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.perspectiveM(projMatrix, 0, 42f, aspectRatio, 0.35f, 120f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            0f, 2.55f, 6.45f,
            0f, 0.65f, 0f,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUniform3f(s.uLightDir, 0.48f, 0.80f, 0.56f)
        GLES30.glUniform3f(s.uFogColor, 0.06f, 0.085f, 0.115f)
        GLES30.glUniform1f(s.uFogStart, 20f)
        GLES30.glUniform1f(s.uFogEnd, 65f)

        // Turntable
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, snap.garageYawDeg, 0f, 1f, 0f)
        drawMesh(s, garagePlatform ?: return, modelMatrix, tintArgb = null, brakeGlow = 0f)

        // Preview car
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
            raceProgress = 0f
        )
        drawCar(s, cars, previewCar)
    }

    private fun drawWorldScene(
        s: ShaderProgram,
        cars: CarMeshSet,
        snap: RenderSnapshot,
        isMenuOrbit: Boolean,
        frameDt: Float
    ) {
        val biome = snap.biome
        val sky = biome.sky
        GLES30.glClearColor(sky.r, sky.g, sky.b, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val focusCar = snap.cars.firstOrNull { it.id == snap.focusCarId } ?: snap.cars.firstOrNull()

        val fov = if (isMenuOrbit || focusCar == null) {
            50f
        } else {
            (54f + (kotlin.math.abs(focusCar.speedMps) / 55f) * 10f).coerceIn(54f, 65f)
        }
        Matrix.perspectiveM(projMatrix, 0, fov, aspectRatio, 0.35f, 680f)

        if (isMenuOrbit) {
            val track = TrackGenerator.getTrack(snap.trackId)
            val anchor = track.sampleAt(0).position
            val orbitAngle = snap.menuTimeSec * 0.28f
            val tx = anchor.x + sin(orbitAngle) * 12.5f
            val tz = anchor.z + cos(orbitAngle) * 12.5f - 6.0f
            val ty = anchor.y + 4.8f
            Matrix.setLookAtM(viewMatrix, 0, tx, ty, tz, anchor.x, anchor.y + 0.9f, anchor.z - 5.5f, 0f, 1f, 0f)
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
                // Heading-locked smooth yaw + distance keeps the car rock-steady in the viewport at top speed
                val yawAlpha = 1f - exp(-9.0f * frameDt)
                val heightAlpha = 1f - exp(-10.0f * frameDt)
                val distAlpha = 1f - exp(-5.0f * frameDt)
                camYaw += shortestAngleDiffRad(camYaw, focusCar.headingYaw) * yawAlpha
                camY += (desiredY - camY) * heightAlpha
                camDist += (desiredDist - camDist) * distAlpha
            }

            val cx = focusCar.x - sin(camYaw) * camDist
            val cz = focusCar.z - cos(camYaw) * camDist
            val lookX = focusCar.x + sin(camYaw) * 6.5f
            val lookY = focusCar.y + 1.15f
            val lookZ = focusCar.z + cos(camYaw) * 6.5f
            Matrix.setLookAtM(viewMatrix, 0, cx, camY, cz, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            Matrix.setLookAtM(viewMatrix, 0, 0f, 8f, -16f, 0f, 0f, 10f, 0f, 1f, 0f)
        }

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUniform3f(s.uLightDir, biome.lightX, biome.lightY, biome.lightZ)
        GLES30.glUniform3f(s.uFogColor, sky.r, sky.g, sky.b)
        GLES30.glUniform1f(s.uFogStart, biome.fogStart)
        GLES30.glUniform1f(s.uFogEnd, biome.fogEnd)

        // Track
        Matrix.setIdentityM(modelMatrix, 0)
        drawMesh(s, ensureTrackMesh(snap.trackId, biome), modelMatrix, tintArgb = null, brakeGlow = 0f)

        // Cars (already VSync-interpolated by GameEngine.advanceFrame)
        for (car in snap.cars) {
            drawCar(s, cars, car)
        }
    }

    private fun drawCar(s: ShaderProgram, meshes: CarMeshSet, car: CarRenderState) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, car.x, car.y + 0.04f, car.z)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.headingYaw.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.pitch.toDouble()).toFloat(), 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.roll.toDouble()).toFloat(), 0f, 0f, 1f)

        drawMesh(s, meshes.bodyMesh, modelMatrix, tintArgb = car.bodyColorArgb, brakeGlow = 0f)
        drawMesh(s, meshes.accentMesh, modelMatrix, tintArgb = car.accentColorArgb, brakeGlow = 0f)
        drawMesh(s, meshes.trimMesh, modelMatrix, tintArgb = null, brakeGlow = 0f)
        drawMesh(
            s,
            meshes.brakeLightMesh,
            modelMatrix,
            tintArgb = null,
            brakeGlow = if (car.braking) 0.85f else 0.06f
        )

        // 4 wheels: front steered + all spun
        val wheelSteerDeg = Math.toDegrees(car.wheelSteer.toDouble()).toFloat()
        val wheelSpinDeg = Math.toDegrees(car.wheelSpin.toDouble()).toFloat()
        val corners = arrayOf(
            floatArrayOf(0.95f, 0.38f, 1.24f, 1f),   // Front Left
            floatArrayOf(-0.95f, 0.38f, 1.24f, 1f),  // Front Right
            floatArrayOf(0.96f, 0.38f, -1.26f, 0f),  // Rear Left
            floatArrayOf(-0.96f, 0.38f, -1.26f, 0f)  // Rear Right
        )
        for (c in corners) {
            Matrix.translateM(wheelModelMatrix, 0, modelMatrix, 0, c[0], c[1], c[2])
            if (c[3] > 0.5f) {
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
        brakeGlow: Float
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, model, 0)
        GLES30.glUniformMatrix4fv(s.uMvpMatrix, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(s.uModelMatrix, 1, false, model, 0)
        if (tintArgb != null) {
            val c = colorArgbToFloats(tintArgb)
            GLES30.glUniform4f(s.uTintColor, c[0], c[1], c[2], 1f)
            GLES30.glUniform1f(s.uUseTint, 1f)
        } else {
            GLES30.glUniform1f(s.uUseTint, 0f)
        }
        GLES30.glUniform1f(s.uBrakeGlow, brakeGlow)
        mesh.draw()
    }
}
