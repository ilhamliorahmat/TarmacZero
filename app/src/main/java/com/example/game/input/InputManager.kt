package com.example.game.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.example.game.model.ControlInput
import com.example.game.model.ControlScheme
import com.example.game.model.ControlSettings
import com.example.game.model.InputMode
import com.example.game.model.TouchLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class GamepadCursorInput(
    val moveX: Float = 0f,
    val moveY: Float = 0f,
    val scrollX: Float = 0f,
    val scrollY: Float = 0f,
    val clickHeld: Boolean = false
)

class InputManager(
    private val onPauseToggle: () -> Unit,
    private var onBackAction: (() -> Unit)? = null
) {

    private val _inputMode = MutableStateFlow(InputMode.TOUCH)
    val inputMode: StateFlow<InputMode> = _inputMode.asStateFlow()

    private val _gamepadName = MutableStateFlow<String?>(null)
    val gamepadName: StateFlow<String?> = _gamepadName.asStateFlow()

    // Active pre-decided driving configuration
    @Volatile private var configuredScheme: ControlScheme = ControlScheme.TOUCH
    @Volatile private var configuredTouchLayout: TouchLayout = TouchLayout.LEGACY
    @Volatile private var configuredAutoAccelerate: Boolean = false
    @Volatile private var gyroAvailable: Boolean = false

    // Touch inputs (separate left/right flags prevent multi-touch release conflicts in Split mode)
    @Volatile private var touchSteerLeft = false
    @Volatile private var touchSteerRight = false
    @Volatile private var touchGasRight = false
    @Volatile private var touchGasLeft = false
    @Volatile private var touchBrakeRight = false
    @Volatile private var touchBrakeLeft = false
    @Volatile private var touchDriftRight = false
    @Volatile private var touchDriftLeft = false

    // Sensor steering live state
    @Volatile private var sensorSteer = 0f
    @Volatile private var sensorTiltDeg = 0f

    // Gamepad inputs
    @Volatile private var padSteer = 0f
    @Volatile private var padStickY = 0f
    @Volatile private var padRightStickX = 0f
    @Volatile private var padRightStickY = 0f
    @Volatile private var padThrottleAnalog = 0f
    @Volatile private var padBrakeAnalog = 0f
    @Volatile private var padThrottleDigital = false
    @Volatile private var padBrakeDigital = false
    @Volatile private var padDpadLeft = false
    @Volatile private var padDpadRight = false
    @Volatile private var padDpadUp = false
    @Volatile private var padDpadDown = false
    @Volatile private var padHandbrake = false
    @Volatile private var padCursorClick = false

    @Volatile private var cursorModeActive = false
    @Volatile private var inRaceActive = false
    @Volatile private var lastGamepadEventMs = 0L
    @Volatile private var userDeadzone = 0.14f
    @Volatile private var steeringSensitivity = 1.0f

    fun setOnBackAction(action: (() -> Unit)?) {
        onBackAction = action
    }

    fun setGyroscopeAvailable(available: Boolean) {
        gyroAvailable = available
        syncInputMode()
    }

    fun setInRaceActive(active: Boolean) {
        inRaceActive = active
        if (!active) {
            clearTouchControls()
        }
        syncInputMode()
    }

    fun applyControlSettings(settings: ControlSettings) {
        configuredScheme = settings.scheme
        configuredTouchLayout = settings.touchLayout
        configuredAutoAccelerate = settings.autoAccelerate
        steeringSensitivity = settings.steeringSensitivity.coerceIn(0.6f, 1.4f)
        userDeadzone = settings.gamepadDeadzone.coerceIn(0.05f, 0.30f)
        syncInputMode()
    }

    fun updateControlTuning(steeringSensitivity: Float, gamepadDeadzone: Float) {
        this.steeringSensitivity = steeringSensitivity.coerceIn(0.6f, 1.4f)
        this.userDeadzone = gamepadDeadzone.coerceIn(0.05f, 0.30f)
    }

    fun updateSensorInput(tiltDeg: Float, steer: Float) {
        sensorTiltDeg = tiltDeg
        sensorSteer = steer.coerceIn(-1f, 1f)
    }

    fun currentSensorTiltDeg(): Float = sensorTiltDeg

    fun effectiveControlScheme(): ControlScheme {
        return when (configuredScheme) {
            ControlScheme.SENSOR -> if (gyroAvailable) ControlScheme.SENSOR else ControlScheme.TOUCH
            ControlScheme.GAMEPAD -> ControlScheme.GAMEPAD
            ControlScheme.TOUCH -> ControlScheme.TOUCH
        }
    }

    fun isAutoAccelActive(): Boolean {
        val scheme = effectiveControlScheme()
        return configuredAutoAccelerate &&
            (scheme == ControlScheme.SENSOR || (scheme == ControlScheme.TOUCH && configuredTouchLayout == TouchLayout.SPLIT))
    }

    private fun syncInputMode() {
        val target = when (effectiveControlScheme()) {
            ControlScheme.GAMEPAD -> InputMode.GAMEPAD
            ControlScheme.SENSOR -> InputMode.SENSOR
            ControlScheme.TOUCH -> InputMode.TOUCH
        }
        if (inRaceActive) {
            // In-race driving stays strictly locked to the pre-decided control scheme
            _inputMode.value = target
        } else if (_inputMode.value != target && target != InputMode.TOUCH) {
            _inputMode.value = target
        } else if (_inputMode.value == InputMode.SENSOR && target != InputMode.SENSOR) {
            _inputMode.value = target
        }
    }

    fun setCursorModeActive(active: Boolean) {
        if (cursorModeActive == active) return
        cursorModeActive = active
        if (active) {
            padHandbrake = false
            padThrottleDigital = false
            padBrakeDigital = false
        } else {
            padCursorClick = false
            padRightStickX = 0f
            padRightStickY = 0f
        }
    }

    fun onRealTouchEvent() {
        // Never auto-switch away from the pre-decided control scheme during an active race
        if (inRaceActive) return
        if (_inputMode.value == InputMode.GAMEPAD) {
            _inputMode.value = InputMode.TOUCH
            padCursorClick = false
            padRightStickX = 0f
            padRightStickY = 0f
        }
    }

    fun hasConnectedGamepad(): Boolean {
        val ids = InputDevice.getDeviceIds()
        for (id in ids) {
            val device = InputDevice.getDevice(id) ?: continue
            val sources = device.sources
            val isPad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (isPad && !device.isVirtual) {
                _gamepadName.value = device.name
                return true
            }
        }
        _gamepadName.value = null
        if (!inRaceActive && _inputMode.value == InputMode.GAMEPAD) {
            _inputMode.value = InputMode.TOUCH
            clearCursorInputs()
        }
        return false
    }

    fun setTouchControls(
        steerLeft: Boolean = touchSteerLeft,
        steerRight: Boolean = touchSteerRight,
        throttle: Boolean = touchGasRight,
        brake: Boolean = touchBrakeRight,
        handbrake: Boolean = touchDriftRight
    ) {
        touchSteerLeft = steerLeft
        touchSteerRight = steerRight
        touchGasRight = throttle
        touchBrakeRight = brake
        touchDriftRight = handbrake
    }

    fun setSplitTouchSide(
        isLeftSide: Boolean,
        steer: Boolean? = null,
        gas: Boolean? = null,
        brake: Boolean? = null,
        drift: Boolean? = null
    ) {
        if (isLeftSide) {
            steer?.let { touchSteerLeft = it }
            gas?.let { touchGasLeft = it }
            brake?.let { touchBrakeLeft = it }
            drift?.let { touchDriftLeft = it }
        } else {
            steer?.let { touchSteerRight = it }
            gas?.let { touchGasRight = it }
            brake?.let { touchBrakeRight = it }
            drift?.let { touchDriftRight = it }
        }
    }

    fun clearTouchControls() {
        touchSteerLeft = false
        touchSteerRight = false
        touchGasRight = false
        touchGasLeft = false
        touchBrakeRight = false
        touchBrakeLeft = false
        touchDriftRight = false
        touchDriftLeft = false
    }

    fun clearCursorInputs() {
        padCursorClick = false
        padStickY = 0f
        padRightStickX = 0f
        padRightStickY = 0f
        padDpadUp = false
        padDpadDown = false
    }

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val src = event.source
        if ((src and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK &&
            (src and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD
        ) {
            return false
        }

        if (event.action == MotionEvent.ACTION_MOVE) {
            val baseDz = userDeadzone
            val deadzoneX = event.device?.getMotionRange(MotionEvent.AXIS_X, src)?.flat?.coerceAtLeast(baseDz) ?: baseDz
            val deadzoneY = event.device?.getMotionRange(MotionEvent.AXIS_Y, src)?.flat?.coerceAtLeast(baseDz) ?: baseDz
            val deadzoneRx = event.device?.getMotionRange(MotionEvent.AXIS_Z, src)?.flat?.coerceAtLeast(baseDz) ?: baseDz
            val deadzoneRy = event.device?.getMotionRange(MotionEvent.AXIS_RZ, src)?.flat?.coerceAtLeast(baseDz) ?: baseDz

            padSteer = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_X), deadzoneX)
            padStickY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Y), deadzoneY)
            padRightStickX = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Z), deadzoneRx)
            padRightStickY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_RZ), deadzoneRy)

            val rt = maxOf(
                event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_GAS)
            ).coerceIn(0f, 1f)
            val lt = maxOf(
                event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                event.getAxisValue(MotionEvent.AXIS_BRAKE)
            ).coerceIn(0f, 1f)
            padThrottleAnalog = rt
            padBrakeAnalog = lt

            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            padDpadLeft = hatX < -0.5f
            padDpadRight = hatX > 0.5f
            padDpadUp = hatY < -0.5f
            padDpadDown = hatY > 0.5f

            val moved = abs(padSteer) > 0.05f ||
                abs(padStickY) > 0.05f ||
                abs(padRightStickX) > 0.05f ||
                abs(padRightStickY) > 0.05f ||
                rt > 0.05f || lt > 0.05f ||
                padDpadLeft || padDpadRight || padDpadUp || padDpadDown
            if (moved) {
                markGamepadActive(event.device?.name)
            }
            return true
        }
        return false
    }

    fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val src = event.source
        val isGamepad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (src and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
        if (!isGamepad) return false

        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (!cursorModeActive) {
                    padThrottleDigital = true
                }
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_L1 -> {
                if (!cursorModeActive) {
                    padBrakeDigital = true
                }
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                markGamepadActive(event.device?.name)
                if (cursorModeActive) {
                    padCursorClick = true
                } else {
                    padHandbrake = true
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                markGamepadActive(event.device?.name)
                if (cursorModeActive && event.repeatCount == 0) {
                    onBackAction?.invoke()
                    return true
                }
                return false
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                padDpadLeft = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                padDpadRight = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                padDpadUp = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                padDpadDown = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (event.repeatCount == 0) {
                    markGamepadActive(event.device?.name)
                    onPauseToggle()
                }
                return true
            }
        }
        return false
    }

    fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_R1 -> {
                padThrottleDigital = false
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_L1 -> {
                padBrakeDigital = false
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                padHandbrake = false
                padCursorClick = false
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B -> {
                return cursorModeActive
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                padDpadLeft = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                padDpadRight = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                padDpadUp = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                padDpadDown = false
                return true
            }
        }
        return false
    }

    fun pollCursorInput(): GamepadCursorInput {
        val dpadX = (if (padDpadRight) 1f else 0f) - (if (padDpadLeft) 1f else 0f)
        val dpadY = (if (padDpadDown) 1f else 0f) - (if (padDpadUp) 1f else 0f)
        val moveX = if (abs(padSteer) > 0.01f) padSteer else dpadX
        val moveY = if (abs(padStickY) > 0.01f) padStickY else dpadY
        return GamepadCursorInput(
            moveX = moveX.coerceIn(-1f, 1f),
            moveY = moveY.coerceIn(-1f, 1f),
            scrollX = padRightStickX.coerceIn(-1f, 1f),
            scrollY = padRightStickY.coerceIn(-1f, 1f),
            clickHeld = padCursorClick
        )
    }

    fun pollControlInput(): ControlInput {
        return when (effectiveControlScheme()) {
            ControlScheme.GAMEPAD -> {
                val dpadSteer = (if (padDpadRight) 1f else 0f) - (if (padDpadLeft) 1f else 0f)
                val rawSteer = if (abs(padSteer) > 0.01f) padSteer else dpadSteer
                ControlInput(
                    steer = (rawSteer * steeringSensitivity).coerceIn(-1f, 1f),
                    throttle = maxOf(padThrottleAnalog, if (padThrottleDigital) 1f else 0f),
                    brake = maxOf(padBrakeAnalog, if (padBrakeDigital) 1f else 0f),
                    handbrake = padHandbrake
                )
            }
            ControlScheme.SENSOR -> {
                val manualGas = if (touchGasRight || touchGasLeft) 1f else 0f
                val brake = if (touchBrakeRight || touchBrakeLeft) 1f else 0f
                val drift = touchDriftRight || touchDriftLeft
                val throttle = SensorTiltMath.resolveThrottle(manualGas, brake, configuredAutoAccelerate)
                ControlInput(
                    steer = sensorSteer.coerceIn(-1f, 1f),
                    throttle = throttle,
                    brake = brake,
                    handbrake = drift
                )
            }
            ControlScheme.TOUCH -> {
                val rawSteer = (if (touchSteerRight) 1f else 0f) - (if (touchSteerLeft) 1f else 0f)
                val manualGas = if (touchGasRight || touchGasLeft) 1f else 0f
                val brake = if (touchBrakeRight || touchBrakeLeft) 1f else 0f
                val drift = touchDriftRight || touchDriftLeft
                val useAuto = configuredAutoAccelerate && configuredTouchLayout == TouchLayout.SPLIT
                val throttle = SensorTiltMath.resolveThrottle(manualGas, brake, useAuto)
                ControlInput(
                    steer = (rawSteer * steeringSensitivity).coerceIn(-1f, 1f),
                    throttle = throttle,
                    brake = brake,
                    handbrake = drift
                )
            }
        }
    }

    private fun markGamepadActive(name: String?) {
        lastGamepadEventMs = System.currentTimeMillis()
        if (!name.isNullOrBlank()) {
            _gamepadName.value = name
        }
        // In-race stays locked to pre-decided control scheme; menus can always use gamepad cursor
        if (!inRaceActive && _inputMode.value != InputMode.GAMEPAD) {
            _inputMode.value = InputMode.GAMEPAD
        }
    }

    private fun applyDeadzone(value: Float, deadzone: Float): Float {
        if (abs(value) <= deadzone) return 0f
        val scaled = (abs(value) - deadzone) / (1f - deadzone)
        return if (value < 0f) -scaled.coerceIn(0f, 1f) else scaled.coerceIn(0f, 1f)
    }
}
