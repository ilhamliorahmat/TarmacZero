package com.example.game.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfSocketKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Primary Matrix Engine OpenGL ES 3.0 renderer.
 * Draws baked .mrf world maps, heightfield-grounded vehicles, and props directly from
 * one shared coordinate frame (eliminating floating decks, sliced cliff seams, and hovering cars).
 */
class MatrixEngineRenderer {
    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uLightDir = 0
    private var uTint = 0

    private var worldRevUploaded = -1
    private var vehicleRevUploaded = -1
    private var worldGpu: List<GpuBufferMesh> = emptyList()
    private var vehicleGpu: List<GpuBufferMesh> = emptyList()
    private var activeWorldAsset: MrfAsset? = null

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private class GpuBufferMesh(val vbo: FloatBuffer, val ibo: IntBuffer, val indexCount: Int)

    fun init() {
        val v = compile(GLES30.GL_VERTEX_SHADER, VS)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, FS)
        program = GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, v)
            GLES30.glAttachShader(it, f)
            GLES30.glLinkProgram(it)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
        }
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
        uTint = GLES30.glGetUniformLocation(program, "uTint")
        worldRevUploaded = -1
        vehicleRevUploaded = -1
    }

    fun drawFrame(snapshot: RenderSnapshot, width: Int, height: Int) {
        if (program == 0) init()
        val worldAsset = snapshot.matrixWorld ?: return
        val vehicleAsset = snapshot.matrixVehicle ?: return

        if (snapshot.matrixRevision != worldRevUploaded || activeWorldAsset !== worldAsset) {
            worldGpu = upload(worldAsset)
            activeWorldAsset = worldAsset
            worldRevUploaded = snapshot.matrixRevision
        }
        if (snapshot.matrixRevision != vehicleRevUploaded) {
            vehicleGpu = upload(vehicleAsset)
            vehicleRevUploaded = snapshot.matrixRevision
        }

        val sky = snapshot.biome.sky
        GLES30.glViewport(0, 0, max(1, width), max(1, height))
        GLES30.glClearColor(sky.r, sky.g, sky.b, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        val aspect = max(1, width).toFloat() / max(1, height).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 56f, aspect, 0.25f, 800f)

        val hf = worldAsset.heightfield
        val spawn = worldAsset.sockets.firstOrNull { it.kind == MrfSocketKind.SPAWN }
        val baseSpawnX = spawn?.position?.x ?: 0f
        val baseSpawnZ = spawn?.position?.z ?: 0f

        val focusCar = snapshot.cars.firstOrNull { it.id == snapshot.focusCarId } ?: snapshot.cars.firstOrNull()
        val (camX, camY, camZ, lookX, lookY, lookZ) = when (snapshot.mode) {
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

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uLightDir, 0.42f, 0.85f, 0.30f)

        // Draw unified watertight .mrf world
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(uTint, 1f, 1f, 1f)
        drawMeshes(worldGpu)

        // Draw .mrf vehicles grounded directly onto the baked heightfield
        if (snapshot.mode == RenderMode.RACE_CHASE && snapshot.cars.isNotEmpty()) {
            for (car in snapshot.cars) {
                val gy = hf?.heightAt(car.x, car.z) ?: car.y
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, car.x, gy, car.z)
                Matrix.rotateM(modelMatrix, 0, Math.toDegrees(car.headingYaw.toDouble()).toFloat(), 0f, 1f, 0f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
                val r = ((car.bodyColorArgb ushr 16) and 0xFF) / 255f
                val g = ((car.bodyColorArgb ushr 8) and 0xFF) / 255f
                val b = (car.bodyColorArgb and 0xFF) / 255f
                GLES30.glUniform3f(uTint, 0.55f + r * 0.45f, 0.55f + g * 0.45f, 0.55f + b * 0.45f)
                drawMeshes(vehicleGpu)
            }
        } else {
            val gy = hf?.heightAt(baseSpawnX, baseSpawnZ) ?: 0f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, baseSpawnX, gy, baseSpawnZ)
            Matrix.rotateM(modelMatrix, 0, spawn?.yawDeg ?: 0f, 0f, 1f, 0f)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(uTint, 1f, 1f, 1f)
            drawMeshes(vehicleGpu)
        }
    }

    private data class CameraPose(
        val x: Float, val y: Float, val z: Float,
        val lx: Float, val ly: Float, val lz: Float
    )

    private fun upload(asset: MrfAsset): List<GpuBufferMesh> = asset.meshes.mapNotNull { mesh ->
        if (mesh.vertexCount == 0 || mesh.indices.isEmpty()) return@mapNotNull null
        val buf = FloatArray(mesh.vertexCount * 9)
        for (i in 0 until mesh.vertexCount) {
            val o = i * 9
            buf[o] = mesh.positions[i * 3]
            buf[o + 1] = mesh.positions[i * 3 + 1]
            buf[o + 2] = mesh.positions[i * 3 + 2]
            buf[o + 3] = mesh.normals[i * 3]
            buf[o + 4] = mesh.normals[i * 3 + 1]
            buf[o + 5] = mesh.normals[i * 3 + 2]
            buf[o + 6] = mesh.colors[i * 3]
            buf[o + 7] = mesh.colors[i * 3 + 1]
            buf[o + 8] = mesh.colors[i * 3 + 2]
        }
        val vb = ByteBuffer.allocateDirect(buf.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(buf).position(0)
        }
        val ib = ByteBuffer.allocateDirect(mesh.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(mesh.indices).position(0)
        }
        GpuBufferMesh(vb, ib, mesh.indices.size)
    }

    private fun drawMeshes(list: List<GpuBufferMesh>) {
        for (gm in list) {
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
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisableVertexAttribArray(2)
        }
    }

    private fun compile(type: Int, src: String): Int =
        GLES30.glCreateShader(type).also {
            GLES30.glShaderSource(it, src)
            GLES30.glCompileShader(it)
        }

    companion object {
        private const val VS = """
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

        private const val FS = """
            #version 300 es
            precision mediump float;
            in vec3 vNormal;
            in vec3 vColor;
            uniform vec3 uLightDir;
            uniform vec3 uTint;
            out vec4 fragColor;
            void main() {
                vec3 n = normalize(vNormal);
                float ndl = max(dot(n, normalize(uLightDir)), 0.0);
                float hemi = 0.56 + 0.44 * clamp(n.y, -1.0, 1.0);
                vec3 col = vColor * uTint * (0.36 * hemi + 0.68 * ndl);
                fragColor = vec4(col, 1.0);
            }
        """
    }
}
