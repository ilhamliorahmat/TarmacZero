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

class InputManager(private val onPauseToggle: () -> Unit) {

    private val _inputMode = MutableStateFlow(InputMode.TOUCH)
    val inputMode: StateFlow<InputMode> = _inputMode.asStateFlow()

    private val _gamepadName = MutableStateFlow<String?>(null)
    val gamepadName: StateFlow<String?> = _gamepadName.asStateFlow()

    // Touch inputs
    @Volatile private var touchSteerLeft = false
    @Volatile private var touchSteerRight = false
    @Volatile private var touchThrottle = false
    @Volatile private var touchBrake = false
    @Volatile private var touchHandbrake = false

    // Gamepad inputs
    @Volatile private var padSteer = 0f
    @Volatile private var padThrottleAnalog = 0f
    @Volatile private var padBrakeAnalog = 0f
    @Volatile private var padThrottleDigital = false
    @Volatile private var padBrakeDigital = false
    @Volatile private var padDpadLeft = false
    @Volatile private var padDpadRight = false
    @Volatile private var padHandbrake = false

    @Volatile private var lastGamepadEventMs = 0L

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

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val src = event.source
        if ((src and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK &&
            (src and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD
        ) {
            return false
        }

        if (event.action == MotionEvent.ACTION_MOVE) {
            val rawX = event.getAxisValue(MotionEvent.AXIS_X)
            val deadzone = event.device?.getMotionRange(MotionEvent.AXIS_X, src)?.flat?.coerceAtLeast(0.12f) ?: 0.14f
            padSteer = applyDeadzone(rawX, deadzone)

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
            padDpadLeft = hatX < -0.5f
            padDpadRight = hatX > 0.5f

            if (abs(padSteer) > 0.05f || rt > 0.05f || lt > 0.05f || padDpadLeft || padDpadRight) {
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
                padThrottleDigital = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_L1 -> {
                padBrakeDigital = true
                markGamepadActive(event.device?.name)
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A -> {
                padHandbrake = true
                markGamepadActive(event.device?.name)
                return true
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
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                padDpadLeft = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                padDpadRight = false
                return true
            }
        }
        return false
    }

    fun pollControlInput(): ControlInput {
        val touchActive = touchSteerLeft || touchSteerRight || touchThrottle || touchBrake || touchHandbrake
        return if (_inputMode.value == InputMode.GAMEPAD && !touchActive) {
            val dpadSteer = (if (padDpadRight) 1f else 0f) - (if (padDpadLeft) 1f else 0f)
            val steer = if (abs(padSteer) > 0.01f) padSteer else dpadSteer
            ControlInput(
                steer = steer.coerceIn(-1f, 1f),
                throttle = maxOf(padThrottleAnalog, if (padThrottleDigital) 1f else 0f),
                brake = maxOf(padBrakeAnalog, if (padBrakeDigital) 1f else 0f),
                handbrake = padHandbrake
            )
        } else {
            val steer = (if (touchSteerRight) 1f else 0f) - (if (touchSteerLeft) 1f else 0f)
            ControlInput(
                steer = steer,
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
