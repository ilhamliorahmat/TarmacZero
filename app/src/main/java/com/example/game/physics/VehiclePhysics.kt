package com.example.game.physics

import com.example.game.model.ControlInput
import com.example.game.model.UpgradeLevels
import com.example.game.model.normalizeAngleRad
import com.example.game.track.TrackDefinition
import com.example.game.track.TrackGenerator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class VehicleTuning(
    val maxForwardSpeedMps: Float,
    val maxReverseSpeedMps: Float,
    val accelerationMps2: Float,
    val brakeDecelMps2: Float,
    val lateralGrip: Float,
    val steerRateRad: Float
) {
    companion object {
        fun fromUpgrades(upgrades: UpgradeLevels): VehicleTuning {
            val engineLv = upgrades.engine - 1
            val tireLv = upgrades.tires - 1
            val turboLv = upgrades.turbo - 1
            val brakeLv = upgrades.brakes - 1
            return VehicleTuning(
                maxForwardSpeedMps = 45.0f + engineLv * 3.8f,    // 162 km/h -> 217 km/h
                maxReverseSpeedMps = 13.5f,
                accelerationMps2 = 22.0f + turboLv * 2.8f,
                brakeDecelMps2 = 34.0f + brakeLv * 4.5f,
                lateralGrip = 8.4f + tireLv * 1.15f,
                steerRateRad = 2.45f + tireLv * 0.14f
            )
        }

        fun forAi(skillScale: Float): VehicleTuning = VehicleTuning(
            maxForwardSpeedMps = 43.0f * skillScale,
            maxReverseSpeedMps = 10.0f,
            accelerationMps2 = 21.5f * skillScale,
            brakeDecelMps2 = 34.0f,
            lateralGrip = 9.2f,
            steerRateRad = 2.55f
        )
    }
}

class CarPhysicsState(
    val id: Int,
    var name: String,
    var bodyColorArgb: Int,
    var accentColorArgb: Int,
    val isLocalPlayer: Boolean,
    val isAi: Boolean,
    val isRemote: Boolean,
    var tuning: VehicleTuning
) {
    var x: Float = 0f
    var y: Float = 0f
    var z: Float = 0f
    var vx: Float = 0f
    var vz: Float = 0f
    var headingYaw: Float = 0f
    var pitch: Float = 0f
    var roll: Float = 0f
    var wheelSteer: Float = 0f
    var wheelSpin: Float = 0f
    var signedSpeed: Float = 0f
    var braking: Boolean = false
    var drifting: Boolean = false
    var wrongWay: Boolean = false

    // Progress & timing
    var sampleIndex: Int = 0
    var lap: Int = 1
    var lastNormProgress: Float = 0f
    var checkpointMask: Int = 0
    var raceProgress: Float = 0f
    var finished: Boolean = false
    var currentLapElapsedMs: Long = 0L
    var bestLapMs: Long? = null
    var finishTimeMs: Long = 0L

    // Remote interpolation target
    var netTargetX: Float = 0f
    var netTargetY: Float = 0f
    var netTargetZ: Float = 0f
    var netTargetYaw: Float = 0f
    var netTargetSpeed: Float = 0f
    var netTargetSteer: Float = 0f
    var netLastPacketTimeMs: Long = 0L
    var netLastSequence: Int = -1
    var remoteConnected: Boolean = true

    fun resetOnGrid(track: TrackDefinition, slotIndex: Int) {
        val (pos, yaw) = track.gridSpawnPose(slotIndex)
        x = pos.x
        y = pos.y
        z = pos.z
        vx = 0f
        vz = 0f
        headingYaw = yaw
        pitch = 0f
        roll = 0f
        wheelSteer = 0f
        wheelSpin = 0f
        signedSpeed = 0f
        braking = false
        drifting = false
        wrongWay = false
        val proj = track.projectPoint(x, z, null)
        sampleIndex = proj.sampleIndex
        lastNormProgress = proj.normalizedProgress
        lap = 1
        // Grid starts just behind start/finish line; arm finish only after checkpoints 1..3
        checkpointMask = 0
        raceProgress = proj.normalizedProgress - 1f
        if (proj.normalizedProgress < 0.5f) {
            raceProgress = proj.normalizedProgress
        }
        finished = false
        currentLapElapsedMs = 0L
        bestLapMs = null
        finishTimeMs = 0L
        netTargetX = x
        netTargetY = y
        netTargetZ = z
        netTargetYaw = yaw
        netTargetSpeed = 0f
        netTargetSteer = 0f
    }

    fun speedMps(): Float = sqrt(vx * vx + vz * vz)
}

