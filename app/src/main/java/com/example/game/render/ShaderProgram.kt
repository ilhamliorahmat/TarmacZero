package com.example.game.render

import android.opengl.GLES30
import android.util.Log

class ShaderProgram {

    val programId: Int
    val uMvpMatrix: Int
    val uModelMatrix: Int
    val uLightDir: Int
    val uCameraPos: Int
    val uFogColor: Int
    val uFogStart: Int
    val uFogEnd: Int
    val uFogEnabled: Int
    val uGlowEnabled: Int
    val uShaderTier: Int
    val uTintColor: Int
    val uUseTint: Int
    val uBrakeGlow: Int

    init {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES30.glCreateProgram()
        GLES30.glAttachShader(programId, vs)
        GLES30.glAttachShader(programId, fs)
        GLES30.glLinkProgram(programId)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(programId, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val msg = GLES30.glGetProgramInfoLog(programId)
            Log.e(TAG, "Program link failed: $msg")
            GLES30.glDeleteProgram(programId)
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        uMvpMatrix = GLES30.glGetUniformLocation(programId, "uMvpMatrix")
        uModelMatrix = GLES30.glGetUniformLocation(programId, "uModelMatrix")
        uLightDir = GLES30.glGetUniformLocation(programId, "uLightDir")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uFogStart = GLES30.glGetUniformLocation(programId, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(programId, "uFogEnd")
        uFogEnabled = GLES30.glGetUniformLocation(programId, "uFogEnabled")
        uGlowEnabled = GLES30.glGetUniformLocation(programId, "uGlowEnabled")
        uShaderTier = GLES30.glGetUniformLocation(programId, "uShaderTier")
        uTintColor = GLES30.glGetUniformLocation(programId, "uTintColor")
        uUseTint = GLES30.glGetUniformLocation(programId, "uUseTint")
        uBrakeGlow = GLES30.glGetUniformLocation(programId, "uBrakeGlow")
    }

    fun use() {
        GLES30.glUseProgram(programId)
    }

    fun release() {
        GLES30.glDeleteProgram(programId)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES30.glGetShaderInfoLog(shader)}")
        }
        return shader
    }

    companion object {
        private const val TAG = "ShaderProgram"

        private const val VERTEX_SHADER = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec4 aColor;

            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;

            out vec3 vWorldPos;
            out vec3 vWorldNormal;
            out vec4 vColor;
            out float vViewDist;

            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vec4 clipPos = uMvpMatrix * vec4(aPosition, 1.0);
                gl_Position = clipPos;
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize(mat3(uModelMatrix) * aNormal);
                vColor = aColor;
                vViewDist = length(clipPos.xyz);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vWorldNormal;
            in vec4 vColor;
            in float vViewDist;

            uniform vec3 uLightDir;
            uniform vec3 uCameraPos;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;
            uniform float uFogEnabled;
            uniform float uGlowEnabled;
            uniform float uShaderTier; // 0 = Low, 1 = Balanced, 2 = High
            uniform vec4 uTintColor;
            uniform float uUseTint;
            uniform float uBrakeGlow;

            out vec4 fragColor;

            void main() {
                vec3 baseColor = mix(vColor.rgb, uTintColor.rgb, uUseTint);
                vec3 n = normalize(vWorldNormal);
                vec3 l = normalize(uLightDir);
                float ndl = max(dot(n, l), 0.0);

                vec3 lit;
                if (uShaderTier < 0.5) {
                    // Low: fast single-light ambient + diffuse
                    lit = baseColor * (0.48 + ndl * 0.58);
                } else {
                    // Balanced & High: hemisphere sky/ground ambient + warm directional key
                    float hemi = 0.5 + 0.5 * n.y;
                    vec3 ambient = mix(vec3(0.24, 0.27, 0.31), vec3(0.56, 0.62, 0.72), hemi);
                    vec3 diffuse = vec3(0.98, 0.94, 0.86) * ndl * 0.68;
                    lit = baseColor * (ambient * 0.78 + diffuse);

                    if (uShaderTier > 1.5) {
                        // High: Blinn-Phong specular highlight + subtle grazing rim light
                        vec3 v = normalize(uCameraPos - vWorldPos);
                        vec3 h = normalize(l + v);
                        float specPower = mix(22.0, 48.0, uUseTint);
                        float specStrength = mix(0.10, 0.36, uUseTint);
                        float spec = pow(max(dot(n, h), 0.0), specPower) * specStrength;
                        float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * mix(0.04, 0.22, uUseTint);
                        lit += vec3(1.0, 0.96, 0.90) * spec + uFogColor * rim;
                    }
                }

                // Toggleable brake/emissive glow
                lit += vec3(0.95, 0.14, 0.08) * (uBrakeGlow * uGlowEnabled);

                float fogFactor = clamp((vViewDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 1.0) * uFogEnabled;
                vec3 finalRgb = mix(lit, uFogColor, fogFactor);
                fragColor = vec4(finalRgb, 1.0);
            }
        """
    }
}
