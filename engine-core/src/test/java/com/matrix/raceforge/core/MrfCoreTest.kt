package com.matrix.raceforge.core

import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.codec.MrfFormatException
import com.matrix.raceforge.core.converter.LegacyRecipeConverter
import com.matrix.raceforge.core.importer.CpuAssetImporters
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfIssueSeverity
import com.matrix.raceforge.core.world.CpuTexturePreset
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.PropArchetype
import com.matrix.raceforge.core.world.VehicleBuildParams
import com.matrix.raceforge.core.world.WorldBuildParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MrfCoreTest {

    @Test
    fun worldBuilder_passesValidatorAndRoundTripsMrfBinary() {
        val world = MrfBuilders.buildWorld(WorldBuildParams(id = "test_world", name = "Test World"))
        val report = CpuMeshAnalyzer.validate(world)
        assertTrue("World must pass validation: ${report.issues}", report.passed)
        assertNotNull(world.heightfield)
        assertTrue(world.totalTriangles > 1000)

        val encoded = MrfBinaryCodec.encodeAsset(world)
        assertTrue(MrfBinaryCodec.isMrfBytes(encoded))
        val decoded = MrfBinaryCodec.decodeAsset(encoded)
        assertEquals(world.id, decoded.id)
        assertEquals(world.kind, decoded.kind)
        assertEquals(world.totalVertices, decoded.totalVertices)
        assertEquals(world.totalTriangles, decoded.totalTriangles)
        assertEquals(world.sockets.size, decoded.sockets.size)
        assertEquals(world.heightfield?.cols, decoded.heightfield?.cols)
    }

    @Test
    fun vehicleBuilder_groundsWheelsAndExportsPackage() {
        val car = MrfBuilders.buildVehicle(VehicleBuildParams(id = "car_gt", name = "Matrix GT"))
        val prop = MrfBuilders.buildProp("pine_1", "Alpine Pine", PropArchetype.PINE_TREE)
        val report = CpuMeshAnalyzer.validate(car)
        assertTrue("Vehicle must pass validation: ${report.issues}", report.passed)
        assertTrue(kotlin.math.abs(car.combinedBounds.minY) < 0.05f)
        assertEquals(
            4,
            car.sockets.count {
                it.kind in setOf(
                    com.matrix.raceforge.core.model.MrfSocketKind.WHEEL_FL,
                    com.matrix.raceforge.core.model.MrfSocketKind.WHEEL_FR,
                    com.matrix.raceforge.core.model.MrfSocketKind.WHEEL_RL,
                    com.matrix.raceforge.core.model.MrfSocketKind.WHEEL_RR
                )
            }
        )

        val pakBytes = MrfBinaryCodec.encodePackage(
            packageId = "starter_bundle",
            displayName = "Starter Bundle",
            version = "1.0.0",
            assets = listOf(car, prop)
        )
        assertTrue(MrfBinaryCodec.isMrfPakBytes(pakBytes))
        val pkg = MrfBinaryCodec.decodePackage(pakBytes)
        assertEquals(2, pkg.entries.size)
        val decodedCar = MrfBinaryCodec.decodeAsset(pkg.entries[0].payloadBytes)
        assertEquals("car_gt", decodedCar.id)
    }

    @Test(expected = MrfFormatException::class)
    fun codec_rejectsTamperedMrfBytes() {
        val prop = MrfBuilders.buildProp("rock_1", "Rock", PropArchetype.ROCK)
        val encoded = MrfBinaryCodec.encodeAsset(prop)
        encoded[encoded.size / 2] = (encoded[encoded.size / 2].toInt() xor 0xFF).toByte()
        MrfBinaryCodec.decodeAsset(encoded)
    }

    @Test
    fun cpuImporters_parseObjAndAsciiStlAndRepairDegenerate() {
        val obj = """
            v 0 0 0
            v 1 0 0
            v 0 1 0
            v 0 0 0
            f 1 2 3
            f 1 1 4
        """.trimIndent()
        val importedObj = CpuAssetImporters.importByExtension("tri.obj", obj.toByteArray(), MrfAssetKind.ENV_PROP)
        val repairedObj = CpuMeshAnalyzer.analyzeAndRepair(importedObj)
        assertEquals(1, repairedObj.report.stats.triangleCount)
        assertEquals(1, repairedObj.report.stats.degenerateRemoved)

        val stl = """
            solid test
              facet normal 0 0 1
                outer loop
                  vertex 0 0 0
                  vertex 2 0 0
                  vertex 0 2 0
                endloop
              endfacet
            endsolid test
        """.trimIndent()
        val importedStl = CpuAssetImporters.importByExtension("plate.stl", stl.toByteArray(), MrfAssetKind.ENV_PROP)
        assertEquals(1, importedStl.totalTriangles)
    }

    @Test
    fun legacyConverter_convertsMapsJsonWithSolidAbutmentAndSafeSpawn() {
        val legacyJson = """
            {
              "schemaVersion": 2,
              "maps": [
                {
                  "id": "harbor",
                  "displayName": "Harbor Circuit",
                  "roadHalfWidth": 9.5,
                  "defaultSlopePct": 16,
                  "biome": "harbor",
                  "rawPts": [[0, -100], [100, 0], [0, 100], [-100, 0]],
                  "jump": { "launchStartT": 0.45, "gapStartT": 0.5, "gapEndT": 0.55, "landEndT": 0.6 }
                }
              ]
            }
        """.trimIndent()
        val results = LegacyRecipeConverter.convertMapsJson(legacyJson)
        assertEquals(1, results.size)
        val report = CpuMeshAnalyzer.validate(results[0].asset)
        assertTrue("Converted map must have zero errors: ${report.issues}", report.passed)
        assertFalse(report.issues.any { it.code == "FLOATING_DECK" && it.severity == MrfIssueSeverity.ERROR })
        assertTrue(results[0].fixesApplied.any { it.contains("solid graded ramp") })
    }

    @Test
    fun cpuTextureGenerator_producesValidAlbedoAndNormalMap() {
        val albedo = MrfBuilders.generateTexture(CpuTexturePreset.ASPHALT, size = 64)
        assertTrue(albedo.isValid())
        val normal = MrfBuilders.buildNormalMapFromAlbedo(albedo)
        assertTrue(normal.isValid())
    }
}
