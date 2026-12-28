package com.example.game.render

import android.opengl.GLES30
import android.util.Log

class ShaderProgram {

    val programId: Int
    val isValid: Boolean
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
    val uBaseTex: Int
    val uUseTexture: Int
    val uUvScale: Int
    val uRoughness: Int
    val uMetallic: Int

    init {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val createdProgram = GLES30.glCreateProgram()
        GLES30.glAttachShader(createdProgram, vs)
        GLES30.glAttachShader(createdProgram, fs)
        GLES30.glLinkProgram(createdProgram)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(createdProgram, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val msg = GLES30.glGetProgramInfoLog(createdProgram)
            Log.e(TAG, "Program link failed: $msg")
            GLES30.glDeleteProgram(createdProgram)
            programId = 0
            isValid = false
        } else {
            programId = createdProgram
            isValid = true
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        uMvpMatrix = if (isValid) GLES30.glGetUniformLocation(programId, "uMvpMatrix") else -1
        uModelMatrix = if (isValid) GLES30.glGetUniformLocation(programId, "uModelMatrix") else -1
        uLightDir = if (isValid) GLES30.glGetUniformLocation(programId, "uLightDir") else -1
        uCameraPos = if (isValid) GLES30.glGetUniformLocation(programId, "uCameraPos") else -1
        uFogColor = if (isValid) GLES30.glGetUniformLocation(programId, "uFogColor") else -1
        uFogStart = if (isValid) GLES30.glGetUniformLocation(programId, "uFogStart") else -1
        uFogEnd = if (isValid) GLES30.glGetUniformLocation(programId, "uFogEnd") else -1
        uFogEnabled = if (isValid) GLES30.glGetUniformLocation(programId, "uFogEnabled") else -1
        uGlowEnabled = if (isValid) GLES30.glGetUniformLocation(programId, "uGlowEnabled") else -1
        uShaderTier = if (isValid) GLES30.glGetUniformLocation(programId, "uShaderTier") else -1
        uTintColor = if (isValid) GLES30.glGetUniformLocation(programId, "uTintColor") else -1
        uUseTint = if (isValid) GLES30.glGetUniformLocation(programId, "uUseTint") else -1
        uBrakeGlow = if (isValid) GLES30.glGetUniformLocation(programId, "uBrakeGlow") else -1
        uBaseTex = if (isValid) GLES30.glGetUniformLocation(programId, "uBaseTex") else -1
        uUseTexture = if (isValid) GLES30.glGetUniformLocation(programId, "uUseTexture") else -1
        uUvScale = if (isValid) GLES30.glGetUniformLocation(programId, "uUvScale") else -1
        uRoughness = if (isValid) GLES30.glGetUniformLocation(programId, "uRoughness") else -1
        uMetallic = if (isValid) GLES30.glGetUniformLocation(programId, "uMetallic") else -1
    }

    fun use() {
        if (!isValid) return
        GLES30.glUseProgram(programId)
        if (uBaseTex >= 0) GLES30.glUniform1i(uBaseTex, 0)
        if (uUseTexture >= 0) GLES30.glUniform1f(uUseTexture, 0f)
        if (uUvScale >= 0) GLES30.glUniform2f(uUvScale, 1f, 1f)
        if (uRoughness >= 0) GLES30.glUniform1f(uRoughness, 0.55f)
        if (uMetallic >= 0) GLES30.glUniform1f(uMetallic, 0.08f)
    }

    fun release() {
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
        }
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
            layout(location = 3) in vec2 aUv;

            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;

            out vec3 vWorldPos;
            out vec3 vWorldNormal;
            out vec4 vColor;
            out vec2 vUv;
            out float vViewDist;

            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vec4 clipPos = uMvpMatrix * vec4(aPosition, 1.0);
                gl_Position = clipPos;
                vWorldPos = worldPos.xyz;
                vec3 nRaw = mat3(uModelMatrix) * aNormal;
                float nLen = length(nRaw);
                vWorldNormal = nLen > 0.0001 ? (nRaw / nLen) : vec3(0.0, 1.0, 0.0);
                vColor = aColor;
                vUv = aUv;
                vViewDist = length(clipPos.xyz);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            in vec3 vWorldPos;
            in vec3 vWorldNormal;
            in vec4 vColor;
            in vec2 vUv;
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
            uniform sampler2D uBaseTex;
            uniform float uUseTexture;
            uniform vec2 uUvScale;
            uniform float uRoughness;
            uniform float uMetallic;

            out vec4 fragColor;

            vec3 safeNormalize(vec3 v, vec3 fallback) {
                float l = length(v);
                return l > 0.0001 ? (v / l) : fallback;
            }

            void main() {
                vec3 baseColor = mix(vColor.rgb, uTintColor.rgb, uUseTint);
                if (uUseTexture > 0.5) {
                    vec3 texSample = texture(uBaseTex, vUv * uUvScale).rgb;
                    baseColor = mix(baseColor, texSample * baseColor, step(0.5, uUseTexture));
                }

                vec3 n = safeNormalize(vWorldNormal, vec3(0.0, 1.0, 0.0));
                vec3 l = safeNormalize(uLightDir, vec3(0.4, 0.8, -0.3));
                float ndl = max(dot(n, l), 0.0);

                vec3 lit;
                if (uShaderTier < 0.5) {
                    lit = baseColor * (0.48 + ndl * 0.58);
                } else {
                    float hemi = 0.5 + 0.5 * n.y;
                    vec3 ambient = mix(vec3(0.24, 0.27, 0.31), vec3(0.56, 0.62, 0.72), hemi);
                    vec3 diffuse = vec3(0.98, 0.94, 0.86) * ndl * (0.68 - clamp(uMetallic, 0.0, 1.0) * 0.18);
                    lit = baseColor * (ambient * 0.78 + diffuse);

                    if (uShaderTier > 1.5) {
                        vec3 v = safeNormalize(uCameraPos - vWorldPos, vec3(0.0, 0.0, 1.0));
                        vec3 h = safeNormalize(l + v, n);
                        float rough = clamp(uRoughness, 0.08, 1.0);
                        float specPower = mix(64.0, 10.0, rough);
                        float specStrength = mix(0.10, 0.42, max(uUseTint, uMetallic * 0.85)) * (1.15 - rough * 0.65);
                        float spec = pow(max(dot(n, h), 0.0001), specPower) * specStrength;
                        float rim = pow(max(1.0 - max(dot(n, v), 0.0), 0.0001), 3.0) * mix(0.04, 0.22, uUseTint);
                        vec3 specTint = mix(vec3(1.0, 0.96, 0.90), baseColor, clamp(uMetallic, 0.0, 1.0) * 0.65);
                        lit += specTint * spec + uFogColor * rim;
                    }
                }

                lit += vec3(0.95, 0.14, 0.08) * (uBrakeGlow * uGlowEnabled);

                float fogFactor = clamp((vViewDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 1.0) * uFogEnabled;
                vec3 finalRgb = mix(lit, uFogColor, fogFactor);
                fragColor = vec4(finalRgb, 1.0);
            }
        """
    }
}
