package com.matrix.raceforge.core.world

import com.matrix.raceforge.core.importer.MiniJson
import com.matrix.raceforge.core.model.MrfAsset
import java.util.Locale

/**
 * Lightweight prop placement reference stored inside a WORLD_MAP .mrf file's metadataJson.
 * Maps contain ZERO baked prop geometry; props live as separate high-detail .mrf assets
 * resolved by [propAssetId] and drawn via hardware instancing.
 */
data class MrfPropPlacement(
    val propAssetId: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawDeg: Float = 0f,
    val scale: Float = 1f,
    val tintR: Float = 1f,
    val tintG: Float = 1f,
    val tintB: Float = 1f
)

data class ResolvedPropGroup(
    val propAssetId: String,
    val asset: MrfAsset,
    val placements: List<MrfPropPlacement>
)

data class PropResolutionResult(
    val resolved: List<ResolvedPropGroup>,
    val missingPropIds: Set<String>
) {
    val totalPlacements: Int get() = resolved.sumOf { it.placements.size }
}

/**
 * Compact JSON codec for prop placement lists stored inside MrfAsset.metadataJson.
 * Keeps .mrf FORMAT_VERSION = 1 completely backward-compatible while packing ~2,000+
 * placements safely under MAX_STRING_BYTES (128 KB).
 */
object MrfPropPlacementCodec {

    fun encodeMetadata(
        placements: List<MrfPropPlacement>,
        extra: Map<String, String> = emptyMap()
    ): String = buildString {
        append('{')
        append("\"placementSchema\":1,")
        extra.entries.forEach { (k, v) ->
            append(q(k)).append(':').append(q(v)).append(',')
        }
        // Build compact interned ID palette so propAssetId strings are never repeated hundreds of times.
        val palette = ArrayList<String>()
        val idToIndex = HashMap<String, Int>()
        for (p in placements) {
            if (p.propAssetId !in idToIndex) {
                idToIndex[p.propAssetId] = palette.size
                palette.add(p.propAssetId)
            }
        }
        append("\"propPalette\":[")
        palette.forEachIndexed { idx, id ->
            if (idx > 0) append(',')
            append(q(id))
        }
        append("],\"propPlacements\":[")
        placements.forEachIndexed { idx, p ->
            if (idx > 0) append(',')
            val pid = idToIndex[p.propAssetId] ?: 0
            append('[')
            append(pid).append(',')
            append(f(p.x)).append(',')
            append(f(p.y)).append(',')
            append(f(p.z)).append(',')
            append(f1(p.yawDeg)).append(',')
            append(f2(p.scale)).append(',')
            append(f2(p.tintR)).append(',')
            append(f2(p.tintG)).append(',')
            append(f2(p.tintB))
            append(']')
        }
        append("]}")
    }

    fun decode(metadataJson: String?): List<MrfPropPlacement> {
        if (metadataJson.isNullOrBlank() || !metadataJson.contains("propPlacements")) {
            return emptyList()
        }
        return runCatching {
            val root = MiniJson.parseObject(metadataJson)
            val palette = (root["propPalette"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val rawList = root["propPlacements"] as? List<*> ?: return emptyList()
            val out = ArrayList<MrfPropPlacement>(rawList.size)
            for (item in rawList) {
                val arr = item as? List<*> ?: continue
                if (arr.size < 6) continue
                val first = arr[0]
                val propId = when (first) {
                    is Number -> palette.getOrNull(first.toInt()) ?: continue
                    is String -> first
                    else -> continue
                }
                val x = (arr[1] as? Number)?.toFloat() ?: continue
                val y = (arr[2] as? Number)?.toFloat() ?: continue
                val z = (arr[3] as? Number)?.toFloat() ?: continue
                val yaw = (arr[4] as? Number)?.toFloat() ?: 0f
                val scale = ((arr[5] as? Number)?.toFloat() ?: 1f).coerceIn(0.1f, 8f)
                val tr = (arr.getOrNull(6) as? Number)?.toFloat() ?: 1f
                val tg = (arr.getOrNull(7) as? Number)?.toFloat() ?: 1f
                val tb = (arr.getOrNull(8) as? Number)?.toFloat() ?: 1f
                out.add(MrfPropPlacement(propId, x, y, z, yaw, scale, tr, tg, tb))
            }
            out
        }.getOrDefault(emptyList())
    }

    fun resolve(
        placements: List<MrfPropPlacement>,
        availableProps: Map<String, MrfAsset>
    ): PropResolutionResult {
        if (placements.isEmpty()) return PropResolutionResult(emptyList(), emptySet())
        val grouped = LinkedHashMap<String, MutableList<MrfPropPlacement>>()
        for (p in placements) {
            grouped.getOrPut(p.propAssetId) { ArrayList() }.add(p)
        }
        val resolved = ArrayList<ResolvedPropGroup>()
        val missing = LinkedHashSet<String>()
        for ((id, list) in grouped) {
            val asset = availableProps[id]
            if (asset != null && asset.meshes.isNotEmpty()) {
                resolved.add(ResolvedPropGroup(id, asset, list))
            } else {
                missing.add(id)
            }
        }
        return PropResolutionResult(resolved, missing)
    }

    private fun f(v: Float): String = String.format(Locale.US, "%.2f", if (v.isFinite()) v else 0f)
    private fun f2(v: Float): String = String.format(Locale.US, "%.2f", if (v.isFinite()) v else 1f)
    private fun f1(v: Float): String = String.format(Locale.US, "%.1f", if (v.isFinite()) v else 0f)

    private fun q(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }
}
