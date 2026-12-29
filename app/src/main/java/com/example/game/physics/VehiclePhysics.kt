package com.example.game.physics

import com.example.game.model.CarCatalog
import com.example.game.model.CarSpec
import com.example.game.model.CarUpgradeLevels
import com.example.game.model.ControlInput
import com.example.game.model.ProceduralCarBlueprints
import com.example.game.model.UpgradeLevels
import com.example.game.model.normalizeAngleRad
import com.example.game.track.TrackDefinition
import com.example.game.track.TrackGenerator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class VehicleTuning(
    val maxForwardSpeedMps: Float,
    val maxReverseSpeedMps: Float,
    val accelerationMps2: Float,
    val brakeDecelMps2: Float,
    val lateralGrip: Float,
    val steerRateRad: Float,
    val cornerSpeedBleed: Float = 0f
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
                steerRateRad = 2.45f + tireLv * 0.14f,
                cornerSpeedBleed = 0f
            )
        }

        fun fromCarSpecAndUpgrades(spec: CarSpec, upgrades: CarUpgradeLevels): VehicleTuning {
            val tp = CarCatalog.computeTp(spec, upgrades)
            val tpNorm = ((tp - 400).toFloat() / 1200f).coerceIn(0f, 1.35f)
            return VehicleTuning(
                maxForwardSpeedMps = (41.0f + tpNorm * 20.0f) * spec.topSpeedBias + upgrades.engine * 0.85f,
                maxReverseSpeedMps = 13.5f,
                accelerationMps2 = (18.5f + tpNorm * 13.5f) * spec.accelBias + upgrades.turbo * 0.65f,
                brakeDecelMps2 = (28.0f + tpNorm * 13.0f) * spec.brakeBias + upgrades.brakes * 1.0f,
                lateralGrip = (7.2f + tpNorm * 3.1f) * spec.gripBias + upgrades.tires * 0.42f,
                steerRateRad = (2.25f + tpNorm * 0.55f) * spec.gripBias.coerceIn(0.88f, 1.16f) + upgrades.tires * 0.05f,
                cornerSpeedBleed = spec.cornerSpeedBleed
            )
        }

        fun forAiAtTp(spec: CarSpec, targetTp: Int, skillScale: Float = 1.0f): VehicleTuning {
            val tpNorm = ((targetTp - 400).toFloat() / 1200f).coerceIn(0f, 1.35f)
            return VehicleTuning(
                maxForwardSpeedMps = ((40.5f + tpNorm * 19.5f) * spec.topSpeedBias) * skillScale,
                maxReverseSpeedMps = 10.0f,
                accelerationMps2 = ((18.5f + tpNorm * 13.0f) * spec.accelBias) * skillScale,
                brakeDecelMps2 = (30.0f + tpNorm * 12.0f) * spec.brakeBias,
                lateralGrip = (8.0f + tpNorm * 3.0f) * spec.gripBias,
                steerRateRad = 2.45f + tpNorm * 0.40f,
                cornerSpeedBleed = spec.cornerSpeedBleed * 0.6f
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
    var tuning: VehicleTuning,
    var skinId: String = CarCatalog.STARTER_CAR_ID,
    var tintArgb: Int? = null,
    var skinHull: CarSkinHull = CarSkinHull.STARTER_SKIN_HULL
) {
    var x: Float = 0f
    var y: Float = 0f
    var z: Float = 0f
    var prevX: Float = 0f
    var prevY: Float = 0f
    var prevZ: Float = 0f
    var vx: Float = 0f
    var vz: Float = 0f
    var headingYaw: Float = 0f
    var prevHeadingYaw: Float = 0f
    var pitch: Float = 0f
    var prevPitch: Float = 0f
    var roll: Float = 0f
    var prevRoll: Float = 0f
    var wheelSteer: Float = 0f
    var wheelSpin: Float = 0f
    var prevWheelSpin: Float = 0f
    var signedSpeed: Float = 0f
    var braking: Boolean = false
    var drifting: Boolean = false
    var wrongWay: Boolean = false
    var airborne: Boolean = false
    var onShortcut: Boolean = false
    var activeShortcutIndex: Int = -1
    var shortcutT: Float = 0f
    var activeJumpBadge: String? = null
    var activeSurfaceLabel: String = ""
    var offTrackMeters: Float = 0f
    var offTrackPenaltyPct: Int = 0

    // Progress & timing (Double seconds avoids 60 Hz truncation drift)
    var sampleIndex: Int = 0
    var lap: Int = 1
    var lastNormProgress: Float = 0f
    var checkpointMask: Int = 0
    var raceProgress: Float = 0f
    var finished: Boolean = false
    var currentLapElapsedSec: Double = 0.0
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

    fun capturePrevPose() {
        prevX = x
        prevY = y
        prevZ = z
        prevHeadingYaw = headingYaw
        prevPitch = pitch
        prevRoll = roll
        prevWheelSpin = wheelSpin
    }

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
        airborne = false
        onShortcut = false
        activeShortcutIndex = -1
        shortcutT = 0f
        activeJumpBadge = null
        activeSurfaceLabel = track.samples.firstOrNull()?.surface?.displayName.orEmpty()
        offTrackMeters = 0f
        offTrackPenaltyPct = 0
        capturePrevPose()
        val proj = track.projectPoint(x, z, null)
        sampleIndex = proj.sampleIndex
        lastNormProgress = proj.normalizedProgress
        val gridAnchors = ProceduralCarBlueprints.forCar(skinId).wheelAnchors()
        val halfTr = gridAnchors.firstOrNull()?.x?.let { abs(it) } ?: 0.78f
        val halfWb = gridAnchors.firstOrNull()?.z?.let { abs(it) } ?: 1.26f
        val gridPlane = track.worldSurface.sampleWheelPlane(x, z, yaw, halfTr, halfWb) { wx, wz ->
            max(
                track.worldSurface.heightAt(wx, wz),
                TrackGenerator.groundHeightInterpolated(track, wx, wz, proj.sampleIndex)
            )
        }
        y = gridPlane.centerY
        pitch = gridPlane.pitch
        roll = gridPlane.roll
        lap = 1
        // Grid starts just behind start/finish line; arm finish only after checkpoints 1..3
        checkpointMask = 0
        raceProgress = proj.normalizedProgress - 1f
        if (proj.normalizedProgress < 0.5f) {
            raceProgress = proj.normalizedProgress
        }
        finished = false
        currentLapElapsedSec = 0.0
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
    private const val WALL_BOUNCE = 0.22f
    private const val WALL_SCRAPE_DRAG_PER_SEC = 2.4f
    private const val CAR_BUMP_RESTITUTION = 0.28f
    const val OFF_TRACK_PENALTY_PER_METER = 0.02f
    const val OFF_TRACK_PENALTY_CAP = 0.60f
    const val SHORTCUT_SPEED_MULTIPLIER = 0.95f
    const val SHORTCUT_EXIT_DISTANCE_M = 12.0f
    private const val WORLD_SAFETY_LEASH_M = 120f

    fun offTrackPenaltyFraction(offTrackMeters: Float): Float {
        if (offTrackMeters <= 0f) return 0f
        return (offTrackMeters * OFF_TRACK_PENALTY_PER_METER).coerceIn(0f, OFF_TRACK_PENALTY_CAP)
    }

    fun effectiveSpeedMultiplier(offTrackMeters: Float, onShortcut: Boolean): Float {
        val offMult = 1f - offTrackPenaltyFraction(offTrackMeters)
        val scMult = if (onShortcut) SHORTCUT_SPEED_MULTIPLIER else 1f
        return offMult * scMult
    }

    // Reusable SAT scratch buffers (physics runs under simLock; zero GC allocation)
    private val hullAx = FloatArray(CarSkinHull.MAX_HULL_VERTICES + 4)
    private val hullAz = FloatArray(CarSkinHull.MAX_HULL_VERTICES + 4)
    private val hullBx = FloatArray(CarSkinHull.MAX_HULL_VERTICES + 4)
    private val hullBz = FloatArray(CarSkinHull.MAX_HULL_VERTICES + 4)

    fun step(
        car: CarPhysicsState,
        input: ControlInput,
        track: TrackDefinition,
        dt: Float,
        totalRaceMs: Long,
        targetLaps: Int,
        allowMovement: Boolean
    ) {
        car.capturePrevPose()

        if (car.isRemote) {
            stepRemoteInterpolation(car, track, dt)
            return
        }

        // Hold cars completely still on grid during countdown (never reverse!)
        if (!allowMovement) {
            car.vx = 0f
            car.vz = 0f
            car.signedSpeed = 0f
            car.braking = false
            car.drifting = false
            car.wrongWay = false
            car.wheelSteer *= (1f - min(1f, 12f * dt))
            car.pitch *= (1f - min(1f, 10f * dt))
            car.roll *= (1f - min(1f, 10f * dt))
            return
        }

        val forwardX = sin(car.headingYaw)
        val forwardZ = cos(car.headingYaw)
        val rightX = -forwardZ
        val rightZ = forwardX

        var forwardVel = car.vx * forwardX + car.vz * forwardZ
        var lateralVel = car.vx * rightX + car.vz * rightZ

        val throttle = if (!car.finished) input.throttle.coerceIn(0f, 1f) else 0f
        val brake = if (!car.finished) input.brake.coerceIn(0f, 1f) else 0f
        val steerInput = if (!car.finished) input.steer.coerceIn(-1f, 1f) else 0f
        val handbrake = !car.finished && input.handbrake

        // Drive acceleration & braking / reverse (finished cars brake gently to 0, never reverse)
        var isBraking = false
        if (car.finished) {
            if (forwardVel > 0.1f) {
                forwardVel = max(0f, forwardVel - car.tuning.brakeDecelMps2 * 0.48f * dt)
                isBraking = true
            } else if (forwardVel < -0.1f) {
                forwardVel = min(0f, forwardVel + car.tuning.brakeDecelMps2 * 0.48f * dt)
                isBraking = true
            } else {
                forwardVel = 0f
            }
            lateralVel *= (1f - min(1f, 12f * dt))
        } else {
            if (throttle > 0.01f) {
                val speedRatio = (abs(forwardVel) / car.tuning.maxForwardSpeedMps).coerceIn(0f, 1.15f)
                val torqueCurve = (1.12f - 0.55f * speedRatio * speedRatio).coerceAtLeast(0.28f)
                forwardVel += car.tuning.accelerationMps2 * throttle * torqueCurve * dt
            }

            if (brake > 0.01f) {
                if (forwardVel > 0.8f) {
                    forwardVel = max(0f, forwardVel - car.tuning.brakeDecelMps2 * brake * dt)
                    isBraking = true
                } else {
                    forwardVel -= car.tuning.accelerationMps2 * 0.55f * brake * dt
                    isBraking = false
                }
            }

            if (handbrake) {
                if (abs(forwardVel) > 8f && throttle > 0.25f) {
                    // Asphalt Nitro-style power slide preserves corner entry momentum on throttle
                    forwardVel *= (1f - 0.28f * dt).coerceAtLeast(0f)
                } else {
                    forwardVel *= (1f - 0.72f * dt).coerceAtLeast(0f)
                }
                isBraking = throttle <= 0.25f
            }

            // Aero drag + rolling resistance
            val drag = DRAG_COEFF * forwardVel * abs(forwardVel)
            forwardVel -= drag * dt
            if (throttle < 0.01f && brake < 0.01f) {
                val sign = if (forwardVel > 0f) 1f else if (forwardVel < 0f) -1f else 0f
                val decel = ROLLING_RESIST * dt
                forwardVel = if (abs(forwardVel) <= decel) 0f else forwardVel - sign * decel
            }
        }

        forwardVel = forwardVel.coerceIn(-car.tuning.maxReverseSpeedMps, car.tuning.maxForwardSpeedMps)

        // Speed-sensitive steering with Asphalt Nitro drift authority & counter-steer damping
        val wasDrifting = car.drifting
        val speedAbs = abs(forwardVel)
        val steerFactor = (speedAbs / 5.5f).coerceIn(0f, 1f)
        val highSpeedDamp = 1f / (1f + speedAbs * 0.020f)
        val dirSign = if (forwardVel >= -0.25f) 1f else -1f
        val isPowerSliding = handbrake && speedAbs > 8f && !car.finished
        val isCounterSteering = isPowerSliding && abs(lateralVel) > 2.2f &&
            (steerInput * lateralVel > 0f)
        val driftBoost = when {
            isCounterSteering -> 0.88f
            isPowerSliding -> 1.48f
            handbrake -> 1.24f
            else -> 1f
        }
        val yawDelta = -steerInput * car.tuning.steerRateRad * steerFactor * highSpeedDamp * driftBoost * dirSign * dt
        car.headingYaw = normalizeAngleRad(car.headingYaw + yawDelta)

        // Mild corner bleed for heavy muscle cars (halved during controlled power slides)
        if (!car.finished && car.tuning.cornerSpeedBleed > 0f && abs(steerInput) > 0.15f && forwardVel > 10f) {
            val slideScale = if (isPowerSliding) 0.45f else 1f
            val bleed = car.tuning.cornerSpeedBleed * abs(steerInput) * (forwardVel / 22f) * 14f * slideScale * dt
            forwardVel = max(8f, forwardVel - bleed)
        }

        // Recompute frame after steering
        val nfx = sin(car.headingYaw)
        val nfz = cos(car.headingYaw)
        val nrx = -nfz
        val nrz = nfx

        // Asphalt Nitro lateral slip envelope: locked-in slide, no runaway spin-outs, snappy release
        if (isPowerSliding) {
            val maxSlip = speedAbs * 0.54f
            val targetSlip = (-steerInput * speedAbs * 0.34f).coerceIn(-maxSlip, maxSlip)
            val blendRate = if (isCounterSteering) 7.5f else 5.2f
            lateralVel += (targetSlip - lateralVel) * (blendRate * dt).coerceIn(0f, 1f)
            lateralVel = lateralVel.coerceIn(-maxSlip, maxSlip)
        } else {
            val grip = when {
                handbrake -> car.tuning.lateralGrip * 0.45f
                wasDrifting -> max(car.tuning.lateralGrip * 1.9f, 16.0f)
                else -> car.tuning.lateralGrip
            }
            val damp = (grip * dt).coerceIn(0f, 1f)
            lateralVel *= (1f - damp)
        }

        val drifting = (abs(lateralVel) > 2.8f && speedAbs > 8f) || (handbrake && speedAbs > 6f)

        car.vx = nfx * forwardVel + nrx * lateralVel
        car.vz = nfz * forwardVel + nrz * lateralVel

        car.x += car.vx * dt
        car.z += car.vz * dt

        // Track projection (supports entering/exiting chord shortcuts + free off-track driving without guardrails)
        var effectiveSample: com.example.game.track.TrackSample
        var effectiveNormProgress: Float
        var activeShortcutProj: com.example.game.track.TrackProjection? = null
        var activeShortcut = if (car.onShortcut && car.activeShortcutIndex in track.shortcuts.indices) {
            track.shortcuts[car.activeShortcutIndex]
        } else {
            null
        }

        val mainProj = track.projectPoint(car.x, car.z, car.sampleIndex)
        if (activeShortcut == null && track.shortcuts.isNotEmpty() && !mainProj.sample.inGap) {
            for (sc in track.shortcuts) {
                val scProj = sc.projectPoint(car.x, car.z)
                val scLimit = sc.halfWidth + 2.4f
                val mainEdgeDist = abs(mainProj.lateralOffset)
                if (scProj.distanceSq <= scLimit * scLimit && mainEdgeDist > track.roadHalfWidth * 0.45f) {
                    activeShortcut = sc
                    activeShortcutProj = scProj
                    car.onShortcut = true
                    car.activeShortcutIndex = sc.index
                    break
                }
            }
        }

        var offTrackMeters = 0f
        if (activeShortcut != null) {
            val scProj = activeShortcutProj ?: activeShortcut.projectPoint(car.x, car.z)
            activeShortcutProj = scProj
            val scOff = max(0f, abs(scProj.lateralOffset) - activeShortcut.halfWidth)
            val rejoinedMain = scProj.sample.index >= 8 &&
                scProj.sample.nearShortcutMouth &&
                mainProj.distanceSq < (track.roadHalfWidth * 0.90f).let { it * it }
            if (rejoinedMain || scOff > SHORTCUT_EXIT_DISTANCE_M) {
                // Cleanly exit shortcut when rejoining main road OR drifting > 12m off the shortcut lane
                car.onShortcut = false
                car.activeShortcutIndex = -1
                car.shortcutT = 0f
                activeShortcut = null
                activeShortcutProj = null
                car.sampleIndex = mainProj.sampleIndex
                effectiveSample = mainProj.sample
                effectiveNormProgress = mainProj.normalizedProgress
                offTrackMeters = max(0f, abs(mainProj.lateralOffset) - track.roadHalfWidth)
                if (abs(mainProj.lateralOffset) > WORLD_SAFETY_LEASH_M) {
                    val pushSide = if (mainProj.lateralOffset >= 0f) 1f else -1f
                    val pushBack = abs(mainProj.lateralOffset) - WORLD_SAFETY_LEASH_M
                    car.x -= mainProj.sample.right.x * pushSide * pushBack
                    car.z -= mainProj.sample.right.z * pushSide * pushBack
                }
            } else {
                offTrackMeters = scOff
                car.shortcutT = scProj.normalizedProgress
                car.sampleIndex = track.sampleIndexAtT(scProj.normalizedProgress)
                effectiveSample = scProj.sample
                effectiveNormProgress = scProj.normalizedProgress
            }
        } else {
            car.sampleIndex = mainProj.sampleIndex
            effectiveSample = mainProj.sample
            effectiveNormProgress = mainProj.normalizedProgress
            offTrackMeters = if (effectiveSample.inGap) {
                0f
            } else {
                max(0f, abs(mainProj.lateralOffset) - track.roadHalfWidth)
            }
            // Soft distant world edge leash so players never drive off the ground plane
            if (abs(mainProj.lateralOffset) > WORLD_SAFETY_LEASH_M) {
                val pushSide = if (mainProj.lateralOffset >= 0f) 1f else -1f
                val pushBack = abs(mainProj.lateralOffset) - WORLD_SAFETY_LEASH_M
                car.x -= mainProj.sample.right.x * pushSide * pushBack
                car.z -= mainProj.sample.right.z * pushSide * pushBack
            }
        }

        // Apply smooth distance-based off-track speed penalty (2% per m, capped at 60%) & 5% shortcut penalty
        val penaltyFrac = offTrackPenaltyFraction(offTrackMeters)
        val speedMult = effectiveSpeedMultiplier(offTrackMeters, car.onShortcut)
        val effectiveMaxSpeed = car.tuning.maxForwardSpeedMps * speedMult
        val currentFwdSpeed = car.vx * nfx + car.vz * nfz
        if (!car.finished && currentFwdSpeed > effectiveMaxSpeed) {
            val decelRate = if (offTrackMeters > 0.05f) 4.2f else 3.0f
            val blend = min(1f, decelRate * dt)
            val dampedSpeed = currentFwdSpeed + (effectiveMaxSpeed - currentFwdSpeed) * blend
            val scale = if (currentFwdSpeed > 0.01f) dampedSpeed / currentFwdSpeed else 1f
            car.vx *= scale
            car.vz *= scale
            forwardVel = dampedSpeed
        }
        car.offTrackMeters = offTrackMeters
        car.offTrackPenaltyPct = (penaltyFrac * 100f).roundToInt().coerceIn(0, 60)

        // Jump airborne state & parabolic flight height
        val jump = track.jump
        val inAirGap = !car.onShortcut && jump != null && effectiveSample.inGap
        val onJumpRamp = !car.onShortcut && jump != null && !inAirGap &&
            effectiveSample.t in jump.launchStartT..jump.landEndT

        car.airborne = inAirGap
        car.activeJumpBadge = if (inAirGap || onJumpRamp) jump?.badge else null
        car.activeSurfaceLabel = if (car.onShortcut && activeShortcut != null) {
            activeShortcut.spec.label
        } else if (offTrackMeters > 0.5f) {
            ""
        } else {
            effectiveSample.surface.displayName
        }

        // Unified 4-wheel surface contact grounding on WorldSurface (zero hover, zero underground sinking)
        val worldSurface = track.worldSurface
        val wheelAnchors = ProceduralCarBlueprints.forCar(car.skinId).wheelAnchors()
        val halfTrack = wheelAnchors.firstOrNull()?.x?.let { abs(it) } ?: 0.78f
        val halfWheelbase = wheelAnchors.firstOrNull()?.z?.let { abs(it) } ?: 1.26f

        val targetY: Float
        val targetPitch: Float
        val targetRoll: Float
        if (inAirGap && jump != null) {
            targetY = max(
                worldSurface.heightAt(car.x, car.z),
                effectiveSample.baseY + jump.airborneArcOffsetAt(effectiveSample.t)
            )
            val u = ((effectiveSample.t - jump.gapStartT) / (jump.gapEndT - jump.gapStartT).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            targetPitch = (u - 0.5f) * 0.28f
            targetRoll = car.roll * 0.92f
        } else {
            val blend = (offTrackMeters / 6f).coerceIn(0f, 1f)
            val blendS = blend * blend * (3f - 2f * blend)
            val roadCenterY = if (car.onShortcut && activeShortcut != null && activeShortcutProj != null) {
                activeShortcut.interpolatedHeightAt(car.x, car.z, activeShortcutProj)
            } else {
                TrackGenerator.groundHeightInterpolated(track, car.x, car.z, car.sampleIndex)
            }
            val supportSampler: (Float, Float) -> Float = { wx, wz ->
                val terrainH = worldSurface.heightAt(wx, wz)
                if (blendS >= 0.99f) {
                    terrainH
                } else {
                    val laneY = if (car.onShortcut && activeShortcut != null && activeShortcutProj != null) {
                        activeShortcut.interpolatedHeightAt(wx, wz, activeShortcutProj)
                    } else {
                        TrackGenerator.groundHeightInterpolated(track, wx, wz, car.sampleIndex)
                    }
                    // Blended smoothly into sculpted terrain off-track; never sinks beneath WorldSurface
                    max(terrainH, laneY + (terrainH - laneY) * blendS)
                }
            }
            val plane = worldSurface.sampleWheelPlane(
                x = car.x,
                z = car.z,
                headingYaw = car.headingYaw,
                halfTrack = halfTrack,
                halfWheelbase = halfWheelbase,
                heightSampler = supportSampler
            )
            val laneFloor = if (offTrackMeters <= 0.1f) max(plane.centerY, roadCenterY) else plane.centerY
            targetY = max(laneFloor, worldSurface.heightAt(car.x, car.z))
            targetPitch = plane.pitch +
                (if (isBraking && speedAbs > 3f) 0.036f else if (throttle > 0.2f) -0.024f else 0f)
            targetRoll = plane.roll +
                (-steerInput * (speedAbs / car.tuning.maxForwardSpeedMps).coerceIn(0f, 1f) * 0.09f) +
                (lateralVel * -0.006f).coerceIn(-0.06f, 0.06f)
        }

        val yLerpRate = if (inAirGap) 26f * dt else 22f * dt
        car.y += (targetY - car.y) * min(1f, yLerpRate)
        if (!inAirGap) {
            val minGroundY = worldSurface.heightAt(car.x, car.z)
            if (car.y < minGroundY) car.y = minGroundY
        }

        car.pitch += (targetPitch - car.pitch) * min(1f, 10f * dt)
        car.roll += (targetRoll - car.roll) * min(1f, 12f * dt)

        val targetWheelSteer = -steerInput * 0.48f
        car.wheelSteer += (targetWheelSteer - car.wheelSteer) * min(1f, 14f * dt)
        val twoPi = (Math.PI * 2.0).toFloat()
        car.wheelSpin = (car.wheelSpin + (forwardVel / 0.33f) * dt) % twoPi

        car.signedSpeed = forwardVel
        car.braking = isBraking
        car.drifting = if (inAirGap) false else drifting

        // Wrong-way check (disabled in sandbox testbed so reversing/free tests stay clean)
        val headingDot = nfx * effectiveSample.forward.x + nfz * effectiveSample.forward.z
        car.wrongWay = targetLaps > 0 && !car.finished && speedAbs > 3.5f && headingDot < -0.35f

        // Checkpoint & lap tracking (Double-precision seconds eliminates truncation drift)
        if (!car.finished) {
            car.currentLapElapsedSec += dt.toDouble()
            car.currentLapElapsedMs = (car.currentLapElapsedSec * 1000.0).toLong()
            updateLapProgress(car, effectiveNormProgress, totalRaceMs, targetLaps)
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
            car.currentLapElapsedSec = 0.0
            car.currentLapElapsedMs = 0L
            car.checkpointMask = 0
            car.lap += 1
            if (targetLaps > 0 && car.lap > targetLaps) {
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
        val twoPi = (Math.PI * 2.0).toFloat()
        car.wheelSpin = (car.wheelSpin + (car.signedSpeed / 0.36f) * dt) % twoPi

        val proj = track.projectPoint(car.x, car.z, car.sampleIndex)
        car.sampleIndex = proj.sampleIndex
        val targetPitch = TrackGenerator.slopePitchAt(proj.sample, car.headingYaw)
        car.pitch += (targetPitch - car.pitch) * min(1f, dt * 10f)
        car.roll += (car.wheelSteer * 0.14f - car.roll) * min(1f, dt * 8f)
    }

    /**
     * Clamps a car's actual rotated 3D outer-skin hull flush inside the visible guardrail
     * (`roadHalfWidth + 1.03m`, allowing realistic curb riding).
     */
    fun clampToGuardrail(
        car: CarPhysicsState,
        track: TrackDefinition,
        applyBounce: Boolean = true,
        dt: Float = 1f / 120f,
        cachedProj: com.example.game.track.TrackProjection? = null
    ) {
        val proj = cachedProj ?: track.projectPoint(car.x, car.z, car.sampleIndex)
        car.sampleIndex = proj.sampleIndex
        val s = proj.sample
        if (car.onShortcut || s.inGap || s.nearShortcutMouth) return
        val railLimit = track.roadHalfWidth + CarSkinHull.GUARDRAIL_INNER_OFFSET
        val ext = car.skinHull.lateralExtents(car.headingYaw, s.right.x, s.right.z)
        val minLat = proj.lateralOffset + ext[0]
        val maxLat = proj.lateralOffset + ext[1]

        var pushSide = 0f
        var pushBack = 0f
        if (maxLat > railLimit) {
            pushSide = 1f
            pushBack = maxLat - railLimit
        } else if (minLat < -railLimit) {
            pushSide = -1f
            pushBack = -railLimit - minLat
        }

        if (pushBack > 0f) {
            car.x -= s.right.x * pushSide * pushBack
            car.z -= s.right.z * pushSide * pushBack

            if (applyBounce) {
                val vn = car.vx * s.right.x + car.vz * s.right.z
                if (vn * pushSide > 0f) {
                    // Reflect outward normal velocity only; apply gentle dt-scaled scrape drag along rail tangent.
                    car.vx -= (1f + WALL_BOUNCE) * vn * s.right.x
                    car.vz -= (1f + WALL_BOUNCE) * vn * s.right.z
                    val scrapeDamp = (1f - min(0.18f, WALL_SCRAPE_DRAG_PER_SEC * dt))
                    car.vx *= scrapeDamp
                    car.vz *= scrapeDamp
                }
            }
        }
    }

    /**
     * Exact 2D SAT car-to-car bump resolution using each car's outer 3D-skin convex hull,
     * followed by guardrail re-clamping when [track] is provided so bumps cannot shove cars outside the rail.
     */
    fun resolveCarCollisions(cars: List<CarPhysicsState>, track: TrackDefinition? = null) {
        var anyCollided = false
        for (i in 0 until cars.size) {
            for (j in i + 1 until cars.size) {
                val a = cars[i]
                val b = cars[j]
                if (!a.remoteConnected || !b.remoteConnected) continue
                val dx = b.x - a.x
                val dz = b.z - a.z
                val maxR = a.skinHull.maxRadius + b.skinHull.maxRadius
                if (dx * dx + dz * dz > maxR * maxR) continue

                a.skinHull.writeWorldVertices(a.x, a.z, a.headingYaw, hullAx, hullAz)
                b.skinHull.writeWorldVertices(b.x, b.z, b.headingYaw, hullBx, hullBz)
                val sat = CarSkinHull.testSat(
                    hullAx, hullAz, a.skinHull.count,
                    hullBx, hullBz, b.skinHull.count,
                    a.x, a.z, b.x, b.z
                )
                if (!sat.colliding) continue
                anyCollided = true

                val nx = sat.normalX
                val nz = sat.normalZ
                val aMovable = !a.isRemote
                val bMovable = !b.isRemote
                if (aMovable && bMovable) {
                    val half = sat.depth * 0.5f
                    a.x -= nx * half
                    a.z -= nz * half
                    b.x += nx * half
                    b.z += nz * half
                } else if (aMovable) {
                    a.x -= nx * sat.depth
                    a.z -= nz * sat.depth
                } else if (bMovable) {
                    b.x += nx * sat.depth
                    b.z += nz * sat.depth
                }

                // Velocity-based normal impulse (keeps rubs smooth and head-on shunts physically grounded)
                val relVx = b.vx - a.vx
                val relVz = b.vz - a.vz
                val closingSpeed = relVx * nx + relVz * nz
                if (closingSpeed < 0f) {
                    val invMassSum = (if (aMovable) 1f else 0f) + (if (bMovable) 1f else 0f)
                    if (invMassSum > 0f) {
                        val jImpulse = -(1f + CAR_BUMP_RESTITUTION) * closingSpeed / invMassSum
                        if (aMovable) {
                            a.vx -= nx * jImpulse
                            a.vz -= nz * jImpulse
                        }
                        if (bMovable) {
                            b.vx += nx * jImpulse
                            b.vz += nz * jImpulse
                        }
                    }
                }
            }
        }
        // Guardrails removed: collisions resolve freely without clamping back onto tarmac.
        if (anyCollided && track != null) {
            for (car in cars) {
                if (!car.isRemote && car.remoteConnected) {
                    val p = track.projectPoint(car.x, car.z, car.sampleIndex)
                    car.sampleIndex = p.sampleIndex
                    car.offTrackMeters = max(0f, abs(p.lateralOffset) - track.roadHalfWidth)
                }
            }
        }
    }
}