object VehiclePhysics {

    private const val DRAG_COEFF = 0.0042f
    private const val ROLLING_RESIST = 3.2f
    private const val WALL_BOUNCE = 0.28f
    private const val WALL_FRICTION = 0.86f
    private const val MAX_CAR_RADIUS = 1.45f

    fun step(
        car: CarPhysicsState,
        input: ControlInput,
        track: TrackDefinition,
        dt: Float,
        totalRaceMs: Long,
        targetLaps: Int,
        allowMovement: Boolean
    ) {
        if (car.isRemote) {
            stepRemoteInterpolation(car, track, dt)
            return
        }

        val forwardX = sin(car.headingYaw)
        val forwardZ = cos(car.headingYaw)
        val rightX = -forwardZ
        val rightZ = forwardX

        var forwardVel = car.vx * forwardX + car.vz * forwardZ
        var lateralVel = car.vx * rightX + car.vz * rightZ

        val throttle = if (allowMovement && !car.finished) input.throttle.coerceIn(0f, 1f) else 0f
        val brake = if (allowMovement && !car.finished) input.brake.coerceIn(0f, 1f) else if (car.finished) 0.55f else 1f
        val steerInput = if (allowMovement && !car.finished) input.steer.coerceIn(-1f, 1f) else 0f
        val handbrake = allowMovement && !car.finished && input.handbrake

        // Drive acceleration & braking / reverse
        if (throttle > 0.01f) {
            val speedRatio = (abs(forwardVel) / car.tuning.maxForwardSpeedMps).coerceIn(0f, 1.15f)
            val torqueCurve = (1.12f - 0.55f * speedRatio * speedRatio).coerceAtLeast(0.28f)
            forwardVel += car.tuning.accelerationMps2 * throttle * torqueCurve * dt
        }

        var isBraking = false
        if (brake > 0.01f) {
            if (forwardVel > 1.2f) {
                forwardVel -= car.tuning.brakeDecelMps2 * brake * dt
                isBraking = true
            } else {
                forwardVel -= car.tuning.accelerationMps2 * 0.55f * brake * dt
                isBraking = false
            }
        }

        if (handbrake) {
            forwardVel *= (1f - 1.35f * dt).coerceAtLeast(0f)
            isBraking = true
        }

        // Aero drag + rolling resistance
        val drag = DRAG_COEFF * forwardVel * abs(forwardVel)
        forwardVel -= drag * dt
        if (throttle < 0.01f && brake < 0.01f) {
            val sign = if (forwardVel > 0f) 1f else if (forwardVel < 0f) -1f else 0f
            val decel = ROLLING_RESIST * dt
            forwardVel = if (abs(forwardVel) <= decel) 0f else forwardVel - sign * decel
        }

        forwardVel = forwardVel.coerceIn(-car.tuning.maxReverseSpeedMps, car.tuning.maxForwardSpeedMps)

        // Speed-sensitive steering with controlled slip (right steer = negative yaw in RH OpenGL)
        val speedAbs = abs(forwardVel)
        val steerFactor = (speedAbs / 5.5f).coerceIn(0f, 1f)
        val highSpeedDamp = 1f / (1f + speedAbs * 0.022f)
        val dirSign = if (forwardVel >= -0.25f) 1f else -1f
        val driftBoost = if (handbrake) 1.38f else 1f
        val yawDelta = -steerInput * car.tuning.steerRateRad * steerFactor * highSpeedDamp * driftBoost * dirSign * dt
        car.headingYaw = normalizeAngleRad(car.headingYaw + yawDelta)

        // Recompute frame after steering
        val nfx = sin(car.headingYaw)
        val nfz = cos(car.headingYaw)
        val nrx = -nfz
        val nrz = nfx

        // Lateral grip vs handbrake drift slip
        val grip = if (handbrake) car.tuning.lateralGrip * 0.28f else car.tuning.lateralGrip
        val damp = (grip * dt).coerceIn(0f, 1f)
        lateralVel *= (1f - damp)

        // Subtle outward slip kick during high-speed handbrake turn
        if (handbrake && speedAbs > 9f) {
            lateralVel -= steerInput * speedAbs * 0.35f * dt
        }

        val drifting = (abs(lateralVel) > 3.2f && speedAbs > 8f) || (handbrake && speedAbs > 6f)

        car.vx = nfx * forwardVel + nrx * lateralVel
        car.vz = nfz * forwardVel + nrz * lateralVel

        car.x += car.vx * dt
        car.z += car.vz * dt

        // Track projection, elevation, and boundary collision
        val proj = track.projectPoint(car.x, car.z, car.sampleIndex)
        car.sampleIndex = proj.sampleIndex
        val s = proj.sample
        val limit = track.roadHalfWidth - MAX_CAR_RADIUS

        if (abs(proj.lateralOffset) > limit) {
            val side = if (proj.lateralOffset > 0f) 1f else -1f
            val pushBack = abs(proj.lateralOffset) - limit
            car.x -= s.right.x * side * pushBack
            car.z -= s.right.z * side * pushBack

            val vn = car.vx * s.right.x + car.vz * s.right.z
            if (vn * side > 0f) {
                car.vx -= (1f + WALL_BOUNCE) * vn * s.right.x
                car.vz -= (1f + WALL_BOUNCE) * vn * s.right.z
                car.vx *= WALL_FRICTION
                car.vz *= WALL_FRICTION
            }
        }

        // Smooth elevation & slope pitch
        val targetY = TrackGenerator.groundHeightAt(s)
        car.y += (targetY - car.y) * min(1f, 18f * dt)
        val targetPitch = TrackGenerator.slopePitchAt(s, car.headingYaw) +
            (if (isBraking && speedAbs > 3f) 0.045f else if (throttle > 0.2f) -0.032f else 0f)
        val targetRoll = (-steerInput * (speedAbs / car.tuning.maxForwardSpeedMps).coerceIn(0f, 1f) * 0.11f) +
            (lateralVel * -0.008f).coerceIn(-0.08f, 0.08f)

        car.pitch += (targetPitch - car.pitch) * min(1f, 10f * dt)
        car.roll += (targetRoll - car.roll) * min(1f, 10f * dt)

        val targetWheelSteer = -steerInput * 0.48f
        car.wheelSteer += (targetWheelSteer - car.wheelSteer) * min(1f, 14f * dt)
        car.wheelSpin += (forwardVel / 0.36f) * dt

        car.signedSpeed = forwardVel
        car.braking = isBraking
        car.drifting = drifting

        // Wrong-way check
        val headingDot = nfx * s.forward.x + nfz * s.forward.z
        car.wrongWay = allowMovement && !car.finished && speedAbs > 3.5f && headingDot < -0.35f

        // Checkpoint & lap tracking
        if (allowMovement && !car.finished) {
            car.currentLapElapsedMs += (dt * 1000f).toLong()
            updateLapProgress(car, proj.normalizedProgress, totalRaceMs, targetLaps)
        }
    }

