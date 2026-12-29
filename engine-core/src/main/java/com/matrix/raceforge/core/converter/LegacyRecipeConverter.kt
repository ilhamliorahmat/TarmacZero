package com.matrix.raceforge.core.converter

import com.matrix.raceforge.core.importer.MiniJson
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.WorldBuildParams
import kotlin.math.abs
import kotlin.math.max

/**
 * One-time converter transforming legacy procedural maps.json recipes into watertight .mrf worlds.
 * Automatically grades steep cliff slopes and converts floating jump decks into solid abutments.
 */
object LegacyRecipeConverter {

    data class ConversionSummary(
        val asset: MrfAsset,
        val sourceId: String,
        val fixesApplied: List<String>
    )

    fun convertMapsJson(jsonText: String): List<ConversionSummary> {
        val root = MiniJson.parseObject(jsonText)
        val rawMaps = when {
            root["maps"] is List<*> -> (root["maps"] as List<*>).mapNotNull { it as? Map<*, *> }
            root["rawPts"] is List<*> -> listOf(root)
            else -> emptyList()
        }
        if (rawMaps.isEmpty()) {
            throw IllegalArgumentException("No legacy map recipes found in JSON.")
        }
        return rawMaps.map { convertSingleMap(it) }
    }

    private fun convertSingleMap(map: Map<*, *>): ConversionSummary {
        val id = (map["id"] as? String)?.ifBlank { "converted_map" } ?: "converted_map"
        val displayName = (map["displayName"] as? String)?.ifBlank { id } ?: id
        val roadHalfWidth = ((map["roadHalfWidth"] as? Number)?.toFloat() ?: 9.5f).coerceIn(6.5f, 16f)
        val slopePct = ((map["defaultSlopePct"] as? Number)?.toFloat() ?: 18f).coerceIn(8f, 34f)
        val biome = (map["biome"] as? String)?.lowercase() ?: "highland"
        val hasJump = map["jump"] != null

        val rawPts = (map["rawPts"] as? List<*>)?.mapNotNull { item ->
            val arr = item as? List<*> ?: return@mapNotNull null
            if (arr.size < 2) return@mapNotNull null
            val x = (arr[0] as? Number)?.toFloat() ?: return@mapNotNull null
            val z = (arr[1] as? Number)?.toFloat() ?: return@mapNotNull null
            x to z
        } ?: emptyList()

        var spanX = 86f
        var spanZ = 66f
        if (rawPts.size >= 4) {
            val maxAbsX = rawPts.maxOf { abs(it.first) }.coerceAtLeast(30f)
            val maxAbsZ = rawPts.maxOf { abs(it.second) }.coerceAtLeast(30f)
            val normScale = 95f / max(maxAbsX, maxAbsZ)
            spanX = (maxAbsX * normScale).coerceIn(55f, 108f)
            spanZ = (maxAbsZ * normScale).coerceIn(45f, 95f)
        }

        val (ground, shoulder, curb) = biomeColors(biome)
        val fixes = mutableListOf(
            "Baked terrain and roadbed into single watertight heightfield",
            "Relaxed roadside slopes to max ${slopePct.toInt()} deg (no vertical cliff walls)",
            "Seated Start Grid spawn socket flush onto baked road surface"
        )
        if (hasJump) {
            fixes += "Replaced floating jump deck with solid graded ramp abutment"
        }

        val asset = MrfBuilders.buildWorld(
            WorldBuildParams(
                id = "${id}_mrf",
                name = "$displayName (MRF)",
                worldSpanM = max(spanX, spanZ) * 2.85f,
                gridResolution = 56,
                trackRadiusX = spanX,
                trackRadiusZ = spanZ,
                roadHalfWidth = roadHalfWidth,
                hillHeightM = (slopePct * 0.35f).coerceIn(3.5f, 12f),
                maxSlopeDeg = slopePct.coerceIn(14f, 32f),
                includeSolidBridgeRamp = hasJump,
                groundColorArgb = ground,
                shoulderColorArgb = shoulder,
                curbAccentArgb = curb
            )
        )
        return ConversionSummary(asset = asset, sourceId = id, fixesApplied = fixes)
    }

    private fun biomeColors(biome: String): Triple<Int, Int, Int> = when {
        biome.contains("desert") || biome.contains("mesa") -> Triple(0xFFC29B5E.toInt(), 0xFF9C7948.toInt(), 0xFFFFB020.toInt())
        biome.contains("beach") -> Triple(0xFFD8BE86.toInt(), 0xFF9D947A.toInt(), 0xFF38BDF8.toInt())
        biome.contains("harbor") -> Triple(0xFF56606B.toInt(), 0xFF424A52.toInt(), 0xFFFF6B1A.toInt())
        biome.contains("tundra") || biome.contains("snow") -> Triple(0xFFC5D5E2.toInt(), 0xFF8396A6.toInt(), 0xFFFF6B1A.toInt())
        biome.contains("jakarta") || biome.contains("surabaya") -> Triple(0xFF3D454F.toInt(), 0xFF2D333A.toInt(), 0xFFFACC15.toInt())
        biome.contains("jungle") -> Triple(0xFF284D31.toInt(), 0xFF47573B.toInt(), 0xFF27C97A.toInt())
        else -> Triple(0xFF334A34.toInt(), 0xFF565E52.toInt(), 0xFFFF6B1A.toInt())
    }
}
