package com.example

import com.example.game.engine.EngineMode
import com.example.game.model.PlayerProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class EngineModeGateTest {

    @Test
    fun legacyEngine_isLockedWhenDevModeIsOff() {
        assertEquals(
            EngineMode.MATRIX_ENGINE,
            EngineMode.resolveEffective(EngineMode.LEGACY_ENGINE, devModeUnlocked = false)
        )
        val profile = PlayerProfile(devModeUnlocked = false, engineMode = EngineMode.LEGACY_ENGINE)
        assertEquals(EngineMode.MATRIX_ENGINE, profile.effectiveEngineMode)
    }

    @Test
    fun legacyEngine_isAllowedOnlyWhenDevModeIsOn() {
        assertEquals(
            EngineMode.LEGACY_ENGINE,
            EngineMode.resolveEffective(EngineMode.LEGACY_ENGINE, devModeUnlocked = true)
        )
        val profile = PlayerProfile(devModeUnlocked = true, engineMode = EngineMode.LEGACY_ENGINE)
        assertEquals(EngineMode.LEGACY_ENGINE, profile.effectiveEngineMode)
    }

    @Test
    fun defaultEngine_isMatrixEngine() {
        val profile = PlayerProfile()
        assertEquals(EngineMode.MATRIX_ENGINE, profile.engineMode)
        assertEquals(EngineMode.MATRIX_ENGINE, profile.effectiveEngineMode)
    }
}
