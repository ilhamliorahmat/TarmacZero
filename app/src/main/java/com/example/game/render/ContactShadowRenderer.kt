package com.example.game.render

import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight alpha-blended soft oval contact shadow rendered directly beneath each car
 * using GL_POLYGON_OFFSET_FILL so tires read as firmly planted on every road and slope.
 */
class ContactShadowRenderer {
    private var programId: Int = 0
    private var uMvpMatrix: Int = -1
    private var uAlpha: Int = -1
    private var vaoId: Int = 0
    private var vboId: Int = 0
    private var vertexCount: Int = 0
    private val mvp = FloatArray(16)
    private val model = FloatArray(16)

    fun initGl() {
        release()
        val vertSrc = """
            #version 300 es
            layout(location = 0) in vec4 aPosAlpha;
            uniform mat4 uMvpMatrix;
            out float vAlpha;
            void main() {
                gl_Position = uMvpMatrix * vec4(aPosAlpha.xyz, 1.0);
                vAlpha = aPosAlpha.w;
            }
        """.trimIndent()
        val fragSrc = """
            #version 300 es
            precision mediump float;
            uniform float uAlpha;
            in float vAlpha;
            out vec4 fragColor;
            void main() {
                fragColor = vec4(0.02, 0.03, 0.05, uAlpha * vAlpha);
            }
        """.trimIndent()

        val vs = compile(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (vs == 0 || fs == 0) return
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (ok[0] == 0) {
            GLES30.glDeleteProgram(prog)
            return
        }
        programId = prog
        uMvpMatrix = GLES30.glGetUniformLocation(prog, "uMvpMatrix")
        uAlpha = GLES30.glGetUniformLocation(prog, "uAlpha")

        // Build unit oval fan: inner solid shadow core (0.72 alpha) tapering smoothly to 0.0 at edge
        val segs = 16
        val data = FloatArray(segs * 9 * 4) // 3 verts inner tri + 6 verts outer feather quad per segment
        var o = 0
        val innerRx = 0.72f
        val innerRz = 0.74f
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segs) * (2f * PI.toFloat())
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)

            // Center -> inner ring (CCW upward when viewed from +Y)
            o = put(data, o, 0f, 0f, 0f, 1.0f)
            o = put(data, o, c1 * innerRx, 0f, s1 * innerRz, 0.72f)
            o = put(data, o, c0 * innerRx, 0f, s0 * innerRz, 0.72f)

            // Inner ring -> outer feathered edge
            o = put(data, o, c0 * innerRx, 0f, s0 * innerRz, 0.72f)
            o = put(data, o, c1 * innerRx, 0f, s1 * innerRz, 0.72f)
            o = put(data, o, c1, 0f, s1, 0.0f)

            o = put(data, o, c0 * innerRx, 0f, s0 * innerRz, 0.72f)
            o = put(data, o, c1, 0f, s1, 0.0f)
            o = put(data, o, c0, 0f, s0, 0.0f)
        }
        vertexCount = o / 4

        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data).position(0)

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun beginPass() {
        if (programId == 0 || vaoId == 0) return
        GLES30.glUseProgram(programId)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-3.0f, -3.0f)
        GLES30.glBindVertexArray(vaoId)
    }

    fun drawShadow(
        vpMatrix: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        pitchRad: Float,
        rollRad: Float,
        halfWidth: Float,
        halfLength: Float,
        alpha: Float = 0.46f
    ) {
        if (programId == 0 || vaoId == 0) return
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y + 0.015f, z)
        Matrix.rotateM(model, 0, Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(model, 0, Math.toDegrees(pitchRad.toDouble()).toFloat(), 1f, 0f, 0f)
        Matrix.rotateM(model, 0, Math.toDegrees(rollRad.toDouble()).toFloat(), 0f, 0f, 1f)
        Matrix.scaleM(model, 0, halfWidth * 1.18f, 1f, halfLength * 1.12f)
        Matrix.multiplyMM(mvp, 0, vpMatrix, 0, model, 0)
        GLES30.glUniformMatrix4fv(uMvpMatrix, 1, false, mvp, 0)
        GLES30.glUniform1f(uAlpha, alpha.coerceIn(0f, 1f))
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
    }

    fun endPass() {
        if (programId == 0 || vaoId == 0) return
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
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

    private fun put(arr: FloatArray, off: Int, x: Float, y: Float, z: Float, a: Float): Int {
        arr[off] = x
        arr[off + 1] = y
        arr[off + 2] = z
        arr[off + 3] = a
        return off + 4
    }

    private fun compile(type: Int, src: String): Int {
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
}
