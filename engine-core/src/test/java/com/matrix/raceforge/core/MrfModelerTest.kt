package com.matrix.raceforge.core

import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.modeler.ModelLoadMode
import com.matrix.raceforge.core.modeler.MrfPartMaterial
import com.matrix.raceforge.core.modeler.MrfPartTransform
import com.matrix.raceforge.core.modeler.MrfPrimitiveCompiler
import com.matrix.raceforge.core.modeler.MrfPrimitiveKind
import com.matrix.raceforge.core.modeler.MrfProjectCodec
import com.matrix.raceforge.core.modeler.MrfSceneDocument
import com.matrix.raceforge.core.modeler.MrfScenePart
import com.matrix.raceforge.core.modeler.MrfSceneTemplate
import com.matrix.raceforge.core.modeler.MrfSceneTemplates
import com.matrix.raceforge.core.modeler.MrfUndoHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MrfModelerTest {

    @Test
    fun allPrimitives_compileToValidMeshesWithBounds() {
        for (prim in MrfPrimitiveKind.entries) {
            val doc = MrfSceneDocument(
                id = "prim_${prim.key}",
                name = prim.label,
                kind = MrfAssetKind.ENV_PROP,
                parts = listOf(
                    MrfScenePart(
                        id = "p1",
                        name = prim.label,
                        primitive = prim,
                        transform = MrfPartTransform(posY = 0.5f, scaleX = 1.2f, scaleY = 1.0f, scaleZ = 1.4f)
                    )
                )
            )
            val asset = MrfPrimitiveCompiler.compileToAsset(doc)
            assertEquals("Expected 1 mesh for $prim", 1, asset.meshes.size)
            val mesh = asset.meshes.first()
            assertTrue("Mesh invalid for $prim", mesh.isValid())
            assertTrue("Expected triangles for $prim", mesh.triangleCount >= 6)
            assertTrue("Expected positive bounds for $prim", mesh.bounds.sizeX > 0.5f && mesh.bounds.sizeY > 0.2f)
        }
    }

    @Test
    fun mirrorX_createsMirroredCopyWithFlippedX() {
        val doc = MrfSceneDocument(
            id = "mirror_test",
            name = "Mirror Test",
            parts = listOf(
                MrfScenePart(
                    id = "wheel",
                    name = "Wheel",
                    primitive = MrfPrimitiveKind.BOX,
                    transform = MrfPartTransform(posX = 1.5f, posY = 0.5f, posZ = 0f),
                    mirrorX = true
                )
            )
        )
        val asset = MrfPrimitiveCompiler.compileToAsset(doc)
        assertEquals(2, asset.meshes.size)
        val c1 = asset.meshes[0].bounds.centerX
        val c2 = asset.meshes[1].bounds.centerX
        assertTrue("Expected mirrored X centers, got $c1 and $c2", abs(c1 + c2) < 1e-3f)
        assertTrue("Original mesh should stay valid", asset.meshes[0].isValid())
        assertTrue("Mirrored mesh should stay valid", asset.meshes[1].isValid())
    }

    @Test
    fun slugifyId_guaranteesUniqueIds() {
        val existing = setOf("drift_coupe", "drift_coupe_2")
        val first = MrfSceneTemplates.slugifyId("Drift Coupe!", emptySet())
        assertEquals("drift_coupe", first)
        val unique = MrfSceneTemplates.slugifyId("Drift Coupe!", existing)
        assertEquals("drift_coupe_3", unique)
        assertNotEquals(first, unique)
    }

    @Test
    fun undoHistory_supportsUndoRedoAndBranchReset() {
        val h = MrfUndoHistory<String>(maxDepth = 5)
        h.record("v1")
        h.record("v2")
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)

        assertEquals("v2", h.undo("v3"))
        assertTrue(h.canRedo)
        assertEquals("v1", h.undo("v2"))
        assertNull(h.undo("v1"))
        assertEquals("v2", h.redo("v1"))

        h.record("v2_alt")
        assertFalse(h.canRedo)
    }

    @Test
    fun projectCodec_roundTripsLatestSchema() {
        val original = MrfSceneTemplates.create(MrfSceneTemplate.VEHICLE, "Apex Proto")
        val json = MrfProjectCodec.encode(original)
        val loaded = MrfProjectCodec.decode(json)

        assertEquals(ModelLoadMode.LATEST, loaded.loadMode)
        assertFalse(loaded.isLegacy)
        assertEquals(MrfSceneDocument.CURRENT_SCHEMA_VERSION, loaded.detectedVersion)
        assertEquals(original.id, loaded.value.id)
        assertEquals(original.name, loaded.value.name)
        assertEquals(original.kind, loaded.value.kind)
        assertEquals(original.parts.size, loaded.value.parts.size)
        assertEquals(original.sockets.size, loaded.value.sockets.size)
    }

    @Test
    fun projectCodec_routesOlderOrUnversionedProjectIntoLegacyMode() {
        val legacyJson = """{"id":"old_crate","name":"Old Crate","parts":[{"primitive":"box"}]}"""
        val loaded = MrfProjectCodec.decode(legacyJson)

        assertEquals(ModelLoadMode.LEGACY, loaded.loadMode)
        assertTrue(loaded.isLegacy)
        assertEquals(0, loaded.detectedVersion)
        assertEquals("old_crate", loaded.value.id)
        assertEquals(1, loaded.value.parts.size)
        assertEquals(MrfPrimitiveKind.BOX, loaded.value.parts.first().primitive)
    }

    @Test
    fun kitbashAsset_roundTripsThroughUnchangedMrfV1BinaryCodec() {
        val doc = MrfSceneTemplates.create(MrfSceneTemplate.VEHICLE, "Compat Coupe")
        val compiled = MrfPrimitiveCompiler.compileToAsset(doc, selectedPartId = null, highlightSelected = false)
        val report = CpuMeshAnalyzer.validate(compiled)
        assertTrue("Compiled vehicle should pass validation without errors", report.passed)

        val bytes = MrfBinaryCodec.encodeAsset(compiled)
        val compat = MrfProjectCodec.loadBinaryAssetWithCompat(bytes)
        assertEquals(ModelLoadMode.LATEST, compat.loadMode)
        assertEquals(MrfBinaryCodec.FORMAT_VERSION, compat.detectedVersion)
        assertEquals(doc.id, compat.value.id)
        assertEquals(compiled.totalTriangles, compat.value.totalTriangles)
        assertTrue(compat.value.sockets.any { it.kind == MrfSocketKind.WHEEL_FL })
        assertTrue(compat.value.sockets.any { it.kind == MrfSocketKind.WHEEL_RR })
    }

    @Test
    fun legacyMapsJson_loadsExplicitlyInLegacyMode() {
        val sample = """
            {"schemaVersion":2,"maps":[{"id":"old_harbor","displayName":"Old Harbor","roadHalfWidth":9.5,"defaultSlopePct":18,"biome":"harbor","rawPts":[[0,-110],[120,-20],[60,110],[-90,80],[-110,-40]]}]}
        """.trimIndent()
        val compat = MrfProjectCodec.loadLegacyRecipeWithCompat(sample)
        assertEquals(ModelLoadMode.LEGACY, compat.loadMode)
        assertTrue(compat.isLegacy)
        assertEquals("old_harbor_mrf", compat.value.id)
        assertTrue(compat.value.totalTriangles > 0)
    }
}
