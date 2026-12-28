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
    // 4 floats per vertex: x, y, z, alpha (up to 12 vertices per particle for soft tapered fans)
    private var vertexData = FloatArray(MAX_PARTICLES * 12 * FLOATS_PER_VERTEX)
    private var floatBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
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
            layout(location = 0) in vec4 aPosAlpha;
            uniform mat4 uVpMatrix;
            out float vAlpha;
            void main() {
                gl_Position = uVpMatrix * vec4(aPosAlpha.xyz, 1.0);
                vAlpha = aPosAlpha.w;
            }
        """.trimIndent()
        val fragSrc = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            in float vAlpha;
            out vec4 fragColor;
            void main() {
                fragColor = vec4(uColor.rgb, uColor.a * vAlpha);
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
        GLES30.glVertexAttribPointer(0, FLOATS_PER_VERTEX, GLES30.GL_FLOAT, false, FLOATS_PER_VERTEX * 4, 0)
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
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 140, fallSpeed = 28f, windX = -4.2f, lineLen = 1.30f)
                drawMode = GLES30.GL_LINES
                r = 0.80f; g = 0.88f; b = 0.96f; a = 0.42f
            }
            TrackWeather.MONSOON -> {
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 160, fallSpeed = 36f, windX = -8.4f, lineLen = 1.75f)
                drawMode = GLES30.GL_LINES
                r = 0.74f; g = 0.86f; b = 0.93f; a = 0.54f
            }
            TrackWeather.NIGHT_RAIN -> {
                vertexCount = fillRainLines(camX, camY, camZ, timeSec, count = 155, fallSpeed = 31f, windX = -4.8f, lineLen = 1.50f)
                drawMode = GLES30.GL_LINES
                r = 0.76f; g = 0.85f; b = 0.99f; a = 0.44f
            }
            TrackWeather.SNOWFALL -> {
                vertexCount = fillSoftSnowDiamonds(camX, camY, camZ, timeSec)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.95f; g = 0.98f; b = 1.00f; a = 0.76f
            }
            TrackWeather.DUST_WIND -> {
                vertexCount = fillDustStreaks(camX, camY, camZ, timeSec, count = 100, speedScale = 1.05f)
                drawMode = GLES30.GL_LINES
                r = 0.90f; g = 0.75f; b = 0.54f; a = 0.34f
            }
            TrackWeather.SANDSTORM -> {
                vertexCount = fillDustStreaks(camX, camY, camZ, timeSec, count = 155, speedScale = 1.7f)
                drawMode = GLES30.GL_LINES
                r = 0.87f; g = 0.68f; b = 0.40f; a = 0.44f
            }
            TrackWeather.MIST -> {
                vertexCount = fillSoftWindRibbons(camX, camY, camZ, timeSec, count = 42, speed = 2.6f, halfLen = 7.5f, halfThick = 0.95f)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.84f; g = 0.88f; b = 0.93f; a = 0.16f
            }
            TrackWeather.SEA_SPRAY -> {
                vertexCount = fillSoftWindRibbons(camX, camY, camZ, timeSec, count = 40, speed = 3.8f, halfLen = 8.0f, halfThick = 0.82f)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.84f; g = 0.94f; b = 0.99f; a = 0.13f
            }
            TrackWeather.HARBOR_HAZE -> {
                vertexCount = fillSoftWindRibbons(camX, camY, camZ, timeSec, count = 38, speed = 2.1f, halfLen = 7.8f, halfThick = 0.90f)
                drawMode = GLES30.GL_TRIANGLES
                r = 0.90f; g = 0.84f; b = 0.74f; a = 0.13f
            }
            TrackWeather.CLEAR -> return
        }

        if (vertexCount <= 0) return

        floatBuffer.clear()
        floatBuffer.put(vertexData, 0, vertexCount * FLOATS_PER_VERTEX)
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
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, vertexCount * FLOATS_PER_VERTEX * 4, floatBuffer)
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

    private fun putVert(idx: Int, x: Float, y: Float, z: Float, alpha: Float): Int {
        var o = idx
        vertexData[o++] = x
        vertexData[o++] = y
        vertexData[o++] = z
        vertexData[o++] = alpha
        return o
    }

    private fun fillRainLines(
        camX: Float,
        camY: Float,
        camZ: Float,
        timeSec: Float,
        count: Int,
        fallSpeed: Float,
        windX: Float,
        lineLen: Float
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
            val z = wrap(camZ, sz + timeSec * 1.6f, spanXZ)
            // Bright raindrop head fading softly to 0 alpha at trailing tail
            idx = putVert(idx, x, y, z, 1.0f)
            idx = putVert(idx, x - windX * 0.055f, y + lineLen, z - 0.08f, 0.0f)
        }
        return safeCount * 2
    }

    private fun fillSoftSnowDiamonds(camX: Float, camY: Float, camZ: Float, timeSec: Float): Int {
        val count = 125
        val spanXZ = 44f
        val spanY = 20f
        var idx = 0
        for (i in 0 until count) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val drift = sin(timeSec * 1.4f + i * 0.7f) * 1.6f
            val x = wrap(camX, sx + drift + timeSec * 1.2f, spanXZ)
            val y = wrap(camY + 3f, sy - timeSec * (2.6f + (i % 4) * 0.45f), spanY)
            val z = wrap(camZ, sz + cos(timeSec * 1.1f + i * 0.5f) * 1.2f, spanXZ)
            val r = 0.11f + (i % 3) * 0.035f
            idx = emitSoftFan(idx, x, y, z, r, r, 0f)
        }
        return count * 12
    }

    private fun fillDustStreaks(
        camX: Float,
        camY: Float,
        camZ: Float,
        timeSec: Float,
        count: Int,
        speedScale: Float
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
            val len = (2.1f + (i % 4) * 0.55f) * speedScale.coerceAtLeast(0.8f)
            // Soft wind-streaked grit fading out completely at tail
            idx = putVert(idx, x, y, z, 0.9f)
            idx = putVert(idx, x - len, y + 0.06f, z - len * 0.36f, 0.0f)
        }
        return safeCount * 2
    }

    /**
     * Replaces hard-edged flat mist boxes with elongated soft wind-streaked diamond fans
     * whose core fades smoothly to zero alpha along every edge and tip.
     */
    private fun fillSoftWindRibbons(
        camX: Float,
        camY: Float,
        camZ: Float,
        timeSec: Float,
        count: Int,
        speed: Float,
        halfLen: Float,
        halfThick: Float
    ): Int {
        val safeCount = count.coerceIn(1, MAX_PARTICLES)
        val spanXZ = 86f
        val spanY = 11f
        var idx = 0
        for (i in 0 until safeCount) {
            val sx = seeds[i * 3] * spanXZ
            val sy = seeds[i * 3 + 1] * spanY
            val sz = seeds[i * 3 + 2] * spanXZ
            val x = wrap(camX, sx + timeSec * (speed + (i % 4) * 0.55f), spanXZ)
            val y = wrap(camY - 0.2f, sy + sin(timeSec * 0.4f + i) * 0.35f, spanY)
            val z = wrap(camZ, sz + timeSec * 0.6f + cos(timeSec * 0.35f + i) * 1.8f, spanXZ)
            val len = halfLen * (0.75f + (i % 5) * 0.16f)
            val thick = halfThick * (0.65f + (i % 3) * 0.22f)
            val tiltZ = (seeds[i * 3 + 2] - 0.5f) * len * 0.45f
            idx = emitSoftFan(idx, x, y, z, len, thick, tiltZ)
        }
        return safeCount * 12
    }

    private fun emitSoftFan(idx: Int, cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float): Int {
        var o = idx
        // 4 triangles sharing opaque-weight center (alpha=1) with 4 zero-alpha outer tips
        val lx = cx - hx; val ly = cy - hy * 0.12f; val lz = cz - hz
        val rx = cx + hx; val ry = cy + hy * 0.12f; val rz = cz + hz
        val tx = cx; val ty = cy + hy; val tz = cz
        val bx = cx; val by = cy - hy; val bz = cz

        o = putVert(o, cx, cy, cz, 1f); o = putVert(o, rx, ry, rz, 0f); o = putVert(o, tx, ty, tz, 0f)
        o = putVert(o, cx, cy, cz, 1f); o = putVert(o, tx, ty, tz, 0f); o = putVert(o, lx, ly, lz, 0f)
        o = putVert(o, cx, cy, cz, 1f); o = putVert(o, lx, ly, lz, 0f); o = putVert(o, bx, by, bz, 0f)
        o = putVert(o, cx, cy, cz, 1f); o = putVert(o, bx, by, bz, 0f); o = putVert(o, rx, ry, rz, 0f)
        return o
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
        private const val FLOATS_PER_VERTEX = 4
    }
}
