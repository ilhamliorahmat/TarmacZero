package com.example

import com.example.game.input.CursorMath
import com.example.game.model.InputMode
import com.example.game.model.LobbyPlayer
import com.example.game.model.RacePhase
import com.example.game.model.ScreenRoute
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

    @Test
    fun countdownAndFinishedCars_neverReverse() {
        val track = TrackGenerator.buildTrack(TrackId.SUNLINE_OVAL)
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Test", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(UpgradeLevels())
        )
        car.resetOnGrid(track, 0)
        val startX = car.x
        val startZ = car.z

        // Countdown ticks (allowMovement = false): car stays completely still
        repeat(180) {
            com.example.game.physics.VehiclePhysics.step(
                car, com.example.game.model.ControlInput(throttle = 1f, brake = 1f),
                track, 1f / 60f, 0L, 3, allowMovement = false
            )
        }
        assertEquals(startX, car.x, 0.001f)
        assertEquals(startZ, car.z, 0.001f)
        assertEquals(0f, car.signedSpeed, 0.001f)

        // Post-finish cooldown: car decelerates smoothly to 0 and never enters reverse
        car.finished = true
        car.vx = kotlin.math.sin(car.headingYaw) * 25f
        car.vz = kotlin.math.cos(car.headingYaw) * 25f
        repeat(240) {
            com.example.game.physics.VehiclePhysics.step(
                car, com.example.game.model.ControlInput(brake = 1f),
                track, 1f / 60f, 60_000L, 3, allowMovement = true
            )
            assertTrue("Finished car must never reverse, got ${car.signedSpeed}", car.signedSpeed >= 0f)
        }
        assertEquals(0f, car.signedSpeed, 0.001f)
    }

    @Test
    fun lapTimer_doesNotDriftOver60HzTicks() {
        val track = TrackGenerator.buildTrack(TrackId.SUNLINE_OVAL)
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Timer", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(UpgradeLevels())
        )
        car.resetOnGrid(track, 0)
        // Exactly 600 ticks at 1/60s = 10.000 seconds (old integer truncation gave 9.600s!)
        repeat(600) {
            com.example.game.physics.VehiclePhysics.step(
                car, com.example.game.model.ControlInput(),
                track, 1f / 60f, 10_000L, 3, allowMovement = true
            )
        }
        assertTrue("Expected ~10000ms, got ${car.currentLapElapsedMs}", car.currentLapElapsedMs in 9990L..10010L)
    }

    @Test
    fun groundHeightInterpolated_staysWithinNeighborBounds() {
        val ridge = TrackGenerator.buildTrack(TrackId.RIDGE_SWITCHBACK)
        val s0 = ridge.sampleAt(20)
        val s1 = ridge.sampleAt(21)
        val midX = (s0.position.x + s1.position.x) * 0.5f
        val midZ = (s0.position.z + s1.position.z) * 0.5f
        val h = TrackGenerator.groundHeightInterpolated(ridge, midX, midZ, 20)
        val minY = minOf(s0.position.y, s1.position.y) - 0.01f
        val maxY = maxOf(s0.position.y, s1.position.y) + 0.01f
        assertTrue("Interpolated height $h outside [$minY, $maxY]", h in minY..maxY)
    }

    @Test
    fun cursorMode_gatingMatchesScreenAndPhase() {
        assertFalse(CursorMath.shouldShowCursor(ScreenRoute.MAIN_MENU, RacePhase.IDLE, InputMode.TOUCH))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.MAIN_MENU, RacePhase.IDLE, InputMode.GAMEPAD))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.CAREER, RacePhase.IDLE, InputMode.GAMEPAD))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.GARAGE, RacePhase.IDLE, InputMode.GAMEPAD))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.LAN_LOBBY, RacePhase.IDLE, InputMode.GAMEPAD))

        assertFalse(CursorMath.shouldShowCursor(ScreenRoute.RACING, RacePhase.COUNTDOWN, InputMode.GAMEPAD))
        assertFalse(CursorMath.shouldShowCursor(ScreenRoute.RACING, RacePhase.RACING, InputMode.GAMEPAD))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.RACING, RacePhase.PAUSED, InputMode.GAMEPAD))
        assertTrue(CursorMath.shouldShowCursor(ScreenRoute.RACING, RacePhase.FINISHED, InputMode.GAMEPAD))
    }

    @Test
    fun cursorVelocity_clampsDiagonalAndScalesSmoothly() {
        val (zx, zy) = com.example.game.input.CursorMath.computeVelocityPxPerSec(0f, 0f, 1000f)
        assertEquals(0f, zx, 0.001f)
        assertEquals(0f, zy, 0.001f)

        val (hx, hy) = com.example.game.input.CursorMath.computeVelocityPxPerSec(0.5f, 0f, 1000f)
        val (fx, _) = com.example.game.input.CursorMath.computeVelocityPxPerSec(1f, 0f, 1000f)
        assertTrue("Half stick ($hx) should be slower than half linear speed", hx in 200f..499f)
        assertEquals(1000f, fx, 0.1f)
        assertEquals(0f, hy, 0.001f)

        val (dx, dy) = com.example.game.input.CursorMath.computeVelocityPxPerSec(1f, 1f, 1000f)
        val diagMag = kotlin.math.sqrt(dx * dx + dy * dy)
        assertEquals(1000f, diagMag, 1f)
    }

    @Test
    fun cursorClamp_staysInsideViewportBounds() {
        val (cx1, cy1) = com.example.game.input.CursorMath.clampToBounds(-50f, 9999f, 1920f, 1080f, 6f)
        assertEquals(6f, cx1, 0.001f)
        assertEquals(1074f, cy1, 0.001f)

        val (cx2, cy2) = com.example.game.input.CursorMath.clampToBounds(500f, 400f, 1920f, 1080f, 6f)
        assertEquals(500f, cx2, 0.001f)
        assertEquals(400f, cy2, 0.001f)
    }

    @Test
    fun sandboxOval_isFlatHugeExcludedFromCareerAndNeverFinishes() {
        assertTrue(TrackId.SANDBOX_OVAL.isSandbox)
        assertEquals(0, TrackId.SANDBOX_OVAL.laps)
        assertFalse(TrackId.careerTracks.contains(TrackId.SANDBOX_OVAL))
        assertEquals(TrackId.SUNLINE_OVAL, TrackId.fromId(TrackId.SANDBOX_OVAL.id))

        val sandbox = TrackGenerator.buildTrack(TrackId.SANDBOX_OVAL)
        assertTrue("Expected huge NASCAR-style oval, got ${sandbox.totalLength}", sandbox.totalLength > 1800f)
        val minY = sandbox.samples.minOf { it.position.y }
        val maxY = sandbox.samples.maxOf { it.position.y }
        assertTrue("Expected flat oval surface, delta=${maxY - minY}", (maxY - minY) < 0.05f)

        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Sandbox", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(UpgradeLevels())
        )
        car.resetOnGrid(sandbox, 0)
        // Drive backward/off-angle and past start line with targetLaps = 0
        car.headingYaw += kotlin.math.PI.toFloat()
        car.vx = kotlin.math.sin(car.headingYaw) * 20f
        car.vz = kotlin.math.cos(car.headingYaw) * 20f
        car.lap = 12
        repeat(60) {
            com.example.game.physics.VehiclePhysics.step(
                car, com.example.game.model.ControlInput(throttle = 1f),
                sandbox, 1f / 60f, it * 16L, targetLaps = 0, allowMovement = true
            )
            assertFalse("Sandbox must never trigger finish", car.finished)
            assertFalse("Sandbox must never trigger wrong-way", car.wrongWay)
        }
    }

    @Test
    fun sensorTiltMath_appliesDeadzoneInvertAndBrakeCutAutoAccel() {
        val math = com.example.game.input.SensorTiltMath
        // Inside deadzone returns 0
        assertEquals(0f, math.computeSteerFromTilt(12f, 10f, sensitivity = 1.0f, invert = false), 0.001f)
        // Positive tilt turns right, invert flips sign
        val right = math.computeSteerFromTilt(18f, 0f, sensitivity = 1.0f, invert = false)
        val inverted = math.computeSteerFromTilt(18f, 0f, sensitivity = 1.0f, invert = true)
        assertTrue(right > 0.2f && right < 1f)
        assertEquals(-right, inverted, 0.001f)
        // Clamped to [-1, 1] at high tilt and sensitivity
        assertEquals(1f, math.computeSteerFromTilt(80f, 0f, sensitivity = 1.4f, invert = false), 0.001f)
        assertEquals(-1f, math.computeSteerFromTilt(-80f, 0f, sensitivity = 1.4f, invert = false), 0.001f)

        // Auto-accel ON: full throttle until brake is pressed, resumes cleanly on release
        assertEquals(1f, math.resolveThrottle(manualThrottle = 0f, brake = 0f, autoAccelerate = true), 0.001f)
        assertEquals(0f, math.resolveThrottle(manualThrottle = 1f, brake = 0.8f, autoAccelerate = true), 0.001f)
        assertEquals(1f, math.resolveThrottle(manualThrottle = 0f, brake = 0f, autoAccelerate = true), 0.001f)
        // Auto-accel OFF: strictly follows manual throttle
        assertEquals(0f, math.resolveThrottle(manualThrottle = 0f, brake = 0f, autoAccelerate = false), 0.001f)
        assertEquals(0.7f, math.resolveThrottle(manualThrottle = 0.7f, brake = 0f, autoAccelerate = false), 0.001f)
    }

    @Test
    fun renderDistanceMath_scalesFogAndCullsHorizonBelowThreshold() {
        val low = com.example.game.render.RenderDistanceMath.compute(
            baseFarClip = 700f, biomeFogStart = 120f, biomeFogEnd = 460f,
            renderDistanceScale = 0.40f, isSandbox = false
        )
        assertFalse("Horizon ring should be culled below 55%", low.drawHorizonRing)
        assertTrue(low.fogStart < low.fogEnd)
        assertTrue(low.fogEnd <= low.farClip)

        val mid = com.example.game.render.RenderDistanceMath.compute(
            baseFarClip = 700f, biomeFogStart = 120f, biomeFogEnd = 460f,
            renderDistanceScale = 0.55f, isSandbox = false
        )
        assertTrue("Horizon ring should draw at >= 55%", mid.drawHorizonRing)
        assertTrue(mid.farClip > low.farClip)

        val sandboxFull = com.example.game.render.RenderDistanceMath.compute(
            baseFarClip = 1400f, biomeFogStart = 120f, biomeFogEnd = 460f,
            renderDistanceScale = 1.0f, isSandbox = true
        )
        assertTrue(sandboxFull.drawHorizonRing)
        assertEquals(1400f, sandboxFull.farClip, 0.1f)
    }

    @Test
    fun devModeVerifier_rejectsEmptyAndInvalidCodes() {
        assertFalse(com.example.game.security.DevModeVerifier.verifyCode(""))
        assertFalse(com.example.game.security.DevModeVerifier.verifyCode("   "))
        assertFalse(com.example.game.security.DevModeVerifier.verifyCode("wrong-code"))
        assertFalse(com.example.game.security.DevModeVerifier.verifyCode("123456"))
    }

    @Test
    fun msaaTargetPolicy_clampsSamplesAndRespectsFallback() {
        val policy = com.example.game.render.MsaaTargetPolicy
        assertEquals(0, policy.clampSamples(requested = 0, maxSupported = 4))
        assertEquals(2, policy.clampSamples(requested = 2, maxSupported = 4))
        assertEquals(4, policy.clampSamples(requested = 4, maxSupported = 4))
        assertEquals(2, policy.clampSamples(requested = 4, maxSupported = 2))
        assertEquals(0, policy.clampSamples(requested = 4, maxSupported = 1))
        assertEquals(0, policy.clampSamples(requested = 4, maxSupported = 4, fallbackTriggered = true))

        assertFalse(policy.shouldUseOffscreen(1280, 720, 1280, 720, activeSamples = 0, offscreenFallbackTriggered = false))
        assertTrue(policy.shouldUseOffscreen(1280, 720, 1280, 720, activeSamples = 2, offscreenFallbackTriggered = false))
        assertTrue(policy.shouldUseOffscreen(1024, 576, 1280, 720, activeSamples = 0, offscreenFallbackTriggered = false))
        assertFalse(policy.shouldUseOffscreen(1024, 576, 1280, 720, activeSamples = 2, offscreenFallbackTriggered = true))
    }

    @Test
    fun assetSecurity_validatesHttpsZipSlipHtmlAndManifest() {
        val sec = com.example.game.assets.AssetSecurity
        assertTrue(sec.isSafeHttpsUrl("https://github.com/user/repo/releases/download/assets-latest/manifest.json"))
        assertFalse(sec.isSafeHttpsUrl("http://example.com/manifest.json"))
        assertFalse(sec.isSafeHttpsUrl("https://user:pass@example.com/manifest.json"))
        assertFalse(sec.isSafeHttpsUrl("javascript:alert(1)"))

        assertTrue(sec.isValidRelativeZipPath("cars/car_skin.glb"))
        assertFalse(sec.isValidRelativeZipPath("../evil.glb"))
        assertFalse(sec.isValidRelativeZipPath("/etc/passwd"))
        assertFalse(sec.isValidRelativeZipPath("cars\\car_skin.glb"))
        assertFalse(sec.isValidRelativeZipPath("C:car_skin.glb"))

        val htmlBytes = "<html><script src=\"/aes.js\"></script></html>".toByteArray(Charsets.UTF_8)
        assertTrue(sec.looksLikeHtmlChallenge(htmlBytes, "text/html"))
        val zipBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        assertFalse(sec.looksLikeHtmlChallenge(zipBytes, "application/zip"))

        val validSha = sec.sha256Hex("hello".toByteArray(Charsets.UTF_8))
        val manifestJson = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-01-01T00:00:00Z",
              "packs": [
                {
                  "packId": "cars",
                  "name": "Cars Pack",
                  "version": "1.0.0",
                  "description": "Custom car skin",
                  "parts": [
                    {
                      "filename": "cars.zip",
                      "url": "https://example.com/game/assets/cars.zip",
                      "sha256": "$validSha",
                      "sizeBytes": 1234
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = sec.parseManifestJson(manifestJson)
        assertEquals(1, parsed.packs.size)
        assertEquals("cars", parsed.packs[0].packId)
        assertEquals(validSha, parsed.packs[0].parts[0].sha256)

        val badHttpManifest = manifestJson.replace("https://example.com", "http://example.com")
        var rejectedHttp = false
        try {
            sec.parseManifestJson(badHttpManifest)
        } catch (_: IllegalArgumentException) {
            rejectedHttp = true
        }
        assertTrue("Manifest with http:// URL must be rejected", rejectedHttp)
    }

    @Test
    fun objLoaderAndMeshNormalizer_parseAndAlignCarSkin() {
        val obj = """
            v -2.0 1.0 -5.0
            v  2.0 1.0 -5.0
            v  2.0 1.0  5.0
            v -2.0 1.0  5.0
            v  0.0 4.0  0.0
            f 1 2 3 4
            f 1 2 5
        """.trimIndent()
        val parsed = com.example.game.assets.ObjLoader.parse(obj)
        assertEquals(9, parsed.vertexCount)

        val norm = com.example.game.assets.MeshNormalizer.normalizeForSlot(
            parsed,
            com.example.game.assets.AssetSlot.CAR_SKIN
        )
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        val stride = com.example.game.assets.CpuMeshData.FLOATS_PER_VERTEX
        for (i in 0 until norm.vertexCount) {
            val y = norm.vertices[i * stride + 1]
            val z = norm.vertices[i * stride + 2]
            if (y < minY) minY = y
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
        }
        assertEquals(0f, minY, 0.001f)
        assertEquals(4.20f, maxZ - minZ, 0.01f)
    }

    @Test
    fun glbLoader_rejectsBadMagicAndTruncatedHeader() {
        var failedSmall = false
        try {
            com.example.game.assets.GlbLoader.parseBytes(byteArrayOf(1, 2, 3, 4))
        } catch (_: IllegalArgumentException) {
            failedSmall = true
        }
        assertTrue(failedSmall)

        val bad = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x12345678)
            .putInt(2)
            .putInt(24)
            .array()
        var failedMagic = false
        try {
            com.example.game.assets.GlbLoader.parseBytes(bad)
        } catch (_: IllegalArgumentException) {
            failedMagic = true
        }
        assertTrue(failedMagic)
    }

    @Test
    fun carCatalog_exactRosterTpBoundsAndPrices() {
        val expected = mapOf(
            "tarmac_wheelers" to Triple(400, 750, 0),
            "monda_city" to Triple(450, 780, 1200),
            "folkscart_van" to Triple(510, 800, 1500),
            "sheep_trail" to Triple(710, 1025, 2200),
            "baguette_street" to Triple(800, 1200, 2750),
            "maung_tactical" to Triple(950, 1300, 3500),
            "murrika_marro" to Triple(1020, 1400, 5800),
            "polvec" to Triple(1020, 1600, 0)
        )
        assertEquals(8, com.example.game.model.CarCatalog.garageCars.size)
        val stock = com.example.game.model.CarUpgradeLevels(0, 0, 0, 0)
        val maxed = com.example.game.model.CarUpgradeLevels(5, 5, 5, 5)
        for ((id, triple) in expected) {
            val spec = com.example.game.model.CarCatalog.getById(id)
            assertEquals(id, spec.id)
            assertEquals("baseTp mismatch for $id", triple.first, com.example.game.model.CarCatalog.computeTp(spec, stock))
            assertEquals("maxTp mismatch for $id", triple.second, com.example.game.model.CarCatalog.computeTp(spec, maxed))
            assertEquals("price mismatch for $id", triple.third, spec.priceCredits)
        }
        // Reserved cars packaged but hidden from Garage
        val reservedIds = listOf("rally", "lamb", "italia", "ghini", "fenyr")
        for (rid in reservedIds) {
            val spec = com.example.game.model.CarCatalog.getById(rid)
            assertTrue("$rid must be reserved", spec.isReserved)
            assertFalse(com.example.game.model.CarCatalog.garageCars.any { it.id == rid })
        }
    }

    @Test
    fun carCatalog_truncatedRefundIs25PercentAndDisablesAtL0() {
        val spec = com.example.game.model.CarCatalog.getById("tarmac_wheelers")
        assertEquals(0, com.example.game.model.CarCatalog.downgradeRefund(spec, 0))
        for (lv in 1..5) {
            val paid = com.example.game.model.CarCatalog.upgradeCost(spec, lv - 1)
            val refund = com.example.game.model.CarCatalog.downgradeRefund(spec, lv)
            assertEquals(paid / 4, refund)
            assertTrue("Net loss must be 75% (refund < paid)", refund < paid)
        }
    }

    @Test
    fun carCatalog_polvecLockedNormallyUnlockedInDevAndAiMatchesClass() {
        val polvec = com.example.game.model.CarCatalog.getById("polvec")
        assertFalse(com.example.game.model.CarCatalog.isCarUnlocked(polvec, setOf("tarmac_wheelers"), devModeUnlocked = false))
        assertTrue(com.example.game.model.CarCatalog.isCarUnlocked(polvec, setOf("tarmac_wheelers"), devModeUnlocked = true))

        // Class E player (400 TP) must NEVER face Class C/B/A AI
        val aiE = com.example.game.model.CarCatalog.matchAiOpponents(playerTp = 420, count = 3)
        assertEquals(3, aiE.size)
        for ((_, aiTp) in aiE) {
            assertEquals(com.example.game.model.CarClass.E, com.example.game.model.CarCatalog.classForTp(aiTp))
        }

        // Class C player (1150 TP) only faces Class C AI
        val aiC = com.example.game.model.CarCatalog.matchAiOpponents(playerTp = 1150, count = 3)
        for ((_, aiTp) in aiC) {
            assertEquals(com.example.game.model.CarClass.C, com.example.game.model.CarCatalog.classForTp(aiTp))
        }

        // Higher classes A..SS+ exist as Coming soon placeholders
        assertTrue(com.example.game.model.CarClass.A.comingSoon)
        assertTrue(com.example.game.model.CarClass.S.comingSoon)
        assertTrue(com.example.game.model.CarClass.SS.comingSoon)
        assertTrue(com.example.game.model.CarClass.SS_PLUS.comingSoon)
    }

    @Test
    fun carCatalog_reducedPayoutsScaleByClassAndTrack() {
        assertEquals(220, TrackId.SUNLINE_OVAL.rewardFirst)
        assertEquals(1800, TrackId.RIDGE_SWITCHBACK.unlockCost)
        assertEquals(380, TrackId.RIDGE_SWITCHBACK.rewardFirst)

        val eReward = com.example.game.model.CarCatalog.rewardForRace(TrackId.SUNLINE_OVAL, 1, 450)
        val cReward = com.example.game.model.CarCatalog.rewardForRace(TrackId.SUNLINE_OVAL, 1, 1100)
        assertEquals(220, eReward)
        assertTrue("Class C payout ($cReward) should exceed Class E ($eReward)", cReward > eReward)
    }

    @Test
    fun murrikaMarro_cornerSpeedBleedSlowsMoreInTurns() {
        val track = TrackGenerator.buildTrack(TrackId.SANDBOX_OVAL)
        val marroSpec = com.example.game.model.CarCatalog.getById("murrika_marro")
        val streetSpec = com.example.game.model.CarCatalog.getById("baguette_street")
        val stock = com.example.game.model.CarUpgradeLevels.STOCK

        val marro = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Marro", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromCarSpecAndUpgrades(marroSpec, stock)
        )
        val street = com.example.game.physics.CarPhysicsState(
            id = 1, name = "Street", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = false, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromCarSpecAndUpgrades(streetSpec, stock)
        )
        marro.resetOnGrid(track, 0)
        street.resetOnGrid(track, 0)
        marro.vx = kotlin.math.sin(marro.headingYaw) * 35f
        marro.vz = kotlin.math.cos(marro.headingYaw) * 35f
        street.vx = kotlin.math.sin(street.headingYaw) * 35f
        street.vz = kotlin.math.cos(street.headingYaw) * 35f

        repeat(45) {
            com.example.game.physics.VehiclePhysics.step(
                marro, com.example.game.model.ControlInput(steer = 1f, throttle = 0f),
                track, 1f / 60f, it * 16L, targetLaps = 0, allowMovement = true
            )
            com.example.game.physics.VehiclePhysics.step(
                street, com.example.game.model.ControlInput(steer = 1f, throttle = 0f),
                track, 1f / 60f, it * 16L, targetLaps = 0, allowMovement = true
            )
        }
        assertTrue(
            "Expected Murrika Marro (${marro.speedMps()}) to shed more speed in turns than Baguette (${street.speedMps()})",
            marro.speedMps() < street.speedMps()
        )
    }

    @Test
    fun splitCarPackGlbs_allTwelvePairsExistAndHaveValidGlbHeaders() {
        val packDir = java.io.File("../asset_packs_src/cars").takeIf { it.isDirectory }
            ?: java.io.File("asset_packs_src/cars")
        assertTrue("Expected asset_packs_src/cars directory", packDir.isDirectory)
        assertTrue("Expected pack.json", java.io.File(packDir, "pack.json").isFile)
        assertTrue("Expected License.txt", java.io.File(packDir, "License.txt").isFile)

        val allIds = listOf(
            "monda_city", "folkscart_van", "sheep_trail", "baguette_street",
            "maung_tactical", "murrika_marro", "polvec",
            "rally", "lamb", "italia", "ghini", "fenyr"
        )
        for (id in allIds) {
            for (name in listOf("$id.glb", "${id}_wheel.glb")) {
                val f = java.io.File(packDir, name)
                assertTrue("Missing $name", f.isFile && f.length() > 1000L)
                val bytes = f.readBytes()
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals("Bad GLB magic in $name", com.example.game.assets.GlbLoader.GLB_MAGIC, buf.int)
                assertEquals("Bad glTF version in $name", 2, buf.int)
                assertEquals("Size mismatch in $name", bytes.size, buf.int)
            }
        }
    }

    @Test
    fun assetManifestCandidates_appendsFallbackAndDeduplicates() {
        val list1 = com.example.game.assets.AssetPackManager.buildManifestCandidates(
            primaryUrl = "https://primary.example/manifest.json",
            mirrorUrl = "https://mirror.example/manifest.json",
            builtInFallbackUrl = "https://github.com/org/repo/releases/download/assets-latest/manifest.json"
        )
        assertEquals(listOf("primary", "mirror", "fallback"), list1.map { it.first })

        // Blank custom inputs go straight to built-in GitHub Releases fallback
        val list2 = com.example.game.assets.AssetPackManager.buildManifestCandidates(
            primaryUrl = "  ",
            mirrorUrl = "",
            builtInFallbackUrl = "https://github.com/org/repo/releases/download/assets-latest/manifest.json"
        )
        assertEquals(listOf("fallback"), list2.map { it.first })

        // Duplicate URLs are skipped cleanly
        val same = "https://github.com/org/repo/releases/download/assets-latest/manifest.json"
        val list3 = com.example.game.assets.AssetPackManager.buildManifestCandidates(same, "", same)
        assertEquals(1, list3.size)
        assertEquals("primary", list3[0].first)
    }

    @Test
    fun carSkinHull_extractsOuterAsymmetricSkinBoundsFromCpuMesh() {
        // Build vertices for an asymmetric car skin (front nose +2.25m, rear -1.95m, fender +1.05m/-0.98m)
        val rawPts = listOf(
            -0.98f to -1.95f,
            0.98f to -1.95f,
            1.05f to 0.2f,
            -0.98f to 0.2f,
            0.60f to 2.25f,
            -0.60f to 2.25f,
            0.0f to 0.0f
        )
        val verts = FloatArray(rawPts.size * com.example.game.assets.CpuMeshData.FLOATS_PER_VERTEX)
        rawPts.forEachIndexed { idx, (x, z) ->
            val base = idx * com.example.game.assets.CpuMeshData.FLOATS_PER_VERTEX
            verts[base] = x
            verts[base + 1] = 0.5f
            verts[base + 2] = z
        }
        val hull = com.example.game.physics.CarSkinHull.fromCpuMesh(verts)
        assertTrue(hull.count in 5..com.example.game.physics.CarSkinHull.MAX_HULL_VERTICES)
        assertEquals(2.25f, hull.maxZ, 0.01f)
        assertEquals(-1.95f, hull.minZ, 0.01f)
        assertEquals(1.05f, hull.maxX, 0.01f)
        assertEquals(-0.98f, hull.minX, 0.01f)

        // Verify resized starter hull matches 4.20m-class street dimensions
        val starter = com.example.game.physics.CarSkinHull.STARTER_SKIN_HULL
        assertEquals(1.84f, starter.maxX - starter.minX, 0.01f)
        assertEquals(4.18f, starter.maxZ - starter.minZ, 0.01f)
    }

    @Test
    fun guardrailCollision_allowsCurbRidingAndStopsSkinFlushAtVisibleRail() {
        val track = TrackGenerator.buildTrack(TrackId.SUNLINE_OVAL)
        val s0 = track.sampleAt(0)
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Starter", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(com.example.game.model.UpgradeLevels())
        )
        car.resetOnGrid(track, 0)
        // Push car far past the visible right guardrail
        val overOffset = track.roadHalfWidth + 3.0f
        car.x = s0.position.x + s0.right.x * overOffset
        car.z = s0.position.z + s0.right.z * overOffset
        car.vx = s0.right.x * 15f
        car.vz = s0.right.z * 15f

        com.example.game.physics.VehiclePhysics.clampToGuardrail(car, track, applyBounce = true, dt = 1f / 120f)
        val proj = track.projectPoint(car.x, car.z, car.sampleIndex)
        val ext = car.skinHull.lateralExtents(car.headingYaw, proj.sample.right.x, proj.sample.right.z)
        val outerEdge = proj.lateralOffset + ext[1]
        val expectedRail = track.roadHalfWidth + com.example.game.physics.CarSkinHull.GUARDRAIL_INNER_OFFSET
        assertEquals("Outer skin edge must rest flush at visible guardrail", expectedRail, outerEdge, 0.05f)
        assertTrue("Car center should be allowed to ride past tarmac edge onto curb", proj.lateralOffset > track.roadHalfWidth - 0.1f)
    }

    @Test
    fun satCarCollisions_noDoorForcefieldAndPreventsNoseClippingAndWallEscape() {
        val track = TrackGenerator.buildTrack(TrackId.SUNLINE_OVAL)
        val s0 = track.sampleAt(0)
        val tune = VehicleTuning.fromUpgrades(com.example.game.model.UpgradeLevels())
        fun makeCar(id: Int): com.example.game.physics.CarPhysicsState {
            val c = com.example.game.physics.CarPhysicsState(
                id = id, name = "C$id", bodyColorArgb = 0, accentColorArgb = 0,
                isLocalPlayer = id == 0, isAi = id != 0, isRemote = false,
                tuning = tune
            )
            c.resetOnGrid(track, 0)
            return c
        }

        // 1. Side-by-side cars 2.05m apart (old 2.6m circle falsely pushed them apart!) must NOT collide
        val a = makeCar(0)
        val b = makeCar(1)
        a.x = s0.position.x - s0.right.x * 1.025f
        a.z = s0.position.z - s0.right.z * 1.025f
        b.x = s0.position.x + s0.right.x * 1.025f
        b.z = s0.position.z + s0.right.z * 1.025f
        val axBefore = a.x
        val bxBefore = b.x
        com.example.game.physics.VehiclePhysics.resolveCarCollisions(listOf(a, b), track)
        assertEquals(axBefore, a.x, 0.0001f)
        assertEquals(bxBefore, b.x, 0.0001f)

        // 2. Nose-to-tail cars 3.60m apart (old 2.6m circle let bumpers clip 1.6m!) MUST separate
        val c = makeCar(0)
        val d = makeCar(1)
        c.x = s0.position.x
        c.z = s0.position.z
        d.x = s0.position.x + s0.forward.x * 3.60f
        d.z = s0.position.z + s0.forward.z * 3.60f
        com.example.game.physics.VehiclePhysics.resolveCarCollisions(listOf(c, d), track)
        val sepDist = kotlin.math.hypot(d.x - c.x, d.z - c.z)
        assertTrue("Expected nose-to-tail separation >= 4.10m, got $sepDist", sepDist >= 4.10f)

        // 3. Pinched against guardrail: bump must never shove outer car past visible rail
        val e = makeCar(0)
        val f = makeCar(1)
        val railEdge = track.roadHalfWidth + com.example.game.physics.CarSkinHull.GUARDRAIL_INNER_OFFSET
        f.x = s0.position.x + s0.right.x * (railEdge - 0.92f)
        f.z = s0.position.z + s0.right.z * (railEdge - 0.92f)
        e.x = f.x - s0.right.x * 1.2f
        e.z = f.z - s0.right.z * 1.2f
        com.example.game.physics.VehiclePhysics.resolveCarCollisions(listOf(e, f), track)
        val fProj = track.projectPoint(f.x, f.z, f.sampleIndex)
        val fExt = f.skinHull.lateralExtents(f.headingYaw, fProj.sample.right.x, fProj.sample.right.z)
        assertTrue("Outer car skin must stay inside guardrail after bump", fProj.lateralOffset + fExt[1] <= railEdge + 0.05f)
    }

    @Test
    fun enduranceTracks_matchTargetLengthsSurfacesAndNoGaps() {
        val expectations = listOf(
            Triple(TrackId.OUTBACK_CANYON, 12_500f, setOf(com.example.game.model.TrackSurface.DIRT, com.example.game.model.TrackSurface.TARMACADAM)),
            Triple(TrackId.HARBOR_COAST, 14_000f, setOf(com.example.game.model.TrackSurface.TARMACADAM, com.example.game.model.TrackSurface.ASPHALT)),
            Triple(TrackId.GLACIER_PASS, 16_000f, setOf(com.example.game.model.TrackSurface.SNOW, com.example.game.model.TrackSurface.TARMACADAM)),
            Triple(
                TrackId.GRAND_HORIZON,
                20_000f,
                setOf(
                    com.example.game.model.TrackSurface.ASPHALT,
                    com.example.game.model.TrackSurface.TARMACADAM,
                    com.example.game.model.TrackSurface.DIRT,
                    com.example.game.model.TrackSurface.SNOW
                )
            )
        )
        for ((trackId, targetLen, expectedSurfaces) in expectations) {
            val track = TrackGenerator.buildTrack(trackId)
            assertEquals("Length mismatch for $trackId", targetLen, track.totalLength, targetLen * 0.025f)
            assertTrue("Expected non-empty minimap for $trackId", track.minimapPoints.size in 40..220)
            val presentSurfaces = track.samples.map { it.surface }.toSet()
            assertEquals("Surface mix mismatch for $trackId", expectedSurfaces, presentSurfaces)

            val avgSeg = track.totalLength / track.sampleCount
            for (i in 0 until track.sampleCount) {
                val a = track.sampleAt(i).position
                val b = track.sampleAt(i + 1).position
                val step = kotlin.math.sqrt((b.x - a.x) * (b.x - a.x) + (b.z - a.z) * (b.z - a.z))
                assertTrue("Teleport gap on $trackId at $i: $step vs avg $avgSeg", step < avgSeg * 2.5f)
            }
            assertTrue("Endurance track $trackId must flag isEndurance", trackId.isEndurance)
        }
    }

    @Test
    fun asphaltNitroDrift_preservesMomentumAndStabilizesOnRelease() {
        val track = TrackGenerator.buildTrack(TrackId.SANDBOX_OVAL)
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Drifter", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(com.example.game.model.UpgradeLevels())
        )
        car.resetOnGrid(track, 0)
        val s0 = track.sampleAt(0)
        val startSpeed = 34f
        car.vx = s0.forward.x * startSpeed
        car.vz = s0.forward.z * startSpeed
        car.signedSpeed = startSpeed

        val driftInput = com.example.game.model.ControlInput(throttle = 1f, steer = 0.85f, handbrake = true)
        repeat(60) { // 0.5 s power slide at 120 Hz
            com.example.game.physics.VehiclePhysics.step(
                car, driftInput, track, dt = 1f / 120f, totalRaceMs = 0L, targetLaps = 3, allowMovement = true
            )
        }
        assertTrue("Car should be actively drifting", car.drifting)
        assertTrue("Nitro drift should preserve high forward momentum (got ${car.signedSpeed})", car.signedSpeed >= 24f)

        val releaseInput = com.example.game.model.ControlInput(throttle = 1f, steer = 0f, handbrake = false)
        repeat(45) { // 0.375 s release snap-straighten
            com.example.game.physics.VehiclePhysics.step(
                car, releaseInput, track, dt = 1f / 120f, totalRaceMs = 0L, targetLaps = 3, allowMovement = true
            )
        }
        val fx = kotlin.math.sin(car.headingYaw)
        val fz = kotlin.math.cos(car.headingYaw)
        val lateralVel = kotlin.math.abs(car.vx * (-fz) + car.vz * fx)
        assertTrue("Lateral slip should cleanly snap out after release (got $lateralVel)", lateralVel < 1.2f)
    }

    @Test
    fun appVersionConfig_is0210BetaBuild9() {
        assertEquals("0.2.1.0 (Beta)", com.example.BuildConfig.VERSION_NAME)
        assertEquals(9, com.example.BuildConfig.VERSION_CODE)
    }
}
