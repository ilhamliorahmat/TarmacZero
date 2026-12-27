package com.example.game.render

import android.opengl.GLES30
import android.util.Log
import kotlin.math.roundToInt

/**
 * Pure policy helpers for MSAA clamping and depth-buffer format fallback.
 */
object MsaaTargetPolicy {
    fun clampSamples(
        requested: Int,
        maxSupported: Int,
        fallbackTriggered: Boolean = false
    ): Int {
        if (fallbackTriggered || requested <= 0 || maxSupported < 2) return 0
        return when {
            requested >= 4 && maxSupported >= 4 -> 4
            else -> 2.coerceAtMost(maxSupported)
        }
    }

    fun shouldUseOffscreen(
        targetW: Int,
        targetH: Int,
        surfaceW: Int,
        surfaceH: Int,
        activeSamples: Int,
        offscreenFallbackTriggered: Boolean
    ): Boolean {
        if (offscreenFallbackTriggered) return false
        return activeSamples > 0 || targetW != surfaceW || targetH != surfaceH
    }
}

/**
 * Manages an offscreen GLES 3.0 framebuffer for live resolution scaling and MSAA.
 *
 * Key compatibility guarantee:
 * - Never performs a direct multisampled glBlitFramebuffer into default framebuffer 0
 *   (which fails with GL_INVALID_OPERATION when the surface uses RGB_565 or RGB_888).
 * - Always resolves MSAA -> identical-size single-sample GL_RGBA8 texture-backed FBO
 *   with GL_NEAREST, then presents that texture onto framebuffer 0 with a fullscreen
 *   triangle draw pass using GL_LINEAR filtering.
 * - Falls back automatically from DEPTH_COMPONENT24 to DEPTH_COMPONENT16 and latches
 *   safe direct-rendering fallbacks if any driver rejects MSAA or offscreen FBOs.
 */
class OffscreenRenderTarget {

    var maxSupportedSamples: Int = 0
        private set

    var activeSamples: Int = 0
        private set

    var renderWidth: Int = 0
        private set

    var renderHeight: Int = 0
        private set

    var msaaFallbackActive: Boolean = false
        private set

    private var offscreenFallbackActive: Boolean = false
    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0

    private var msaaFbo: Int = 0
    private var msaaColorRb: Int = 0
    private var msaaDepthRb: Int = 0

    private var resolveFbo: Int = 0
    private var resolveColorTex: Int = 0
    private var resolveDepthRb: Int = 0

    private var presentProgram: Int = 0
    private var presentTexLoc: Int = -1
    private var presentVao: Int = 0

    private var usingOffscreen: Boolean = false
    private var lastRequestedSamples: Int = 0

    private val tmpIds = IntArray(2)
    private val tmpQuery = IntArray(1)