    private fun updateLapProgress(
        car: CarPhysicsState,
        normProgress: Float,
        totalRaceMs: Long,
        targetLaps: Int
    ) {
        if (normProgress in 0.20f..0.45f) car.checkpointMask = car.checkpointMask or 1
        if (normProgress in 0.45f..0.72f) car.checkpointMask = car.checkpointMask or 2
        if (normProgress in 0.72f..0.95f) car.checkpointMask = car.checkpointMask or 4

        val crossedFinish = car.lastNormProgress > 0.80f && normProgress < 0.20f
        if (crossedFinish && (car.checkpointMask and 7) == 7) {
            val lapTime = car.currentLapElapsedMs
            if (lapTime > 5_000L) {
                if (car.bestLapMs == null || lapTime < car.bestLapMs!!) {
                    car.bestLapMs = lapTime
                }
            }
            car.currentLapElapsedMs = 0L
            car.checkpointMask = 0
            car.lap += 1
            if (car.lap > targetLaps) {
                car.lap = targetLaps
                car.finished = true
                car.finishTimeMs = totalRaceMs
            }
        }

        car.lastNormProgress = normProgress
        val adjustedNorm = if (car.lap == 1 && (car.checkpointMask and 1) == 0 && normProgress > 0.80f) {
            normProgress - 1f // Starting grid behind finish line
        } else {
            normProgress
        }
        car.raceProgress = if (car.finished) {
            targetLaps + 1f + (1f - car.finishTimeMs / 1_000_000f)
        } else {
            (car.lap - 1) + adjustedNorm
        }
    }

