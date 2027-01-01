package com.matrix.raceforge.core.gpu

import android.opengl.GLES30
import android.opengl.GLES31
import com.matrix.raceforge.core.model.MrfHeightfield
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfTextureSlot
import com.matrix.raceforge.core.world.CpuTexturePreset
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Hardware-accelerated OpenGL ES 3.1 Compute Shaders for parallel heightfield normal generation.
 * Falls back cleanly when a device reports GLES 3.0 without compute support.
 */
class GpuComputeKernels {
    private var normalProg = 0

    fun init(caps: GpuCapabilities): Boolean {
        if (!caps.hasGles31Compute) return false
        return runCatching {
            val cs = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
            GLES31.glShaderSource(cs, HEIGHTFIELD_NORMAL_CS)
            GLES31.glCompileShader(cs)
            val status = IntArray(1)
            GLES31.glGetShaderiv(cs, GLES31.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                GLES31.glDeleteShader(cs)
                return false
            }
            val prog = GLES31.glCreateProgram()
            GLES31.glAttachShader(prog, cs)
            GLES31.glLinkProgram(prog)
            GLES31.glDeleteShader(cs)
            val linkStatus = IntArray(1)
            GLES31.glGetProgramiv(prog, GLES31.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                GLES31.glDeleteProgram(prog)
                return false
            }
            normalProg = prog
            true
        }.getOrDefault(false)
    }

    val isReady: Boolean get() = normalProg != 0

    /**
     * Dispatches a 16x16 workgroup compute pass over the entire baked heightfield
     * and returns unit normals (vec4 xyz) + elapsed GPU dispatch time in ms.
     */
    fun computeHeightfieldNormals(hf: MrfHeightfield): Pair<FloatArray, Float>? {
        if (normalProg == 0 || !hf.isValid()) return null
        val t0 = System.nanoTime()
        val count = hf.cols * hf.rows
        val bufs = IntArray(2)
        GLES31.glGenBuffers(2, bufs, 0)
        val heightSsbo = bufs[0]
        val normalSsbo = bufs[1]

        val hBuf = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(hf.heights).position(0)
        }
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, heightSsbo)
        GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, count * 4, hBuf, GLES31.GL_STATIC_DRAW)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, heightSsbo)

        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, normalSsbo)
        GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, count * 16, null, GLES31.GL_STREAM_READ)
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 1, normalSsbo)

        GLES31.glUseProgram(normalProg)
        GLES31.glUniform1i(GLES31.glGetUniformLocation(normalProg, "uCols"), hf.cols)
        GLES31.glUniform1i(GLES31.glGetUniformLocation(normalProg, "uRows"), hf.rows)
        GLES31.glUniform1f(GLES31.glGetUniformLocation(normalProg, "uCellSize"), hf.cellSize)

        val groupsX = (hf.cols + 15) / 16
        val groupsY = (hf.rows + 15) / 16
        GLES31.glDispatchCompute(groupsX, groupsY, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT or GLES31.GL_BUFFER_UPDATE_BARRIER_BIT)

        val mapped = GLES31.glMapBufferRange(
            GLES31.GL_SHADER_STORAGE_BUFFER, 0, count * 16, GLES31.GL_MAP_READ_BIT
        ) as? ByteBuffer
        val out = FloatArray(count * 3)
        if (mapped != null) {
            val fb = mapped.order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (i in 0 until count) {
                out[i * 3] = fb.get(i * 4)
                out[i * 3 + 1] = fb.get(i * 4 + 1)
                out[i * 3 + 2] = fb.get(i * 4 + 2)
            }
            GLES31.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)
        }
        GLES31.glDeleteBuffers(2, bufs, 0)
        val ms = (System.nanoTime() - t0) / 1_000_000f
        return out to ms
    }

    fun release() {
        if (normalProg != 0) {
            GLES31.glDeleteProgram(normalProg)
            normalProg = 0
        }
    }

    companion object {
        private const val HEIGHTFIELD_NORMAL_CS = """#version 310 es
            layout(local_size_x = 16, local_size_y = 16) in;
            layout(std430, binding = 0) readonly buffer Heights { float h[]; };
            layout(std430, binding = 1) writeonly buffer Normals { vec4 nrm[]; };
            uniform int uCols;
            uniform int uRows;
            uniform float uCellSize;

            float sampleH(int c, int r) {
                int cc = clamp(c, 0, uCols - 1);
                int rr = clamp(r, 0, uRows - 1);
                return h[rr * uCols + cc];
            }

            void main() {
                int x = int(gl_GlobalInvocationID.x);
                int z = int(gl_GlobalInvocationID.y);
                if (x >= uCols || z >= uRows) return;
                float hL = sampleH(x - 1, z);
                float hR = sampleH(x + 1, z);
                float hD = sampleH(x, z - 1);
                float hU = sampleH(x, z + 1);
                vec3 n = normalize(vec3(hL - hR, 2.0 * uCellSize, hD - hU));
                nrm[z * uCols + x] = vec4(n, 1.0);
            }
        """
    }
}

