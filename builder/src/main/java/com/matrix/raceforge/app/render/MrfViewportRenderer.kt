package com.matrix.raceforge.app.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfSocketKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class ViewportState(
    val asset: MrfAsset? = null,
    val revision: Int = 0,
    val wireframe: Boolean = false,
    val showGrid: Boolean = true,
    val showSockets: Boolean = true
)

/**
 * Interactive OpenGL ES 3.0 viewport for Matrix Raceforge.
 * Renders .mrf meshes, ground grid, wireframe overlay, and socket anchors in one coordinate frame.
 */
class MrfViewportRenderer(
    private val stateRef: AtomicReference<ViewportState>
) : GLSurfaceView.Renderer {

    @Volatile var yawDeg: Float = 38f
    @Volatile var pitchDeg: Float = 26f
    @Volatile var zoomScale: Float = 1.0f

    private var program = 0
    private var lineProgram = 0
    private var uMvp = 0
    private var uModel = 0
    private var uLightDir = 0
    private var uAlpha = 0
    private var uLineMvp = 0
    private var uLineColor = 0

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var lastUploadedRev = -1
    private val gpuMeshes = mutableListOf<GpuMesh>()
    private var gridBuf: FloatBuffer? = null
    private var gridVertCount = 0
    private var socketBuf: FloatBuffer? = null
    private var socketVertCount = 0
    private var camTargetY = 0.8f
    private var baseDistance = 8f
    private var viewportAspect = 1.6f

    private class GpuMesh(
        val vbo: FloatBuffer,
        val ibo: IntBuffer,
        val indexCount: Int
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.055f, 0.075f, 0.094f, 1.0f) // TarmacDeep #0E1318
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        program = linkProgram(MESH_VS, MESH_FS)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")

        lineProgram = linkProgram(LINE_VS, LINE_FS)
        uLineMvp = GLES30.glGetUniformLocation(lineProgram, "uMvp")
        uLineColor = GLES30.glGetUniformLocation(lineProgram, "uColor")

        buildGrid(halfSize = 14f, step = 1f)
        lastUploadedRev = -1
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, max(1, width), max(1, height))
        viewportAspect = max(1, width).toFloat() / max(1, height).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 46f, viewportAspect, 0.1f, 1200f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val state = stateRef.get()
        if (state.revision != lastUploadedRev) {
            uploadAsset(state.asset)
            lastUploadedRev = state.revision
        }

        val dist = (baseDistance * zoomScale).coerceIn(1.8f, 480f)
        val yawRad = Math.toRadians(yawDeg.toDouble())
        val pitchRad = Math.toRadians(pitchDeg.coerceIn(6f, 82f).toDouble())
        val camX = (cos(pitchRad) * sin(yawRad) * dist).toFloat()
        val camY = camTargetY + (sin(pitchRad) * dist).toFloat()
        val camZ = (cos(pitchRad) * cos(yawRad) * dist).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, 0f, camTargetY, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        if (state.showGrid && gridBuf != null) {
            drawLines(gridBuf!!, gridVertCount, 0.18f, 0.23f, 0.28f, 0.85f)
        }

        if (gpuMeshes.isNotEmpty()) {
            GLES30.glUseProgram(program)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(uLightDir, 0.45f, 0.82f, 0.35f)
            GLES30.glUniform1f(uAlpha, 1.0f)

            for (gm in gpuMeshes) {
                gm.vbo.position(0)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 36, gm.vbo)
                gm.vbo.position(3)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 36, gm.vbo)
                gm.vbo.position(6)
                GLES30.glEnableVertexAttribArray(2)
                GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 36, gm.vbo)
                gm.ibo.position(0)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, gm.indexCount, GLES30.GL_UNSIGNED_INT, gm.ibo)
                if (state.wireframe) {
                    GLES30.glDrawElements(GLES30.GL_LINE_STRIP, gm.indexCount, GLES30.GL_UNSIGNED_INT, gm.ibo)
                }
                GLES30.glDisableVertexAttribArray(0)
                GLES30.glDisableVertexAttribArray(1)
                GLES30.glDisableVertexAttribArray(2)
            }
        }

        if (state.showSockets && socketBuf != null && socketVertCount > 0) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            drawLines(socketBuf!!, socketVertCount, 1.0f, 0.42f, 0.10f, 1.0f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
    }

    private fun uploadAsset(asset: MrfAsset?) {
        gpuMeshes.clear()
        socketBuf = null
        socketVertCount = 0
        if (asset == null || asset.meshes.isEmpty()) {
            camTargetY = 0.8f
            baseDistance = 8f
            buildGrid(10f, 1f)
            return
        }

        for (mesh in asset.meshes) {
            val vCount = mesh.vertexCount
            if (vCount == 0 || mesh.indices.isEmpty()) continue
            val interleaved = FloatArray(vCount * 9)
            for (i in 0 until vCount) {
                val o = i * 9
                interleaved[o] = mesh.positions[i * 3]
                interleaved[o + 1] = mesh.positions[i * 3 + 1]
                interleaved[o + 2] = mesh.positions[i * 3 + 2]
                interleaved[o + 3] = mesh.normals[i * 3]
                interleaved[o + 4] = mesh.normals[i * 3 + 1]
                interleaved[o + 5] = mesh.normals[i * 3 + 2]
                interleaved[o + 6] = mesh.colors[i * 3]
                interleaved[o + 7] = mesh.colors[i * 3 + 1]
                interleaved[o + 8] = mesh.colors[i * 3 + 2]
            }
            val vb = ByteBuffer.allocateDirect(interleaved.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            vb.put(interleaved).position(0)
            val ib = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
            ib.put(mesh.indices).position(0)
            gpuMeshes.add(GpuMesh(vb, ib, mesh.indices.size))
        }

        val b = asset.combinedBounds
        val extent = max(b.sizeX, max(b.sizeY, b.sizeZ)).coerceAtLeast(1.5f)
        camTargetY = b.centerY.coerceAtLeast(0.3f)
        baseDistance = if (asset.kind == MrfAssetKind.WORLD_MAP) extent * 0.95f else extent * 1.9f
        val gridHalf = if (asset.kind == MrfAssetKind.WORLD_MAP) extent * 0.6f else max(6f, extent * 1.6f)
        val gridStep = if (asset.kind == MrfAssetKind.WORLD_MAP) 20f else 1f
        buildGrid(gridHalf, gridStep)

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
            socketBuf = ByteBuffer.allocateDirect(lines.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(lines).position(0)
            }
            socketVertCount = lines.size / 3
        }
    }

    private fun buildGrid(halfSize: Float, step: Float) {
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
        gridBuf = ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(arr).position(0)
        }
        gridVertCount = arr.size / 3
    }

    private fun drawLines(buf: FloatBuffer, count: Int, r: Float, g: Float, b: Float, a: Float) {
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(uLineColor, r, g, b, a)
        buf.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, buf)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, count)
        GLES30.glDisableVertexAttribArray(0)
    }

    private fun linkProgram(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        return GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, v)
            GLES30.glAttachShader(it, f)
            GLES30.glLinkProgram(it)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
        }
    }

    private fun compile(type: Int, src: String): Int =
        GLES30.glCreateShader(type).also {
            GLES30.glShaderSource(it, src)
            GLES30.glCompileShader(it)
        }

    companion object {
        private const val MESH_VS = """
            #version 300 es
            layout(location=0) in vec3 aPos;
            layout(location=1) in vec3 aNormal;
            layout(location=2) in vec3 aColor;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vNormal;
            out vec3 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNormal = mat3(uModel) * aNormal;
                vColor = aColor;
            }
        """

        private const val MESH_FS = """
            #version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vColor;
            uniform vec3 uLightDir;
            uniform float uAlpha;
            out vec4 fragColor;
            void main() {
                vec3 n = normalize(vNormal);
                float ndl = abs(dot(n, normalize(uLightDir)));
                float hemi = 0.55 + 0.45 * clamp(n.y, -1.0, 1.0);
                vec3 col = vColor * (0.34 * hemi + 0.72 * ndl);
                fragColor = vec4(col, uAlpha);
            }
        """

        private const val LINE_VS = """
            #version 300 es
            layout(location=0) in vec3 aPos;
            uniform mat4 uMvp;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val LINE_FS = """
            #version 300 es
            precision mediump float;
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() {
                fragColor = uColor;
            }
        """
    }
}
