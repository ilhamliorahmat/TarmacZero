package com.matrix.raceforge.core.modeler

import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfVec3
import java.util.Locale

enum class MrfPrimitiveKind(val key: String, val label: String) {
    BOX("box", "Box"),
    CYLINDER("cylinder", "Cylinder"),
    CONE("cone", "Cone"),
    WEDGE("wedge", "Wedge"),
    SPHERE("sphere", "Sphere"),
    TORUS("torus", "Torus"),
    RAMP("ramp", "Ramp");

    companion object {
        fun fromKey(key: String?): MrfPrimitiveKind =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BOX
    }
}

enum class MrfSceneTemplate(val key: String, val label: String, val kind: MrfAssetKind) {
    BLANK("blank", "Blank Canvas", MrfAssetKind.ENV_PROP),
    VEHICLE("vehicle", "Car Starter", MrfAssetKind.VEHICLE),
    PROP("prop", "Prop Starter", MrfAssetKind.ENV_PROP),
    GANTRY("gantry", "Arch Gantry", MrfAssetKind.ENV_PROP)
}

enum class ModelLoadMode(val label: String) {
    LATEST("LATEST"),
    LEGACY("LEGACY")
}

data class MrfCompatResult<T>(
    val value: T,
    val loadMode: ModelLoadMode,
    val detectedVersion: Int,
    val latestVersion: Int,
    val notice: String? = null
) {
    val isLegacy: Boolean get() = loadMode == ModelLoadMode.LEGACY
}

data class MrfPartTransform(
    val posX: Float = 0f,
    val posY: Float = 0.5f,
    val posZ: Float = 0f,
    val rotXDeg: Float = 0f,
    val rotYDeg: Float = 0f,
    val rotZDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f
)

data class MrfPartMaterial(
    val colorArgb: Int = 0xFFFF6B1A.toInt(),
    val roughness: Float = 0.52f,
    val metallic: Float = 0.25f,
    val emissiveStrength: Float = 0f
)

data class MrfScenePart(
    val id: String,
    val name: String,
    val primitive: MrfPrimitiveKind = MrfPrimitiveKind.BOX,
    val transform: MrfPartTransform = MrfPartTransform(),
    val material: MrfPartMaterial = MrfPartMaterial(),
    val mirrorX: Boolean = false,
    val visible: Boolean = true
)

data class MrfSceneSocket(
    val id: String,
    val kind: MrfSocketKind = MrfSocketKind.PROP_ANCHOR,
    val label: String = kind.label,
    val position: MrfVec3 = MrfVec3(0f, 0f, 0f),
    val yawDeg: Float = 0f,
    val radius: Float = 0.35f
)

/**
 * Editable multi-part authoring document persisted as .mrfproj.json and compiled into
 * standard backward-compatible .mrf binaries for Matrix Raceforge and TarmacZero.
 */
data class MrfSceneDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val kind: MrfAssetKind = MrfAssetKind.ENV_PROP,
    val parts: List<MrfScenePart> = emptyList(),
    val sockets: List<MrfSceneSocket> = emptyList(),
    val author: String = "Matrix Raceforge"
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Bounded immutable Undo / Redo snapshot stack for interactive authoring edits.
 */
class MrfUndoHistory<T>(private val maxDepth: Int = 60) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    fun record(previousState: T) {
        if (undoStack.size >= maxDepth) undoStack.removeFirst()
        undoStack.addLast(previousState)
        redoStack.clear()
    }

    fun undo(currentState: T): T? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        redoStack.addLast(currentState)
        return prev
    }

    fun redo(currentState: T): T? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(currentState)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

object MrfSceneTemplates {

