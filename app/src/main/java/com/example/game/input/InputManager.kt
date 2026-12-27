package com.example.game.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.example.game.model.ControlInput
import com.example.game.model.InputMode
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

    // Touch inputs (driving buttons)
    @Volatile private var touchSteerLeft = false
    @Volatile private var touchSteerRight = false
    @Volatile private var touchThrottle = false
    @Volatile private var touchBrake = false
    @Volatile private var touchHandbrake = false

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
    @Volatile private var lastGamepadEventMs = 0L
    @Volatile private var userDeadzone = 0.14f
    @Volatile private var steeringSensitivity = 1.0f

    fun setOnBackAction(action: (() -> Unit)?) {
        onBackAction = action
    }

    fun updateControlTuning(steeringSensitivity: Float, gamepadDeadzone: Float) {
        this.steeringSensitivity = steeringSensitivity.coerceIn(0.6f, 1.4f)
        this.userDeadzone = gamepadDeadzone.coerceIn(0.05f, 0.30f)
    }

    fun setCursorModeActive(active: Boolean) {
        if (cursorModeActive == active) return
        cursorModeActive = active
        // Prevent held buttons from leaking across driving <-> cursor transitions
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
        if (_inputMode.value != InputMode.TOUCH) {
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
        if (_inputMode.value == InputMode.GAMEPAD) {
            _inputMode.value = InputMode.TOUCH
            clearCursorInputs()
        }
        return false
    }

    fun setTouchControls(
        steerLeft: Boolean = touchSteerLeft,
        steerRight: Boolean = touchSteerRight,
        throttle: Boolean = touchThrottle,
        brake: Boolean = touchBrake,
        handbrake: Boolean = touchHandbrake
    ) {
        touchSteerLeft = steerLeft
        touchSteerRight = steerRight
        touchThrottle = throttle
        touchBrake = brake
        touchHandbrake = handbrake
        if (steerLeft || steerRight || throttle || brake || handbrake) {
            if (_inputMode.value != InputMode.TOUCH) {
                _inputMode.value = InputMode.TOUCH
            }
        }
    }

    fun clearTouchControls() {
        touchSteerLeft = false
        touchSteerRight = false
        touchThrottle = false
        touchBrake = false
        touchHandbrake = false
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

            // Some Bluetooth controllers report D-pad via HAT axes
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
        val touchActive = touchSteerLeft || touchSteerRight || touchThrottle || touchBrake || touchHandbrake
        return if (_inputMode.value == InputMode.GAMEPAD && !touchActive) {
            val dpadSteer = (if (padDpadRight) 1f else 0f) - (if (padDpadLeft) 1f else 0f)
            val rawSteer = if (abs(padSteer) > 0.01f) padSteer else dpadSteer
            ControlInput(
                steer = (rawSteer * steeringSensitivity).coerceIn(-1f, 1f),
                throttle = maxOf(padThrottleAnalog, if (padThrottleDigital) 1f else 0f),
                brake = maxOf(padBrakeAnalog, if (padBrakeDigital) 1f else 0f),
                handbrake = padHandbrake
            )
        } else {
            val rawSteer = (if (touchSteerRight) 1f else 0f) - (if (touchSteerLeft) 1f else 0f)
            ControlInput(
                steer = (rawSteer * steeringSensitivity).coerceIn(-1f, 1f),
                throttle = if (touchThrottle) 1f else 0f,
                brake = if (touchBrake) 1f else 0f,
                handbrake = touchHandbrake
            )
        }
    }

    private fun markGamepadActive(name: String?) {
        lastGamepadEventMs = System.currentTimeMillis()
        if (!name.isNullOrBlank()) {
            _gamepadName.value = name
        }
        if (_inputMode.value != InputMode.GAMEPAD) {
            _inputMode.value = InputMode.GAMEPAD
        }
    }

    private fun applyDeadzone(value: Float, deadzone: Float): Float {
        if (abs(value) <= deadzone) return 0f
        val scaled = (abs(value) - deadzone) / (1f - deadzone)
        return if (value < 0f) -scaled.coerceIn(0f, 1f) else scaled.coerceIn(0f, 1f)
    }
}
