package com.example.game.render

import android.opengl.GLES30
import kotlin.math.roundToInt

/**
 * Manages an offscreen GLES 3.0 framebuffer for live resolution scaling and MSAA blit
 * without recreating the EGL context. Handles the GLES3 multisample-resolve spec rule:
 * multisampled blit resolves at matching dimensions before any linear upscale blit.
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

    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0

    private var msaaFbo: Int = 0
    private var msaaColorRb: Int = 0
    private var msaaDepthRb: Int = 0

    private var resolveFbo: Int = 0
    private var resolveColorRb: Int = 0
    private var resolveDepthRb: Int = 0

    private var usingOffscreen: Boolean = false
    private var needsResolvePass: Boolean = false

    fun queryHardwareCapabilities() {
        val maxSamplesArr = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, maxSamplesArr, 0)
        maxSupportedSamples = maxSamplesArr[0].coerceAtLeast(0)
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
        val targetSamples = clampSamples(requestedSamples)

        val directOk = targetSamples == 0 && targetW == clampedW && targetH == clampedH
        if (directOk) {
            releaseBuffers()
            surfaceWidth = clampedW
            surfaceHeight = clampedH
            renderWidth = clampedW
            renderHeight = clampedH
            activeSamples = 0
            usingOffscreen = false
            needsResolvePass = false
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, clampedW, clampedH)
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
            val built = allocateBuffers(clampedW, clampedH, targetW, targetH, targetSamples)
            if (!built) {
                // Safe fallback to direct default framebuffer on incompatible GPUs
                releaseBuffers()
                surfaceWidth = clampedW
                surfaceHeight = clampedH
                renderWidth = clampedW
                renderHeight = clampedH
                activeSamples = 0
                usingOffscreen = false
                needsResolvePass = false
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glViewport(0, 0, clampedW, clampedH)
                return
            }
        }

        val targetFbo = if (activeSamples > 0) msaaFbo else resolveFbo
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, renderWidth, renderHeight)
    }

    fun finishAndBlitToScreen() {
        if (!usingOffscreen) return

        val scaled = renderWidth != surfaceWidth || renderHeight != surfaceHeight
        if (activeSamples > 0 && needsResolvePass) {
            // Step 1: resolve MSAA -> single-sampled FBO at identical dimensions
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, resolveFbo)
            GLES30.glBlitFramebuffer(
                0, 0, renderWidth, renderHeight,
                0, 0, renderWidth, renderHeight,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_NEAREST
            )
            // Step 2: linear upscale -> default framebuffer
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, resolveFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            GLES30.glBlitFramebuffer(
                0, 0, renderWidth, renderHeight,
                0, 0, surfaceWidth, surfaceHeight,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_LINEAR
            )
        } else if (activeSamples > 0) {
            // Matching dimensions: single direct MSAA resolve into default framebuffer
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            GLES30.glBlitFramebuffer(
                0, 0, renderWidth, renderHeight,
                0, 0, surfaceWidth, surfaceHeight,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_NEAREST
            )
        } else {
            // Single-sampled scaled FBO -> default framebuffer
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, resolveFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            GLES30.glBlitFramebuffer(
                0, 0, renderWidth, renderHeight,
                0, 0, surfaceWidth, surfaceHeight,
                GLES30.GL_COLOR_BUFFER_BIT,
                if (scaled) GLES30.GL_LINEAR else GLES30.GL_NEAREST
            )
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun releaseBuffers() {
        if (msaaFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(msaaFbo), 0)
        if (msaaColorRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(msaaColorRb), 0)
        if (msaaDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(msaaDepthRb), 0)
        if (resolveFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(resolveFbo), 0)
        if (resolveColorRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(resolveColorRb), 0)
        if (resolveDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(resolveDepthRb), 0)
        msaaFbo = 0
        msaaColorRb = 0
        msaaDepthRb = 0
        resolveFbo = 0
        resolveColorRb = 0
        resolveDepthRb = 0
        usingOffscreen = false
        needsResolvePass = false
    }

    private fun clampSamples(requested: Int): Int {
        if (requested <= 0 || maxSupportedSamples < 2) return 0
        return when {
            requested >= 4 && maxSupportedSamples >= 4 -> 4
            else -> 2.coerceAtMost(maxSupportedSamples)
        }
    }

    private fun allocateBuffers(
        surfW: Int,
        surfH: Int,
        rtW: Int,
        rtH: Int,
        samples: Int
    ): Boolean {
        val scaled = rtW != surfW || rtH != surfH
        val fbos = IntArray(1)
        val rbs = IntArray(2)

        if (samples > 0) {
            GLES30.glGenFramebuffers(1, fbos, 0)
            msaaFbo = fbos[0]
            GLES30.glGenRenderbuffers(2, rbs, 0)
            msaaColorRb = rbs[0]
            msaaDepthRb = rbs[1]

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaColorRb)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, rtW, rtH)

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, msaaDepthRb)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_DEPTH_COMPONENT24, rtW, rtH)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, msaaColorRb)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, msaaDepthRb)

            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                return false
            }
        }

        if (samples == 0 || scaled) {
            GLES30.glGenFramebuffers(1, fbos, 0)
            resolveFbo = fbos[0]
            GLES30.glGenRenderbuffers(2, rbs, 0)
            resolveColorRb = rbs[0]
            resolveDepthRb = rbs[1]

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, resolveColorRb)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, rtW, rtH)

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, resolveDepthRb)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, rtW, rtH)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, resolveFbo)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, resolveColorRb)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, resolveDepthRb)

            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                return false
            }
        }

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        surfaceWidth = surfW
        surfaceHeight = surfH
        renderWidth = rtW
        renderHeight = rtH
        activeSamples = samples
        needsResolvePass = samples > 0 && scaled
        usingOffscreen = true
        return true
    }
}
