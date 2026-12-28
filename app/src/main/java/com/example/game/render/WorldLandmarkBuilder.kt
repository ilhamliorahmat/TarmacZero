package com.example.game.render

import com.example.game.model.JumpStyle
import com.example.game.model.LandmarkType
import com.example.game.model.TrackBiome
import com.example.game.model.TrackJumpSpec
import com.example.game.model.TrackPropSpec
import com.example.game.model.colorArgbToFloats
import com.example.game.track.TrackDefinition
import com.example.game.track.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates stylized low-poly environmental props, city monuments, jump piers,
 * shortcut ribbons, and water/oasis planes driven by TrackRecipe.
 */
object WorldLandmarkBuilder {

    fun emitWorldFeatures(
        track: TrackDefinition,
        biome: TrackBiome,
        staticChunksOut: MutableList<TrackChunk>
    ) {
        val mb = MeshBuilder(16_384)
        val recipe = track.recipe

        // 1. Driveable chord shortcuts (7.0 m wide ribbons + entry bollards)
        for (sc in track.shortcuts) {
            val hw = sc.halfWidth
            val surf = sc.spec.surface
            for (k in 0 until sc.samples.lastIndex) {
                val s0 = sc.samples[k]
                val s1 = sc.samples[k + 1]
                val col = if (k % 2 == 0) surf.roadA else surf.roadB
                val lift = Vec3(0f, 0.08f, 0f)
                mb.addQuad(
                    s0.position - s0.right * hw + lift,
                    s0.position + s0.right * hw + lift,
                    s1.position + s1.right * hw + lift,
                    s1.position - s1.right * hw + lift,
                    col.r, col.g, col.b
                )
                // Edge marker strip
                val edgeW = 0.22f
                mb.addQuad(
                    s0.position - s0.right * (hw + edgeW) + lift,
                    s0.position - s0.right * hw + lift,
                    s1.position - s1.right * hw + lift,
                    s1.position - s1.right * (hw + edgeW) + lift,
                    surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
                )
                mb.addQuad(
                    s0.position + s0.right * hw + lift,
                    s0.position + s0.right * (hw + edgeW) + lift,
                    s1.position + s1.right * (hw + edgeW) + lift,
                    s1.position + s1.right * hw + lift,
                    surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
                )
            }
            // High-visibility entry/exit bollards
            listOf(sc.samples.first(), sc.samples.last()).forEach { mouth ->
                for (side in listOf(-1f, 1f)) {
                    val bp = mouth.position + mouth.right * (side * (hw + 0.55f))
                    mb.addBox(bp.x, bp.y + 0.75f, bp.z, 0.32f, 1.5f, 0.32f, 0.98f, 0.52f, 0.08f)
                    mb.addBox(bp.x, bp.y + 1.38f, bp.z, 0.38f, 0.24f, 0.38f, 0.96f, 0.98f, 0.99f)
                }
            }
        }

        // 2. Jump ramp piers, hazard strips, pylons, and water channel planes
        val jump = track.jump
        if (jump != null) {
            emitJumpStructure(track, jump, biome, mb)
        }

        // 3. Desert oasis basin or Beach eastern ocean plane
        if (recipe.oasisX != null && recipe.oasisZ != null) {
            val ox = recipe.oasisX
            val oz = recipe.oasisZ
            val r = recipe.oasisRadius
            val y = (if (recipe.hasHills) recipe.elevation.evaluate(ox, oz, track.slopePct) else recipe.elevation.baseOffset) - 2.2f
            val wc = biome.waterColor
            val segs = 18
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
            val oceanY = -3.6f
            val minX = track.maxX - 90f
            val maxX = track.maxX + 1200f
            val minZ = track.minZ - 900f
            val maxZ = track.maxZ + 900f
            mb.addQuad(
                Vec3(minX, oceanY, minZ),
                Vec3(minX, oceanY, maxZ),
                Vec3(maxX, oceanY, maxZ),
                Vec3(maxX, oceanY, minZ),
                wc.r, wc.g, wc.b
            )
        }

        // 4. Recipe-driven landmark monuments and biome flora/buildings
        var rng = recipe.seed * 7919 + 13
        fun nextFloat(): Float {
            rng = rng * 1664525 + 1013904223
            return ((rng ushr 8) and 0xFFFFFF) / 16777216f
        }

        for (prop in recipe.props) {
            when (prop.type) {
                LandmarkType.MONAS -> emitMonas(prop, track, mb)
                LandmarkType.BUNDARAN_HI -> emitBundaranHi(prop, track, mb)
                LandmarkType.TUGU_PAHLAWAN -> emitTuguPahlawan(prop, track, mb)
                LandmarkType.SURA_BAYA -> emitSuraBaya(prop, track, mb)
                LandmarkType.OASIS_BASIN -> Unit // handled above
                LandmarkType.GANTRY_SIGN -> emitGantrySign(prop, track, biome, mb)
                else -> emitScatteredProps(prop, track, biome, mb, ::nextFloat)
            }
        }

        val data = mb.toFloatArray()
        if (data.isNotEmpty()) {
            val cx = (track.minX + track.maxX) * 0.5f
            val cz = (track.minZ + track.maxZ) * 0.5f
            val rad = maxOf(track.maxX - track.minX, track.maxZ - track.minZ, 200f) * 1.4f
            staticChunksOut.add(TrackChunk(cx, cz, rad, GlMesh(data)))
        }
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

        // Concrete/stone/ice piers supporting launch & catch lips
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
            // High-contrast hazard launch/catch stripe across road edge
            mb.addOrientedBox(
                center = lip.position + Vec3(0f, 0.09f, 0f),
                forward = lip.forward,
                sx = rw * 2.0f,
                sy = 0.14f,
                sz = 1.6f,
                r = 0.98f, g = 0.72f, b = 0.08f
            )
            // Bridge pylons for Suramadu / Sea Quay / Flyover styles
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
                    // Beacon cap
                    mb.addBox(tp.x, tp.y + towerH - 1.5f, tp.z, 1.5f, 0.6f, 1.5f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b)
                }
            }
        }

        // Carved water/channel ribbon beneath gap when waterY is specified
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
        // Subtle approach chevron rails along ramp approaches
        val lsIdx = track.sampleIndexAtT(jump.launchStartT)
        for (k in 0 until 6) {
            val idx = (lsIdx + k * ((gsIdx - lsIdx).coerceAtLeast(1) / 6)).coerceIn(0, n - 1)
            val s = track.sampleAt(idx)
            for (side in listOf(-1f, 1f)) {
                val p = s.position + s.right * (side * (rw + 1.0f))
                mb.addBox(p.x, p.y + 0.9f, p.z, 0.25f, 1.8f, 0.25f, 0.98f, 0.56f, 0.08f)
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
        mb.addOrientedBox(s.position + Vec3(0f, h + 0.85f, 0f), s.forward, span + 0.3f, 0.25f, 0.85f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b)
    }

    private fun groundYAt(track: TrackDefinition, x: Float, z: Float): Float {
        return if (track.recipe.hasHills) {
            track.recipe.elevation.evaluate(x, z, track.slopePct)
        } else {
            track.recipe.elevation.baseOffset
        }
    }

    private fun emitMonas(prop: TrackPropSpec, track: TrackDefinition, mb: MeshBuilder) {
        val x = prop.worldX ?: -48f
        val z = prop.worldZ ?: -477f
        val y = groundYAt(track, x, z)
        mb.addBox(x, y + 6f, z, 28f, 12f, 28f, 0.86f, 0.88f, 0.90f)
        mb.addBox(x, y + 48f, z, 9f, 76f, 9f, 0.92f, 0.94f, 0.96f)
        mb.addBox(x, y + 88f, z, 13f, 4f, 13f, 0.85f, 0.87f, 0.90f)
        mb.addCone(x, y + 90f, z, 5.2f, 14f, 8, 0.98f, 0.78f, 0.14f)
    }

    private fun emitBundaranHi(prop: TrackPropSpec, track: TrackDefinition, mb: MeshBuilder) {
        val x = prop.worldX ?: 143f
        val z = prop.worldZ ?: -1239f
        val y = groundYAt(track, x, z)
        mb.addBox(x, y + 1.2f, z, 38f, 2.4f, 38f, 0.08f, 0.45f, 0.68f)
        mb.addBox(x, y + 4.5f, z, 10f, 7f, 10f, 0.82f, 0.84f, 0.86f)
        mb.addBox(x, y + 18f, z, 2.6f, 22f, 2.6f, 0.24f, 0.28f, 0.34f)
        mb.addBox(x, y + 30f, z, 11f, 1.4f, 1.4f, 0.98f, 0.86f, 0.42f)
    }

    private fun emitTuguPahlawan(prop: TrackPropSpec, track: TrackDefinition, mb: MeshBuilder) {
        val x = prop.worldX ?: -46f
        val z = prop.worldZ ?: 649f
        val y = groundYAt(track, x, z)
        mb.addBox(x, y + 2.5f, z, 22f, 5f, 22f, 0.76f, 0.72f, 0.66f)
        mb.addCone(x, y + 5f, z, 6.5f, 44f, 10, 0.95f, 0.94f, 0.91f)
    }

    private fun emitSuraBaya(prop: TrackPropSpec, track: TrackDefinition, mb: MeshBuilder) {
        val x = prop.worldX ?: 93f
        val z = prop.worldZ ?: -603f
        val y = groundYAt(track, x, z)
        mb.addBox(x, y + 3f, z, 14f, 6f, 14f, 0.72f, 0.74f, 0.76f)
        mb.addCone(x - 3f, y + 6f, z, 4f, 18f, 6, 0.68f, 0.76f, 0.82f)
        mb.addCone(x + 3f, y + 6f, z, 4f, 16f, 6, 0.24f, 0.56f, 0.34f)
    }

    private fun emitScatteredProps(
        prop: TrackPropSpec,
        track: TrackDefinition,
        biome: TrackBiome,
        mb: MeshBuilder,
        nextFloat: () -> Float
    ) {
        val count = prop.count.coerceIn(0, 180)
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
            val y = groundYAt(track, pos.x, pos.z)

            // Skip if accidentally overlapping road near hairpins
            val check = track.projectPoint(pos.x, pos.z, sIdx)
            if (abs(check.lateralOffset) < minClear) continue

            when (prop.type) {
                LandmarkType.SKYSCRAPERS -> {
                    val w = 14f + nextFloat() * 18f
                    val d = 14f + nextFloat() * 18f
                    val h = 28f + nextFloat() * 88f
                    val tone = 0.14f + nextFloat() * 0.18f
                    mb.addBox(pos.x, y + h * 0.5f, pos.z, w, h, d, tone, tone + 0.03f, tone + 0.08f)
                    mb.addBox(pos.x, y + h + 0.4f, pos.z, w * 0.72f, 0.9f, d * 0.72f, biome.gantryAccent.r * 0.8f, biome.gantryAccent.g * 0.8f, biome.gantryAccent.b * 0.8f)
                }
                LandmarkType.COLONIAL_BUILDINGS -> {
                    val w = 12f + nextFloat() * 12f
                    val d = 10f + nextFloat() * 10f
                    val h = 9f + nextFloat() * 9f
                    mb.addBox(pos.x, y + h * 0.5f, pos.z, w, h, d, 0.84f, 0.78f, 0.68f)
                    mb.addCone(pos.x, y + h, pos.z, maxOf(w, d) * 0.62f, 4.2f, 4, 0.62f, 0.28f, 0.18f)
                }
                LandmarkType.CONTAINERS -> {
                    val stacks = 1 + (i % 3)
                    val col = when (i % 4) {
                        0 -> floatArrayOf(0.82f, 0.22f, 0.18f)
                        1 -> floatArrayOf(0.09f, 0.45f, 0.72f)
                        2 -> floatArrayOf(0.88f, 0.58f, 0.08f)
                        else -> floatArrayOf(0.16f, 0.56f, 0.34f)
                    }
                    for (st in 0 until stacks) {
                        mb.addBox(pos.x, y + 1.4f + st * 2.85f, pos.z, 3.2f, 2.7f, 12.2f, col[0], col[1], col[2])
                    }
                }
                LandmarkType.PORT_CRANES -> {
                    mb.addBox(pos.x, y + 15f, pos.z, 3.0f, 30f, 3.0f, 0.88f, 0.52f, 0.08f)
                    mb.addBox(pos.x + 12f, y + 26f, pos.z, 30f, 2.2f, 2.4f, 0.92f, 0.62f, 0.12f)
                }
                LandmarkType.PALMS -> {
                    mb.addBox(pos.x, y + 5.5f, pos.z, 0.65f, 11f, 0.65f, 0.44f, 0.30f, 0.18f)
                    mb.addCone(pos.x, y + 10.2f, pos.z, 4.2f, 2.4f, 6, biome.foliageA.r, biome.foliageA.g, biome.foliageA.b)
                }
                LandmarkType.HYBRID_FOREST, LandmarkType.SNOW_FOREST, LandmarkType.KAPOK_TREES -> {
                    val h = if (prop.type == LandmarkType.KAPOK_TREES) 14f else 7.5f + nextFloat() * 4.5f
                    val r = if (prop.type == LandmarkType.KAPOK_TREES) 4.6f else 2.6f + nextFloat() * 1.4f
                    mb.addBox(pos.x, y + h * 0.25f, pos.z, 0.7f, h * 0.5f, 0.7f, 0.34f, 0.23f, 0.15f)
                    val col = if (i % 2 == 0) biome.foliageA else biome.foliageB
                    mb.addCone(pos.x, y + h * 0.35f, pos.z, r, h * 0.68f, 6, col.r, col.g, col.b)
                }
                LandmarkType.BANANA_PLANTS, LandmarkType.FERNS -> {
                    mb.addCone(pos.x, y, pos.z, 1.8f + nextFloat(), 2.4f + nextFloat() * 1.2f, 5, biome.foliageB.r, biome.foliageB.g, biome.foliageB.b)
                }
                LandmarkType.CACTI -> {
                    val h = 4.5f + nextFloat() * 3.5f
                    mb.addBox(pos.x, y + h * 0.5f, pos.z, 0.9f, h, 0.9f, 0.24f, 0.50f, 0.24f)
                    mb.addBox(pos.x + 1.0f, y + h * 0.65f, pos.z, 1.1f, 0.7f, 0.7f, 0.24f, 0.50f, 0.24f)
                }
                LandmarkType.ROCKS, LandmarkType.SANDSTONE_RUINS -> {
                    val w = 3.2f + nextFloat() * 5.2f
                    val h = 2.4f + nextFloat() * 6.5f
                    mb.addBox(pos.x, y + h * 0.45f, pos.z, w, h, w * 0.85f, biome.mountainA.r, biome.mountainA.g, biome.mountainA.b)
                }
                LandmarkType.ICE_SPIRES -> {
                    mb.addCone(pos.x, y, pos.z, 2.8f + nextFloat() * 2.5f, 9f + nextFloat() * 12f, 5, 0.76f, 0.90f, 0.99f)
                }
                LandmarkType.ALPINE_CABINS -> {
                    mb.addBox(pos.x, y + 2.6f, pos.z, 7f, 5.2f, 6f, 0.48f, 0.31f, 0.19f)
                    mb.addCone(pos.x, y + 5.2f, pos.z, 5.4f, 3.6f, 4, 0.90f, 0.94f, 0.98f)
                }
                LandmarkType.LIFEGUARD_TOWERS -> {
                    mb.addBox(pos.x, y + 2.8f, pos.z, 3.4f, 5.6f, 3.4f, 0.86f, 0.88f, 0.90f)
                    mb.addBox(pos.x, y + 6.0f, pos.z, 3.8f, 2.2f, 3.8f, 0.92f, 0.24f, 0.22f)
                }
                LandmarkType.BEACH_UMBRELLAS -> {
                    mb.addBox(pos.x, y + 1.5f, pos.z, 0.18f, 3.0f, 0.18f, 0.82f, 0.78f, 0.68f)
                    val col = if (i % 2 == 0) floatArrayOf(0.95f, 0.36f, 0.22f) else floatArrayOf(0.08f, 0.68f, 0.88f)
                    mb.addCone(pos.x, y + 2.5f, pos.z, 2.4f, 1.1f, 6, col[0], col[1], col[2])
                }
                LandmarkType.STREETLIGHTS -> {
                    mb.addBox(pos.x, y + 4.2f, pos.z, 0.28f, 8.4f, 0.28f, 0.26f, 0.30f, 0.36f)
                    mb.addBox(pos.x, y + 8.3f, pos.z, 1.4f, 0.24f, 0.45f, biome.pylonLamp.r, biome.pylonLamp.g, biome.pylonLamp.b)
                }
                LandmarkType.MARKER_POSTS -> {
                    mb.addBox(pos.x, y + 0.9f, pos.z, 0.22f, 1.8f, 0.22f, 0.96f, 0.48f, 0.08f)
                }
                else -> Unit
            }
        }
    }
}
