package com.matrix.raceforge.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.matrix.raceforge.core.gpu.GpuMsaaOption
import com.matrix.raceforge.core.gpu.GpuPipelineConfig
import com.matrix.raceforge.core.gpu.GpuShadingMode
import com.matrix.raceforge.core.gpu.GpuShadowQuality
import kotlinx.coroutines.flow.first

private val Context.gpuPrefsDataStore by preferencesDataStore(name = "raceforge_gpu_pipeline")

/**
 * Persistent power-user GPU pipeline settings for Matrix Raceforge.
 */
class GpuPrefsStore(private val context: Context) {

    suspend fun load(): GpuPipelineConfig {
        val prefs = context.gpuPrefsDataStore.data.first()
        val shadingOrd = prefs[KEY_SHADING] ?: GpuShadingMode.PBR.ordinal
        val shadowOrd = prefs[KEY_SHADOW] ?: GpuShadowQuality.HIGH.ordinal
        val msaaOrd = prefs[KEY_MSAA] ?: GpuMsaaOption.X2.ordinal
        return GpuPipelineConfig(
            shadingMode = GpuShadingMode.entries.getOrElse(shadingOrd) { GpuShadingMode.PBR },
            shadowQuality = GpuShadowQuality.entries.getOrElse(shadowOrd) { GpuShadowQuality.HIGH },
            msaa = GpuMsaaOption.entries.getOrElse(msaaOrd) { GpuMsaaOption.X2 },
            bloomEnabled = prefs[KEY_BLOOM] ?: true,
            renderScale = (prefs[KEY_RENDER_SCALE] ?: 1.0f).coerceIn(0.5f, 1.0f),
            scatterInstances = (prefs[KEY_SCATTER] ?: 180).coerceIn(0, 500),
            bakeResolution = prefs[KEY_BAKE_RES] ?: 512,
            preferCompute = prefs[KEY_COMPUTE] ?: true,
            showTelemetry = prefs[KEY_TELEMETRY] ?: true,
            showGrid = prefs[KEY_GRID] ?: true,
            showSockets = prefs[KEY_SOCKETS] ?: true
        )
    }

    suspend fun save(config: GpuPipelineConfig) {
        context.gpuPrefsDataStore.edit { p ->
            p[KEY_SHADING] = config.shadingMode.ordinal
            p[KEY_SHADOW] = config.shadowQuality.ordinal
            p[KEY_MSAA] = config.msaa.ordinal
            p[KEY_BLOOM] = config.bloomEnabled
            p[KEY_RENDER_SCALE] = config.renderScale.coerceIn(0.5f, 1.0f)
            p[KEY_SCATTER] = config.scatterInstances.coerceIn(0, 500)
            p[KEY_BAKE_RES] = config.bakeResolution
            p[KEY_COMPUTE] = config.preferCompute
            p[KEY_TELEMETRY] = config.showTelemetry
            p[KEY_GRID] = config.showGrid
            p[KEY_SOCKETS] = config.showSockets
        }
    }

    private companion object {
        val KEY_SHADING = intPreferencesKey("shading_mode")
        val KEY_SHADOW = intPreferencesKey("shadow_quality")
        val KEY_MSAA = intPreferencesKey("msaa")
        val KEY_BLOOM = booleanPreferencesKey("bloom_enabled")
        val KEY_RENDER_SCALE = floatPreferencesKey("render_scale")
        val KEY_SCATTER = intPreferencesKey("scatter_instances")
        val KEY_BAKE_RES = intPreferencesKey("bake_resolution")
        val KEY_COMPUTE = booleanPreferencesKey("prefer_compute")
        val KEY_TELEMETRY = booleanPreferencesKey("show_telemetry")
        val KEY_GRID = booleanPreferencesKey("show_grid")
        val KEY_SOCKETS = booleanPreferencesKey("show_sockets")
    }
}
