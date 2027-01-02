package com.matrix.raceforge.core.modeler

import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.converter.LegacyRecipeConverter
import com.matrix.raceforge.core.importer.MiniJson
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfVec3
import java.util.Locale

/**
 * Versioned serializer/deserializer for editable .mrfproj.json project files.
 * Always writes the latest schema version by default, while transparently opening
 * older or unversioned files in LEGACY mode with safe defaults for missing fields.
 */
object MrfProjectCodec {

    fun encode(doc: MrfSceneDocument): String = buildString {
        append('{')
        append("\"schemaVersion\":").append(MrfSceneDocument.CURRENT_SCHEMA_VERSION).append(',')
        append("\"id\":").append(q(doc.id)).append(',')
        append("\"name\":").append(q(doc.name)).append(',')
        append("\"kind\":").append(q(doc.kind.name)).append(',')
        append("\"author\":").append(q(doc.author)).append(',')
        append("\"parts\":[")
        doc.parts.forEachIndexed { i, p ->
            if (i > 0) append(',')
            append('{')
            append("\"id\":").append(q(p.id)).append(',')
            append("\"name\":").append(q(p.name)).append(',')
            append("\"primitive\":").append(q(p.primitive.key)).append(',')
            append("\"mirrorX\":").append(p.mirrorX).append(',')
            append("\"visible\":").append(p.visible).append(',')
            append("\"transform\":{")
            append("\"px\":").append(f(p.transform.posX)).append(',')
            append("\"py\":").append(f(p.transform.posY)).append(',')
            append("\"pz\":").append(f(p.transform.posZ)).append(',')
            append("\"rx\":").append(f(p.transform.rotXDeg)).append(',')
            append("\"ry\":").append(f(p.transform.rotYDeg)).append(',')
            append("\"rz\":").append(f(p.transform.rotZDeg)).append(',')
            append("\"sx\":").append(f(p.transform.scaleX)).append(',')
            append("\"sy\":").append(f(p.transform.scaleY)).append(',')
            append("\"sz\":").append(f(p.transform.scaleZ))
            append("},\"material\":{")
            append("\"colorArgb\":").append(p.material.colorArgb).append(',')
            append("\"roughness\":").append(f(p.material.roughness)).append(',')
            append("\"metallic\":").append(f(p.material.metallic)).append(',')
            append("\"emissive\":").append(f(p.material.emissiveStrength))
            append("}}")
        }
        append("],\"sockets\":[")
        doc.sockets.forEachIndexed { i, s ->
            if (i > 0) append(',')
            append('{')
            append("\"id\":").append(q(s.id)).append(',')
            append("\"kind\":").append(q(s.kind.name)).append(',')
            append("\"label\":").append(q(s.label)).append(',')
            append("\"x\":").append(f(s.position.x)).append(',')
            append("\"y\":").append(f(s.position.y)).append(',')
            append("\"z\":").append(f(s.position.z)).append(',')
            append("\"yaw\":").append(f(s.yawDeg)).append(',')
            append("\"radius\":").append(f(s.radius))
            append('}')
        }
        append("]}")
    }

