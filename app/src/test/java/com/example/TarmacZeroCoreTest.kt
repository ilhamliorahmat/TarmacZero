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
            PacketCodec.encode(LanPacket.LobbyState(TrackId.HIGHLAND.id, true, players))
        ) as? LanPacket.LobbyState
        assertNotNull(lobbyDecoded)
        assertEquals(TrackId.HIGHLAND.id, lobbyDecoded!!.trackId)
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
    fun trackGenerator_buildsHighlandWithElevationAndShortcuts() {
        val highland = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        assertEquals(12_000f, highland.totalLength, 350f)
        assertEquals(3, highland.shortcuts.size)
        assertTrue(highland.minimapPoints.size in 40..300)

        val maxY = highland.samples.maxOf { it.position.y }
        val minY = highland.samples.minOf { it.position.y }
        assertTrue("Expected Highland elevation variation", maxY - minY > 15f)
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
        val track = TrackGenerator.buildTrack(TrackId.HIGHLAND)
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
        val track = TrackGenerator.buildTrack(TrackId.HIGHLAND)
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
        val highland = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        val s0 = highland.sampleAt(20)
        val s1 = highland.sampleAt(21)
        val midX = (s0.position.x + s1.position.x) * 0.5f
        val midZ = (s0.position.z + s1.position.z) * 0.5f
        val h = TrackGenerator.groundHeightInterpolated(highland, midX, midZ, 20)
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
        assertEquals(TrackId.HIGHLAND, TrackId.fromId(TrackId.SANDBOX_OVAL.id))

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
              "schemaVersion": 2,
              "updatedAt": "2026-01-01T00:00:00Z",
              "packs": [
                {
                  "packId": "cars",
                  "name": "Cars Data Pack",
                  "version": "2.0.0",
                  "category": "cars",
                  "minAppVersion": "0.2.2.0",
                  "description": "Parametric car blueprints",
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
        assertEquals(2, parsed.schemaVersion)
        assertEquals(1, parsed.packs.size)
        assertEquals("cars", parsed.packs[0].packId)
        assertEquals(com.example.game.assets.AssetPackCategory.CARS, parsed.packs[0].category)
        assertEquals("0.2.2.0", parsed.packs[0].minAppVersion)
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
    fun proceduralCarBlueprints_allThirteenBuildValidDistinctGeometryAndHulls() {
        val allIds = com.example.game.model.CarCatalog.allCars.map { it.id }
        assertEquals(13, allIds.size)
        val builtIn = com.example.game.model.ProceduralCarBlueprints.builtIn
        assertEquals(1, builtIn.size)

        val rootDir = java.io.File("../asset_packs_src").takeIf { it.isDirectory }
            ?: java.io.File("asset_packs_src")
        val mergedDlc = LinkedHashMap<String, com.example.game.model.ProceduralCarBlueprint>()
        for (car in com.example.game.model.CarCatalog.allCars.filter { !it.isBuiltIn }) {
            val file = java.io.File(rootDir, "${car.dlcPackId}/cars.json")
            mergedDlc.putAll(com.example.game.assets.AssetSecurity.parseCarBlueprintsJson(file.readText(Charsets.UTF_8)))
        }
        assertEquals(12, mergedDlc.size)

        val seenSignatures = mutableSetOf<String>()
        for (id in allIds) {
            val bp = com.example.game.model.ProceduralCarBlueprints.forCar(id, mergedDlc)
            assertEquals(id, bp.carId)
            assertTrue("Invalid dimensions for $id", bp.hasValidDimensions())
            val anchors = bp.wheelAnchors()
            assertEquals(4, anchors.size)
            assertTrue("Front anchors should have positive Z for $id", anchors.count { it.isFront && it.z > 0f } == 2)
            assertTrue("Rear anchors should have negative Z for $id", anchors.count { !it.isFront && it.z < 0f } == 2)

            val geom = com.example.game.render.ProceduralCarBuilder.buildRaw(bp)
            assertTrue("Body vertices missing for $id", geom.bodyVerts.isNotEmpty())
            assertTrue("Wheel vertices missing for $id", geom.wheelVerts.isNotEmpty())
            assertTrue("Trim vertices missing for $id", geom.trimVerts.isNotEmpty())
            assertTrue("Hull must be valid for $id", geom.hull.count in 4..com.example.game.physics.CarSkinHull.MAX_HULL_VERTICES)
            assertTrue("Hull length must be positive for $id", (geom.hull.maxZ - geom.hull.minZ) > 3.0f)
            assertTrue("Hull width must be positive for $id", (geom.hull.maxX - geom.hull.minX) > 1.4f)

            val sig = "${bp.style}:${bp.lengthM}:${bp.widthM}:${bp.chassisHeightM}:${bp.cabinHeightM}:${bp.hasRearWing}:${bp.hasRoofRack}:${bp.hasBullBar}:${bp.hasLightBar}"
            assertTrue("Duplicate silhouette signature for $id: $sig", seenSignatures.add(sig))
        }
    }

    @Test
    fun assetSecurity_parsesCarBlueprintsClampsBoundsAndRejectsInvalidJson() {
        val sec = com.example.game.assets.AssetSecurity
        val validJson = """
            {
              "cars": [
                {
                  "carId": "tarmac_wheelers",
                  "style": "muscle",
                  "lengthM": 99.0,
                  "widthM": 0.2,
                  "chassisHeightM": 0.45,
                  "groundClearanceM": 0.22,
                  "cabinHeightM": 0.38,
                  "cabinLengthRatio": 0.36,
                  "cabinOffsetZRatio": -0.08,
                  "hoodLengthRatio": 0.38,
                  "wheelRadiusM": 0.34,
                  "wheelWidthM": 0.24,
                  "wheelbaseRatio": 0.60,
                  "hasRearWing": true,
                  "hasRoofRack": false,
                  "hasBullBar": false,
                  "hasLightBar": false
                }
              ]
            }
        """.trimIndent()
        val parsed = sec.parseCarBlueprintsJson(validJson)
        val bp = parsed["tarmac_wheelers"]
        assertNotNull(bp)
        assertEquals(com.example.game.model.CarBodyStyle.MUSCLE, bp!!.style)
        assertEquals(5.10f, bp.lengthM, 0.001f)
        assertEquals(1.56f, bp.widthM, 0.001f)
        assertTrue(bp.hasValidDimensions())

        var rejectedHtml = false
        try {
            sec.parseCarBlueprintsJson("<html>challenge</html>")
        } catch (_: IllegalArgumentException) {
            rejectedHtml = true
        }
        assertTrue("HTML challenge must be rejected for cars.json", rejectedHtml)

        var rejectedMissing = false
        try {
            sec.parseCarBlueprintsJson("""{"wrong": []}""")
        } catch (_: IllegalArgumentException) {
            rejectedMissing = true
        }
        assertTrue("Malformed cars.json missing 'cars' array must be rejected", rejectedMissing)
    }

    @Test
    fun assetSecurity_checksAppVersionCompatibility() {
        val sec = com.example.game.assets.AssetSecurity
        assertTrue(sec.isAppVersionCompatible("0.2.2.0 (Beta)", ""))
        assertTrue(sec.isAppVersionCompatible("0.2.2.0 (Beta)", "0.2.2.0"))
        assertTrue(sec.isAppVersionCompatible("0.2.3.0 (Beta)", "0.2.2.0"))
        assertTrue(sec.isAppVersionCompatible("1.0.0", "0.9.9.9"))
        assertFalse(sec.isAppVersionCompatible("0.2.1.0 (Beta)", "0.2.2.0"))
        assertFalse(sec.isAppVersionCompatible("0.2.2.0", "0.2.2.1"))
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
        assertEquals(320, TrackId.HIGHLAND.rewardFirst)
        assertEquals(1200, TrackId.MESA.unlockCost)
        assertEquals(450, TrackId.MESA.rewardFirst)

        val eReward = com.example.game.model.CarCatalog.rewardForRace(TrackId.HIGHLAND, 1, 450)
        val cReward = com.example.game.model.CarCatalog.rewardForRace(TrackId.HIGHLAND, 1, 1100)
        assertEquals(320, eReward)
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
    fun builtInIsolation_onlyHighlandSandboxAndStarterCarAreBundled() {
        assertTrue(TrackId.HIGHLAND.isBuiltIn)
        assertTrue(TrackId.SANDBOX_OVAL.isBuiltIn)
        assertEquals(8, TrackId.dlcTracks.size)
        assertTrue(TrackId.dlcTracks.none { it.isBuiltIn })
        assertTrue(com.example.game.model.BuiltInTrackRecipes.forTrack("highland") != null)
        assertTrue(com.example.game.model.BuiltInTrackRecipes.forTrack("sandbox_oval") != null)
        assertEquals(null, com.example.game.model.BuiltInTrackRecipes.forTrack("harbor"))
        assertEquals(null, com.example.game.model.BuiltInTrackRecipes.forTrack("jakarta"))
        assertEquals(com.example.game.model.CarCatalog.STARTER_CAR_ID, com.example.game.model.ProceduralCarBlueprints.STARTER_BLUEPRINT.carId)
        assertEquals(setOf(com.example.game.model.CarCatalog.STARTER_CAR_ID), com.example.game.model.CarCatalog.allCars.filter { it.isBuiltIn }.map { it.id }.toSet())
    }

    @Test
    fun assetPackSrc_all20ModularDlcPacksParseAndValidate() {
        val rootDir = java.io.File("../asset_packs_src").takeIf { it.isDirectory }
            ?: java.io.File("asset_packs_src")
        assertTrue("Expected asset_packs_src directory", rootDir.isDirectory)

        val expectedMaps = TrackId.dlcTracks.map { it.dlcPackId!! }.toSet()
        val expectedCars = com.example.game.model.CarCatalog.allCars
            .filter { !it.isBuiltIn }
            .map { it.dlcPackId!! }
            .toSet()
        assertEquals(8, expectedMaps.size)
        assertEquals(12, expectedCars.size)

        val mergedCars = LinkedHashMap<String, com.example.game.model.ProceduralCarBlueprint>()
        for (packId in expectedCars) {
            val dir = java.io.File(rootDir, packId)
            assertTrue("Missing car pack dir: $packId", dir.isDirectory)
            assertTrue("Missing pack.json in $packId", java.io.File(dir, "pack.json").isFile)
            val carsFile = java.io.File(dir, "cars.json")
            assertTrue("Missing cars.json in $packId", carsFile.isFile)
            val parsed = com.example.game.assets.AssetSecurity.parseCarBlueprintsJson(carsFile.readText(Charsets.UTF_8))
            assertEquals("Expected 1 car in $packId", 1, parsed.size)
            parsed.values.forEach { assertTrue("Invalid blueprint in $packId", it.hasValidDimensions()) }
            mergedCars.putAll(parsed)
        }
        val expectedNonStarterCarIds = com.example.game.model.CarCatalog.allCars.filter { !it.isBuiltIn }.map { it.id }.toSet()
        assertEquals(expectedNonStarterCarIds, mergedCars.keys)

        val mergedMaps = LinkedHashMap<String, com.example.game.model.TrackRecipe>()
        for (packId in expectedMaps) {
            val dir = java.io.File(rootDir, packId)
            assertTrue("Missing map pack dir: $packId", dir.isDirectory)
            assertTrue("Missing pack.json in $packId", java.io.File(dir, "pack.json").isFile)
            val mapsFile = java.io.File(dir, "maps.json")
            assertTrue("Missing maps.json in $packId", mapsFile.isFile)
            val parsed = com.example.game.assets.AssetSecurity.parseMapRecipesJson(mapsFile.readText(Charsets.UTF_8))
            assertEquals("Expected 1 map in $packId", 1, parsed.size)
            mergedMaps.putAll(parsed)
        }
        assertEquals(TrackId.dlcTracks.map { it.slug }.toSet(), mergedMaps.keys)

        // Build every DLC map from parsed JSON and verify ~12 km length, valid jumps, and shortcuts
        for (tid in TrackId.dlcTracks) {
            val built = TrackGenerator.buildTrack(tid, mergedMaps)
            assertEquals("Length mismatch for $tid", 12_000f, built.totalLength, 350f)
            assertTrue("Expected minimap points for $tid", built.minimapPoints.size in 40..300)
            if (tid.hasJump) {
                assertNotNull("Expected jump spec on $tid", built.jump)
                val jump = built.jump!!
                assertTrue("Expected peak airborne arc > 0 on $tid", jump.airborneArcOffsetAt((jump.gapStartT + jump.gapEndT) * 0.5f) > 1.0f)
                assertTrue("Expected gap samples omitted on $tid", built.samples.any { it.inGap })
            }
        }
    }

    @Test
    fun assetPackManager_buildsDeduplicatedPartFailoverUrls() {
        val mgr = com.example.game.assets.AssetPackManager.Companion
        val base1 = mgr.originBaseUrl("https://cdn.example.com/game/assets/manifest.json?v=1")
        val base2 = mgr.originBaseUrl("https://github.com/org/repo/releases/download/assets-latest/manifest.json")
        assertEquals("https://cdn.example.com/game/assets", base1)
        assertEquals("https://github.com/org/repo/releases/download/assets-latest", base2)
        assertNull(mgr.originBaseUrl("http://insecure.example.com/manifest.json"))

        val part = com.example.game.assets.AssetPackPart(
            filename = "cars.zip",
            url = "https://cdn.example.com/game/assets/cars.zip",
            sha256 = "0".repeat(64),
            sizeBytes = 1024L
        )
        val urls = mgr.buildPartFailoverUrls(part, listOfNotNull(base1, base2))
        assertEquals(
            listOf(
                "https://cdn.example.com/game/assets/cars.zip",
                "https://github.com/org/repo/releases/download/assets-latest/cars.zip"
            ),
            urls
        )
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
        val verts = FloatArray(rawPts.size * com.example.game.physics.CarSkinHull.FLOATS_PER_VERTEX)
        rawPts.forEachIndexed { idx, (x, z) ->
            val base = idx * com.example.game.physics.CarSkinHull.FLOATS_PER_VERTEX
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
    fun offTrackPenalty_removesGuardrailClampAndScalesAtTwoPctPerMeterCappedAt60() {
        assertEquals(0f, com.example.game.physics.VehiclePhysics.offTrackPenaltyFraction(0f), 0.0001f)
        assertEquals(0.20f, com.example.game.physics.VehiclePhysics.offTrackPenaltyFraction(10f), 0.0001f)
        assertEquals(0.60f, com.example.game.physics.VehiclePhysics.offTrackPenaltyFraction(30f), 0.0001f)
        assertEquals(0.60f, com.example.game.physics.VehiclePhysics.offTrackPenaltyFraction(80f), 0.0001f)
        assertEquals(0.95f, com.example.game.physics.VehiclePhysics.effectiveSpeedMultiplier(0f, onShortcut = true), 0.0001f)
        assertEquals(0.80f, com.example.game.physics.VehiclePhysics.effectiveSpeedMultiplier(10f, onShortcut = false), 0.0001f)

        val track = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        val s0 = track.sampleAt(0)
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Starter", bodyColorArgb = 0, accentColorArgb = 0,
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(com.example.game.model.UpgradeLevels())
        )
        car.resetOnGrid(track, 0)
        val targetOffset = track.roadHalfWidth + 10.0f
        car.x = s0.position.x + s0.right.x * targetOffset
        car.z = s0.position.z + s0.right.z * targetOffset
        car.vx = s0.forward.x * 20f
        car.vz = s0.forward.z * 20f

        com.example.game.physics.VehiclePhysics.step(
            car, com.example.game.model.ControlInput(throttle = 1f), track,
            dt = 1f / 120f, totalRaceMs = 0L, targetLaps = 3, allowMovement = true
        )
        val proj = track.projectPoint(car.x, car.z, car.sampleIndex)
        assertTrue("Car must not be clamped back by removed guardrails (lat=${proj.lateralOffset})", proj.lateralOffset > track.roadHalfWidth + 9.0f)
        assertEquals(10.0f, car.offTrackMeters, 0.25f)
        assertEquals(20, car.offTrackPenaltyPct)
    }

    @Test
    fun satCarCollisions_noDoorForcefieldAndPreventsNoseClippingAndWallEscape() {
        val track = TrackGenerator.buildTrack(TrackId.HIGHLAND)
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

        // 3. No guardrail clamp: bumping past the asphalt edge pushes outer car freely onto shoulder
        val e = makeCar(0)
        val f = makeCar(1)
        f.x = s0.position.x + s0.right.x * (track.roadHalfWidth - 0.2f)
        f.z = s0.position.z + s0.right.z * (track.roadHalfWidth - 0.2f)
        e.x = f.x - s0.right.x * 1.2f
        e.z = f.z - s0.right.z * 1.2f
        com.example.game.physics.VehiclePhysics.resolveCarCollisions(listOf(e, f), track)
        val fProj = track.projectPoint(f.x, f.z, f.sampleIndex)
        assertTrue("Outer car should move freely onto shoulder without invisible rail", fProj.lateralOffset > track.roadHalfWidth - 0.2f)
    }

    @Test
    fun mapRecipesParser_rejectsInvalidAndClampsOutOfRangeValues() {
        var threwHtml = false
        try {
            com.example.game.assets.AssetSecurity.parseMapRecipesJson("<html>blocked</html>")
        } catch (_: Exception) {
            threwHtml = true
        }
        assertTrue("HTML challenge must be rejected", threwHtml)

        val validJson = """
            {
              "maps": [{
                "id": "harbor",
                "displayName": "Harbor",
                "biome": "HARBOR",
                "weather": "MIST",
                "targetLengthM": 999999,
                "roadHalfWidth": 99,
                "rawPts": [[0,0],[100,0],[100,100],[0,100]],
                "elevation": {"kind": "FLAT"},
                "surfaceZones": [{"startT": 0.0, "endT": 1.0, "surface": "CONCRETE"}],
                "shortcuts": [],
                "props": []
              }]
            }
        """.trimIndent()
        val parsed = com.example.game.assets.AssetSecurity.parseMapRecipesJson(validJson)
        val recipe = parsed["harbor"]!!
        assertTrue("Target length should be clamped safely", recipe.sanitized().targetLengthM <= 30_000f)
        assertTrue("Road half width should be clamped safely", recipe.sanitized().roadHalfWidth <= 16f)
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
    fun highlandShortcuts_interpolateSmoothElevationWithoutSpikes() {
        val track = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        assertTrue("Highland should have shortcuts", track.shortcuts.isNotEmpty())
        for (sc in track.shortcuts) {
            var prevY: Float? = null
            var prevX = 0f
            var prevZ = 0f
            var prevGrade: Float? = null
            val steps = 80
            for (i in 0..steps) {
                val frac = i.toFloat() / steps
                val rawIdx = frac * (sc.samples.size - 1)
                val i0 = rawIdx.toInt().coerceIn(0, sc.samples.size - 2)
                val t = rawIdx - i0
                val p0 = sc.samples[i0].position
                val p1 = sc.samples[i0 + 1].position
                val x = p0.x + (p1.x - p0.x) * t
                val z = p0.z + (p1.z - p0.z) * t
                val proj = sc.projectPoint(x, z)
                val y = sc.interpolatedHeightAt(x, z, proj)
                if (prevY != null) {
                    val ds = kotlin.math.hypot(x - prevX, z - prevZ).coerceAtLeast(0.01f)
                    val grade = (y - prevY) / ds
                    assertTrue("Shortcut grade too steep: grade=$grade at frac=$frac", kotlin.math.abs(grade) < 0.55f)
                    prevGrade?.let { pg ->
                        val dGrade = kotlin.math.abs(grade - pg)
                        assertTrue("Shortcut slope kink too sharp: dGrade=$dGrade at frac=$frac", dGrade < 0.08f)
                    }
                    prevGrade = grade
                }
                prevX = x
                prevZ = z
                prevY = y
            }
        }
    }

    @Test
    fun matchAiOpponents_shufflesAndRespectsStrictSameClassPolicy() {
        val dlcIds = setOf("monda_city", "folkscart_van", "sheep_trail", "baguette_street", "maung_tactical", "murrika_marro")
        val classEMatches = com.example.game.model.CarCatalog.matchAiOpponents(
            playerTp = 450,
            count = 3,
            installedPackCarIds = dlcIds,
            excludeCarId = "tarmac_wheelers",
            random = kotlin.random.Random(101)
        )
        assertEquals(3, classEMatches.size)
        assertEquals(3, classEMatches.map { it.first.id }.toSet().size)
        classEMatches.forEach { (spec, tp) ->
            assertEquals("Expected Class E car, got ${spec.id} (${spec.baseClass})", com.example.game.model.CarClass.E, spec.baseClass)
            assertTrue("Target TP $tp outside Class E", tp in com.example.game.model.CarClass.E.minTp..com.example.game.model.CarClass.E.maxTp)
        }

        val classDMatches = com.example.game.model.CarCatalog.matchAiOpponents(
            playerTp = 820,
            count = 3,
            installedPackCarIds = dlcIds,
            excludeCarId = "baguette_street",
            random = kotlin.random.Random(202)
        )
        classDMatches.forEach { (spec, tp) ->
            assertEquals("Expected Class D car, got ${spec.id} (${spec.baseClass})", com.example.game.model.CarClass.D, spec.baseClass)
            assertTrue("Target TP $tp outside Class D", tp in com.example.game.model.CarClass.D.minTp..com.example.game.model.CarClass.D.maxTp)
        }

        val distinctOrders = (1..20).map { seed ->
            com.example.game.model.CarCatalog.matchAiOpponents(
                playerTp = 480,
                count = 2,
                installedPackCarIds = dlcIds,
                excludeCarId = "tarmac_wheelers",
                random = kotlin.random.Random(seed)
            ).map { it.first.id }
        }.toSet()
        assertTrue("Shuffled selection should produce multiple lineups across seeds", distinctOrders.size >= 2)
    }

    @Test
    fun terrainHeightfield_matchesHillsSeatsRoadsBoundsBeachAndContrastsHarbor() {
        val highland = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        val summit = highland.recipe.elevation.evaluate(0f, -680f, highland.slopePct)
        assertTrue("Expected steeper Highland summit > 320m, got $summit", summit > 320f)

        val terrain = com.example.game.render.TerrainHeightfieldBuilder.build(highland, com.example.game.model.TrackBiome.HIGHLAND)
        assertTrue("Expected multiple 3D terrain chunks on Highland", terrain.chunks.size >= 8)

        val minH = terrain.heights.minOrNull() ?: 0f
        val maxH = terrain.heights.maxOrNull() ?: 0f
        assertTrue("Expected real 3D height variation in Highland terrain, span=${maxH - minH}", maxH - minH > 40f)

        // Road deck clearance: terrain directly under road samples must never poke above road surface
        for (i in 0 until highland.sampleCount step 20) {
            val s = highland.sampleAt(i)
            if (s.inGap) continue
            val ty = terrain.sampleHeight(s.position.x, s.position.z)
            assertTrue("Terrain $ty poked above road ${s.position.y} at sample $i", ty <= s.position.y - 0.10f)
        }

        // Beach shoreline must stay strictly east of the road bounding box
        val rootDir = java.io.File("../asset_packs_src").takeIf { it.isDirectory }
            ?: java.io.File("asset_packs_src")
        val beachJson = java.io.File(rootDir, "map_beach/maps.json").readText(Charsets.UTF_8)
        val beachRecipes = com.example.game.assets.AssetSecurity.parseMapRecipesJson(beachJson)
        val beach = TrackGenerator.buildTrack(TrackId.BEACH, beachRecipes)
        val beachTerrain = com.example.game.render.TerrainHeightfieldBuilder.build(beach, com.example.game.model.TrackBiome.BEACH)
        assertNotNull("Expected eastShoreX for Beach", beachTerrain.eastShoreX)
        assertTrue("Beach ocean shoreline (${beachTerrain.eastShoreX}) must lie east of track.maxX (${beach.maxX})", beachTerrain.eastShoreX!! > beach.maxX + 10f)

        // Harbor ground must clearly contrast with Harbor sky color
        val hb = com.example.game.model.TrackBiome.HARBOR
        val groundLum = 0.2126f * hb.ground.r + 0.7152f * hb.ground.g + 0.0722f * hb.ground.b
        val skyLum = 0.2126f * hb.sky.r + 0.7152f * hb.sky.g + 0.0722f * hb.sky.b
        assertTrue("Harbor ground ($groundLum) should be clearly darker than sky ($skyLum)", skyLum - groundLum > 0.25f)
    }

    @Test
    fun worldSurface_shortcutsAreTangentMatchedAndGentle() {
        val highland = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        assertTrue("Highland should have shortcuts", highland.shortcuts.isNotEmpty())
        for (sc in highland.shortcuts) {
            val sStart = highland.sampleAt(highland.sampleIndexAtT(sc.spec.tA))
            val sEnd = highland.sampleAt(highland.sampleIndexAtT(sc.spec.tB))
            val scStartFwd = sc.samples.first().forward
            val scEndFwd = sc.samples.last().forward
            val dotStart = (sStart.forward.x * scStartFwd.x + sStart.forward.z * scStartFwd.z).coerceIn(-1f, 1f)
            val dotEnd = (sEnd.forward.x * scEndFwd.x + sEnd.forward.z * scEndFwd.z).coerceIn(-1f, 1f)
            val angleStartDeg = Math.toDegrees(kotlin.math.acos(dotStart.toDouble()))
            val angleEndDeg = Math.toDegrees(kotlin.math.acos(dotEnd.toDouble()))
            assertTrue("Shortcut ${sc.spec.label} entry kink too sharp: $angleStartDeg deg", angleStartDeg <= 18.0)
            assertTrue("Shortcut ${sc.spec.label} exit kink too sharp: $angleEndDeg deg", angleEndDeg <= 18.0)
        }
    }

    @Test
    fun worldSurface_fourWheelGroundingAndPropClearance() {
        val highland = TrackGenerator.buildTrack(TrackId.HIGHLAND)
        val ws = highland.worldSurface

        // Unified prop clearance rejects both main road centerlines AND shortcut lanes/mouths
        val mainSample = highland.sampleAt(120)
        assertFalse(
            "Main road centerline must block props",
            ws.hasPropClearance(mainSample.position.x, mainSample.position.z, margin = 2.0f)
        )
        for (sc in highland.shortcuts) {
            val mid = sc.samples[sc.samples.size / 2]
            assertFalse(
                "Shortcut ${sc.spec.label} centerline must block props",
                ws.hasPropClearance(mid.position.x, mid.position.z, margin = 2.0f)
            )
        }

        // Camera floor clamp never dips below terrain
        val underCam = ws.clampCameraY(mainSample.position.x, -999f, mainSample.position.z, minClearance = 1.85f)
        assertTrue("Camera floor clamp must stay above ground", underCam >= ws.heightAt(mainSample.position.x, mainSample.position.z) + 1.8f)

        // Car grounded with 4-wheel plane stays >= WorldSurface height
        val car = com.example.game.physics.CarPhysicsState(
            id = 0, name = "Test", bodyColorArgb = 0xFFFF5F15.toInt(), accentColorArgb = 0xFF171D23.toInt(),
            isLocalPlayer = true, isAi = false, isRemote = false,
            tuning = VehicleTuning.fromUpgrades(com.example.game.model.UpgradeLevels())
        )
        car.resetOnGrid(highland, 0)
        repeat(10) {
            com.example.game.physics.VehiclePhysics.step(
                car, com.example.game.model.ControlInput(throttle = 0.7f), highland, 1f / 60f, 1000L, 1, allowMovement = true
            )
        }
        val surfaceH = ws.heightAt(car.x, car.z)
        assertTrue("Car y (${car.y}) must never sink below WorldSurface ($surfaceH)", car.y >= surfaceH - 0.02f)

        // Driving > 12m off a shortcut cleanly exits car.onShortcut
        val sc = highland.shortcuts.first()
        val midSc = sc.samples[sc.samples.size / 2]
        car.onShortcut = true
        car.activeShortcutIndex = sc.index
        car.x = midSc.position.x + midSc.right.x * 22f
        car.z = midSc.position.z + midSc.right.z * 22f
        car.vx = 0f
        car.vz = 0f
        com.example.game.physics.VehiclePhysics.step(
            car, com.example.game.model.ControlInput(), highland, 1f / 60f, 1200L, 1, allowMovement = true
        )
        assertFalse("Car > 12m off shortcut must exit onShortcut", car.onShortcut)
    }

    @Test
    fun appVersionConfig_is0240BetaBuild14() {
        assertEquals("0.2.4.0 (Beta)", com.example.BuildConfig.VERSION_NAME)
        assertEquals(14, com.example.BuildConfig.VERSION_CODE)
    }
}
