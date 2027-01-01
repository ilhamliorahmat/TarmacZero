package com.matrix.raceforge.core.gpu

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Probes active OpenGL ES capabilities inside the current EGL context.
 */
object GpuCapabilityProbe {
    fun probe(): GpuCapabilities {
        val renderer = GLES30.glGetString(GLES30.GL_RENDERER) ?: "Unknown GPU"
        val vendor = GLES30.glGetString(GLES30.GL_VENDOR) ?: "Unknown"
        val verStr = GLES30.glGetString(GLES30.GL_VERSION) ?: "OpenGL ES 3.0"
        val (maj, min) = GpuConfigMath.parseGlVersion(verStr)
        val rawExt = GLES30.glGetString(GLES30.GL_EXTENSIONS)
        val extensions = if (!rawExt.isNullOrBlank()) {
            rawExt
        } else {
            val numExt = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_NUM_EXTENSIONS, it, 0) }[0]
            buildString {
                for (i in 0 until numExt) {
                    val e = GLES30.glGetStringi(GLES30.GL_EXTENSIONS, i)
                    if (!e.isNullOrBlank()) {
                        append(e)
                        append(' ')
                    }
                }
            }
        }
        val maxTex = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        val maxSamples = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, it, 0) }[0]
        val floatBuf = extensions.contains("EXT_color_buffer_float") || extensions.contains("EXT_color_buffer_half_float")
        val compute = maj > 3 || (maj == 3 && min >= 1)
        return GpuCapabilities(
            rendererName = renderer,
            vendorName = vendor,
            glVersionString = verStr,
            majorVersion = maj,
            minorVersion = min,
            hasGles31Compute = compute,
            hasFloatColorBuffer = floatBuf,
            maxTextureSize = max(1024, maxTex),
            maxMsaaSamples = max(0, maxSamples)
        )
    }
}

/**
 * Shared std140 Uniform Buffer Object holding per-frame matrices, camera, lights, and shadow params.
 * Total size = 224 bytes (two mat4 + six vec4).
 */
class GpuFrameUniformBuffer {
    private var uboId = 0
    private val data = FloatArray(56)
    private val floatBuf: FloatBuffer = ByteBuffer.allocateDirect(56 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun init(bindingPoint: Int = 0) {
        if (uboId == 0) {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            uboId = ids[0]
        }
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, uboId)
        GLES30.glBufferData(GLES30.GL_UNIFORM_BUFFER, data.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, bindingPoint, uboId)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    fun attachToProgram(program: Int, blockName: String = "FrameBlock", bindingPoint: Int = 0) {
        val idx = GLES30.glGetUniformBlockIndex(program, blockName)
        if (idx != GLES30.GL_INVALID_INDEX) {
            GLES30.glUniformBlockBinding(program, idx, bindingPoint)
        }
    }

    fun upload(
        vp: FloatArray,
        lightVp: FloatArray,
        camX: Float, camY: Float, camZ: Float,
        lightX: Float, lightY: Float, lightZ: Float,
        sunR: Float, sunG: Float, sunB: Float,
        skyR: Float, skyG: Float, skyB: Float,
        groundR: Float, groundG: Float, groundB: Float,
        shadowEnabled: Boolean,
        shadowRes: Int,
        shadowBias: Float,
        timeSec: Float
    ) {
        vp.copyInto(data, 0, 0, 16)
        lightVp.copyInto(data, 16, 0, 16)
        data[32] = camX; data[33] = camY; data[34] = camZ; data[35] = 1f
        data[36] = lightX; data[37] = lightY; data[38] = lightZ; data[39] = 0f
        data[40] = sunR; data[41] = sunG; data[42] = sunB; data[43] = 1f
        data[44] = skyR; data[45] = skyG; data[46] = skyB; data[47] = 1f
        data[48] = groundR; data[49] = groundG; data[50] = groundB; data[51] = 1f
        data[52] = if (shadowEnabled && shadowRes > 0) 1f else 0f
        data[53] = if (shadowRes > 0) 1f / shadowRes.toFloat() else 0f
        data[54] = shadowBias
        data[55] = timeSec
        floatBuf.position(0)
        floatBuf.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, uboId)
        GLES30.glBufferSubData(GLES30.GL_UNIFORM_BUFFER, 0, data.size * 4, floatBuf)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    fun release() {
        if (uboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(uboId), 0)
            uboId = 0
        }
    }
}

/**
 * Hardware depth-texture shadow map FBO (1024x1024 or 2048x2048) for 3x3 PCF soft shadows.
 */
class GpuShadowPass {
    private var fboId = 0
    var depthTexId = 0
        private set
    var resolution = 0
        private set
    val lightViewMatrix = FloatArray(16)
    val lightProjMatrix = FloatArray(16)
    val lightVpMatrix = FloatArray(16)