    fun decode(jsonText: String): MrfCompatResult<MrfSceneDocument> {
        val root = MiniJson.parseObject(jsonText)
        val detectedVersion = (root["schemaVersion"] as? Number)?.toInt() ?: 0
        val latest = MrfSceneDocument.CURRENT_SCHEMA_VERSION
        val isLegacy = detectedVersion < latest
        val kindName = root["kind"] as? String
        val kind = MrfAssetKind.entries.firstOrNull { it.name.equals(kindName, ignoreCase = true) }
            ?: MrfAssetKind.ENV_PROP
        val id = (root["id"] as? String)?.ifBlank { "legacy_project" } ?: "legacy_project"
        val name = (root["name"] as? String)?.ifBlank { id } ?: id
        val author = (root["author"] as? String)?.ifBlank { "Matrix Raceforge" } ?: "Matrix Raceforge"

        val parts = (root["parts"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val tr = m["transform"] as? Map<*, *>
            val mt = m["material"] as? Map<*, *>
            MrfScenePart(
                id = (m["id"] as? String)?.ifBlank { "part_${idx + 1}" } ?: "part_${idx + 1}",
                name = (m["name"] as? String)?.ifBlank { "Part ${idx + 1}" } ?: "Part ${idx + 1}",
                primitive = MrfPrimitiveKind.fromKey(m["primitive"] as? String),
                transform = MrfPartTransform(
                    posX = num(tr, "px", 0f),
                    posY = num(tr, "py", 0.5f),
                    posZ = num(tr, "pz", 0f),
                    rotXDeg = num(tr, "rx", 0f),
                    rotYDeg = num(tr, "ry", 0f),
                    rotZDeg = num(tr, "rz", 0f),
                    scaleX = num(tr, "sx", 1f).coerceAtLeast(0.02f),
                    scaleY = num(tr, "sy", 1f).coerceAtLeast(0.02f),
                    scaleZ = num(tr, "sz", 1f).coerceAtLeast(0.02f)
                ),
                material = MrfPartMaterial(
                    colorArgb = (mt?.get("colorArgb") as? Number)?.toInt() ?: 0xFF64748B.toInt(),
                    roughness = num(mt, "roughness", 0.55f).coerceIn(0.08f, 0.98f),
                    metallic = num(mt, "metallic", 0.15f).coerceIn(0f, 1f),
                    emissiveStrength = num(mt, "emissive", 0f).coerceIn(0f, 4f)
                ),
                mirrorX = (m["mirrorX"] as? Boolean) ?: false,
                visible = (m["visible"] as? Boolean) ?: true
            )
        } ?: emptyList()

        val sockets = (root["sockets"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val kindStr = m["kind"] as? String
            val sKind = MrfSocketKind.entries.firstOrNull { it.name.equals(kindStr, ignoreCase = true) }
                ?: MrfSocketKind.PROP_ANCHOR
            MrfSceneSocket(
                id = (m["id"] as? String)?.ifBlank { "sock_${idx + 1}" } ?: "sock_${idx + 1}",
                kind = sKind,
                label = (m["label"] as? String)?.ifBlank { sKind.label } ?: sKind.label,
                position = MrfVec3(num(m, "x", 0f), num(m, "y", 0f), num(m, "z", 0f)),
                yawDeg = num(m, "yaw", 0f),
                radius = num(m, "radius", 0.35f).coerceAtLeast(0.05f)
            )
        } ?: emptyList()

        val doc = MrfSceneDocument(
            schemaVersion = detectedVersion,
            id = id,
            name = name,
            kind = kind,
            parts = parts,
            sockets = sockets,
            author = author
        )
        val notice = if (isLegacy) {
            "Opened project v$detectedVersion in Legacy mode (latest is v$latest)."
        } else null
        return MrfCompatResult(
            value = doc,
            loadMode = if (isLegacy) ModelLoadMode.LEGACY else ModelLoadMode.LATEST,
            detectedVersion = detectedVersion,
            latestVersion = latest,
            notice = notice
        )
    }

    /**
     * Unified asset compatibility loader: defaults to LATEST for current .mrf binaries and
     * automatically routes older .mrf versions or legacy maps.json recipes into LEGACY mode.
     */
    fun loadBinaryAssetWithCompat(bytes: ByteArray): MrfCompatResult<MrfAsset> {
        val asset = MrfBinaryCodec.decodeAsset(bytes)
        val latest = MrfBinaryCodec.FORMAT_VERSION
        val isLegacy = asset.version < latest
        return MrfCompatResult(
            value = asset,
            loadMode = if (isLegacy) ModelLoadMode.LEGACY else ModelLoadMode.LATEST,
            detectedVersion = asset.version,
            latestVersion = latest,
            notice = if (isLegacy) "Loaded .mrf v${asset.version} in Legacy mode (latest is v$latest)." else null
        )
    }

    fun loadLegacyRecipeWithCompat(jsonText: String): MrfCompatResult<MrfAsset> {
        val converted = LegacyRecipeConverter.convertMapsJson(jsonText).first()
        return MrfCompatResult(
            value = converted.asset,
            loadMode = ModelLoadMode.LEGACY,
            detectedVersion = 0,
            latestVersion = MrfBinaryCodec.FORMAT_VERSION,
            notice = "Loaded legacy maps.json recipe '${converted.sourceId}' in Legacy mode."
        )
    }

    private fun num(map: Map<*, *>?, key: String, fallback: Float): Float =
        (map?.get(key) as? Number)?.toFloat() ?: fallback

    private fun f(v: Float): String = String.format(Locale.US, "%.4f", if (v.isFinite()) v else 0f)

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