    private fun stepRemoteInterpolation(
        car: CarPhysicsState,
        track: TrackDefinition,
        dt: Float
    ) {
        val posLerp = min(1f, dt * 14f)
        car.x += (car.netTargetX - car.x) * posLerp
        car.y += (car.netTargetY - car.y) * posLerp
        car.z += (car.netTargetZ - car.z) * posLerp

        val yawDiff = normalizeAngleRad(car.netTargetYaw - car.headingYaw)
        car.headingYaw = normalizeAngleRad(car.headingYaw + yawDiff * min(1f, dt * 14f))
        car.signedSpeed += (car.netTargetSpeed - car.signedSpeed) * min(1f, dt * 12f)
        car.wheelSteer += (car.netTargetSteer - car.wheelSteer) * min(1f, dt * 14f)
        car.wheelSpin += (car.signedSpeed / 0.36f) * dt

        val proj = track.projectPoint(car.x, car.z, car.sampleIndex)
        car.sampleIndex = proj.sampleIndex
        val targetPitch = TrackGenerator.slopePitchAt(proj.sample, car.headingYaw)
        car.pitch += (targetPitch - car.pitch) * min(1f, dt * 10f)
        car.roll += (car.wheelSteer * 0.14f - car.roll) * min(1f, dt * 8f)
    }

    /**
     * Gentle car-to-car bump resolution so cars don't ghost completely through each other.
     */
    fun resolveCarCollisions(cars: List<CarPhysicsState>) {
        val minDist = 2.6f
        val minDistSq = minDist * minDist
        for (i in 0 until cars.size) {
            for (j in i + 1 until cars.size) {
                val a = cars[i]
                val b = cars[j]
                if (!a.remoteConnected || !b.remoteConnected) continue
                val dx = b.x - a.x
                val dz = b.z - a.z
                val dSq = dx * dx + dz * dz
                if (dSq in 0.0001f..minDistSq) {
                    val d = sqrt(dSq)
                    val nx = dx / d
                    val nz = dz / d
                    val overlap = (minDist - d) * 0.5f
                    if (!a.isRemote) {
                        a.x -= nx * overlap
                        a.z -= nz * overlap
                        a.vx -= nx * 1.4f
                        a.vz -= nz * 1.4f
                    }
                    if (!b.isRemote) {
                        b.x += nx * overlap
                        b.z += nz * overlap
                        b.vx += nx * 1.4f
                        b.vz += nz * 1.4f
                    }
                }
            }
        }
    }
}
