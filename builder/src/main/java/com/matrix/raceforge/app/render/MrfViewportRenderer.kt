package com.matrix.raceforge.app.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.matrix.raceforge.core.gpu.GpuCapabilities
import com.matrix.raceforge.core.gpu.GpuCapabilityProbe
import com.matrix.raceforge.core.gpu.GpuComputeKernels
import com.matrix.raceforge.core.gpu.GpuConfigMath
import com.matrix.raceforge.core.gpu.GpuFrameUniformBuffer
import com.matrix.raceforge.core.gpu.GpuHdrPostPass
import com.matrix.raceforge.core.gpu.GpuInstancedBatch
import com.matrix.raceforge.core.gpu.GpuPipelineConfig
import com.matrix.raceforge.core.gpu.GpuResidentMesh
import com.matrix.raceforge.core.gpu.GpuShaderLibrary
import com.matrix.raceforge.core.gpu.GpuShadowPass
import com.matrix.raceforge.core.gpu.GpuShadingMode
import com.matrix.raceforge.core.gpu.GpuTelemetry
import com.matrix.raceforge.core.gpu.GpuTexture2D
import com.matrix.raceforge.core.gpu.GpuTextureBaker
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.SURFACE_FLAG_OFFROAD
import com.matrix.raceforge.core.world.CpuTexturePreset
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.MrfPropPlacementCodec
import com.matrix.raceforge.core.world.PropArchetype
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

data class ViewportState(
    val asset: MrfAsset? = null,
    val revision: Int = 0,
    val gpuConfig: GpuPipelineConfig = GpuPipelineConfig(),
    val propLibrary: Map<String, MrfAsset> = emptyMap(),
    val propLibraryRevision: Int = 0
)

private data class PlacedPropBatch(
    val batch: GpuInstancedBatch,
    val roughness: Float,
    val metallic: Float,
    val emissive: Float
)

data class PendingGpuBakeRequest(
    val preset: CpuTexturePreset,
    val resolution: Int,
    val id: Long = System.nanoTime()
)

/**
 * High-performance OpenGL ES 3.0 / 3.1 viewport for Matrix Raceforge powered by :engine-core.
 * Renders resident VAO/VBO/IBO meshes with Cook-Torrance GGX PBR, tangent-space normal maps,
 * 1K/2K PCF shadow mapping, hardware-instanced scatter props, HDR MSAA + bloom + ACES composite,
 * GLES 3.1 heightfield compute dispatches, and offscreen GPU PBR texture baking.
 */
