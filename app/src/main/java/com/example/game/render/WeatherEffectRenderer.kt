package com.example.game.render

import android.opengl.GLES30
import com.example.game.model.TrackWeather
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

class WeatherEffectRenderer {
    private var programId: Int = 0
    private var uVpMatrix: Int = -1
    private var uColor: Int = -1
    private var vaoId: Int = 0
    private var vboId: Int = 0

    private val seeds = FloatArray(MAX_PARTICLES * 3)
    private var vertexData = FloatArray(MAX_PARTICLES * 6 * 3)
    private var floatBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        // Deterministic pseudo-random offsets in [0, 1)
        var s = 0x51A7C0DE
        fun nextFloat(): Float {
            s = s * 1664525 + 1013904223
            return ((s ushr 8) and 0xFFFFFF) / 16777216f
        }
        for (i in seeds.indices) {
            seeds[i] = nextFloat()
        }
    }

    fun initGl() {
        release()
        val vertSrc = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            uniform mat4 uVpMatrix;
            void main() {
                gl_Position = uVpMatrix * vec4(aPos, 1.0);
            }
        """.trimIndent()
        val fragSrc = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                fragColor = uColor;
            }
        """.trimIndent()

        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (vs == 0 || fs == 0) return

        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            GLES30.glDeleteProgram(prog)
            return
        }
        programId = prog
        uVpMatrix = GLES30.glGetUniformLocation(prog, "uVpMatrix")
        uColor = GLES30.glGetUniformLocation(prog, "uColor")

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexData.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 3 * 4, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun draw(
        vpMatrix: FloatArray,
        camX: Float,
        camY: Float,
        camZ: Float,
        weather: TrackWeather,
        timeSec: Float
    ) {
        if (weather == TrackWeather.CLEAR || programId == 0 || vaoId == 0 || vboId == 0) return

        val vertexCount: Int
        val drawMode: Int
        val r: Float
        val g: Float
        val b: Float
        val a: Float

        when (weather) {
            TrackWeather.LIGHT_RAIN -> {
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 140, fallSpeed = 28f, windX = -3.8f, lineLen = 1.15f)
                drawMode = GLES30.GL_LINES
                r = 0.78f; g = 0.87f; b = 0.96f; a = 0.44f
            }
            TrackWeather.MONSOON -> {
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 160, fallSpeed = 36f, windX = -7.5f, lineLen = 1.55f)
                drawMode = GLES30.GL_LINES
                r = 0.72f; g = 0.85f; b = 0.92f; a = 0.56f
            }
            TrackWeather.NIGHT_RAIN -> {
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 155, fallSpeed = 31f, windX = -4.2f, lineLen = 1.35f)
                drawMode = GLES30.GL_LINES
                r = 0.74f; g = 0.84f; b = 0.98f; a = 0.46f
            }
            TrackWeather.SNOWFALL -> {
                vertexCount = fillSnowQuads(camX, camY, camZ, timeSec)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.94f; g = 0.97f; b = 1.00f; a = 0.78f
            }
            TrackWeather.DUST_WIND -> {
                vertexCount = fillDustStreaks(camX, camY, camZ, timeSec, count = 95, speedScale = 1.0f)
                drawMode = GLES30.GL_LINES
                r = 0.90f; g = 0.74f; b = 0.52f; a = 0.36f
            }
            TrackWeather.SANDSTORM -> {
                vertexCount = fillDustStreaks(camX, camY, camZ, timeSec, count = 150, speedScale = 1.65f)
                drawMode = GLES30.GL_LINES
                r = 0.86f; g = 0.67f; b = 0.38f; a = 0.48f
            }
            TrackWeather.MIST -> {
                vertexCount = fillMistWisps(camX, camY, camZ, timeSec)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.80f; g = 0.84f; b = 0.90f; a = 0.14f
            }
            TrackWeather.SEA_SPRAY -> {
                vertexCount = fillMistWisps(camX, camY, camZ, timeSec)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.82f; g = 0.94f; b = 0.98f; a = 0.12f
            }
            TrackWeather.HARBOR_HAZE -> {
                vertexCount = fillMistWisps(camX, camY, camZ, timeSec)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.92f; g = 0.80f; b = 0.66f; a = 0.12f
            }
            TrackWeather.CLEAR -> return
        }

        if (vertexCount <= 0) return

        floatBuffer.clear()
        floatBuffer.put(vertexData, 0, vertexCount * 3)
        floatBuffer.flip()

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(uVpMatrix, 1, false, vpMatrix, 0)
        GLES30.glUniform4f(uColor, r, g, b, a)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * 3 * 4, floatBuffer)
        GLES30.glDrawArrays(drawMode, 0, vertexCount)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun wrap(base: Float, offset: Float, span: Float): Float {
        val half = span * 0.5f
        var v = (offset - base) % span
        if (v > half) v -= span
        if (v < -half) v += span
        return base + v
    }

    private fun fillRainLines(
        camX: Float,
        camY: Float,
        camZ: Float,
        timeSec: Float,
        count: Int = 140,
        fallSpeed: Float = 28f,
        windX: Float = -3.8f,
        lineLen: Float = 1.15f
    ): Int {
        val safeCount = count.coerceIn(1, MAX_PARTICLES)
        val spanXZ = 46f
        val spanY = 22f
        var idx = 0
        for (i in 0 until safeCount) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val x = wrap(camX, sx + timeSec * windX, spanXZ)
            val y = wrap(camY + 4f, sy - timeSec * fallSpeed, spanY)
            val z = wrap(camZ, sz + timeSec * 1.4f, spanXZ)
            vertexData[idx++] = x
            vertexData[idx++] = y
            vertexData[idx++] = z
            vertexData[idx++] = x + windX * 0.045f
            vertexData[idx++] = y + lineLen
            vertexData[idx++] = z + 0.06f
        }
        return safeCount * 2
    }

    private fun fillSnowQuads(camX: Float, camY: Float, camZ: Float, timeSec: Float): Int {
        val count = 130
        val spanXZ = 44f
        val spanY = 20f
        var idx = 0
        for (i in 0 until count) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val drift = sin(timeSec * 1.4f + i * 0.7f) * 1.4f
            val x = wrap(camX, sx + drift + timeSec * 1.1f, spanXZ)
            val y = wrap(camY + 3f, sy - timeSec * (2.6f + (i % 4) * 0.45f), spanY)
            val z = wrap(camZ, sz + cos(timeSec * 1.1f + i * 0.5f) * 1.1f, spanXZ)
            val szHalf = 0.07f + (i % 3) * 0.025f

            vertexData[idx++] = x - szHalf; vertexData[idx++] = y - szHalf; vertexData[idx++] = z
            vertexData[idx++] = x + szHalf; vertexData[idx++] = y - szHalf; vertexData[idx++] = z
            vertexData[idx++] = x + szHalf; vertexData[idx++] = y + szHalf; vertexData[idx++] = z

            vertexData[idx++] = x - szHalf; vertexData[idx++] = y - szHalf; vertexData[idx++] = z
            vertexData[idx++] = x + szHalf; vertexData[idx++] = y + szHalf; vertexData[idx++] = z
            vertexData[idx++] = x - szHalf; vertexData[idx++] = y + szHalf; vertexData[idx++] = z
        }
        return count * 6
    }

    private fun fillDustStreaks(
        camX: Float,
        camY: Float,
        camZ: Float,
        timeSec: Float,
        count: Int = 95,
        speedScale: Float = 1.0f
    ): Int {
        val safeCount = count.coerceIn(1, MAX_PARTICLES)
        val spanXZ = 56f
        val spanY = 12f
        var idx = 0
        for (i in 0 until safeCount) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val x = wrap(camX, sx + timeSec * (11.5f + (i % 5) * 1.8f) * speedScale, spanXZ)
            val y = wrap(camY - 0.8f, sy + sin(timeSec * 0.9f + i) * 0.6f, spanY)
            val z = wrap(camZ, sz + timeSec * 4.2f * speedScale, spanXZ)
            val len = (1.6f + (i % 4) * 0.45f) * speedScale.coerceAtLeast(0.8f)
            vertexData[idx++] = x
            vertexData[idx++] = y
            vertexData[idx++] = z
            vertexData[idx++] = x + len
            vertexData[idx++] = y + 0.08f
            vertexData[idx++] = z + len * 0.36f
        }
        return safeCount * 2
    }

    private fun fillMistWisps(camX: Float, camY: Float, camZ: Float, timeSec: Float): Int {
        val count = 24
        val spanXZ = 84f
        val spanY = 10f
        var idx = 0
        for (i in 0 until count) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val x = wrap(camX, sx + timeSec * (1.8f + (i % 3) * 0.5f), spanXZ)
            val y = wrap(camY - 0.4f, sy, spanY)
            val z = wrap(camZ, sz + cos(timeSec * 0.35f + i) * 2.0f, spanXZ)
            val hw = 4.5f + (i % 4) * 1.2f
            val hh = 1.2f + (i % 3) * 0.4f

            vertexData[idx++] = x - hw; vertexData[idx++] = y - hh; vertexData[idx++] = z
            vertexData[idx++] = x + hw; vertexData[idx++] = y - hh; vertexData[idx++] = z
            vertexData[idx++] = x + hw; vertexData[idx++] = y + hh; vertexData[idx++] = z

            vertexData[idx++] = x - hw; vertexData[idx++] = y - hh; vertexData[idx++] = z
            vertexData[idx++] = x + hw; vertexData[idx++] = y + hh; vertexData[idx++] = z
            vertexData[idx++] = x - hw; vertexData[idx++] = y + hh; vertexData[idx++] = z
        }
        return count * 6
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES30.glDeleteShader(id)
            return 0
        }
        return id
    }

    fun release() {
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val MAX_PARTICLES = 160
    }
}
