package com.example.game.render

import com.example.game.model.JumpStyle
import com.example.game.model.LandmarkType
import com.example.game.model.TrackBiome
import com.example.game.model.TrackJumpSpec
import com.example.game.model.TrackPropSpec
import com.example.game.model.colorArgbToFloats
import com.example.game.track.TrackDefinition
import com.example.game.track.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates biome-authentic multi-part scenery, textured window skyscrapers,
 * city monuments, jump piers, shortcut ribbons, and water/oasis planes driven by TrackRecipe.
 */
object WorldLandmarkBuilder {

    fun emitWorldFeatures(
        track: TrackDefinition,
        biome: TrackBiome,
        staticChunksOut: MutableList<TrackChunk>,
        roadChunksOut: MutableList<TrackChunk>,
        buildingChunksOut: MutableList<TrackChunk>,
        terrainHeightAt: ((Float, Float) -> Float)? = null,
        eastShoreX: Float? = null,
        oceanY: Float = -2.4f
    ) {
        val sampleGroundY: (Float, Float) -> Float = { x, z ->
            terrainHeightAt?.invoke(x, z) ?: track.worldSurface.heightAt(x, z)
        }
        val mb = MeshBuilder(32_768)
        val scRoadMb = MeshBuilder(8_192)
        val bldMb = MeshBuilder(16_384)
        val recipe = track.recipe

        // 1. Conformal driveable chord shortcuts (7.0 m wide ribbons drawn in roadChunks polygon-offset pass)
        for (sc in track.shortcuts) {
            val hw = sc.halfWidth
            val surf = sc.spec.surface
            var scV = 0f
            for (k in 0 until sc.samples.lastIndex) {
                val s0 = sc.samples[k]
                val s1 = sc.samples[k + 1]
                val col = if (k % 2 == 0) surf.roadA else surf.roadB
                val segLen = (s1.position - s0.position).length()
                val nextV = scV + segLen / 10f
                scRoadMb.addQuadUv(
                    s0.position - s0.right * hw,
                    s0.position + s0.right * hw,
                    s1.position + s1.right * hw,
                    s1.position - s1.right * hw,
                    0f, scV,
                    1.2f, scV,
                    1.2f, nextV,
                    0f, nextV,
                    col.r, col.g, col.b
                )
                scV = nextV

                // Subtle conformal edge marker strips + welded shoulder apron meeting WorldSurface flush
                val edgeW = 0.24f
                val liftEdge = Vec3(0f, 0.03f, 0f)
                mb.addQuad(
                    s0.position - s0.right * (hw + edgeW) + liftEdge,
                    s0.position - s0.right * hw + liftEdge,
                    s1.position - s1.right * hw + liftEdge,
                    s1.position - s1.right * (hw + edgeW) + liftEdge,
                    surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
                )
                mb.addQuad(
                    s0.position + s0.right * hw + liftEdge,
                    s0.position + s0.right * (hw + edgeW) + liftEdge,
                    s1.position + s1.right * (hw + edgeW) + liftEdge,
                    s1.position + s1.right * hw + liftEdge,
                    surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
                )
                val l0 = s0.position - s0.right * (hw + 1.15f)
                val l1 = s1.position - s1.right * (hw + 1.15f)
                val r0 = s0.position + s0.right * (hw + 1.15f)
                val r1 = s1.position + s1.right * (hw + 1.15f)
                val skL0 = Vec3(l0.x, sampleGroundY(l0.x, l0.z) - 0.12f, l0.z)
                val skL1 = Vec3(l1.x, sampleGroundY(l1.x, l1.z) - 0.12f, l1.z)
                val skR0 = Vec3(r0.x, sampleGroundY(r0.x, r0.z) - 0.12f, r0.z)
                val skR1 = Vec3(r1.x, sampleGroundY(r1.x, r1.z) - 0.12f, r1.z)
                mb.addQuad(
                    skL0,
                    s0.position - s0.right * (hw + edgeW),
                    s1.position - s1.right * (hw + edgeW),
                    skL1,
                    biome.shoulderA.r, biome.shoulderA.g, biome.shoulderA.b
                )
                mb.addQuad(
                    s0.position + s0.right * (hw + edgeW),
                    skR0,
                    skR1,
                    s1.position + s1.right * (hw + edgeW),
                    biome.shoulderB.r, biome.shoulderB.g, biome.shoulderB.b
                )
            }
            // High-visibility emissive entry/exit bollards placed safely outside lane edges
            listOf(sc.samples.first(), sc.samples.last()).forEach { mouth ->
                for (side in listOf(-1f, 1f)) {
                    val bp = mouth.position + mouth.right * (side * (hw + 0.65f))
                    mb.addBox(bp.x, bp.y + 0.75f, bp.z, 0.32f, 1.5f, 0.32f, 0.98f, 0.52f, 0.08f)
                    mb.addBox(bp.x, bp.y + 1.42f, bp.z, 0.42f, 0.28f, 0.42f, 1.0f, 0.90f, 0.35f, a = 0f)
                }
            }
        }

        // 2. Jump ramp piers, hazard strips, pylons, and water channel planes
        val jump = track.jump
        if (jump != null) {
            emitJumpStructure(track, jump, biome, mb)
        }

        // 3. Desert oasis basin or bounded Beach eastern ocean plane (strictly east of shoreline)
        if (recipe.oasisX != null && recipe.oasisZ != null) {
            val ox = recipe.oasisX
            val oz = recipe.oasisZ
            val r = recipe.oasisRadius
            val y = sampleGroundY(ox, oz) - 1.2f
            val wc = biome.waterColor
            val segs = 20
            for (i in 0 until segs) {
                val a0 = (i.toFloat() / segs) * (Math.PI * 2.0).toFloat()
                val a1 = ((i + 1).toFloat() / segs) * (Math.PI * 2.0).toFloat()
                mb.addTriangle(
                    Vec3(ox, y, oz),
                    Vec3(ox + sin(a0) * r, y, oz + cos(a0) * r),
                    Vec3(ox + sin(a1) * r, y, oz + cos(a1) * r),
                    wc.r, wc.g, wc.b
                )
            }
        }
        if (recipe.hasEastOcean) {
            val wc = biome.waterColor
            val shoreX = eastShoreX ?: (track.maxX + 28f)
            val maxX = shoreX + 1200f
            val minZ = track.minZ - 900f
            val maxZ = track.maxZ + 900f
            mb.addQuad(
                Vec3(shoreX, oceanY, minZ),
                Vec3(shoreX, oceanY, maxZ),
                Vec3(maxX, oceanY, maxZ),
                Vec3(maxX, oceanY, minZ),
                wc.r, wc.g, wc.b
            )
        }

        // 4. Recipe-driven landmark monuments and dense biome flora/buildings
        var rng = recipe.seed * 7919 + 13
        fun nextFloat(): Float {
            rng = rng * 1664525 + 1013904223
            return ((rng ushr 8) and 0xFFFFFF) / 16777216f
        }

        for (prop in recipe.props) {
            when (prop.type) {
                LandmarkType.MONAS -> emitMonas(prop, sampleGroundY, mb)
                LandmarkType.BUNDARAN_HI -> emitBundaranHi(prop, sampleGroundY, mb)
                LandmarkType.TUGU_PAHLAWAN -> emitTuguPahlawan(prop, sampleGroundY, mb)
                LandmarkType.SURA_BAYA -> emitSuraBaya(prop, sampleGroundY, mb)
                LandmarkType.OASIS_BASIN -> Unit
                LandmarkType.GANTRY_SIGN -> emitGantrySign(prop, track, biome, mb)
                else -> emitScatteredProps(prop, track, biome, mb, bldMb, sampleGroundY, eastShoreX, ::nextFloat)
            }
        }

        // 5. Lush automatic roadside & midground background belt so no biome ever looks barren
        if (!recipe.isSandbox) {
            emitBackgroundBiomeBelt(track, biome, mb, sampleGroundY, eastShoreX, ::nextFloat)
        }

        val cx = (track.minX + track.maxX) * 0.5f
        val cz = (track.minZ + track.maxZ) * 0.5f
        val rad = maxOf(track.maxX - track.minX, track.maxZ - track.minZ, 200f) * 1.45f

        val data = mb.toFloatArray()
        if (data.isNotEmpty()) {
            staticChunksOut.add(TrackChunk(cx, cz, rad, GlMesh(data)))
        }
        val scRoadData = scRoadMb.toFloatArray()
        if (scRoadData.isNotEmpty()) {
            roadChunksOut.add(TrackChunk(cx, cz, rad, GlMesh(scRoadData)))
        }
        val bldData = bldMb.toFloatArray()
        if (bldData.isNotEmpty()) {
            buildingChunksOut.add(TrackChunk(cx, cz, rad, GlMesh(bldData)))
        }
    }