class MrfViewportRenderer(
    private val stateRef: AtomicReference<ViewportState>,
    private val bakeRequestRef: AtomicReference<PendingGpuBakeRequest?> = AtomicReference(null),
    private val onTextureBaked: (MrfTexture, MrfTexture, Int, Float) -> Unit = { _, _, _, _ -> },
    private val onTelemetry: (GpuTelemetry) -> Unit = {}
) : GLSurfaceView.Renderer {

    @Volatile var yawDeg: Float = 38f
    @Volatile var pitchDeg: Float = 26f
    @Volatile var zoomScale: Float = 1.0f

    private var capabilities = GpuCapabilities()
    private val frameUbo = GpuFrameUniformBuffer()
    private val shadowPass = GpuShadowPass()
    private val hdrPost = GpuHdrPostPass()
    private val computeKernels = GpuComputeKernels()
    private val texBaker = GpuTextureBaker()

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

    private var lineProg = 0
    private var uLineVp = 0
    private var uLineColor = 0

    private var dummyVao = 0
    private var fallbackWhiteTex: GpuTexture2D? = null
    private var fallbackNormalTex: GpuTexture2D? = null
    private var fallbackDepthTexId = 0

    private var assetMeshes = mutableListOf<GpuResidentMesh>()
    private var assetTextures = mutableListOf<GpuTexture2D>()
    private var placedBatches = mutableListOf<PlacedPropBatch>()
    private var lastScatterCount = -1
    private var lastUploadedRev = -1
    private var lastPropLibRev = -1
    private var lastActiveAsset: MrfAsset? = null
    private var lastComputeMs = 0f

    private var gridVao = 0
    private var gridVbo = 0
    private var gridVertCount = 0

    private var socketVao = 0
    private var socketVbo = 0
    private var socketVertCount = 0

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)

    private var surfaceW = 640
    private var surfaceH = 360
    private var camTargetY = 0.8f
    private var baseDistance = 8f
    private var sceneRadius = 10f

    private var lastFrameNanos = 0L
    private var fpsAccumSec = 0f
    private var fpsFrames = 0
    private var totalTimeSec = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        capabilities = GpuCapabilityProbe.probe()
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        frameUbo.init(bindingPoint = 0)
        hdrPost.initPrograms()
        computeKernels.init(capabilities)
        texBaker.init()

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

        lineProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.LINE_VS, GpuShaderLibrary.LINE_FS)
        uLineVp = GLES30.glGetUniformLocation(lineProg, "uVP")
        uLineColor = GLES30.glGetUniformLocation(lineProg, "uColor")

        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        dummyVao = vaoIds[0]

        fallbackWhiteTex = GpuTexture2D.createSolid(255, 255, 255, 255)
        fallbackNormalTex = GpuTexture2D.createSolid(128, 128, 255, 255)
        fallbackDepthTexId = createFallbackDepthTex()

        assetMeshes.clear()
        assetTextures.clear()
        placedBatches.clear()
        gridVao = 0; gridVbo = 0; gridVertCount = 0
        socketVao = 0; socketVbo = 0; socketVertCount = 0
        buildGridBuffer(halfSize = 14f, step = 1f)
        lastUploadedRev = -1
        lastPropLibRev = -1
        lastScatterCount = -1
        lastFrameNanos = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = max(64, width)
        surfaceH = max(64, height)
        val aspect = surfaceW.toFloat() / surfaceH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 46f, aspect, 0.15f, 1200f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastFrameNanos = now
        totalTimeSec += dt

        // Handle any pending offscreen GPU PBR texture bake request on the GL thread
        bakeRequestRef.getAndSet(null)?.let { req ->
            val safeRes = GpuConfigMath.clampBakeResolution(req.resolution, capabilities.maxTextureSize)
            val t0 = System.nanoTime()
            val (alb, nrm) = texBaker.bakePresetPair(req.preset, safeRes)
            val ms = (System.nanoTime() - t0) / 1_000_000f
            onTextureBaked(alb, nrm, safeRes, ms)
        }

        val state = stateRef.get()
        val cfg = state.gpuConfig
        val asset = state.asset

        if (state.revision != lastUploadedRev || asset !== lastActiveAsset) {
            uploadAsset(asset, cfg)
            lastUploadedRev = state.revision
            lastActiveAsset = asset
            lastScatterCount = -1
        }

        val needPropsRebuild = asset != null && asset.kind == MrfAssetKind.WORLD_MAP && (
            state.propLibraryRevision != lastPropLibRev || cfg.scatterInstances != lastScatterCount
        )
        if (needPropsRebuild) {
            rebuildPlacedProps(asset, state.propLibrary, cfg.scatterInstances)
            lastScatterCount = cfg.scatterInstances
            lastPropLibRev = state.propLibraryRevision
        } else if (asset == null || asset.kind != MrfAssetKind.WORLD_MAP) {
            if (placedBatches.isNotEmpty()) {
                releasePlacedBatches()
                lastScatterCount = 0
            }
        }

        val (renderW, renderH) = GpuConfigMath.computeScaledSize(surfaceW, surfaceH, cfg.renderScale)
        hdrPost.ensureTargets(renderW, renderH, cfg.msaa.samples, capabilities)

        val shadowRes = GpuConfigMath.resolveShadowResolution(cfg.shadowQuality.resolution, capabilities.maxTextureSize)
        if (shadowRes > 0) shadowPass.ensureSize(shadowRes)

        val dist = (baseDistance * zoomScale).coerceIn(1.8f, 480f)
        val yawRad = Math.toRadians(yawDeg.toDouble())
        val pitchRad = Math.toRadians(pitchDeg.coerceIn(6f, 82f).toDouble())
        val camX = (cos(pitchRad) * sin(yawRad) * dist).toFloat()
        val camY = camTargetY + (sin(pitchRad) * dist).toFloat()
        val camZ = (cos(pitchRad) * cos(yawRad) * dist).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, 0f, camTargetY, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val lightX = 0.44f
        val lightY = 0.81f
        val lightZ = 0.38f

        var drawCalls = 0
        var triangles = 0
        val instanceCount = placedBatches.sumOf { it.batch.instanceCount }

        // Pass 1: Depth shadow map
        if (shadowRes > 0 && (assetMeshes.isNotEmpty() || placedBatches.isNotEmpty())) {
            shadowPass.updateLightMatrix(0f, camTargetY, 0f, lightX, lightY, lightZ, sceneRadius)
            shadowPass.beginPass()
            GLES30.glUseProgram(shadowProg)
            GLES30.glUniformMatrix4fv(uShadLightVp, 1, false, shadowPass.lightVpMatrix, 0)
            GLES30.glUniformMatrix4fv(uShadModel, 1, false, modelMatrix, 0)
            GLES30.glUniform1i(uShadInstanced, 0)
            for (gm in assetMeshes) {
                gm.draw()
                drawCalls++
            }
            if (placedBatches.isNotEmpty()) {
                GLES30.glUniform1i(uShadInstanced, 1)
                for (pb in placedBatches) {
                    pb.batch.drawInstanced()
                    drawCalls++
                }
            }
            shadowPass.endPass()
        }

        // Upload shared per-frame std140 UBO
        frameUbo.upload(
            vp = vpMatrix,
            lightVp = shadowPass.lightVpMatrix,
            camX = camX, camY = camY, camZ = camZ,
            lightX = lightX, lightY = lightY, lightZ = lightZ,
            sunR = 1.0f, sunG = 0.94f, sunB = 0.84f,
            skyR = 0.24f, skyG = 0.34f, skyB = 0.48f,
            groundR = 0.14f, groundG = 0.13f, groundB = 0.12f,
            shadowEnabled = shadowRes > 0,
            shadowRes = shadowRes,
            shadowBias = 0.0045f,
            timeSec = totalTimeSec
        )

        // Pass 2: HDR Scene pass (Sky + Grid + PBR meshes + Instanced Scatter + Wire + Sockets)
        hdrPost.beginScene()

        // Studio sky gradient (no depth write)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProg)
        GLES30.glUniform3f(uSkyTop, 0.045f, 0.068f, 0.095f)
        GLES30.glUniform3f(uSkyHorizon, 0.115f, 0.148f, 0.185f)
        GLES30.glUniform3f(uSkyBottom, 0.032f, 0.038f, 0.046f)
        GLES30.glBindVertexArray(dummyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        drawCalls++

        if (cfg.showGrid && gridVao != 0 && gridVertCount > 0) {
            drawVaoLines(gridVao, gridVertCount, 0.22f, 0.28f, 0.35f, 0.72f)
            drawCalls++
        }

        if (assetMeshes.isNotEmpty() || placedBatches.isNotEmpty()) {
            GLES30.glUseProgram(pbrProg)
            GLES30.glUniformMatrix4fv(uPbrModel, 1, false, modelMatrix, 0)
            GLES30.glUniform1i(uPbrAlbedo, 0)
            GLES30.glUniform1i(uPbrNormal, 1)
            GLES30.glUniform1i(uPbrShadow, 2)
            GLES30.glUniform1i(uPbrMode, cfg.shadingMode.index)
            GLES30.glUniform2f(uPbrUvScale, 1f, 1f)
            GLES30.glUniform3f(uPbrTint, 1f, 1f, 1f)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (shadowRes > 0) shadowPass.depthTexId else fallbackDepthTexId)

            val materials = asset?.materials.orEmpty()
            GLES30.glUniform1i(uPbrInstanced, 0)
            for (gm in assetMeshes) {
                val mat = materials.getOrNull(gm.materialIndex)
                val albTex = mat?.albedoTextureIndex?.let { assetTextures.getOrNull(it) }
                val nrmTex = mat?.normalTextureIndex?.let { assetTextures.getOrNull(it) }
                if (albTex != null) {
                    albTex.bind(0)
                    (nrmTex ?: fallbackNormalTex)?.bind(1)
                    GLES30.glUniform1i(uPbrUseTex, 1)
                } else {
                    fallbackWhiteTex?.bind(0)
                    fallbackNormalTex?.bind(1)
                    GLES30.glUniform1i(uPbrUseTex, 0)
                }
                GLES30.glUniform1f(uPbrRough, mat?.roughness ?: 0.58f)
                GLES30.glUniform1f(uPbrMetal, mat?.metallic ?: if (asset?.kind == MrfAssetKind.VEHICLE) 0.42f else 0.05f)
                GLES30.glUniform1f(uPbrEmissive, mat?.emissiveStrength ?: 0f)
                gm.draw()
                drawCalls++
                triangles += gm.triangleCount
            }

            // Hardware-instanced separated prop batches (one draw call per prop mesh archetype)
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
                    drawCalls++
                    triangles += pb.batch.totalTriangles
                }
            }
        }

        // Clean edge-list wireframe overlay when Wire shading mode is active
        if (cfg.shadingMode == GpuShadingMode.WIRE_OVERLAY && assetMeshes.isNotEmpty()) {
            GLES30.glUseProgram(lineProg)
            GLES30.glUniformMatrix4fv(uLineVp, 1, false, vpMatrix, 0)
            GLES30.glUniform4f(uLineColor, 1.0f, 0.48f, 0.14f, 0.85f)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            for (gm in assetMeshes) {
                gm.drawWireOverlay()
                drawCalls++
            }
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        }

        if (cfg.showSockets && socketVao != 0 && socketVertCount > 0) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            drawVaoLines(socketVao, socketVertCount, 1.0f, 0.42f, 0.10f, 1.0f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            drawCalls++
        }

        // Pass 3: Bloom + ACES Filmic composite (skip tone mapping on diagnostic views)
        val useToneMap = cfg.shadingMode == GpuShadingMode.PBR || cfg.shadingMode == GpuShadingMode.WIRE_OVERLAY
        hdrPost.finishAndComposite(
            screenW = surfaceW,
            screenH = surfaceH,
            bloomEnabled = cfg.bloomEnabled && useToneMap,
            toneMapEnabled = useToneMap,
            exposure = 1.08f
        )

        // Rolling GPU telemetry update (~2.5 Hz)
        fpsAccumSec += dt
        fpsFrames++
        if (fpsAccumSec >= 0.40f) {
            val fps = (fpsFrames / fpsAccumSec).toInt().coerceAtLeast(1)
            val ms = (fpsAccumSec / fpsFrames) * 1000f
            fpsAccumSec = 0f
            fpsFrames = 0
            val meshVram = assetMeshes.sumOf { it.vramBytes }
            val texVram = assetTextures.sumOf { it.vramBytes }
            val scatterVram = placedBatches.sumOf { it.batch.instanceVramBytes }
            val shadowVram = if (shadowRes > 0) shadowRes.toLong() * shadowRes.toLong() * 4L else 0L
            onTelemetry(
                GpuTelemetry(
                    fps = fps,
                    frameTimeMs = ms,
                    drawCalls = drawCalls,
                    triangles = triangles,
                    instances = instanceCount,
                    vramBytes = meshVram + texVram + scatterVram + shadowVram,
                    shadowRes = shadowRes,
                    activeMsaa = hdrPost.activeMsaa,
                    computeActive = cfg.preferCompute && computeKernels.isReady && asset?.heightfield != null,
                    computeDispatchMs = lastComputeMs,
                    renderWidthPx = renderW,
                    renderHeightPx = renderH,
                    capabilities = capabilities
                )
            )
        }
    }

    private fun uploadAsset(asset: MrfAsset?, cfg: GpuPipelineConfig) {
        assetMeshes.forEach { it.release() }
        assetMeshes.clear()
        assetTextures.forEach { it.release() }
        assetTextures.clear()
        releaseLineBuffer(socketVao, socketVbo)
        socketVao = 0; socketVbo = 0; socketVertCount = 0
        lastComputeMs = 0f

        if (asset == null || asset.meshes.isEmpty()) {
            camTargetY = 0.8f
            baseDistance = 8f
            sceneRadius = 10f
            buildGridBuffer(10f, 1f)
            return
        }

        // Optional GLES 3.1 Compute Shader normal recomputation over heightfield
        val hf = asset.heightfield
        if (hf != null && cfg.preferCompute && computeKernels.isReady) {
            computeKernels.computeHeightfieldNormals(hf)?.let { (_, ms) ->
                lastComputeMs = ms
            }
        }

        for (tex in asset.textures) {
            GpuTexture2D.upload(tex)?.let { assetTextures.add(it) }
        }
        for (mesh in asset.meshes) {
            GpuResidentMesh.upload(mesh)?.let { assetMeshes.add(it) }
        }

        val b = asset.combinedBounds
        val extent = max(b.sizeX, max(b.sizeY, b.sizeZ)).coerceAtLeast(1.5f)
        camTargetY = b.centerY.coerceAtLeast(0.3f)
        sceneRadius = (extent * 0.55f).coerceIn(4f, 220f)
        baseDistance = if (asset.kind == MrfAssetKind.WORLD_MAP) extent * 0.92f else extent * 1.9f
        val gridHalf = if (asset.kind == MrfAssetKind.WORLD_MAP) extent * 0.58f else max(6f, extent * 1.6f)
        val gridStep = if (asset.kind == MrfAssetKind.WORLD_MAP) 20f else 1f
        buildGridBuffer(gridHalf, gridStep)

        if (asset.sockets.isNotEmpty()) {
            val cross = if (asset.kind == MrfAssetKind.WORLD_MAP) 3.5f else 0.35f
            val lines = FloatArray(asset.sockets.size * 18)
            var p = 0
            for (s in asset.sockets) {
                val x = s.position.x; val y = s.position.y; val z = s.position.z
                val h = if (s.kind == MrfSocketKind.SPAWN) cross * 1.8f else cross
                lines[p++] = x - cross; lines[p++] = y; lines[p++] = z
                lines[p++] = x + cross; lines[p++] = y; lines[p++] = z
                lines[p++] = x; lines[p++] = y; lines[p++] = z - cross
                lines[p++] = x; lines[p++] = y; lines[p++] = z + cross
                lines[p++] = x; lines[p++] = y; lines[p++] = z
                lines[p++] = x; lines[p++] = y + h; lines[p++] = z
            }
            val (v, bId) = uploadLineBuffer(lines)
            socketVao = v
            socketVbo = bId
            socketVertCount = lines.size / 3
        }
    }

    private fun releasePlacedBatches() {
        placedBatches.forEach { it.batch.release() }
        placedBatches.clear()
    }

    private fun rebuildPlacedProps(
        worldAsset: MrfAsset,
        propLibrary: Map<String, MrfAsset>,
        fallbackTargetCount: Int
    ) {
        releasePlacedBatches()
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
        val count = fallbackTargetCount.coerceIn(0, 500)
        if (count <= 0) return

        val pineMesh = MrfBuilders.buildProp(
            id = "inst_pine",
            name = "Scatter Pine",
            archetype = PropArchetype.PINE_TREE,
            scale = 1.0f
        ).meshes.firstOrNull() ?: return

        val rng = Random(worldAsset.id.hashCode() xor 0x5A3C9)
        val spanX = (hf.cols - 1) * hf.cellSize
        val spanZ = (hf.rows - 1) * hf.cellSize
        val margin = 8f
        val packed = ArrayList<Float>(count * GpuInstancedBatch.FLOATS_PER_INSTANCE)
        var attempts = 0
        var placed = 0
        while (placed < count && attempts < count * 12) {
            attempts++
            val x = hf.originX + margin + rng.nextFloat() * (spanX - margin * 2f).coerceAtLeast(10f)
            val z = hf.originZ + margin + rng.nextFloat() * (spanZ - margin * 2f).coerceAtLeast(10f)
            if (hf.surfaceFlagAt(x, z) != SURFACE_FLAG_OFFROAD) continue
            val y = hf.heightAt(x, z)
            val scale = 0.72f + rng.nextFloat() * 0.85f
            val yaw = rng.nextFloat() * (Math.PI.toFloat() * 2f)
            val shade = 0.78f + rng.nextFloat() * 0.36f
            packed.add(x); packed.add(y); packed.add(z); packed.add(scale)
            packed.add(yaw); packed.add(shade * 0.96f); packed.add(shade * 1.04f); packed.add(shade * 0.92f)
            placed++
        }
        if (placed > 0) {
            GpuInstancedBatch.upload(pineMesh, packed.toFloatArray())?.let { batch ->
                placedBatches.add(PlacedPropBatch(batch, roughness = 0.80f, metallic = 0.02f, emissive = 0f))
            }
        }
    }

    private fun buildGridBuffer(halfSize: Float, step: Float) {
        releaseLineBuffer(gridVao, gridVbo)
        val count = ((halfSize * 2f) / step).toInt().coerceIn(4, 40)
        val verts = ArrayList<Float>((count + 1) * 12)
        for (i in 0..count) {
            val c = -halfSize + (halfSize * 2f * i) / count
            verts.add(c); verts.add(0f); verts.add(-halfSize)
            verts.add(c); verts.add(0f); verts.add(halfSize)
            verts.add(-halfSize); verts.add(0f); verts.add(c)
            verts.add(halfSize); verts.add(0f); verts.add(c)
        }
        val arr = verts.toFloatArray()
        val (v, b) = uploadLineBuffer(arr)
        gridVao = v
        gridVbo = b
        gridVertCount = arr.size / 3
    }

    private fun uploadLineBuffer(data: FloatArray): Pair<Int, Int> {
        val vaoIds = IntArray(1)
        val vboIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        GLES30.glGenBuffers(1, vboIds, 0)
        val fb: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(data).position(0)
        }
        GLES30.glBindVertexArray(vaoIds[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return vaoIds[0] to vboIds[0]
    }

    private fun drawVaoLines(vao: Int, vertCount: Int, r: Float, g: Float, b: Float, a: Float) {
        GLES30.glUseProgram(lineProg)
        GLES30.glUniformMatrix4fv(uLineVp, 1, false, vpMatrix, 0)
        GLES30.glUniform4f(uLineColor, r, g, b, a)
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, vertCount)
        GLES30.glBindVertexArray(0)
    }

    private fun releaseLineBuffer(vao: Int, vbo: Int) {
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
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
}
