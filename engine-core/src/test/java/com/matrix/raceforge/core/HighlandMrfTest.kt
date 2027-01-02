package com.matrix.raceforge.core

import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.SURFACE_FLAG_OFFROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_ROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_SHORTCUT
import com.matrix.raceforge.core.model.SURFACE_FLAG_START
import com.matrix.raceforge.core.world.HighlandBuildParams
import com.matrix.raceforge.core.world.HighlandMrfBuilder
import com.matrix.raceforge.core.world.MrfPropPlacement
import com.matrix.raceforge.core.world.MrfPropPlacementCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlandMrfTest {

    @Test
    fun placementCodecRoundTripAndCompactSize() {
        val sample = (0 until 1500).map { i ->
            val propId = when (i % 3) {
                0 -> HighlandMrfBuilder.PROP_PINE_ID
                1 -> HighlandMrfBuilder.PROP_FERN_ID
                else -> HighlandMrfBuilder.PROP_BOULDER_ID
            }
            MrfPropPlacement(
                propAssetId = propId,
                x = (i % 40) * 8.5f - 160f,
                y = (i % 7) * 1.25f,
                z = (i / 40) * 9.0f - 160f,
                yawDeg = (i * 23) % 360f,
                scale = 0.8f + (i % 5) * 0.1f,
                tintR = 0.95f,
                tintG = 1.0f,
                tintB = 0.92f
            )
        }
        val json = MrfPropPlacementCodec.encodeMetadata(sample, mapOf("map" to "stress"))
        assertTrue(
            "Expected interned placement JSON < 128 KB, got ${json.toByteArray(Charsets.UTF_8).size} bytes",
            json.toByteArray(Charsets.UTF_8).size < 128 * 1024
        )
        val decoded = MrfPropPlacementCodec.decode(json)
        assertEquals(1500, decoded.size)
        assertEquals(sample.first().propAssetId, decoded.first().propAssetId)
        assertEquals(sample.last().propAssetId, decoded.last().propAssetId)
        assertEquals(sample[12].x, decoded[12].x, 0.05f)
        assertEquals(sample[12].scale, decoded[12].scale, 0.02f)

        // Legacy or blank metadata decodes gracefully to empty list
        assertTrue(MrfPropPlacementCodec.decode(null).isEmpty())
        assertTrue(MrfPropPlacementCodec.decode("").isEmpty())
        assertTrue(MrfPropPlacementCodec.decode("{\"legacy\":true}").isEmpty())
    }

    @Test
    fun highlandWorldHasZeroBakedPropsAndValidSurfaceFlags() {
        val world = HighlandMrfBuilder.buildHighlandWorld()
        assertEquals(HighlandMrfBuilder.HIGHLAND_MAP_ID, world.id)
        assertEquals(MrfAssetKind.WORLD_MAP, world.kind)
        assertEquals("Map must contain strictly 1 terrain mesh and zero baked prop meshes", 1, world.meshes.size)

        val report = CpuMeshAnalyzer.validate(world)
        assertTrue("Highland map validation failed: ${report.issues}", report.passed)

        val spawnCount = world.sockets.count { it.kind == MrfSocketKind.SPAWN }
        val cpCount = world.sockets.count { it.kind == MrfSocketKind.CHECKPOINT }
        val shortcutGateCount = world.sockets.count { it.kind == MrfSocketKind.SHORTCUT_GATE }
        assertEquals(1, spawnCount)
        assertEquals(3, cpCount)
        assertEquals(3, shortcutGateCount)

        val hf = world.heightfield!!
        val flags = hf.surfaceFlags.map { it.toInt() }.toSet()
        assertTrue(SURFACE_FLAG_ROAD in flags)
        assertTrue(SURFACE_FLAG_SHORTCUT in flags)
        assertTrue(SURFACE_FLAG_START in flags)
        assertTrue(SURFACE_FLAG_OFFROAD in flags)

        val placements = MrfPropPlacementCodec.decode(world.metadataJson)
        assertEquals(
            HighlandBuildParams().pineCount + HighlandBuildParams().fernCount + HighlandBuildParams().boulderCount,
            placements.size
        )
        val distinctIds = placements.map { it.propAssetId }.toSet()
        assertEquals(
            setOf(
                HighlandMrfBuilder.PROP_PINE_ID,
                HighlandMrfBuilder.PROP_FERN_ID,
                HighlandMrfBuilder.PROP_BOULDER_ID
            ),
            distinctIds
        )
    }

    @Test
    fun highlandPropsAndWorldRoundTripThroughMrfV1() {
        val props = HighlandMrfBuilder.buildHighlandProps()
        assertEquals(3, props.size)
        for ((id, prop) in props) {
            assertEquals(MrfAssetKind.ENV_PROP, prop.kind)
            val report = CpuMeshAnalyzer.validate(prop)
            assertTrue("Prop $id validation failed: ${report.issues}", report.passed)

            val bytes = MrfBinaryCodec.encodeAsset(prop)
            val decoded = MrfBinaryCodec.decodeAsset(bytes)
            assertEquals(prop.id, decoded.id)
            assertEquals(prop.totalTriangles, decoded.totalTriangles)
            assertEquals(MrfAssetKind.ENV_PROP, decoded.kind)
        }

        val world = HighlandMrfBuilder.buildHighlandWorld()
        val worldBytes = MrfBinaryCodec.encodeAsset(world)
        val decodedWorld = MrfBinaryCodec.decodeAsset(worldBytes)
        assertEquals(world.id, decodedWorld.id)
        assertEquals(1, decodedWorld.meshes.size)
        val originalPlacements = MrfPropPlacementCodec.decode(world.metadataJson)
        val decodedPlacements = MrfPropPlacementCodec.decode(decodedWorld.metadataJson)
        assertEquals(originalPlacements.size, decodedPlacements.size)
    }

    @Test
    fun missingPropsAreFlaggedCleanlyWithoutCrashing() {
        val world = HighlandMrfBuilder.buildHighlandWorld()
        val placements = MrfPropPlacementCodec.decode(world.metadataJson)
        val onlyPine = HighlandMrfBuilder.buildHighlandProps()
            .filterKeys { it == HighlandMrfBuilder.PROP_PINE_ID }
        val res = MrfPropPlacementCodec.resolve(placements, onlyPine)
        assertEquals(1, res.resolved.size)
        assertEquals(
            setOf(HighlandMrfBuilder.PROP_FERN_ID, HighlandMrfBuilder.PROP_BOULDER_ID),
            res.missingPropIds
        )
    }
}
