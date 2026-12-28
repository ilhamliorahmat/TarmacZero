package com.example.game.physics

import com.example.game.model.ControlInput
import com.example.game.model.normalizeAngleRad
import com.example.game.track.TrackDefinition
import kotlin.math.abs
import kotlin.math.atan2

class CarAiController(
    private val aiSlot: Int,
    private val laneOffsetRatio: Float
) {
    private var baseSkill: Float = 0.90f + (aiSlot % 3) * 0.055f

    fun computeInput(
        car: CarPhysicsState,
        track: TrackDefinition,
        playerRaceProgress: Float?,
        allCars: List<CarPhysicsState>
    ): ControlInput {
        val lookaheadSteps = 7
        val targetSample = track.sampleAt(car.sampleIndex + lookaheadSteps)
        val farSample = track.sampleAt(car.sampleIndex + 16)

        // Keep lateral lane target safely inside road boundaries (no guardrails!)
        var laneOffset = (laneOffsetRatio * (track.roadHalfWidth * 0.36f))
            .coerceIn(-track.roadHalfWidth * 0.45f, track.roadHalfWidth * 0.45f)
        for (other in allCars) {
            if (other.id == car.id) continue
            val dx = other.x - car.x
            val dz = other.z - car.z
            val distSq = dx * dx + dz * dz
            if (distSq < 11f * 11f && other.raceProgress > car.raceProgress) {
                val otherSide = dx * targetSample.right.x + dz * targetSample.right.z
                laneOffset += if (otherSide >= 0f) -1.6f else 1.6f
                laneOffset = laneOffset.coerceIn(-track.roadHalfWidth * 0.52f, track.roadHalfWidth * 0.52f)
                break
            }
        }

        val tx = targetSample.position.x + targetSample.right.x * laneOffset
        val tz = targetSample.position.z + targetSample.right.z * laneOffset
        val desiredYaw = atan2(tx - car.x, tz - car.z)
        val angleError = normalizeAngleRad(desiredYaw - car.headingYaw)

        // In RH OpenGL (+Z forward, -X right), target to right has negative angleError -> +steer turns right
        val steer = (-angleError / 0.52f).coerceIn(-1f, 1f)

        // Rubber-banding subtly keeps pack competitive
        val rubberBand = if (playerRaceProgress != null) {
            val delta = playerRaceProgress - car.raceProgress
            when {
                delta > 0.25f -> 1.10f
                delta > 0.10f -> 1.04f
                delta < -0.25f -> 0.85f
                delta < -0.10f -> 0.93f
                else -> 1.0f
            }
        } else {
            1.0f
        }

        val maxCurvature = maxOf(targetSample.curvature, farSample.curvature)
        val cornerLimitSpeed = when {
            maxCurvature > 0.042f -> 19f
            maxCurvature > 0.028f -> 25f
            maxCurvature > 0.018f -> 32f
            else -> car.tuning.maxForwardSpeedMps * 1.12f
        } * baseSkill * rubberBand

        val speed = car.speedMps()
        val throttle: Float
        val brake: Float
        val handbrake: Boolean

        if (speed > cornerLimitSpeed + 3.5f || abs(angleError) > 0.95f) {
            throttle = 0.0f
            brake = 0.68f
            handbrake = abs(angleError) > 1.05f && speed > 18f
        } else if (speed > cornerLimitSpeed) {
            throttle = 0.35f
            brake = 0.0f
            handbrake = false
        } else {
            throttle = (0.94f * rubberBand).coerceIn(0.65f, 1.0f)
            brake = 0f
            handbrake = false
        }

        return ControlInput(
            steer = steer,
            throttle = throttle,
            brake = brake,
            handbrake = handbrake
        )
    }
}