    fun slugifyId(name: String, existingIds: Set<String> = emptySet()): String {
        val base = name.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "custom_model" }
        if (base !in existingIds) return base
        var idx = 2
        while ("${base}_$idx" in existingIds) idx++
        return "${base}_$idx"
    }

    fun create(
        template: MrfSceneTemplate,
        name: String,
        existingIds: Set<String> = emptySet()
    ): MrfSceneDocument {
        val cleanName = name.trim().ifBlank { template.label }
        val id = slugifyId(cleanName, existingIds)
        return when (template) {
            MrfSceneTemplate.BLANK -> MrfSceneDocument(
                id = id,
                name = cleanName,
                kind = MrfAssetKind.ENV_PROP,
                parts = listOf(
                    MrfScenePart(
                        id = "part_1",
                        name = "Base Block",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 0.5f, scaleX = 1.6f, scaleY = 1.0f, scaleZ = 1.6f),
                        material = MrfPartMaterial(colorArgb = 0xFF4B5563.toInt(), roughness = 0.65f, metallic = 0.1f)
                    )
                ),
                sockets = listOf(
                    MrfSceneSocket("sock_1", MrfSocketKind.PROP_ANCHOR, "Anchor", MrfVec3(0f, 0f, 0f))
                )
            )
            MrfSceneTemplate.VEHICLE -> MrfSceneDocument(
                id = id,
                name = cleanName,
                kind = MrfAssetKind.VEHICLE,
                parts = listOf(
                    MrfScenePart(
                        id = "chassis",
                        name = "Chassis",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 0.58f, scaleX = 1.92f, scaleY = 0.54f, scaleZ = 4.35f),
                        material = MrfPartMaterial(colorArgb = 0xFFFF6B1A.toInt(), roughness = 0.30f, metallic = 0.55f)
                    ),
                    MrfScenePart(
                        id = "cabin",
                        name = "Cabin",
                        primitive = MrfPrimitiveKind.WEDGE,
                        transform = MrfPartTransform(posY = 1.08f, posZ = -0.25f, scaleX = 1.56f, scaleY = 0.52f, scaleZ = 2.05f),
                        material = MrfPartMaterial(colorArgb = 0xFF1E293B.toInt(), roughness = 0.18f, metallic = 0.72f)
                    ),
                    MrfScenePart(
                        id = "wheel_f",
                        name = "Front Wheel Pair",
                        primitive = MrfPrimitiveKind.CYLINDER,
                        transform = MrfPartTransform(posX = 0.94f, posY = 0.34f, posZ = 1.32f, rotZDeg = 90f, scaleX = 0.68f, scaleY = 0.30f, scaleZ = 0.68f),
                        material = MrfPartMaterial(colorArgb = 0xFF181C22.toInt(), roughness = 0.85f, metallic = 0.05f),
                        mirrorX = true
                    ),
                    MrfScenePart(
                        id = "wheel_r",
                        name = "Rear Wheel Pair",
                        primitive = MrfPrimitiveKind.CYLINDER,
                        transform = MrfPartTransform(posX = 0.96f, posY = 0.36f, posZ = -1.32f, rotZDeg = 90f, scaleX = 0.72f, scaleY = 0.34f, scaleZ = 0.72f),
                        material = MrfPartMaterial(colorArgb = 0xFF181C22.toInt(), roughness = 0.85f, metallic = 0.05f),
                        mirrorX = true
                    ),
                    MrfScenePart(
                        id = "spoiler",
                        name = "Rear Wing",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 1.18f, posZ = -2.02f, rotXDeg = -8f, scaleX = 1.88f, scaleY = 0.08f, scaleZ = 0.42f),
                        material = MrfPartMaterial(colorArgb = 0xFF14181D.toInt(), roughness = 0.42f, metallic = 0.6f)
                    ),
                    MrfScenePart(
                        id = "headlights",
                        name = "Headlight Strip",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posX = 0.66f, posY = 0.64f, posZ = 2.18f, scaleX = 0.42f, scaleY = 0.10f, scaleZ = 0.08f),
                        material = MrfPartMaterial(colorArgb = 0xFFEAF6FF.toInt(), roughness = 0.12f, metallic = 0.1f, emissiveStrength = 1.6f),
                        mirrorX = true
                    )
                ),
                sockets = listOf(
                    MrfSceneSocket("w_fl", MrfSocketKind.WHEEL_FL, "Wheel FL", MrfVec3(-0.94f, 0.34f, 1.32f), radius = 0.34f),
                    MrfSceneSocket("w_fr", MrfSocketKind.WHEEL_FR, "Wheel FR", MrfVec3(0.94f, 0.34f, 1.32f), radius = 0.34f),
                    MrfSceneSocket("w_rl", MrfSocketKind.WHEEL_RL, "Wheel RL", MrfVec3(-0.96f, 0.36f, -1.32f), radius = 0.36f),
                    MrfSceneSocket("w_rr", MrfSocketKind.WHEEL_RR, "Wheel RR", MrfVec3(0.96f, 0.36f, -1.32f), radius = 0.36f),
                    MrfSceneSocket("eye", MrfSocketKind.DRIVER_EYE, "Driver Eye", MrfVec3(0f, 1.24f, -0.15f), radius = 0.25f)
                )
            )
            MrfSceneTemplate.PROP -> MrfSceneDocument(
                id = id,
                name = cleanName,
                kind = MrfAssetKind.ENV_PROP,
                parts = listOf(
                    MrfScenePart(
                        id = "pedestal",
                        name = "Concrete Base",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 0.35f, scaleX = 2.2f, scaleY = 0.7f, scaleZ = 1.1f),
                        material = MrfPartMaterial(colorArgb = 0xFF64748B.toInt(), roughness = 0.85f, metallic = 0.02f)
                    ),
                    MrfScenePart(
                        id = "cap",
                        name = "Warning Stripe",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 0.80f, scaleX = 2.24f, scaleY = 0.22f, scaleZ = 1.14f),
                        material = MrfPartMaterial(colorArgb = 0xFFFFB020.toInt(), roughness = 0.48f, metallic = 0.08f)
                    ),
                    MrfScenePart(
                        id = "beacon",
                        name = "Side Beacon",
                        primitive = MrfPrimitiveKind.SPHERE,
                        transform = MrfPartTransform(posX = 0.88f, posY = 1.05f, scaleX = 0.26f, scaleY = 0.26f, scaleZ = 0.26f),
                        material = MrfPartMaterial(colorArgb = 0xFFFF5F15.toInt(), roughness = 0.2f, metallic = 0.1f, emissiveStrength = 1.3f),
                        mirrorX = true
                    )
                ),
                sockets = listOf(
                    MrfSceneSocket("anchor", MrfSocketKind.PROP_ANCHOR, "Anchor", MrfVec3(0f, 0f, 0f))
                )
            )
            MrfSceneTemplate.GANTRY -> MrfSceneDocument(
                id = id,
                name = cleanName,
                kind = MrfAssetKind.ENV_PROP,
                parts = listOf(
                    MrfScenePart(
                        id = "pillar",
                        name = "Tower Pillar",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posX = 5.4f, posY = 3.2f, scaleX = 0.9f, scaleY = 6.4f, scaleZ = 1.1f),
                        material = MrfPartMaterial(colorArgb = 0xFF334155.toInt(), roughness = 0.55f, metallic = 0.65f),
                        mirrorX = true
                    ),
                    MrfScenePart(
                        id = "crossbar",
                        name = "Banner Truss",
                        primitive = MrfPrimitiveKind.BOX,
                        transform = MrfPartTransform(posY = 6.2f, scaleX = 12.2f, scaleY = 1.15f, scaleZ = 0.95f),
                        material = MrfPartMaterial(colorArgb = 0xFFFF6B1A.toInt(), roughness = 0.38f, metallic = 0.35f)
                    ),
                    MrfScenePart(
                        id = "lightbar",
                        name = "Start Lights",
                        primitive = MrfPrimitiveKind.CYLINDER,
                        transform = MrfPartTransform(posX = 2.0f, posY = 5.45f, posZ = 0.35f, rotXDeg = 90f, scaleX = 0.45f, scaleY = 0.25f, scaleZ = 0.45f),
                        material = MrfPartMaterial(colorArgb = 0xFF22C55E.toInt(), roughness = 0.2f, metallic = 0.1f, emissiveStrength = 1.8f),
                        mirrorX = true
                    )
                ),
                sockets = listOf(
                    MrfSceneSocket("cp", MrfSocketKind.CHECKPOINT, "Checkpoint", MrfVec3(0f, 0.2f, 0f), radius = 5.0f)
                )
            )
        }
    }
}
