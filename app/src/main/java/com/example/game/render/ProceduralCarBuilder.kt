package com.example.game.render

import com.example.game.model.CarBodyStyle
import com.example.game.model.ProceduralCarBlueprint
import com.example.game.physics.CarSkinHull

/**
 * Pure Kotlin parametric low-poly car geometry builder.
 * Produces distinct silhouettes per [ProceduralCarBlueprint] without any external .glb/.obj files.
 */
object ProceduralCarBuilder {

    class RawCarGeometry(
        val bodyVerts: FloatArray,
        val accentVerts: FloatArray,
        val trimVerts: FloatArray,
        val brakeLightVerts: FloatArray,
        val wheelVerts: FloatArray,
        val hull: CarSkinHull
    ) {
        fun toGlMeshSet(): CarMeshSet = CarMeshSet(
            bodyMesh = GlMesh(bodyVerts),
            accentMesh = GlMesh(accentVerts),
            trimMesh = GlMesh(trimVerts),
            brakeLightMesh = GlMesh(brakeLightVerts),
            wheelMesh = GlMesh(wheelVerts)
        )
    }

    fun buildRaw(rawBlueprint: ProceduralCarBlueprint): RawCarGeometry {
        val bp = rawBlueprint.sanitized()
        val body = MeshBuilder(2048)
        val accent = MeshBuilder(1024)
        val trim = MeshBuilder(2048)
        val brake = MeshBuilder(512)
        val wheel = MeshBuilder(1024)

        val L = bp.lengthM
        val W = bp.widthM
        val chH = bp.chassisHeightM
        val gClr = bp.groundClearanceM
        val bodyBaseY = gClr + 0.08f
        val bodyMidY = bodyBaseY + chH * 0.5f
        val bodyTopY = bodyBaseY + chH
        val bodyW = W * 0.91f
        val bodyL = L * 0.94f

        // 1. Core lower chassis tub
        body.addBox(0f, bodyMidY, 0f, bodyW, chH, bodyL, 1f, 1f, 1f)

        // Hood & rear deck sculpting
        val hoodL = (L * bp.hoodLengthRatio).coerceIn(0.42f, bodyL * 0.45f)
        val hoodZ = bodyL * 0.5f - hoodL * 0.5f - 0.04f
        val hoodH = when (bp.style) {
            CarBodyStyle.SUPERCAR -> chH * 0.24f
            CarBodyStyle.VAN -> chH * 0.12f
            CarBodyStyle.MUSCLE -> chH * 0.46f
            CarBodyStyle.OFFROAD_4X4, CarBodyStyle.TACTICAL_SUV -> chH * 0.40f
            else -> chH * 0.34f
        }
        body.addBox(0f, bodyTopY + hoodH * 0.5f - 0.03f, hoodZ, bodyW * 0.92f, hoodH, hoodL, 0.94f, 0.94f, 0.94f)

        if (bp.style == CarBodyStyle.MUSCLE) {
            // Signature power bulge scoop
            accent.addBox(0f, bodyTopY + hoodH + 0.04f, hoodZ - 0.08f, bodyW * 0.34f, 0.11f, hoodL * 0.55f, 0.96f, 0.96f, 0.96f)
        }

        // Rear deck (shortened on hatchbacks/vans/SUVs)
        val hasLongDeck = bp.style in setOf(CarBodyStyle.COUPE, CarBodyStyle.MUSCLE, CarBodyStyle.INTERCEPTOR, CarBodyStyle.SUPERCAR)
        val deckL = if (hasLongDeck) L * 0.28f else L * 0.16f
        val deckZ = -bodyL * 0.5f + deckL * 0.5f + 0.04f
        val deckH = if (bp.style == CarBodyStyle.SUPERCAR) chH * 0.32f else chH * 0.40f
        body.addBox(0f, bodyTopY + deckH * 0.5f - 0.03f, deckZ, bodyW * 0.95f, deckH, deckL, 0.96f, 0.96f, 0.96f)

        // 2. Cabin greenhouse
        val cabL = (L * bp.cabinLengthRatio).coerceIn(1.0f, bodyL * 0.84f)
        val cabZ = L * bp.cabinOffsetZRatio
        val cabW = when (bp.style) {
            CarBodyStyle.VAN -> bodyW * 0.95f
            CarBodyStyle.OFFROAD_4X4, CarBodyStyle.TACTICAL_SUV -> bodyW * 0.88f
            CarBodyStyle.HATCHBACK -> bodyW * 0.86f
            CarBodyStyle.SUPERCAR -> bodyW * 0.74f
            else -> bodyW * 0.79f
        }
        val cabH = bp.cabinHeightM
        val cabMidY = bodyTopY + cabH * 0.46f
        val cabTopY = bodyTopY + cabH * 0.96f
        body.addBox(0f, cabMidY, cabZ, cabW, cabH, cabL, 0.98f, 0.98f, 0.98f)

        // 3. Fender flares around exact wheel anchors
        val anchors = bp.wheelAnchors()
        val flareW = when (bp.style) {
            CarBodyStyle.OFFROAD_4X4, CarBodyStyle.TACTICAL_SUV -> 0.24f
            CarBodyStyle.MUSCLE, CarBodyStyle.SUPERCAR -> 0.21f
            else -> 0.17f
        }
        val flareH = (bp.wheelRadiusM * 0.92f).coerceAtMost(chH * 0.88f)
        val flareL = (bp.wheelRadiusM * 2.55f).coerceAtLeast(0.76f)
        for (a in anchors) {
            val sideSign = if (a.x >= 0f) 1f else -1f
            body.addBox(
                sideSign * (bodyW * 0.5f + flareW * 0.18f),
                bodyMidY + chH * 0.12f,
                a.z,
                flareW,
                flareH,
                flareL,
                0.90f, 0.90f, 0.90f
            )
        }

        // 4. Racing stripes & accent trim
        val stripeW = if (bp.style == CarBodyStyle.MUSCLE) 0.44f else 0.34f
        if (bp.style != CarBodyStyle.VAN && bp.style != CarBodyStyle.TACTICAL_SUV) {
            accent.addBox(0f, bodyTopY + hoodH + 0.005f, hoodZ, stripeW, 0.035f, hoodL + 0.06f, 1f, 1f, 1f)
            accent.addBox(0f, cabTopY + 0.005f, cabZ, stripeW, 0.035f, cabL - 0.04f, 1f, 1f, 1f)
            if (hasLongDeck) {
                accent.addBox(0f, bodyTopY + deckH + 0.005f, deckZ, stripeW, 0.035f, deckL + 0.02f, 1f, 1f, 1f)
            }
        } else {
            // Side accent waist belt for vans/tactical rigs
            accent.addBox(bodyW * 0.5f + 0.01f, bodyMidY + chH * 0.14f, 0f, 0.04f, 0.11f, bodyL * 0.88f, 1f, 1f, 1f)
            accent.addBox(-bodyW * 0.5f - 0.01f, bodyMidY + chH * 0.14f, 0f, 0.04f, 0.11f, bodyL * 0.88f, 1f, 1f, 1f)
        }

        // Front splitter / skid plate
        val splitterZ = bodyL * 0.5f + 0.08f
        accent.addBox(0f, gClr + 0.05f, splitterZ, W * 0.94f, 0.07f, 0.24f, 0.92f, 0.92f, 0.92f)

        // Rear wing / hatchback roof lip
        if (bp.hasRearWing) {
            val wingY = if (bp.style == CarBodyStyle.HATCHBACK) cabTopY + 0.08f else bodyTopY + deckH + 0.28f
            val wingZ = if (bp.style == CarBodyStyle.HATCHBACK) cabZ - cabL * 0.52f else -bodyL * 0.5f + 0.14f
            val wingW = W * 0.96f
            accent.addBox(0f, wingY, wingZ, wingW, 0.08f, 0.36f, 1f, 1f, 1f)
            accent.addBox(wingW * 0.5f - 0.02f, wingY + 0.01f, wingZ, 0.05f, 0.22f, 0.40f, 0.90f, 0.90f, 0.90f)
            accent.addBox(-wingW * 0.5f + 0.02f, wingY + 0.01f, wingZ, 0.05f, 0.22f, 0.40f, 0.90f, 0.90f, 0.90f)
            if (bp.style != CarBodyStyle.HATCHBACK) {
                trim.addBox(wingW * 0.24f, wingY - 0.15f, wingZ, 0.06f, 0.30f, 0.16f, 0.14f, 0.16f, 0.20f)
                trim.addBox(-wingW * 0.24f, wingY - 0.15f, wingZ, 0.06f, 0.30f, 0.16f, 0.14f, 0.16f, 0.20f)
            }
        }

        // Optional roof rack (van / 4x4 / tactical SUV)
        if (bp.hasRoofRack) {
            val rackY = cabTopY + 0.08f
            trim.addBox(cabW * 0.38f, rackY, cabZ, 0.07f, 0.09f, cabL * 0.78f, 0.15f, 0.17f, 0.20f)
            trim.addBox(-cabW * 0.38f, rackY, cabZ, 0.07f, 0.09f, cabL * 0.78f, 0.15f, 0.17f, 0.20f)
            trim.addBox(0f, rackY + 0.02f, cabZ + cabL * 0.24f, cabW * 0.78f, 0.05f, 0.07f, 0.22f, 0.25f, 0.29f)
            trim.addBox(0f, rackY + 0.02f, cabZ - cabL * 0.24f, cabW * 0.78f, 0.05f, 0.07f, 0.22f, 0.25f, 0.29f)
        }

        // Optional bull bar (4x4 / tactical SUV)
        if (bp.hasBullBar) {
            val barZ = bodyL * 0.5f + 0.14f
            trim.addBox(0f, bodyMidY + 0.05f, barZ, bodyW * 0.66f, 0.09f, 0.10f, 0.13f, 0.15f, 0.18f)
            trim.addBox(0f, bodyMidY - 0.12f, barZ, bodyW * 0.70f, 0.08f, 0.10f, 0.13f, 0.15f, 0.18f)
            trim.addBox(bodyW * 0.26f, bodyMidY - 0.02f, barZ, 0.09f, 0.34f, 0.10f, 0.13f, 0.15f, 0.18f)
            trim.addBox(-bodyW * 0.26f, bodyMidY - 0.02f, barZ, 0.09f, 0.34f, 0.10f, 0.13f, 0.15f, 0.18f)
        }

        // Optional interceptor light bar
        if (bp.hasLightBar) {
            val barY = cabTopY + 0.08f
            trim.addBox(0f, barY, cabZ + 0.08f, cabW * 0.64f, 0.09f, 0.18f, 0.12f, 0.14f, 0.18f)
            trim.addBox(cabW * 0.18f, barY + 0.02f, cabZ + 0.08f, cabW * 0.24f, 0.08f, 0.16f, 0.15f, 0.52f, 0.98f)
            brake.addBox(-cabW * 0.18f, barY + 0.02f, cabZ + 0.08f, cabW * 0.24f, 0.08f, 0.16f, 0.98f, 0.18f, 0.16f)
        }

        // Spare tire pack on back of 4x4 / tactical SUV
        if (bp.style == CarBodyStyle.OFFROAD_4X4 || bp.style == CarBodyStyle.TACTICAL_SUV) {
            trim.addBox(0f, bodyMidY + 0.22f, -bodyL * 0.5f - 0.12f, 0.58f, 0.58f, 0.22f, 0.12f, 0.13f, 0.16f)
        }

        // 5. Undertray, glass greenhouse, headlights, grille
        trim.addBox(0f, gClr + 0.06f, 0f, bodyW * 0.95f, 0.12f, bodyL * 0.96f, 0.11f, 0.13f, 0.16f)
        trim.addBox(0f, cabMidY, cabZ + cabL * 0.5f + 0.005f, cabW * 0.90f, cabH * 0.66f, 0.06f, 0.14f, 0.22f, 0.30f) // front glass
        trim.addBox(0f, cabMidY, cabZ - cabL * 0.5f - 0.005f, cabW * 0.88f, cabH * 0.62f, 0.06f, 0.14f, 0.22f, 0.30f) // rear glass
        trim.addBox(cabW * 0.5f + 0.005f, cabMidY, cabZ, 0.05f, cabH * 0.62f, cabL * 0.80f, 0.13f, 0.19f, 0.26f) // side L
        trim.addBox(-cabW * 0.5f - 0.005f, cabMidY, cabZ, 0.05f, cabH * 0.62f, cabL * 0.80f, 0.13f, 0.19f, 0.26f) // side R

        // Headlights + dark front grille
        val noseZ = bodyL * 0.5f + 0.01f
        trim.addBox(bodyW * 0.34f, bodyMidY + chH * 0.18f, noseZ, 0.32f, 0.14f, 0.08f, 0.98f, 0.96f, 0.82f)
        trim.addBox(-bodyW * 0.34f, bodyMidY + chH * 0.18f, noseZ, 0.32f, 0.14f, 0.08f, 0.98f, 0.96f, 0.82f)
        trim.addBox(0f, bodyMidY - chH * 0.06f, noseZ + 0.005f, bodyW * 0.48f, chH * 0.30f, 0.06f, 0.09f, 0.10f, 0.12f)

        // Tail/brake lights
        val tailZ = -bodyL * 0.5f - 0.01f
        val tailW = if (bp.style == CarBodyStyle.SUPERCAR || bp.style == CarBodyStyle.MUSCLE) 0.42f else 0.34f
        brake.addBox(bodyW * 0.32f, bodyMidY + chH * 0.18f, tailZ, tailW, 0.13f, 0.08f, 0.95f, 0.14f, 0.12f)
        brake.addBox(-bodyW * 0.32f, bodyMidY + chH * 0.18f, tailZ, tailW, 0.13f, 0.08f, 0.95f, 0.14f, 0.12f)

        // 6. Archetype-sized wheel (tire + alloy rim hubs)
        val wr = bp.wheelRadiusM
        val ww = bp.wheelWidthM
        wheel.addCylinderX(0f, 0f, 0f, wr, ww, 12, 0.13f, 0.14f, 0.16f)
        wheel.addCylinderX(ww * 0.08f, 0f, 0f, wr * 0.58f, ww * 0.92f, 8, 0.72f, 0.76f, 0.80f)
        wheel.addCylinderX(-ww * 0.08f, 0f, 0f, wr * 0.58f, ww * 0.92f, 8, 0.72f, 0.76f, 0.80f)

        val bodyArr = body.toFloatArray()
        val hull = CarSkinHull.fromCpuMesh(
            vertices = bodyArr,
            wheelAnchors = anchors,
            wheelHalfWidth = ww * 0.5f,
            wheelRadius = wr
        )
        return RawCarGeometry(
            bodyVerts = bodyArr,
            accentVerts = accent.toFloatArray(),
            trimVerts = trim.toFloatArray(),
            brakeLightVerts = brake.toFloatArray(),
            wheelVerts = wheel.toFloatArray(),
            hull = hull
        )
    }
}
