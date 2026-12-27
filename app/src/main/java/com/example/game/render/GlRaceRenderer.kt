package com.example.game.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.model.CarRenderState
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
import com.example.game.model.TrackId
import com.example.game.model.colorArgbToFloats
import com.example.game.model.shortestAngleDiffRad
import com.example.game.track.TrackGenerator
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class GlRaceRenderer(
    private val snapshotRef: AtomicReference<RenderSnapshot>
) : GLSurfaceView.Renderer {

    private var shader: ShaderProgram? = null
    private var carMeshes: CarMeshSet? = null
    private var garagePlatform: GlMesh? = null
    private val trackMeshes = mutableMapOf<TrackId, GlMesh>()

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val wheelModelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Smooth camera state (GL thread only)
    private var camX = 0f
    private var camY = 6f
    private var camZ = -12f
    private var lookX = 0f
    private var lookY = 1f
    private var lookZ = 10f
    private var camInitialized = false
    private var lastMode: RenderMode? = null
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
        trackMeshes[TrackId.SUNLINE_OVAL] = ProceduralGeometryFactory.buildTrackMesh(
            TrackGenerator.getTrack(TrackId.SUNLINE_OVAL)
        )
        camInitialized = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height.coerceAtLeast(1))
        aspectRatio = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 56f, aspectRatio, 0.35f, 460f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val snap = snapshotRef.get()
        val s = shader ?: return
        val cars = carMeshes ?: return

        if (lastMode != snap.mode) {
            camInitialized = false
            lastMode = snap.mode
        }

        s.use()

        when (snap.mode) {
            RenderMode.GARAGE_PREVIEW -> drawGarage(s, cars, snap)
            RenderMode.MENU_ORBIT -> drawWorldScene(s, cars, snap, isMenuOrbit = true)
            RenderMode.RACE_CHASE -> drawWorldScene(s, cars, snap, isMenuOrbit = false)
        }
    }

    private fun ensureTrackMesh(trackId: TrackId): GlMesh {
        return trackMeshes.getOrPut(trackId) {
            ProceduralGeometryFactory.buildTrackMesh(TrackGenerator.getTrack(trackId))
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
        isMenuOrbit: Boolean
    ) {
        // Crisp Daylight Asphalt sky & horizon fog
        val skyR = 0.58f
        val skyG = 0.74f
        val skyB = 0.88f
        GLES30.glClearColor(skyR, skyG, skyB, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val nowNanos = System.nanoTime()
        val frameDt = if (lastFrameTimeNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastFrameTimeNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameTimeNanos = nowNanos

        // Smooth sub-frame alpha between previous and latest 60 Hz physics step
        val elapsedSinceSnap = if (snap.snapshotTimeNanos > 0L) {
            ((nowNanos - snap.snapshotTimeNanos) / 16_666_667f).coerceIn(0f, 1f)
        } else {
            0f
        }
        val interpAlpha = if (isMenuOrbit) 1f else (snap.interpAlpha + elapsedSinceSnap).coerceIn(0f, 1f)

        val focusCar = snap.cars.firstOrNull { it.id == snap.focusCarId } ?: snap.cars.firstOrNull()
        val focusInterp = focusCar?.let { interpolateCar(it, interpAlpha) }

        val fov = if (isMenuOrbit || focusInterp == null) {
            50f
        } else {
            (54f + (kotlin.math.abs(focusInterp.speedMps) / 55f) * 10f).coerceIn(54f, 65f)
        }
        Matrix.perspectiveM(projMatrix, 0, fov, aspectRatio, 0.35f, 440f)

        if (isMenuOrbit) {
            val track = TrackGenerator.getTrack(snap.trackId)
            val anchor = track.sampleAt(0).position
            val orbitAngle = snap.menuTimeSec * 0.28f
            val tx = anchor.x + sin(orbitAngle) * 12.5f
            val tz = anchor.z + cos(orbitAngle) * 12.5f - 6.0f
            val ty = anchor.y + 4.8f
            Matrix.setLookAtM(viewMatrix, 0, tx, ty, tz, anchor.x, anchor.y + 0.9f, anchor.z - 5.5f, 0f, 1f, 0f)
        } else if (focusInterp != null) {
            val fx = sin(focusInterp.headingYaw)
            val fz = cos(focusInterp.headingYaw)
            val desiredCamX = focusInterp.x - fx * 9.8f
            val desiredCamY = focusInterp.y + 4.35f
            val desiredCamZ = focusInterp.z - fz * 9.8f

            val desiredLookX = focusInterp.x + fx * 6.5f
            val desiredLookY = focusInterp.y + 1.1f
            val desiredLookZ = focusInterp.z + fz * 6.5f

            if (!camInitialized) {
                camX = desiredCamX
                camY = desiredCamY
                camZ = desiredCamZ
                lookX = desiredLookX
                lookY = desiredLookY
                lookZ = desiredLookZ
                camInitialized = true
            } else {
                // Frame-rate-independent exponential smoothing avoids high-speed jitter
                val posAlpha = 1f - exp(-11.5f * frameDt)
                val lookAlpha = 1f - exp(-18.0f * frameDt)
                camX += (desiredCamX - camX) * posAlpha
                camY += (desiredCamY - camY) * posAlpha
                camZ += (desiredCamZ - camZ) * posAlpha
                lookX += (desiredLookX - lookX) * lookAlpha
                lookY += (desiredLookY - lookY) * lookAlpha
                lookZ += (desiredLookZ - lookZ) * lookAlpha
            }
            Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        } else {
            Matrix.setLookAtM(viewMatrix, 0, 0f, 8f, -16f, 0f, 0f, 10f, 0f, 1f, 0f)
        }

        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUniform3f(s.uLightDir, 0.42f, 0.84f, -0.34f)
        GLES30.glUniform3f(s.uFogColor, skyR, skyG, skyB)
        GLES30.glUniform1f(s.uFogStart, 95f)
        GLES30.glUniform1f(s.uFogEnd, 360f)

        // Track
        Matrix.setIdentityM(modelMatrix, 0)
        drawMesh(s, ensureTrackMesh(snap.trackId), modelMatrix, tintArgb = null, brakeGlow = 0f)

        // Cars (drawn with interpolated sub-frame poses)
        for (car in snap.cars) {
            val drawState = if (isMenuOrbit) car else interpolateCar(car, interpAlpha)
            drawCar(s, cars, drawState)
        }
    }

    private fun interpolateCar(c: CarRenderState, alpha: Float): CarRenderState {
        val a = alpha.coerceIn(0f, 1f)
        val yaw = c.prevHeadingYaw + shortestAngleDiffRad(c.prevHeadingYaw, c.headingYaw) * a
        return c.copy(
            x = c.prevX + (c.x - c.prevX) * a,
            y = c.prevY + (c.y - c.prevY) * a,
            z = c.prevZ + (c.z - c.prevZ) * a,
            headingYaw = yaw,
            pitch = c.prevPitch + (c.pitch - c.prevPitch) * a,
            roll = c.prevRoll + (c.roll - c.prevRoll) * a,
            wheelSpin = c.prevWheelSpin + (c.wheelSpin - c.prevWheelSpin) * a
        )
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