    fun ensureSize(res: Int) {
        if (res <= 0) {
            release()
            return
        }
        if (resolution == res && fboId != 0 && depthTexId != 0) return
        release()
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        fboId = fbos[0]
        depthTexId = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTexId)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            res, res, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D, depthTexId, 0
        )
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        resolution = res
    }

    fun updateLightMatrix(
        targetX: Float, targetY: Float, targetZ: Float,
        lightDirX: Float, lightDirY: Float, lightDirZ: Float,
        sceneRadius: Float
    ) {
        val f = GpuConfigMath.computeShadowFrustum(sceneRadius)
        val dist = sceneRadius.coerceIn(6f, 260f) * 1.9f
        Matrix.setLookAtM(
            lightViewMatrix, 0,
            targetX + lightDirX * dist, targetY + lightDirY * dist, targetZ + lightDirZ * dist,
            targetX, targetY, targetZ,
            0f, 1f, 0f
        )
        Matrix.orthoM(
            lightProjMatrix, 0,
            -f.halfExtent, f.halfExtent, -f.halfExtent, f.halfExtent,
            f.nearPlane, f.farPlane
        )
        Matrix.multiplyMM(lightVpMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)
    }

    fun beginPass() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, resolution, resolution)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(2.0f, 3.0f)
    }

    fun endPass() {
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun bindDepthTexture(unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTexId)
    }

    fun release() {
        if (fboId != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
        if (depthTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(depthTexId), 0)
        fboId = 0
        depthTexId = 0
        resolution = 0
    }
}

/**
 * Offscreen HDR render target with optional hardware MSAA resolve + Bloom + ACES Filmic Tone Mapping.
 */
class GpuHdrPostPass {
    private var hdrFbo = 0
    private var hdrColorTex = 0
    private var hdrDepthRb = 0

    private var msaaFbo = 0
    private var msaaColorRb = 0
    private var msaaDepthRb = 0

    private val bloomFbo = IntArray(2)
    private val bloomTex = IntArray(2)

    private var width = 0
    private var height = 0
    var activeMsaa = 0
        private set
    private var useFloat = false

    private var extractProg = 0
    private var blurProg = 0
    private var compositeProg = 0
    private var dummyVao = 0

    private var uExtractTex = 0
    private var uExtractThresh = 0
    private var uBlurTex = 0
    private var uBlurDir = 0
    private var uCompHdr = 0
    private var uCompBloom = 0
    private var uCompBloomStr = 0
    private var uCompExposure = 0
    private var uCompToneMap = 0

    fun initPrograms() {
        extractProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.POST_VS, GpuShaderLibrary.BLOOM_EXTRACT_FS)
        uExtractTex = GLES30.glGetUniformLocation(extractProg, "uHdrTex")
        uExtractThresh = GLES30.glGetUniformLocation(extractProg, "uThreshold")

        blurProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.POST_VS, GpuShaderLibrary.BLUR_FS)
        uBlurTex = GLES30.glGetUniformLocation(blurProg, "uSrcTex")
        uBlurDir = GLES30.glGetUniformLocation(blurProg, "uDir")

        compositeProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.POST_VS, GpuShaderLibrary.ACES_COMPOSITE_FS)
        uCompHdr = GLES30.glGetUniformLocation(compositeProg, "uHdrTex")
        uCompBloom = GLES30.glGetUniformLocation(compositeProg, "uBloomTex")
        uCompBloomStr = GLES30.glGetUniformLocation(compositeProg, "uBloomStrength")
        uCompExposure = GLES30.glGetUniformLocation(compositeProg, "uExposure")
        uCompToneMap = GLES30.glGetUniformLocation(compositeProg, "uToneMap")

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        dummyVao = vaos[0]
    }

    fun ensureTargets(w: Int, h: Int, requestedMsaa: Int, caps: GpuCapabilities) {
        val targetMsaa = GpuConfigMath.resolveMsaaSamples(requestedMsaa, caps.maxMsaaSamples)
        val wantFloat = caps.hasFloatColorBuffer
        if (w == width && h == height && targetMsaa == activeMsaa && wantFloat == useFloat && hdrFbo != 0) {
            return
        }
        releaseTargets()
        width = max(64, w)
        height = max(64, h)
        activeMsaa = targetMsaa
        useFloat = wantFloat

        val internalFmt = if (useFloat) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val pixType = if (useFloat) GLES30.GL_HALF_FLOAT else GLES30.GL_UNSIGNED_BYTE

        // Resolve / primary HDR FBO
        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)
        hdrFbo = fbos[0]
        hdrColorTex = texs[0]
        hdrDepthRb = rbs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, width, height, 0, GLES30.GL_RGBA, pixType, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, hdrDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, width, height)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hdrFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, hdrColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, hdrDepthRb)

        // Optional MSAA renderbuffer FBO
        if (activeMsaa >= 2) {
            val mFbo = IntArray(1)
            val mRbs = IntArray(2)
            GLES30.glGenFramebuffers(1, mFbo, 0)
            GLES30.glGenRenderbuffers(2, mRbs, 0)
            msaaFbo = mFbo[0]
            msaaColorRb = mRbs[0]
            msaaDepthRb = mRbs[1]
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaColorRb)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, activeMsaa, internalFmt, width, height)
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaDepthRb)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, activeMsaa, GLES30.GL_DEPTH_COMPONENT24, width, height)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, msaaColorRb)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, msaaDepthRb)
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                GLES30.glDeleteFramebuffers(1, intArrayOf(msaaFbo), 0)
                GLES30.glDeleteRenderbuffers(2, intArrayOf(msaaColorRb, msaaDepthRb), 0)
                msaaFbo = 0
                activeMsaa = 0
            }
        }

        // Half-res ping-pong bloom FBOs
        val bw = max(32, width / 2)
        val bh = max(32, height / 2)
        GLES30.glGenFramebuffers(2, bloomFbo, 0)
        GLES30.glGenTextures(2, bloomTex, 0)
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTex[i])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, bw, bh, 0, GLES30.GL_RGBA, pixType, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFbo[i])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, bloomTex[i], 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun beginScene() {
        val target = if (msaaFbo != 0) msaaFbo else hdrFbo
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
    }

    fun finishAndComposite(
        screenW: Int,
        screenH: Int,
        bloomEnabled: Boolean,
        toneMapEnabled: Boolean,
        exposure: Float = 1.05f
    ) {
        if (msaaFbo != 0) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, hdrFbo)
            GLES30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_LINEAR)
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glBindVertexArray(dummyVao)

        if (bloomEnabled && toneMapEnabled) {
            val bw = max(32, width / 2)
            val bh = max(32, height / 2)
            GLES30.glViewport(0, 0, bw, bh)

            // Bright extract -> bloomFbo[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFbo[0])
            GLES30.glUseProgram(extractProg)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColorTex)
            GLES30.glUniform1i(uExtractTex, 0)
            GLES30.glUniform1f(uExtractThresh, 1.05f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

            // Horizontal blur -> bloomFbo[1]
            GLES30.glUseProgram(blurProg)
            GLES30.glUniform1i(uBlurTex, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFbo[1])
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTex[0])
            GLES30.glUniform2f(uBlurDir, 1.0f / bw.toFloat(), 0f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

            // Vertical blur -> bloomFbo[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFbo[0])
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTex[1])
            GLES30.glUniform2f(uBlurDir, 0f, 1.0f / bh.toFloat())
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }

        // Composite to default screen framebuffer
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, max(1, screenW), max(1, screenH))
        GLES30.glUseProgram(compositeProg)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hdrColorTex)
        GLES30.glUniform1i(uCompHdr, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTex[0])
        GLES30.glUniform1i(uCompBloom, 1)
        GLES30.glUniform1f(uCompBloomStr, if (bloomEnabled) 0.28f else 0.0f)
        GLES30.glUniform1f(uCompExposure, exposure)
        GLES30.glUniform1i(uCompToneMap, if (toneMapEnabled) 1 else 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glBindVertexArray(0)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun releaseTargets() {
        if (hdrFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(hdrFbo), 0)
        if (hdrColorTex != 0) GLES30.glDeleteTextures(1, intArrayOf(hdrColorTex), 0)
        if (hdrDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(hdrDepthRb), 0)
        if (msaaFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(msaaFbo), 0)
        if (msaaColorRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(msaaColorRb), 0)
        if (msaaDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(msaaDepthRb), 0)
        if (bloomFbo[0] != 0) GLES30.glDeleteFramebuffers(2, bloomFbo, 0)
        if (bloomTex[0] != 0) GLES30.glDeleteTextures(2, bloomTex, 0)
        hdrFbo = 0; hdrColorTex = 0; hdrDepthRb = 0
        msaaFbo = 0; msaaColorRb = 0; msaaDepthRb = 0
        bloomFbo[0] = 0; bloomFbo[1] = 0; bloomTex[0] = 0; bloomTex[1] = 0
    }

    fun releaseAll() {
        releaseTargets()
        if (dummyVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(dummyVao), 0)
        if (extractProg != 0) GLES30.glDeleteProgram(extractProg)
        if (blurProg != 0) GLES30.glDeleteProgram(blurProg)
        if (compositeProg != 0) GLES30.glDeleteProgram(compositeProg)
        dummyVao = 0; extractProg = 0; blurProg = 0; compositeProg = 0
    }
}
