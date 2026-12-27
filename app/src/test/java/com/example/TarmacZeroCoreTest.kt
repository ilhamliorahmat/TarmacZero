package com.example

import com.example.game.model.LobbyPlayer
import com.example.game.model.TrackId
import com.example.game.model.UpgradeLevels
import com.example.game.net.LanPacket
import com.example.game.net.PacketCodec
import com.example.game.physics.VehicleTuning
import com.example.game.track.TrackGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TarmacZeroCoreTest {

    @Test
    fun packetCodec_roundTripsStatePacket() {
        val original = LanPacket.State(
            playerId = 2,
            sequenceNum = 42,
            x = 12.5f,
            y = 1.75f,
            z = -34.25f,
            headingYaw = 1.2f,
            speed = 28.4f,
            wheelSteer = -0.35f,
            lap = 2,
            raceProgress = 1.48f,
            finished = false
        )
        val encoded = PacketCodec.encode(original)
        val decoded = PacketCodec.decode(encoded) as? LanPacket.State
        assertNotNull(decoded)
        assertEquals(original.playerId, decoded!!.playerId)
        assertEquals(original.sequenceNum, decoded.sequenceNum)
        assertEquals(original.x, decoded.x, 0.001f)
        assertEquals(original.y, decoded.y, 0.001f)
        assertEquals(original.z, decoded.z, 0.001f)
        assertEquals(original.headingYaw, decoded.headingYaw, 0.001f)
        assertEquals(original.speed, decoded.speed, 0.001f)
        assertEquals(original.lap, decoded.lap)
    }

    @Test
    fun packetCodec_rejectsNaNAndBadMagic() {
        val badMagic = byteArrayOf(0, 1, 2, 3, 1, 6, 0)
        assertNull(PacketCodec.decode(badMagic))

        val nanState = PacketCodec.encode(
            LanPacket.State(0, 1, Float.NaN, 0f, 0f, 0f, 0f, 0f, 1, 0f, false)
        )
        assertNull(PacketCodec.decode(nanState))

        // Out-of-bounds coordinates rejected
        val hugeBuf = PacketCodec.encode(
            LanPacket.State(0, 2, 99999f, 0f, 0f, 0f, 0f, 0f, 1, 0f, false)
        )
        assertNull(PacketCodec.decode(hugeBuf))

        // Truncated buffer rejected
        val valid = PacketCodec.encode(LanPacket.Leave(1))
        assertNull(PacketCodec.decode(valid, valid.size - 1))
    }

    @Test
    fun packetCodec_roundTripsLobbyAndStart() {
        val players = listOf(
            LobbyPlayer(0, 0, "Host", 0xFFFF5F15.toInt(), 0xFF171D23.toInt(), isHost = true, isAi = false, connected = true),
            LobbyPlayer(1, 1, "Peer", 0xFF1E6BD6.toInt(), 0xFFF5F7FA.toInt(), isHost = false, isAi = false, connected = true)
        )
        val lobbyDecoded = PacketCodec.decode(
            PacketCodec.encode(LanPacket.LobbyState(TrackId.RIDGE_SWITCHBACK.id, true, players))
        ) as? LanPacket.LobbyState
        assertNotNull(lobbyDecoded)
        assertEquals(TrackId.RIDGE_SWITCHBACK.id, lobbyDecoded!!.trackId)
        assertEquals(2, lobbyDecoded.players.size)
        assertEquals("Peer", lobbyDecoded.players[1].name)

        val startDecoded = PacketCodec.decode(
            PacketCodec.encode(LanPacket.Start(1, 3000, listOf(0 to 0, 1 to 1)))
        ) as? LanPacket.Start
        assertNotNull(startDecoded)
        assertEquals(3000, startDecoded!!.countdownMs)
        assertEquals(2, startDecoded.gridSlots.size)
    }

    @Test
    fun sequenceOrdering_dropsStalePackets() {
        assertTrue(PacketCodec.isNewerSequence(1, -1))
        assertTrue(PacketCodec.isNewerSequence(10, 9))
        assertFalse(PacketCodec.isNewerSequence(9, 10))
        assertFalse(PacketCodec.isNewerSequence(10, 10))
    }

    @Test
    fun trackGenerator_buildsBothCircuitsWithElevation() {
        val oval = TrackGenerator.buildTrack(TrackId.SUNLINE_OVAL)
        val ridge = TrackGenerator.buildTrack(TrackId.RIDGE_SWITCHBACK)

        assertTrue(oval.totalLength > 300f)
        assertTrue(ridge.totalLength > 300f)
        assertEquals(oval.sampleCount / 2, oval.minimapPoints.size)

        val ridgeMaxY = ridge.samples.maxOf { it.position.y }
        val ridgeMinY = ridge.samples.minOf { it.position.y }
        assertTrue("Expected Ridge Switchback elevation variation", ridgeMaxY - ridgeMinY > 5f)
    }

    @Test
    fun upgrades_visiblyScalePhysicsTuning() {
        val base = VehicleTuning.fromUpgrades(UpgradeLevels(1, 1, 1, 1))
        val maxed = VehicleTuning.fromUpgrades(UpgradeLevels(5, 5, 5, 5))

        assertTrue(maxed.maxForwardSpeedMps > base.maxForwardSpeedMps)
        assertTrue(maxed.lateralGrip > base.lateralGrip)
        assertTrue(maxed.accelerationMps2 > base.accelerationMps2)
        assertTrue(maxed.brakeDecelMps2 > base.brakeDecelMps2)
    }
}