    fun queryHardwareCapabilities() {
        drainGlErrors()
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, tmpQuery, 0)
        maxSupportedSamples = tmpQuery[0].coerceAtLeast(0)
        msaaFallbackActive = false
        offscreenFallbackActive = false
        drainGlErrors()
    }

    fun prepareAndBind(
        surfW: Int,
        surfH: Int,
        resolutionScale: Float,
        requestedSamples: Int
    ) {
        val clampedW = surfW.coerceAtLeast(1)
        val clampedH = surfH.coerceAtLeast(1)
        val clampedScale = resolutionScale.coerceIn(0.6f, 1.0f)
        val targetW = (clampedW * clampedScale).roundToInt().coerceAtLeast(64)
        val targetH = (clampedH * clampedScale).roundToInt().coerceAtLeast(64)

        // Allow retrying MSAA if the user toggles it off and back on, or changes level
        if (requestedSamples == 0) {
            msaaFallbackActive = false
        } else if (requestedSamples != lastRequestedSamples && lastRequestedSamples == 0) {
            msaaFallbackActive = false
        }
        lastRequestedSamples = requestedSamples

        val targetSamples = MsaaTargetPolicy.clampSamples(
            requested = requestedSamples,
            maxSupported = maxSupportedSamples,
            fallbackTriggered = msaaFallbackActive
        )

        val wantOffscreen = MsaaTargetPolicy.shouldUseOffscreen(
            targetW = targetW,
            targetH = targetH,
            surfaceW = clampedW,
            surfaceH = clampedH,
            activeSamples = targetSamples,
            offscreenFallbackTriggered = offscreenFallbackActive
        )

        if (!wantOffscreen) {
            releaseBuffers()
            bindDirectScreen(clampedW, clampedH)
            return
        }

        val needsRebuild = !usingOffscreen ||
            surfaceWidth != clampedW ||
            surfaceHeight != clampedH ||
            renderWidth != targetW ||
            renderHeight != targetH ||
            activeSamples != targetSamples

        if (needsRebuild) {
            releaseBuffers()
            if (!ensurePresentPipeline()) {
                Log.w(TAG, "Present pipeline unavailable; falling back to direct framebuffer")
                offscreenFallbackActive = true
                if (targetSamples > 0) msaaFallbackActive = true
                bindDirectScreen(clampedW, clampedH)
                return
            }

            var built = allocateBuffers(clampedW, clampedH, targetW, targetH, targetSamples)
            if (!built && targetSamples > 0) {
                Log.w(TAG, "MSAA ${targetSamples}x FBO failed; retrying without MSAA")
                releaseBuffers()
                msaaFallbackActive = true
                if (targetW != clampedW || targetH != clampedH) {
                    built = allocateBuffers(clampedW, clampedH, targetW, targetH, 0)
                }
            }
            if (!built) {
                releaseBuffers()
                if (targetSamples == 0) {
                    offscreenFallbackActive = true
                }
                bindDirectScreen(clampedW, clampedH)
                return
            }
        }

        val targetFbo = if (activeSamples > 0) msaaFbo else resolveFbo
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, renderWidth, renderHeight)
    }

    fun finishAndBlitToScreen() {
        if (!usingOffscreen) return

        drainGlErrors()
        // Step 1: Resolve MSAA -> matching single-sample GL_RGBA8 texture-backed FBO
        if (activeSamples > 0) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, resolveFbo)
            GLES30.glBlitFramebuffer(
                0, 0, renderWidth, renderHeight,
                0, 0, renderWidth, renderHeight,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_NEAREST
            )
            val err = GLES30.glGetError()
            if (err != GLES30.GL_NO_ERROR) {
                Log.e(TAG, "MSAA resolve blit failed (glError=0x${err.toString(16)}); latching fallback")
                msaaFallbackActive = true
                releaseBuffers()
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
                return
            }
        }

        // Step 2: Present resolved texture onto default framebuffer 0 via fullscreen triangle
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)

        GLES30.glUseProgram(presentProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, resolveColorTex)
        if (presentTexLoc >= 0) {
            GLES30.glUniform1i(presentTexLoc, 0)
        }
        GLES30.glBindVertexArray(presentVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)

        val presentErr = GLES30.glGetError()
        if (presentErr != GLES30.GL_NO_ERROR) {
            Log.e(TAG, "Present draw failed (glError=0x${presentErr.toString(16)}); latching fallback")
            if (activeSamples > 0) msaaFallbackActive = true else offscreenFallbackActive = true
            releaseBuffers()
        }
    }

    fun releaseBuffers() {
        if (msaaFbo != 0) deleteFramebuffer(msaaFbo)
        if (msaaColorRb != 0) deleteRenderbuffer(msaaColorRb)
        if (msaaDepthRb != 0) deleteRenderbuffer(msaaDepthRb)
        if (resolveFbo != 0) deleteFramebuffer(resolveFbo)
        if (resolveColorTex != 0) deleteTexture(resolveColorTex)
        if (resolveDepthRb != 0) deleteRenderbuffer(resolveDepthRb)
        msaaFbo = 0
        msaaColorRb = 0
        msaaDepthRb = 0
        resolveFbo = 0
        resolveColorTex = 0
        resolveDepthRb = 0
        usingOffscreen = false
    }

    /**
     * Clears both FBO buffers and cached shader/VAO IDs (call on new EGL context creation).
     */
    fun resetForNewContext() {
        msaaFbo = 0
        msaaColorRb = 0
        msaaDepthRb = 0
        resolveFbo = 0
        resolveColorTex = 0
        resolveDepthRb = 0
        presentProgram = 0
        presentTexLoc = -1
        presentVao = 0
        usingOffscreen = false
        msaaFallbackActive = false
        offscreenFallbackActive = false
    }

    private fun bindDirectScreen(w: Int, h: Int) {
        surfaceWidth = w
        surfaceHeight = h
        renderWidth = w
        renderHeight = h
        activeSamples = 0
        usingOffscreen = false
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, w, h)
    }

    private fun allocateBuffers(
        surfW: Int,
        surfH: Int,
        rtW: Int,
        rtH: Int,
        samples: Int
    ): Boolean {
        val depthFormats = intArrayOf(GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_DEPTH_COMPONENT16)

        if (samples > 0) {
            var msaaOk = false
            for (depthFmt in depthFormats) {
                if (tryAllocateMsaaFbo(rtW, rtH, samples, depthFmt)) {
                    msaaOk = true
                    break
                }
                if (msaaFbo != 0) deleteFramebuffer(msaaFbo)
                if (msaaColorRb != 0) deleteRenderbuffer(msaaColorRb)
                if (msaaDepthRb != 0) deleteRenderbuffer(msaaDepthRb)
                msaaFbo = 0
                msaaColorRb = 0
                msaaDepthRb = 0
            }
            if (!msaaOk) return false
        }

        // Always allocate single-sample texture-backed resolveFbo for both MSAA and scaled rendering
        var resolveOk = false
        for (depthFmt in depthFormats) {
            if (tryAllocateResolveFbo(rtW, rtH, needDepth = (samples == 0), depthFmt = depthFmt)) {
                resolveOk = true
                break
            }
            if (resolveFbo != 0) deleteFramebuffer(resolveFbo)
            if (resolveColorTex != 0) deleteTexture(resolveColorTex)
            if (resolveDepthRb != 0) deleteRenderbuffer(resolveDepthRb)
            resolveFbo = 0
            resolveColorTex = 0
            resolveDepthRb = 0
        }
        if (!resolveOk) return false

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        surfaceWidth = surfW
        surfaceHeight = surfH
        renderWidth = rtW
        renderHeight = rtH
        activeSamples = samples
        usingOffscreen = true
        return true
    }

    private fun tryAllocateMsaaFbo(rtW: Int, rtH: Int, samples: Int, depthFmt: Int): Boolean {
        drainGlErrors()
        GLES30.glGenFramebuffers(1, tmpQuery, 0)
        msaaFbo = tmpQuery[0]
        GLES30.glGenRenderbuffers(2, tmpIds, 0)
        msaaColorRb = tmpIds[0]
        msaaDepthRb = tmpIds[1]

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaColorRb)
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, rtW, rtH)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaDepthRb)
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, depthFmt, rtW, rtH)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, msaaColorRb)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, msaaDepthRb)

        val err = GLES30.glGetError()
        val complete = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        return err == GLES30.GL_NO_ERROR && complete
    }

    private fun tryAllocateResolveFbo(rtW: Int, rtH: Int, needDepth: Boolean, depthFmt: Int): Boolean {
        drainGlErrors()
        GLES30.glGenFramebuffers(1, tmpQuery, 0)
        resolveFbo = tmpQuery[0]
        GLES30.glGenTextures(1, tmpQuery, 0)
        resolveColorTex = tmpQuery[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, resolveColorTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            rtW,
            rtH,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, resolveFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, resolveColorTex, 0)

        if (needDepth) {
            GLES30.glGenRenderbuffers(1, tmpQuery, 0)
            resolveDepthRb = tmpQuery[0]
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, resolveDepthRb)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, depthFmt, rtW, rtH)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, resolveDepthRb)
        }

        val err = GLES30.glGetError()
        val complete = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        return err == GLES30.GL_NO_ERROR && complete
    }

    private fun ensurePresentPipeline(): Boolean {
        if (presentProgram != 0 && presentVao != 0) return true
        drainGlErrors()
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, PRESENT_VS)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, PRESENT_FS)
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES30.glDeleteShader(vs)
            if (fs != 0) GLES30.glDeleteShader(fs)
            return false
        }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, tmpQuery, 0)
        if (tmpQuery[0] == 0) {
            Log.e(TAG, "Present shader link failed: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return false
        }
        presentProgram = prog
        presentTexLoc = GLES30.glGetUniformLocation(prog, "uSceneTex")
        GLES30.glGenVertexArrays(1, tmpQuery, 0)
        presentVao = tmpQuery[0]
        return presentVao != 0 && GLES30.glGetError() == GLES30.GL_NO_ERROR
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, tmpQuery, 0)
        if (tmpQuery[0] == 0) {
            Log.e(TAG, "Present shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun deleteFramebuffer(id: Int) {
        tmpQuery[0] = id
        GLES30.glDeleteFramebuffers(1, tmpQuery, 0)
    }

    private fun deleteRenderbuffer(id: Int) {
        tmpQuery[0] = id
        GLES30.glDeleteRenderbuffers(1, tmpQuery, 0)
    }

    private fun deleteTexture(id: Int) {
        tmpQuery[0] = id
        GLES30.glDeleteTextures(1, tmpQuery, 0)
    }

    private fun drainGlErrors() {
        var guard = 0
        while (guard++ < 16 && GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            // Drain stale error queue
        }
    }

    companion object {
        private const val TAG = "OffscreenRenderTarget"

        private const val PRESENT_VS = """#version 300 es
            precision highp float;
            out vec2 vUv;
            void main() {
                vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
                vUv = pos * 0.5 + 0.5;
                gl_Position = vec4(pos, 0.0, 1.0);
            }
        """

        private const val PRESENT_FS = """#version 300 es
            precision mediump float;
            in vec2 vUv;
            uniform sampler2D uSceneTex;
            out vec4 fragColor;
            void main() {
                fragColor = vec4(texture(uSceneTex, vUv).rgb, 1.0);
            }
        """
    }
}
