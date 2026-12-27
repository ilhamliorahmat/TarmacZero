package com.example.game.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import kotlin.math.abs
import kotlin.math.asin

object SensorTiltMath {
    const val DEFAULT_MAX_TILT_DEG = 28f
    const val DEFAULT_DEADZONE_DEG = 2.5f

    /**
     * Converts a raw tilt angle (degrees, positive = turn right) relative to baseline into
     * normalized steering [-1f, 1f], applying deadzone, inversion, and sensitivity.
     */
    fun computeSteerFromTilt(
        rawTiltDeg: Float,
        baselineDeg: Float,
        sensitivity: Float,
        invert: Boolean,
        deadzoneDeg: Float = DEFAULT_DEADZONE_DEG,
        maxTiltDeg: Float = DEFAULT_MAX_TILT_DEG
    ): Float {
        var delta = rawTiltDeg - baselineDeg
        if (abs(delta) <= deadzoneDeg) return 0f
        delta = if (delta > 0f) delta - deadzoneDeg else delta + deadzoneDeg
        val usableRange = (maxTiltDeg - deadzoneDeg).coerceAtLeast(1f)
        val normalized = (delta / usableRange) * sensitivity.coerceIn(0.6f, 1.4f)
        val signed = if (invert) -normalized else normalized
        return signed.coerceIn(-1f, 1f)
    }

    /**
     * Applies brake-cut logic to auto acceleration: brake cuts throttle immediately and
     * throttle returns cleanly once brake is released.
     */
    fun resolveThrottle(
        manualThrottle: Float,
        brake: Float,
        autoAccelerate: Boolean
    ): Float {
        if (!autoAccelerate) return manualThrottle.coerceIn(0f, 1f)
        return if (brake > 0.05f) 0f else 1f
    }
}

class SensorSteeringController(
    context: Context,
    private val onSteerSample: (tiltDeg: Float, steer: Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val displayManager = context.getSystemService(DisplayManager::class.java)

    private val gyroSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gameRotSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val rotSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    val hasGyroscope: Boolean = gyroSensor != null

    private var activeSensor: Sensor? = null
    private var registered = false

    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)

    @Volatile private var sensitivity = 1.0f
    @Volatile private var invert = false
    @Volatile private var baselineDeg = 0f
    @Volatile private var lastTiltDeg = 0f
    @Volatile private var filteredTiltDeg = 0f
    @Volatile private var gyroIntegratedDeg = 0f
    @Volatile private var lastGyroTimeNs = 0L

    fun updateTuning(sensitivity: Float, invert: Boolean) {
        this.sensitivity = sensitivity.coerceIn(0.6f, 1.4f)
        this.invert = invert
    }

    fun recalibrateCenter() {
        baselineDeg = lastTiltDeg
        gyroIntegratedDeg = 0f
        onSteerSample(lastTiltDeg, 0f)
    }

    fun currentTiltDeg(): Float = filteredTiltDeg

    fun start() {
        if (!hasGyroscope || registered || sensorManager == null) return
        val sensor = gameRotSensor ?: rotSensor ?: gyroSensor ?: return
        activeSensor = sensor
        lastGyroTimeNs = 0L
        registered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!registered || sensorManager == null) return
        sensorManager.unregisterListener(this)
        registered = false
        activeSensor = null
        lastGyroTimeNs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val tiltDeg: Float = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val (axisX, axisY) = when (rotation) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
                // Projection of world-up onto remapped screen-right axis stays gimbal-lock free
                val sinTilt = remappedMatrix[6].coerceIn(-1f, 1f)
                Math.toDegrees((-asin(sinTilt)).toDouble()).toFloat()
            }
            Sensor.TYPE_GYROSCOPE -> {
                val ts = event.timestamp
                if (lastGyroTimeNs == 0L) {
                    lastGyroTimeNs = ts
                    return
                }
                val dt = ((ts - lastGyroTimeNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastGyroTimeNs = ts
                val rollRate = when (rotation) {
                    Surface.ROTATION_90 -> event.values[2]
                    Surface.ROTATION_270 -> -event.values[2]
                    else -> event.values[2]
                }
                // Gentle leak back toward center prevents unbounded raw-gyro drift
                gyroIntegratedDeg = (gyroIntegratedDeg + Math.toDegrees((rollRate * dt).toDouble()).toFloat()) * (1f - 0.18f * dt)
                gyroIntegratedDeg.coerceIn(-45f, 45f)
            }
            else -> return
        }

        lastTiltDeg = tiltDeg
        filteredTiltDeg += (tiltDeg - filteredTiltDeg) * 0.25f
        val steer = SensorTiltMath.computeSteerFromTilt(
            rawTiltDeg = filteredTiltDeg,
            baselineDeg = baselineDeg,
            sensitivity = sensitivity,
            invert = invert
        )
        onSteerSample(filteredTiltDeg, steer)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