/**
 * Offscreen FBO GPU texture synthesizer producing seamless 256/512/1024 Albedo + Sobel Normal maps.
 * Reads pixels back into MrfTexture RGBA byte arrays only when saving/exporting.
 */
class GpuTextureBaker {
    private var albedoProg = 0
    private var normalProg = 0
    private var dummyVao = 0

    fun init() {
        albedoProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.POST_VS, GpuShaderLibrary.BAKE_ALBEDO_FS)
        normalProg = GpuShaderLibrary.linkProgram(GpuShaderLibrary.POST_VS, GpuShaderLibrary.BAKE_NORMAL_FS)
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        dummyVao = vaos[0]
    }

    fun bakePresetPair(
        preset: CpuTexturePreset,
        resolution: Int,
        seed: Float = 42f,
        normalStrength: Float = 2.6f
    ): Pair<MrfTexture, MrfTexture> {
        val dim = resolution.coerceIn(64, 1024)
        val fbos = IntArray(2)
        val texs = IntArray(2)
        GLES30.glGenFramebuffers(2, fbos, 0)
        GLES30.glGenTextures(2, texs, 0)

        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[i])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, dim, dim, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[i])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[i], 0)
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glViewport(0, 0, dim, dim)
        GLES30.glBindVertexArray(dummyVao)

        // Pass 1: Albedo
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glUseProgram(albedoProg)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(albedoProg, "uPreset"), preset.ordinal)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(albedoProg, "uSeed"), seed)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        val albBuf = ByteBuffer.allocateDirect(dim * dim * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, dim, dim, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, albBuf)
        val albBytes = ByteArray(dim * dim * 4).also { albBuf.position(0); albBuf.get(it) }

        // Pass 2: Sobel Normal
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[1])
        GLES30.glUseProgram(normalProg)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[0])
        GLES30.glUniform1i(GLES30.glGetUniformLocation(normalProg, "uAlbedoTex"), 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(normalProg, "uTexelSize"), 1.0f / dim.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(normalProg, "uStrength"), normalStrength)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        val nrmBuf = ByteBuffer.allocateDirect(dim * dim * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, dim, dim, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, nrmBuf)
        val nrmBytes = ByteArray(dim * dim * 4).also { nrmBuf.position(0); nrmBuf.get(it) }

        GLES30.glBindVertexArray(0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDeleteFramebuffers(2, fbos, 0)
        GLES30.glDeleteTextures(2, texs, 0)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        val albedo = MrfTexture("${preset.key}_gpu_${dim}", MrfTextureSlot.ALBEDO, dim, dim, albBytes)
        val normal = MrfTexture("${preset.key}_nrm_gpu_${dim}", MrfTextureSlot.NORMAL, dim, dim, nrmBytes)
        return albedo to normal
    }

    fun release() {
        if (dummyVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(dummyVao), 0)
        if (albedoProg != 0) GLES30.glDeleteProgram(albedoProg)
        if (normalProg != 0) GLES30.glDeleteProgram(normalProg)
        dummyVao = 0; albedoProg = 0; normalProg = 0
    }
}