    private fun emitBackgroundBiomeBelt(
        track: TrackDefinition,
        biome: TrackBiome,
        mb: MeshBuilder,
        sampleGroundY: (Float, Float) -> Float,
        eastShoreX: Float?,
        nextFloat: () -> Float
    ) {
        val n = track.sampleCount
        val isArid = biome == TrackBiome.MESA || biome == TrackBiome.DESERT
        val isTundra = biome == TrackBiome.TUNDRA
        val isCoastal = biome == TrackBiome.BEACH || biome == TrackBiome.HARBOR
        val isUrban = biome == TrackBiome.JAKARTA || biome == TrackBiome.SURABAYA
        val step = (n / 180).coerceAtLeast(3)
        val minClear = track.roadHalfWidth + 14.5f

        for (i in 0 until n step step) {
            val s = track.sampleAt(i)
            if (s.inGap || s.nearShortcutMouth) continue
            for (side in listOf(-1f, 1f)) {
                val dist = minClear + 4f + nextFloat() * 44f
                val pos = s.position + s.right * (side * dist)
                if (eastShoreX != null && pos.x > eastShoreX - 6f) continue
                if (!track.worldSurface.hasPropClearance(pos.x, pos.z, margin = 10.5f)) continue
                val y = sampleGroundY(pos.x, pos.z)
                val sc = 0.85f + nextFloat() * 0.65f
                when {
                    isUrban -> {
                        if (nextFloat() < 0.6f) {
                            emitBroadleafTree(mb, pos.x, y - 0.15f, pos.z, 0.82f * sc, biome, i)
                        } else {
                            mb.addFoliagePuff(pos.x, y + 0.55f, pos.z, 2.2f, 1.1f, 1.4f, biome.foliageA.r, biome.foliageA.g, biome.foliageA.b, 6)
                        }
                    }
                    isCoastal -> {
                        if (nextFloat() < 0.62f) {
                            emitPalmTree(mb, pos.x, y - 0.15f, pos.z, sc, biome, nextFloat())
                        } else {
                            mb.addFoliagePuff(pos.x, y + 0.5f, pos.z, 1.9f * sc, 1.05f * sc, 1.7f * sc, biome.foliageB.r, biome.foliageB.g, biome.foliageB.b, 6)
                        }
                    }
                    isTundra -> {
                        if (nextFloat() < 0.72f) {
                            emitPineTree(mb, pos.x, y - 0.15f, pos.z, sc, biome, true)
                        } else {
                            mb.addFoliagePuff(pos.x, y + 0.45f * sc, pos.z, 2.6f * sc, 1.85f * sc, 2.3f * sc, biome.mountainA.r, biome.mountainA.g, biome.mountainA.b, 6)
                        }
                    }
                    isArid -> {
                        if (nextFloat() < 0.55f) {
                            val w = 2.8f + nextFloat() * 4.2f
                            val h = 1.8f + nextFloat() * 3.8f
                            mb.addFoliagePuff(pos.x, y + h * 0.12f, pos.z, w, h * 1.18f, w * 0.82f, biome.mountainA.r, biome.mountainA.g, biome.mountainA.b, 6)
                        } else {
                            emitCactus(mb, pos.x, y - 0.12f, pos.z, sc * 0.9f)
                        }
                    }
                    else -> {
                        emitBroadleafTree(mb, pos.x, y - 0.15f, pos.z, sc, biome, i)
                        if (nextFloat() < 0.65f) {
                            val bx = pos.x + (nextFloat() - 0.5f) * 6f
                            val bz = pos.z + (nextFloat() - 0.5f) * 6f
                            if (track.worldSurface.hasPropClearance(bx, bz, margin = 8.0f)) {
                                val by = sampleGroundY(bx, bz)
                                mb.addFoliagePuff(bx, by + 0.48f, bz, 1.8f, 1.1f, 1.7f, biome.foliageB.r, biome.foliageB.g, biome.foliageB.b, 5)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun emitBroadleafTree(mb: MeshBuilder, x: Float, y: Float, z: Float, scale: Float, biome: TrackBiome, seedIdx: Int) {
        val fA = biome.foliageA
        val fB = biome.foliageB
        val h = 4.2f * scale
        mb.addTaperedTrunk(x, y, z, 0.48f * scale, 0.22f * scale, h, 5, 0.14f * scale, -0.08f * scale, 0.36f, 0.24f, 0.16f)
        val c1 = if (seedIdx % 2 == 0) fA else fB
        val c2 = if (seedIdx % 2 == 0) fB else fA
        mb.addFoliagePuff(x + 0.1f * scale, y + h + 0.9f * scale, z, 2.25f * scale, 1.7f * scale, 2.15f * scale, c1.r, c1.g, c1.b, 6)
        mb.addFoliagePuff(x - 1.25f * scale, y + h + 0.2f * scale, z + 0.6f * scale, 1.45f * scale, 1.2f * scale, 1.35f * scale, c2.r, c2.g, c2.b, 5)
        mb.addFoliagePuff(x + 1.2f * scale, y + h + 0.35f * scale, z - 0.5f * scale, 1.35f * scale, 1.15f * scale, 1.3f * scale, c1.r * 1.06f, c1.g * 1.06f, c1.b, 5)
    }

    private fun emitPineTree(mb: MeshBuilder, x: Float, y: Float, z: Float, scale: Float, biome: TrackBiome, snowCapped: Boolean) {
        mb.addTaperedTrunk(x, y, z, 0.38f * scale, 0.14f * scale, 5.0f * scale, 5, 0f, 0f, 0.34f, 0.22f, 0.15f)
        mb.addPineTier(x, y + 1.7f * scale, z, 2.5f * scale, 2.3f * scale, 7, 0f, biome.foliageA.r, biome.foliageA.g, biome.foliageA.b)
        mb.addPineTier(x, y + 3.0f * scale, z, 1.95f * scale, 2.1f * scale, 7, 0.4f, biome.foliageA.r * 1.06f, biome.foliageA.g * 1.08f, biome.foliageA.b)
        val topR = if (snowCapped) 0.86f else biome.foliageB.r
        val topG = if (snowCapped) 0.93f else biome.foliageB.g
        val topB = if (snowCapped) 0.98f else biome.foliageB.b
        mb.addPineTier(x, y + 4.3f * scale, z, 1.35f * scale, 1.85f * scale, 7, 0.85f, topR, topG, topB)
    }

    private fun emitPalmTree(mb: MeshBuilder, x: Float, y: Float, z: Float, scale: Float, biome: TrackBiome, jitter: Float) {
        val leanX = (jitter - 0.5f) * 2.1f * scale
        val leanZ = (0.35f - jitter * 0.7f) * 1.4f * scale
        val h = 7.4f * scale
        mb.addTaperedTrunk(x, y, z, 0.32f * scale, 0.16f * scale, h, 5, leanX, leanZ, 0.45f, 0.31f, 0.19f)
        val crown = Vec3(x + leanX, y + h, z + leanZ)
        for (k in 0 until 6) {
            val yaw = jitter * 6f + (k.toFloat() / 6f) * (2f * PI.toFloat())
            val col = if (k % 2 == 0) biome.foliageA else biome.foliageB
            mb.addLeafFrond(crown, yaw, 3.6f * scale, 0.55f * scale, 0.75f, col.r, col.g, col.b)
        }
    }

    private fun emitCactus(mb: MeshBuilder, x: Float, y: Float, z: Float, scale: Float) {
        val h = 4.6f * scale
        mb.addTaperedTrunk(x, y, z, 0.42f * scale, 0.34f * scale, h, 5, 0f, 0f, 0.24f, 0.52f, 0.24f)
        mb.addBox(x + 0.7f * scale, y + h * 0.56f, z, 0.85f * scale, 0.42f * scale, 0.42f * scale, 0.24f, 0.50f, 0.24f)
        mb.addTaperedTrunk(x + 0.98f * scale, y + h * 0.56f, z, 0.25f * scale, 0.20f * scale, 1.5f * scale, 5, 0f, 0f, 0.26f, 0.55f, 0.25f)
        mb.addBox(x - 0.65f * scale, y + h * 0.44f, z, 0.78f * scale, 0.40f * scale, 0.40f * scale, 0.24f, 0.50f, 0.24f)
        mb.addTaperedTrunk(x - 0.90f * scale, y + h * 0.44f, z, 0.23f * scale, 0.19f * scale, 1.25f * scale, 5, 0f, 0f, 0.26f, 0.55f, 0.25f)
    }

    private fun emitJumpStructure(
        track: TrackDefinition,
        jump: TrackJumpSpec,
        biome: TrackBiome,
        mb: MeshBuilder
    ) {
        val pierCol = colorArgbToFloats(jump.pierColorArgb)
        val n = track.sampleCount
        val rw = track.roadHalfWidth
        val gsIdx = track.sampleIndexAtT(jump.gapStartT)
        val geIdx = track.sampleIndexAtT(jump.gapEndT)
        val launchSample = track.sampleAt(gsIdx)
        val landSample = track.sampleAt(geIdx)
        val midPos = (launchSample.position + landSample.position) * 0.5f
        val baseY = (launchSample.baseY + landSample.baseY) * 0.5f

        for (lip in listOf(launchSample, landSample)) {
            val pierH = (lip.position.y - (lip.baseY - jump.pierDepth)).coerceAtLeast(4f)
            val pierCy = lip.position.y - pierH * 0.5f
            mb.addOrientedBox(
                center = Vec3(lip.position.x, pierCy, lip.position.z),
                forward = lip.forward,
                sx = rw * 2.15f,
                sy = pierH,
                sz = 4.2f,
                r = pierCol[0], g = pierCol[1], b = pierCol[2]
            )
            // Bright emissive hazard launch/catch stripe across road edge
            mb.addOrientedBox(
                center = lip.position + Vec3(0f, 0.09f, 0f),
                forward = lip.forward,
                sx = rw * 2.0f,
                sy = 0.14f,
                sz = 1.6f,
                r = 1.0f, g = 0.78f, b = 0.12f,
                a = 0f
            )
            if (jump.style == JumpStyle.SURAMADU_PYLONS || jump.style == JumpStyle.SEA_QUAY || jump.style == JumpStyle.FLYOVER_ROAD) {
                val towerH = if (jump.style == JumpStyle.SURAMADU_PYLONS) 26f else 13f
                for (side in listOf(-1f, 1f)) {
                    val tp = lip.position + lip.right * (side * (rw + 2.2f))
                    mb.addOrientedBox(
                        center = tp + Vec3(0f, towerH * 0.5f - 2f, 0f),
                        forward = lip.forward,
                        sx = 1.4f,
                        sy = towerH,
                        sz = 1.6f,
                        r = pierCol[0] * 1.1f, g = pierCol[1] * 1.1f, b = pierCol[2] * 1.1f
                    )
                    mb.addBox(tp.x, tp.y + towerH - 1.5f, tp.z, 1.5f, 0.65f, 1.5f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b, a = 0f)
                }
            }
        }

        val waterY = jump.waterY
        if (waterY != null) {
            val wc = biome.waterColor
            val fwd = (landSample.position - launchSample.position).let { Vec3(it.x, 0f, it.z).normalized() }
            val perp = Vec3(-fwd.z, 0f, fwd.x).normalized()
            val yWorld = baseY + waterY
            val hw = jump.channelHalfWidth
            val ph = jump.channelPerpHalf
            val p0 = Vec3(midPos.x, yWorld, midPos.z) - fwd * hw - perp * ph
            val p1 = Vec3(midPos.x, yWorld, midPos.z) + fwd * hw - perp * ph
            val p2 = Vec3(midPos.x, yWorld, midPos.z) + fwd * hw + perp * ph
            val p3 = Vec3(midPos.x, yWorld, midPos.z) - fwd * hw + perp * ph
            mb.addQuad(p0, p1, p2, p3, wc.r, wc.g, wc.b)
        }
        val lsIdx = track.sampleIndexAtT(jump.launchStartT)
        for (k in 0 until 6) {
            val idx = (lsIdx + k * ((gsIdx - lsIdx).coerceAtLeast(1) / 6)).coerceIn(0, n - 1)
            val s = track.sampleAt(idx)
            for (side in listOf(-1f, 1f)) {
                val p = s.position + s.right * (side * (rw + 1.0f))
                mb.addBox(p.x, p.y + 0.9f, p.z, 0.25f, 1.8f, 0.25f, 0.98f, 0.56f, 0.08f)
                mb.addBox(p.x, p.y + 1.75f, p.z, 0.34f, 0.26f, 0.34f, 1.0f, 0.85f, 0.2f, a = 0f)
            }
        }
    }

    private fun emitGantrySign(prop: TrackPropSpec, track: TrackDefinition, biome: TrackBiome, mb: MeshBuilder) {
        val t = prop.tPos ?: 0.25f
        val s = track.sampleAt(track.sampleIndexAtT(t))
        val rw = track.roadHalfWidth
        val h = 7.2f
        val span = (rw + 1.8f) * 2f
        val left = s.position - s.right * (rw + 1.8f)
        val right = s.position + s.right * (rw + 1.8f)
        mb.addOrientedBox(left + Vec3(0f, h * 0.5f, 0f), s.forward, 0.7f, h, 0.7f, 0.22f, 0.26f, 0.32f)
        mb.addOrientedBox(right + Vec3(0f, h * 0.5f, 0f), s.forward, 0.7f, h, 0.7f, 0.22f, 0.26f, 0.32f)
        mb.addOrientedBox(s.position + Vec3(0f, h, 0f), s.forward, span, 1.6f, 0.75f, 0.08f, 0.38f, 0.26f)
        mb.addOrientedBox(s.position + Vec3(0f, h + 0.85f, 0f), s.forward, span + 0.3f, 0.28f, 0.88f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b, a = 0f)
    }

    private fun groundYAt(track: TrackDefinition, x: Float, z: Float): Float {
        return if (track.recipe.hasHills) {
            track.recipe.elevation.evaluate(x, z, track.slopePct)
        } else {
            track.recipe.elevation.baseOffset
        }
    }

    private fun emitMonas(prop: TrackPropSpec, sampleGroundY: (Float, Float) -> Float, mb: MeshBuilder) {
        val x = prop.worldX ?: -48f
        val z = prop.worldZ ?: -477f
        val y = sampleGroundY(x, z)
        mb.addBox(x, y + 3.5f, z, 28f, 17f, 28f, 0.86f, 0.88f, 0.90f)
        mb.addBox(x, y + 48f, z, 9f, 76f, 9f, 0.92f, 0.94f, 0.96f)
        mb.addBox(x, y + 88f, z, 13f, 4f, 13f, 0.85f, 0.87f, 0.90f)
        mb.addCone(x, y + 90f, z, 5.2f, 14f, 8, 1.0f, 0.82f, 0.18f)
        mb.addFoliagePuff(x, y + 96f, z, 4.6f, 6.0f, 4.6f, 1.0f, 0.86f, 0.24f, 6)
    }

    private fun emitBundaranHi(prop: TrackPropSpec, sampleGroundY: (Float, Float) -> Float, mb: MeshBuilder) {
        val x = prop.worldX ?: 143f
        val z = prop.worldZ ?: -1239f
        val y = sampleGroundY(x, z)
        mb.addBox(x, y - 0.8f, z, 38f, 6.4f, 38f, 0.12f, 0.56f, 0.82f, a = 0.5f)
        mb.addBox(x, y + 4.5f, z, 10f, 7f, 10f, 0.86f, 0.88f, 0.90f)
        mb.addBox(x, y + 18f, z, 2.6f, 22f, 2.6f, 0.30f, 0.34f, 0.40f)
        mb.addBox(x, y + 30f, z, 11f, 1.4f, 1.4f, 1.0f, 0.88f, 0.42f, a = 0f)
    }

    private fun emitTuguPahlawan(prop: TrackPropSpec, sampleGroundY: (Float, Float) -> Float, mb: MeshBuilder) {
        val x = prop.worldX ?: -46f
        val z = prop.worldZ ?: 649f
        val y = sampleGroundY(x, z)
        mb.addBox(x, y + 0.0f, z, 22f, 10f, 22f, 0.78f, 0.74f, 0.68f)
        mb.addTaperedTrunk(x, y + 5f, z, 5.2f, 1.2f, 44f, 10, 0f, 0f, 0.95f, 0.94f, 0.91f)
    }

    private fun emitSuraBaya(prop: TrackPropSpec, sampleGroundY: (Float, Float) -> Float, mb: MeshBuilder) {
        val x = prop.worldX ?: 93f
        val z = prop.worldZ ?: -603f
        val y = sampleGroundY(x, z)
        mb.addBox(x, y + 0.5f, z, 14f, 11f, 14f, 0.72f, 0.74f, 0.76f)
        mb.addTaperedTrunk(x - 3f, y + 6f, z, 3.2f, 1.2f, 18f, 6, -1.2f, 0f, 0.68f, 0.76f, 0.82f)
        mb.addTaperedTrunk(x + 3f, y + 6f, z, 3.0f, 1.1f, 16f, 6, 1.2f, 0f, 0.24f, 0.56f, 0.34f)
    }

    private fun emitScatteredProps(
        prop: TrackPropSpec,
        track: TrackDefinition,
        biome: TrackBiome,
        mb: MeshBuilder,
        bldMb: MeshBuilder,
        sampleGroundY: (Float, Float) -> Float,
        eastShoreX: Float?,
        nextFloat: () -> Float
    ) {
        val count = prop.count.coerceIn(0, 320)
        if (count <= 0) return
        val n = track.sampleCount
        val minClear = track.roadHalfWidth + 6.5f
        for (i in 0 until count) {
            val sIdx = ((i * n) / count + (nextFloat() * 11f).toInt()) % n
            val s = track.sampleAt(sIdx)
            if (s.inGap) continue
            val side = if (i % 2 == 0) 1f else -1f
            val offset = prop.minOffset + (prop.maxOffset - prop.minOffset) * nextFloat()
            val pos = s.position + s.right * (side * maxOf(offset, minClear))
            if (eastShoreX != null && pos.x > eastShoreX - 6f) continue
            if (!track.worldSurface.hasPropClearance(pos.x, pos.z, margin = 6.5f)) continue
            val y = sampleGroundY(pos.x, pos.z)

            when (prop.type) {
                LandmarkType.SKYSCRAPERS -> {
                    val w = 15f + nextFloat() * 18f
                    val d = 15f + nextFloat() * 18f
                    val h = 32f + nextFloat() * 88f
                    val wallAlpha = if (biome.isNight) 0.25f else 1f
                    val tone = if (biome.isNight) 0.76f + nextFloat() * 0.22f else 0.72f + nextFloat() * 0.22f
                    // Deep -5m foundation skirt + stepped podium + UV window-grid shaft + crown + beacon
                    bldMb.addTexturedBuildingBox(pos.x, y + 2.0f, pos.z, w * 1.15f, 14f, d * 1.15f, tone * 0.85f, tone * 0.88f, tone * 0.94f, wallAlpha)
                    bldMb.addTexturedBuildingBox(pos.x, y + h * 0.5f, pos.z, w, h, d, tone, tone * 1.02f, (tone * 1.06f).coerceAtMost(1f), wallAlpha)
                    if (h > 55f) {
                        bldMb.addTexturedBuildingBox(pos.x, y + h + 8f, pos.z, w * 0.65f, 16f, d * 0.65f, tone * 0.92f, tone * 0.95f, tone, wallAlpha)
                        mb.addBox(pos.x, y + h + 16.6f, pos.z, w * 0.68f, 0.9f, d * 0.68f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b, a = 0f)
                        mb.addBox(pos.x, y + h + 22f, pos.z, 0.6f, 10f, 0.6f, 0.5f, 0.55f, 0.62f)
                        mb.addBox(pos.x, y + h + 27.3f, pos.z, 1.0f, 1.0f, 1.0f, 1.0f, 0.24f, 0.18f, a = 0f)
                    } else {
                        mb.addBox(pos.x, y + h + 0.6f, pos.z, w * 0.78f, 0.85f, d * 0.78f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b, a = 0f)
                    }
                }
                LandmarkType.COLONIAL_BUILDINGS -> {
                    val w = 12f + nextFloat() * 12f
                    val d = 10f + nextFloat() * 10f
                    val h = 9f + nextFloat() * 9f
                    bldMb.addTexturedBuildingBox(pos.x, y + h * 0.5f - 2.5f, pos.z, w, h + 5f, d, 0.92f, 0.86f, 0.76f, if (biome.isNight) 0.45f else 1f)
                    mb.addCone(pos.x, y + h, pos.z, maxOf(w, d) * 0.66f, 4.6f, 4, 0.68f, 0.30f, 0.18f)
                }
                LandmarkType.CONTAINERS -> {
                    val stacks = 1 + (i % 3)
                    val col = when (i % 4) {
                        0 -> floatArrayOf(0.84f, 0.24f, 0.18f)
                        1 -> floatArrayOf(0.10f, 0.48f, 0.78f)
                        2 -> floatArrayOf(0.92f, 0.62f, 0.10f)
                        else -> floatArrayOf(0.18f, 0.60f, 0.36f)
                    }
                    for (st in 0 until stacks) {
                        mb.addBox(pos.x, y + 1.4f + st * 2.85f, pos.z, 3.2f, 2.7f, 12.2f, col[0], col[1], col[2])
                    }
                }
                LandmarkType.PORT_CRANES -> {
                    mb.addBox(pos.x - 2.2f, y + 15f, pos.z, 1.4f, 30f, 1.8f, 0.90f, 0.54f, 0.10f)
                    mb.addBox(pos.x + 2.2f, y + 15f, pos.z, 1.4f, 30f, 1.8f, 0.90f, 0.54f, 0.10f)
                    mb.addBox(pos.x + 12f, y + 26f, pos.z, 32f, 2.2f, 2.4f, 0.94f, 0.64f, 0.12f)
                    mb.addBox(pos.x + 27.5f, y + 27.5f, pos.z, 1.0f, 1.0f, 1.0f, 1.0f, 0.30f, 0.14f, a = 0f)
                }
                LandmarkType.PALMS -> {
                    emitPalmTree(mb, pos.x, y, pos.z, 1.0f + nextFloat() * 0.45f, biome, nextFloat())
                }
                LandmarkType.HYBRID_FOREST, LandmarkType.KAPOK_TREES -> {
                    val sc = if (prop.type == LandmarkType.KAPOK_TREES) 1.55f else 0.95f + nextFloat() * 0.55f
                    emitBroadleafTree(mb, pos.x, y, pos.z, sc, biome, i)
                }
                LandmarkType.SNOW_FOREST -> {
                    emitPineTree(mb, pos.x, y, pos.z, 1.0f + nextFloat() * 0.55f, biome, true)
                }
                LandmarkType.BANANA_PLANTS, LandmarkType.FERNS -> {
                    val sc = 0.72f + nextFloat() * 0.45f
                    for (k in 0 until 5) {
                        val yaw = nextFloat() * 6.28f
                        mb.addLeafFrond(Vec3(pos.x, y + 1.0f * sc, pos.z), yaw, 2.4f * sc, 0.52f * sc, 0.65f, biome.foliageB.r, biome.foliageB.g, biome.foliageB.b)
                    }
                }
                LandmarkType.CACTI -> {
                    emitCactus(mb, pos.x, y, pos.z, 0.95f + nextFloat() * 0.5f)
                }
                LandmarkType.ROCKS, LandmarkType.SANDSTONE_RUINS -> {
                    val w = 3.2f + nextFloat() * 4.8f
                    val h = 2.4f + nextFloat() * 5.2f
                    // Embed boulder clusters deeply (-0.30 * h) so slopes never expose flat undersides
                    mb.addFoliagePuff(pos.x, y + h * 0.10f, pos.z, w * 0.72f, h * 0.78f, w * 0.62f, biome.mountainA.r, biome.mountainA.g, biome.mountainA.b, 6)
                    mb.addFoliagePuff(pos.x + w * 0.45f, y + h * 0.02f, pos.z - w * 0.25f, w * 0.48f, h * 0.58f, w * 0.42f, biome.mountainB.r, biome.mountainB.g, biome.mountainB.b, 5)
                }
                LandmarkType.ICE_SPIRES -> {
                    mb.addTaperedTrunk(pos.x, y - 1.5f, pos.z, 2.6f + nextFloat() * 2.0f, 0.4f, 11.5f + nextFloat() * 12f, 5, 0.8f, -0.5f, 0.78f, 0.92f, 1.0f)
                }
                LandmarkType.ALPINE_CABINS -> {
                    mb.addBox(pos.x, y + 0.6f, pos.z, 7.2f, 9.2f, 6.2f, 0.52f, 0.34f, 0.21f)
                    mb.addBox(pos.x, y + 2.8f, pos.z + 3.16f, 2.0f, 1.6f, 0.16f, 1.0f, 0.86f, 0.48f, a = 0f)
                    mb.addCone(pos.x, y + 5.2f, pos.z, 5.6f, 3.6f, 4, 0.92f, 0.95f, 0.99f)
                }
                LandmarkType.LIFEGUARD_TOWERS -> {
                    mb.addBox(pos.x, y + 0.8f, pos.z, 3.4f, 9.6f, 3.4f, 0.90f, 0.92f, 0.94f)
                    mb.addBox(pos.x, y + 6.0f, pos.z, 3.8f, 2.2f, 3.8f, 0.94f, 0.26f, 0.22f)
                }
                LandmarkType.BEACH_UMBRELLAS -> {
                    mb.addTaperedTrunk(pos.x, y - 0.35f, pos.z, 0.12f, 0.09f, 3.35f, 5, 0f, 0f, 0.82f, 0.78f, 0.68f)
                    val col = if (i % 2 == 0) floatArrayOf(0.96f, 0.38f, 0.22f) else floatArrayOf(0.08f, 0.72f, 0.92f)
                    mb.addPineTier(pos.x, y + 2.4f, pos.z, 2.4f, 1.0f, 8, 0f, col[0], col[1], col[2])
                }
                LandmarkType.STREETLIGHTS -> {
                    mb.addBox(pos.x, y + 4.2f, pos.z, 0.28f, 8.4f, 0.28f, 0.28f, 0.32f, 0.38f)
                    mb.addBox(pos.x, y + 8.3f, pos.z, 1.6f, 0.32f, 0.62f, biome.pylonLamp.r, biome.pylonLamp.g, biome.pylonLamp.b, a = 0f)
                }
                LandmarkType.MARKER_POSTS -> {
                    mb.addBox(pos.x, y + 0.9f, pos.z, 0.22f, 1.8f, 0.22f, 0.96f, 0.48f, 0.08f)
                    mb.addBox(pos.x, y + 1.68f, pos.z, 0.28f, 0.24f, 0.28f, 1.0f, 0.88f, 0.32f, a = 0f)
                }
                else -> Unit
            }
        }
    }
}
