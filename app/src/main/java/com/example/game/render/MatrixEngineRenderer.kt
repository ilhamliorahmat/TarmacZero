package com.example.game.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
import com.example.game.model.ShaderTier
import com.matrix.raceforge.core.gpu.GpuCapabilities
import com.matrix.raceforge.core.gpu.GpuCapabilityProbe
import com.matrix.raceforge.core.gpu.GpuConfigMath
import com.matrix.raceforge.core.gpu.GpuFrameUniformBuffer
import com.matrix.raceforge.core.gpu.GpuHdrPostPass
import com.matrix.raceforge.core.gpu.GpuInstancedBatch
import com.matrix.raceforge.core.gpu.GpuResidentMesh
import com.matrix.raceforge.core.gpu.GpuShaderLibrary
import com.matrix.raceforge.core.gpu.GpuShadowPass
import com.matrix.raceforge.core.gpu.GpuTexture2D
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.SURFACE_FLAG_OFFROAD
import com.matrix.raceforge.core.world.HighlandMrfBuilder
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.MrfPropPlacementCodec
import com.matrix.raceforge.core.world.PropArchetype
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Primary Matrix Engine OpenGL ES 3.0 renderer inside TarmacZero (:app), powered directly by
 * the shared :engine-core GPU pipeline (Cook-Torrance GGX PBR, 3x3 PCF shadow map, hardware-
 * instanced roadside prop scatter, HDR MSAA + bloom + ACES Filmic tone mapping).
 */
class MatrixEngineRenderer {
    private var capabilities = GpuCapabilities()
    private val frameUbo = GpuFrameUniformBuffer()
    private val shadowPass = GpuShadowPass()
    private val hdrPost = GpuHdrPostPass()

    private var shadowProg = 0
    private var uShadLightVp = 0
    private var uShadModel = 0
    private var uShadInstanced = 0

    private var pbrProg = 0
    private var uPbrModel = 0
    private var uPbrInstanced = 0
    private var uPbrAlbedo = 0
    private var uPbrNormal = 0
    private var uPbrShadow = 0
    private var uPbrUseTex = 0
    private var uPbrMode = 0
    private var uPbrRough = 0
    private var uPbrMetal = 0
    private var uPbrEmissive = 0
    private var uPbrTint = 0
    private var uPbrUvScale = 0

    private var skyProg = 0
    private var uSkyTop = 0
    private var uSkyHorizon = 0
    private var uSkyBottom = 0

    private var dummyVao = 0
    private var fallbackWhiteTex: GpuTexture2D? = null
    private var fallbackNormalTex: GpuTexture2D? = null
    private var fallbackDepthTexId = 0

    private var worldRevUploaded = -1
    private var vehicleRevUploaded = -1
    private var worldMeshes = mutableListOf<GpuResidentMesh>()
    private var worldTextures = mutableListOf<GpuTexture2D>()
    private var vehicleMeshes = mutableListOf<GpuResidentMesh>()
    private var vehicleTextures = mutableListOf<GpuTexture2D>()
    private var placedBatches = mutableListOf<PlacedPropBatch>()
    private var activeWorldAsset: MrfAsset? = null
    private var activeVehicleAsset: MrfAsset? = null
    private var initialized = false

    private data class PlacedPropBatch(
        val batch: GpuInstancedBatch,
        val roughness: Float,
        val metallic: Float,
        val emissive: Float
    )

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var timeSec = 0f

    fun init() {
        capabilities = GpuCapabilityProbe.probe()
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        frameUbo.init(bindingPoint = 0)
        hdrPost.initPrograms()

        shadowProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.SHADOW_VS, GpuShaderLibrary.SHADOW_FS)
        uShadLightVp = GLES30.glGetUniformLocation(shadowProg, "uLightVP")
        uShadModel = GLES30.glGetUniformLocation(shadowProg, "uModel")
        uShadInstanced = GLES30.glGetUniformLocation(shadowProg, "uInstanced")

        pbrProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.PBR_VS, GpuShaderLibrary.PBR_FS)
        frameUbo.attachToProgram(pbrProg, "FrameBlock", 0)
        uPbrModel = GLES30.glGetUniformLocation(pbrProg, "uModel")
        uPbrInstanced = GLES30.glGetUniformLocation(pbrProg, "uInstanced")
        uPbrAlbedo = GLES30.glGetUniformLocation(pbrProg, "uAlbedoTex")
        uPbrNormal = GLES30.glGetUniformLocation(pbrProg, "uNormalTex")
        uPbrShadow = GLES30.glGetUniformLocation(pbrProg, "uShadowTex")
        uPbrUseTex = GLES30.glGetUniformLocation(pbrProg, "uUseTextures")
        uPbrMode = GLES30.glGetUniformLocation(pbrProg, "uShadingMode")
        uPbrRough = GLES30.glGetUniformLocation(pbrProg, "uRoughness")
        uPbrMetal = GLES30.glGetUniformLocation(pbrProg, "uMetallic")
        uPbrEmissive = GLES30.glGetUniformLocation(pbrProg, "uEmissive")
        uPbrTint = GLES30.glGetUniformLocation(pbrProg, "uTint")
        uPbrUvScale = GLES30.glGetUniformLocation(pbrProg, "uUvScale")

        skyProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.SKY_VS, GpuShaderLibrary.SKY_FS)
        uSkyTop = GLES30.glGetUniformLocation(skyProg, "uTopColor")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProg, "uHorizonColor")
        uSkyBottom = GLES30.glGetUniformLocation(skyProg, "uBottomColor")

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        dummyVao = vaoIds[0]

        fallbackWhiteTex = GpuTexture2D.createSolid(255, 255, 255, 255)
        fallbackNormalTex = GpuTexture2D.createSolid(128, 128, 255, 255)
        fallbackDepthTexId = createFallbackDepthTex()

        worldMeshes.clear()
        worldTextures.clear()
        vehicleMeshes.clear()
        vehicleTextures.clear()
        placedBatches.clear()
        activeWorldAsset = null
        activeVehicleAsset = null
        worldRevUploaded = -1
        vehicleRevUploaded = -1
        initialized = true
    }

    fun drawFrame(snapshot: RenderSnapshot, width: Int, height: Int) {
        if (!initialized) init()
        val worldAsset = snapshot.matrixWorld ?: return
        val vehicleAsset = snapshot.matrixVehicle ?: return
        timeSec += 1f / 60f

        if (snapshot.matrixRevision != worldRevUploaded || activeWorldAsset !== worldAsset) {
            releaseAsset(worldMeshes, worldTextures)
            releasePlacedBatches()
            uploadAsset(worldAsset, worldMeshes, worldTextures)
            val propLib = snapshot.matrixProps.ifEmpty { HighlandMrfBuilder.buildHighlandProps() }
            buildPlacedProps(worldAsset, propLib, fallbackCount = 160)
            activeWorldAsset = worldAsset
            worldRevUploaded = snapshot.matrixRevision
        }
        if (snapshot.matrixRevision != vehicleRevUploaded || activeVehicleAsset !== vehicleAsset) {
            releaseAsset(vehicleMeshes, vehicleTextures)
            uploadAsset(vehicleAsset, vehicleMeshes, vehicleTextures)
            activeVehicleAsset = vehicleAsset
            vehicleRevUploaded = snapshot.matrixRevision
        }

        val gfx = snapshot.graphics
        val (renderW, renderH) = GpuConfigMath.computeScaledSize(max(64, width), max(64, height), gfx.resolutionScale)
        hdrPost.ensureTargets(renderW, renderH, gfx.msaaLevel.samples, capabilities)

        val desiredShadow = when (gfx.shaderTier) {
            ShaderTier.LOW -> 0
            ShaderTier.BALANCED -> 1024
            ShaderTier.HIGH -> 2048
        }
        val shadowRes = GpuConfigMath.resolveShadowResolution(desiredShadow, capabilities.maxTextureSize)
        if (shadowRes > 0) shadowPass.ensureSize(shadowRes)

        val aspect = max(1, width).toFloat() / max(1, height).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 56f, aspect, 0.25f, 900f)

        val hf = worldAsset.heightfield
        val spawn = worldAsset.sockets.firstOrNull { it.kind == MrfSocketKind.SPAWN }
        val baseSpawnX = spawn?.position?.x ?: 0f
        val baseSpawnZ = spawn?.position?.z ?: 0f

        val focusCar = snapshot.cars.firstOrNull { it.id == snapshot.focusCarId } ?: snapshot.cars.firstOrNull()
        val pose = when (snapshot.mode) {
            RenderMode.GARAGE_PREVIEW -> {
                val yaw = Math.toRadians(snapshot.garageYawDeg.toDouble())
                val d = 7.2f
                val gx = baseSpawnX
                val gz = baseSpawnZ
                val gy = hf?.heightAt(gx, gz) ?: 0f
                CameraPose(
                    (gx + sin(yaw) * d).toFloat(),
                    gy + 2.4f,
                    (gz + cos(yaw) * d).toFloat(),
                    gx, gy + 0.85f, gz
                )
            }
            RenderMode.MENU_ORBIT -> {
                val t = snapshot.menuTimeSec * 0.16f
                val gx = baseSpawnX
                val gz = baseSpawnZ
                val gy = hf?.heightAt(gx, gz) ?: 0f
                CameraPose(
                    gx + cos(t) * 28f,
                    gy + 12f,
                    gz + sin(t) * 28f,
                    gx, gy + 1.0f, gz
                )
            }
            RenderMode.RACE_CHASE -> {
                val fx = focusCar?.x ?: baseSpawnX
                val fz = focusCar?.z ?: baseSpawnZ
                val fy = hf?.heightAt(fx, fz) ?: (focusCar?.y ?: 0f)
                val yaw = focusCar?.headingYaw ?: 0f
                val cx = fx - sin(yaw) * 9.2f
                val cz = fz - cos(yaw) * 9.2f
                val groundBehind = hf?.heightAt(cx, cz) ?: fy
                CameraPose(
                    cx,
                    max(fy + 3.8f, groundBehind + 2.2f),
                    cz,
                    fx + sin(yaw) * 4f,
                    fy + 1.1f,
                    fz + cos(yaw) * 4f
                )
            }
        }

        Matrix.setLookAtM(viewMatrix, 0, pose.x, pose.y, pose.z, pose.lx, pose.ly, pose.lz, 0f, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val biome = snapshot.biome
        val lLen = sqrt(biome.lightX * biome.lightX + biome.lightY * biome.lightY + biome.lightZ * biome.lightZ).coerceAtLeast(1e-4f)
        val lightX = biome.lightX / lLen
        val lightY = biome.lightY / lLen
        val lightZ = biome.lightZ / lLen

        // Pass 1: Depth shadow pass centered around player/focus target
        if (shadowRes > 0) {
            val shadowRadius = if (snapshot.mode == RenderMode.GARAGE_PREVIEW) 18f else 72f
            shadowPass.updateLightMatrix(pose.lx, pose.ly, pose.lz, lightX, lightY, lightZ, shadowRadius)
            shadowPass.beginPass()
            GLES30.glUseProgram(shadowProg)
            GLES30.glUniformMatrix4fv(uShadLightVp, 1, false, shadowPass.lightVpMatrix, 0)
            GLES30.glUniformMatrix4fv(uShadModel, 1, false, identityMatrix, 0)
            GLES30.glUniform1i(uShadInstanced, 0)
            for (gm in worldMeshes) gm.draw()

            if (placedBatches.isNotEmpty()) {
                GLES30.glUniform1i(uShadInstanced, 1)
                for (pb in placedBatches) {
                    pb.batch.drawInstanced()
                }
            }

            GLES30.glUniform1i(uShadInstanced, 0)
            drawVehiclesShadow(snapshot, hf, baseSpawnX, baseSpawnZ, spawn?.yawDeg ?: 0f)
            shadowPass.endPass()
        }

        // Upload shared frame UBO
        val sky = biome.sky
        val gnd = biome.ground
        frameUbo.upload(
            vp = vpMatrix,
            lightVp = shadowPass.lightVpMatrix,
            camX = pose.x, camY = pose.y, camZ = pose.z,
            lightX = lightX, lightY = lightY, lightZ = lightZ,
            sunR = 1.0f, sunG = 0.94f, sunB = 0.85f,
            skyR = sky.r * 0.72f + 0.14f, skyG = sky.g * 0.72f + 0.16f, skyB = sky.b * 0.72f + 0.22f,
            groundR = gnd.r * 0.45f, groundG = gnd.g * 0.45f, groundB = gnd.b * 0.45f,
            shadowEnabled = shadowRes > 0,
            shadowRes = shadowRes,
            shadowBias = 0.0042f,
            timeSec = timeSec
        )

        // Pass 2: HDR Scene pass
        hdrPost.beginScene()
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        // Sky dome gradient
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProg)
        GLES30.glUniform3f(uSkyTop, sky.r * 0.65f, sky.g * 0.72f, sky.b * 0.92f)
        GLES30.glUniform3f(uSkyHorizon, (sky.r * 1.15f).coerceAtMost(1f), (sky.g * 1.10f).coerceAtMost(1f), (sky.b * 1.05f).coerceAtMost(1f))
        GLES30.glUniform3f(uSkyBottom, gnd.r * 0.35f, gnd.g * 0.35f, gnd.b * 0.35f)
        GLES30.glBindVertexArray(dummyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)

        GLES30.glUseProgram(pbrProg)
        GLES30.glUniform1i(uPbrAlbedo, 0)
        GLES30.glUniform1i(uPbrNormal, 1)
        GLES30.glUniform1i(uPbrShadow, 2)
        GLES30.glUniform1i(uPbrMode, 0)
        GLES30.glUniform2f(uPbrUvScale, 1f, 1f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (shadowRes > 0) shadowPass.depthTexId else fallbackDepthTexId)

        // Unified watertight .mrf world
        GLES30.glUniform1i(uPbrInstanced, 0)
        GLES30.glUniformMatrix4fv(uPbrModel, 1, false, identityMatrix, 0)
        GLES30.glUniform3f(uPbrTint, 1f, 1f, 1f)
        drawAssetMeshes(worldAsset, worldMeshes, worldTextures, defaultRough = 0.72f, defaultMetal = 0.04f)

        // Hardware-instanced separated prop archetypes
        if (placedBatches.isNotEmpty()) {
            fallbackWhiteTex?.bind(0)
            fallbackNormalTex?.bind(1)
            GLES30.glUniform1i(uPbrUseTex, 0)
            GLES30.glUniform1i(uPbrInstanced, 1)
            for (pb in placedBatches) {
                GLES30.glUniform1f(uPbrRough, pb.roughness)
                GLES30.glUniform1f(uPbrMetal, pb.metallic)
                GLES30.glUniform1f(uPbrEmissive, pb.emissive)
                pb.batch.drawInstanced()
            }
        }

        // Heightfield-grounded .mrf vehicles
        GLES30.glUniform1i(uPbrInstanced, 0)
        if (snapshot.mode == RenderMode.RACE_CHASE && snapshot.cars.isNotEmpty()) {
            for (car in snapshot.cars) {
                val gy = hf?.heightAt(car.x, car.z) ?: car.y
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, car.x, gy, car.z)
                Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.headingYaw.toDouble()).toFloat(), 0f, 1f, 0f)
                GLES30.glUniformMatrix4fv(uPbrModel, 1, false, modelMatrix, 0)
                val r = ((car.bodyColorArgb ushr 16) and 0xFF) / 255f
                val g = ((car.bodyColorArgb ushr 8) and 0xFF) / 255f
                val b = (car.bodyColorArgb and 0xFF) / 255f
                GLES30.glUniform3f(uPbrTint, 0.50f + r * 0.50f, 0.50f + g * 0.50f, 0.50f + b * 0.50f)
                drawAssetMeshes(vehicleAsset, vehicleMeshes, vehicleTextures, defaultRough = 0.28f, defaultMetal = 0.55f)
            }
        } else {
            val gy = hf?.heightAt(baseSpawnX, baseSpawnZ) ?: 0f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, baseSpawnX, gy, baseSpawnZ)
            Matrix.rotateM(modelMatrix, 0, spawn?.yawDeg ?: 0f, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(uPbrModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(uPbrTint, 1f, 1f, 1f)
            drawAssetMeshes(vehicleAsset, vehicleMeshes, vehicleTextures, defaultRough = 0.28f, defaultMetal = 0.55f)
        }

        // Pass 3: Bloom + ACES Filmic composite
        hdrPost.finishAndComposite(
            screenW = max(1, width),
            screenH = max(1, height),
            bloomEnabled = gfx.glowEffectsEnabled,
            toneMapEnabled = true,
            exposure = 1.06f
        )
    }

    private fun drawVehiclesShadow(
        snapshot: RenderSnapshot,
        hf: com.matrix.raceforge.core.model.MrfHeightfield?,
        baseSpawnX: Float,
        baseSpawnZ: Float,
        spawnYawDeg: Float
    ) {
        if (snapshot.mode == RenderMode.RACE_CHASE && snapshot.cars.isNotEmpty()) {
            for (car in snapshot.cars) {
                val gy = hf?.heightAt(car.x, car.z) ?: car.y
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, car.x, gy, car.z)
                Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.headingYaw.toDouble()).toFloat(), 0f, 1f, 0f)
                GLES30.glUniformMatrix4fv(uShadModel, 1, false, modelMatrix, 0)
                for (gm in vehicleMeshes) gm.draw()
            }
        } else {
            val gy = hf?.heightAt(baseSpawnX, baseSpawnZ) ?: 0f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, baseSpawnX, gy, baseSpawnZ)
            Matrix.rotateM(modelMatrix, 0, spawnYawDeg, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(uShadModel, 1, false, modelMatrix, 0)
            for (gm in vehicleMeshes) gm.draw()
        }
    }

    private fun drawAssetMeshes(
        asset: MrfAsset,
        meshes: List<GpuResidentMesh>,
        textures: List<GpuTexture2D>,
        defaultRough: Float,
        defaultMetal: Float
    ) {
        val materials = asset.materials
        for (gm in meshes) {
            val mat = materials.getOrNull(gm.materialIndex)
            val albTex = mat?.albedoTextureIndex?.let { textures.getOrNull(it) }
            val nrmTex = mat?.normalTextureIndex?.let { textures.getOrNull(it) }
            if (albTex != null) {
                albTex.bind(0)
                (nrmTex ?: fallbackNormalTex)?.bind(1)
                GLES30.glUniform1i(uPbrUseTex, 1)
            } else {
                fallbackWhiteTex?.bind(0)
                fallbackNormalTex?.bind(1)
                GLES30.glUniform1i(uPbrUseTex, 0)
            }
            GLES30.glUniform1f(uPbrRough, mat?.roughness ?: defaultRough)
            GLES30.glUniform1f(uPbrMetal, mat?.metallic ?: defaultMetal)
            GLES30.glUniform1f(uPbrEmissive, mat?.emissiveStrength ?: 0f)
            gm.draw()
        }
    }

    private fun uploadAsset(
        asset: MrfAsset,
        outMeshes: MutableList<GpuResidentMesh>,
        outTextures: MutableList<GpuTexture2D>
    ) {
        for (tex in asset.textures) {
            GpuTexture2D.upload(tex)?.let { outTextures.add(it) }
        }
        for (mesh in asset.meshes) {
            GpuResidentMesh.upload(mesh)?.let { outMeshes.add(it) }
        }
    }

    private fun releaseAsset(meshes: MutableList<GpuResidentMesh>, textures: MutableList<GpuTexture2D>) {
        meshes.forEach { it.release() }
        meshes.clear()
        textures.forEach { it.release() }
        textures.clear()
    }

    private fun releasePlacedBatches() {
        placedBatches.forEach { it.batch.release() }
        placedBatches.clear()
    }

    private fun buildPlacedProps(
        worldAsset: MrfAsset,
        propLibrary: Map<String, MrfAsset>,
        fallbackCount: Int
    ) {
        val placements = MrfPropPlacementCodec.decode(worldAsset.metadataJson)
        if (placements.isNotEmpty()) {
            val resolved = MrfPropPlacementCodec.resolve(placements, propLibrary)
            for (group in resolved.resolved) {
                val packed = FloatArray(group.placements.size * GpuInstancedBatch.FLOATS_PER_INSTANCE)
                var ptr = 0
                for (p in group.placements) {
                    packed[ptr++] = p.x
                    packed[ptr++] = p.y
                    packed[ptr++] = p.z
                    packed[ptr++] = p.scale
                    packed[ptr++] = Math.toRadians(p.yawDeg.toDouble()).toFloat()
                    packed[ptr++] = p.tintR
                    packed[ptr++] = p.tintG
                    packed[ptr++] = p.tintB
                }
                val materials = group.asset.materials
                for (mesh in group.asset.meshes) {
                    val mat = materials.getOrNull(mesh.materialIndex)
                    val batch = GpuInstancedBatch.upload(mesh, packed) ?: continue
                    placedBatches.add(
                        PlacedPropBatch(
                            batch = batch,
                            roughness = mat?.roughness ?: 0.78f,
                            metallic = mat?.metallic ?: 0.04f,
                            emissive = mat?.emissiveStrength ?: 0f
                        )
                    )
                }
            }
            return
        }

        // Legacy fallback for worlds without propPlacements metadata.
        val hf = worldAsset.heightfield ?: return
        val pineMesh = MrfBuilders.buildProp(
            id = "tz_inst_pine",
            name = "Roadside Pine",
            archetype = PropArchetype.PINE_TREE,
            scale = 1.0f
        ).meshes.firstOrNull() ?: return

        val rng = Random(worldAsset.id.hashCode() xor 0x3C71E)
        val spanX = (hf.cols - 1) * hf.cellSize
        val spanZ = (hf.rows - 1) * hf.cellSize
        val margin = 8f
        val packed = ArrayList<Float>(fallbackCount * GpuInstancedBatch.FLOATS_PER_INSTANCE)
        var attempts = 0
        var placed = 0
        while (placed < fallbackCount && attempts < fallbackCount * 12) {
            attempts++
            val x = hf.originX + margin + rng.nextFloat() * (spanX - margin * 2f).coerceAtLeast(10f)
            val z = hf.originZ + margin + rng.nextFloat() * (spanZ - margin * 2f).coerceAtLeast(10f)
            if (hf.surfaceFlagAt(x, z) != SURFACE_FLAG_OFFROAD) continue
            val y = hf.heightAt(x, z)
            val scale = 0.78f + rng.nextFloat() * 0.85f
            val yaw = rng.nextFloat() * (Math.PI.toFloat() * 2f)
            val shade = 0.76f + rng.nextFloat() * 0.36f
            packed.add(x); packed.add(y); packed.add(z); packed.add(scale)
            packed.add(yaw); packed.add(shade * 0.95f); packed.add(shade * 1.05f); packed.add(shade * 0.90f)
            placed++
        }
        if (placed > 0) {
            GpuInstancedBatch.upload(pineMesh, packed.toFloatArray())?.let { batch ->
                placedBatches.add(PlacedPropBatch(batch, roughness = 0.80f, metallic = 0.02f, emissive = 0f))
            }
        }
    }

    private fun createFallbackDepthTex(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply {
            putInt(0xFFFFFFFF.toInt()).position(0)
        }
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            1, 1, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, buf
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    private data class CameraPose(
        val x: Float, val y: Float, val z: Float,
        val lx: Float, val ly: Float, val lz: Float
    )
}
