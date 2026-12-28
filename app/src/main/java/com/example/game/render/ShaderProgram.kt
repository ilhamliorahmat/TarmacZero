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
    val uAmbientSky: Int
    val uAmbientGround: Int
    val uSunColor: Int
    val uExposure: Int
    val uIsNight: Int
    val uEmissiveBoost: Int
    val uLampPos: Int
    val uLampCount: Int
    val uLampColor: Int
    val uHeadlightPos: Int
    val uHeadlightDir: Int
    val uHeadlightActive: Int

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
        uAmbientSky = if (isValid) GLES30.glGetUniformLocation(programId, "uAmbientSky") else -1
        uAmbientGround = if (isValid) GLES30.glGetUniformLocation(programId, "uAmbientGround") else -1
        uSunColor = if (isValid) GLES30.glGetUniformLocation(programId, "uSunColor") else -1
        uExposure = if (isValid) GLES30.glGetUniformLocation(programId, "uExposure") else -1
        uIsNight = if (isValid) GLES30.glGetUniformLocation(programId, "uIsNight") else -1
        uEmissiveBoost = if (isValid) GLES30.glGetUniformLocation(programId, "uEmissiveBoost") else -1
        uLampPos = if (isValid) GLES30.glGetUniformLocation(programId, "uLampPos[0]") else -1
        uLampCount = if (isValid) GLES30.glGetUniformLocation(programId, "uLampCount") else -1
        uLampColor = if (isValid) GLES30.glGetUniformLocation(programId, "uLampColor") else -1
        uHeadlightPos = if (isValid) GLES30.glGetUniformLocation(programId, "uHeadlightPos") else -1
        uHeadlightDir = if (isValid) GLES30.glGetUniformLocation(programId, "uHeadlightDir") else -1
        uHeadlightActive = if (isValid) GLES30.glGetUniformLocation(programId, "uHeadlightActive") else -1
    }

    fun use() {
        if (!isValid) return
        GLES30.glUseProgram(programId)
        if (uBaseTex >= 0) GLES30.glUniform1i(uBaseTex, 0)
        if (uUseTexture >= 0) GLES30.glUniform1f(uUseTexture, 0f)
        if (uUvScale >= 0) GLES30.glUniform2f(uUvScale, 1f, 1f)
        if (uRoughness >= 0) GLES30.glUniform1f(uRoughness, 0.55f)
        if (uMetallic >= 0) GLES30.glUniform1f(uMetallic, 0.08f)
        if (uEmissiveBoost >= 0) GLES30.glUniform1f(uEmissiveBoost, 0f)
        if (uAmbientSky >= 0) GLES30.glUniform3f(uAmbientSky, 0.72f, 0.78f, 0.88f)
        if (uAmbientGround >= 0) GLES30.glUniform3f(uAmbientGround, 0.44f, 0.46f, 0.48f)
        if (uSunColor >= 0) GLES30.glUniform3f(uSunColor, 1.0f, 0.96f, 0.88f)
        if (uExposure >= 0) GLES30.glUniform1f(uExposure, 1.12f)
        if (uIsNight >= 0) GLES30.glUniform1f(uIsNight, 0f)
        if (uLampCount >= 0) GLES30.glUniform1i(uLampCount, 0)
        if (uHeadlightActive >= 0) GLES30.glUniform1f(uHeadlightActive, 0f)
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
        const val MAX_DYNAMIC_LAMPS = 8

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
            uniform vec3 uAmbientSky;
            uniform vec3 uAmbientGround;
            uniform vec3 uSunColor;
            uniform float uExposure;
            uniform float uIsNight;
            uniform float uEmissiveBoost;
            uniform vec3 uLampPos[8];
            uniform int uLampCount;
            uniform vec3 uLampColor;
            uniform vec3 uHeadlightPos;
            uniform vec3 uHeadlightDir;
            uniform float uHeadlightActive;

            out vec4 fragColor;

            vec3 safeNormalize(vec3 v, vec3 fallback) {
                float l = length(v);
                return l > 0.0001 ? (v / l) : fallback;
            }

            void main() {
                vec3 baseColor = mix(vColor.rgb, uTintColor.rgb, uUseTint);
                if (uUseTexture > 0.5) {
                    vec3 texSample = texture(uBaseTex, vUv * uUvScale).rgb;
                    baseColor *= texSample;
                }

                // Alpha channel encodes per-vertex self-emission (1.0 = normal, 0.0 = bright lamp/LED)
                float vEmissive = clamp(1.0 - vColor.a, 0.0, 1.0);
                float totalEmissive = max(vEmissive, uEmissiveBoost);

                vec3 n = safeNormalize(vWorldNormal, vec3(0.0, 1.0, 0.0));
                vec3 l = safeNormalize(uLightDir, vec3(0.4, 0.8, -0.3));
                float ndl = max(dot(n, l), 0.0);

                vec3 lit;
                if (uShaderTier < 0.5) {
                    vec3 lowAmb = mix(uAmbientGround, uAmbientSky, 0.55);
                    lit = baseColor * (lowAmb + uSunColor * ndl * 0.72) * uExposure;
                } else {
                    float hemi = 0.5 + 0.5 * n.y;
                    vec3 ambient = mix(uAmbientGround, uAmbientSky, hemi);
                    vec3 diffuse = uSunColor * ndl * (0.94 - clamp(uMetallic, 0.0, 1.0) * 0.16);
                    // Gentle fill opposite sun so shadowed hill faces & tree sides stay legible
                    float backFill = max(dot(n, vec3(-l.x, 0.45, -l.z)), 0.0) * 0.22;
                    lit = baseColor * (ambient + diffuse + uAmbientSky * backFill) * uExposure;

                    // Local dynamic streetlight pools (4 on Balanced, 8 on High)
                    if (uLampCount > 0) {
                        vec3 lampAccum = vec3(0.0);
                        int maxL = uShaderTier > 1.5 ? min(uLampCount, 8) : min(uLampCount, 4);
                        float range = uIsNight > 0.5 ? 46.0 : 28.0;
                        float invRangeSq = 1.0 / (range * range);
                        float strength = uIsNight > 0.5 ? 1.85 : 0.45;
                        for (int i = 0; i < 8; i++) {
                            if (i >= maxL) break;
                            vec3 toLamp = uLampPos[i] - vWorldPos;
                            float dSq = dot(toLamp, toLamp);
                            if (dSq >= range * range) continue;
                            float att = clamp(1.0 - dSq * invRangeSq, 0.0, 1.0);
                            att *= att;
                            vec3 ld = safeNormalize(toLamp, vec3(0.0, 1.0, 0.0));
                            float lnd = max(dot(n, ld), 0.28);
                            lampAccum += uLampColor * (att * lnd * strength);
                        }
                        lit += baseColor * lampAccum;
                    }

                    if (uShaderTier > 1.5) {
                        vec3 v = safeNormalize(uCameraPos - vWorldPos, vec3(0.0, 0.0, 1.0));
                        vec3 h = safeNormalize(l + v, n);
                        float rough = clamp(uRoughness, 0.08, 1.0);
                        float specPower = mix(64.0, 12.0, rough);
                        float specStrength = mix(0.12, 0.46, max(uUseTint, uMetallic * 0.85)) * (1.15 - rough * 0.65);
                        float spec = pow(max(dot(n, h), 0.0001), specPower) * specStrength;
                        float rim = pow(max(1.0 - max(dot(n, v), 0.0), 0.0001), 3.0) * mix(0.05, 0.24, uUseTint);
                        vec3 specTint = mix(uSunColor, baseColor, clamp(uMetallic, 0.0, 1.0) * 0.65);
                        lit += specTint * spec + uFogColor * rim * 0.85;
                    }
                }

                // Forward player headlight cone illuminating road & props ahead at night
                if (uHeadlightActive > 0.5) {
                    vec3 toFrag = vWorldPos - uHeadlightPos;
                    float dist = length(toFrag);
                    if (dist < 62.0 && dist > 0.6) {
                        vec3 fDir = toFrag / dist;
                        float cone = dot(fDir, safeNormalize(uHeadlightDir, vec3(0.0, 0.0, 1.0)));
                        float spot = smoothstep(0.66, 0.94, cone);
                        float falloff = clamp(1.0 - dist / 62.0, 0.0, 1.0);
                        falloff *= falloff;
                        lit += baseColor * vec3(1.00, 0.94, 0.80) * (spot * falloff * 1.65);
                    }
                }

                // Self-illuminated lamps, beacons, gantry strips & skyscraper windows bypass darkness
                if (totalEmissive > 0.001) {
                    float boost = 1.05 + uGlowEnabled * 0.42;
                    lit = mix(lit, baseColor * boost, totalEmissive);
                }

                lit += vec3(0.95, 0.14, 0.08) * (uBrakeGlow * (0.65 + uGlowEnabled * 0.55));

                // Soft highlight compression keeps bright daylight crisp instead of clipping white
                lit = lit / (vec3(1.0) + max(vec3(0.0), lit - vec3(0.85)) * 0.35);

                float fogFactor = clamp((vViewDist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 1.0) * uFogEnabled;
                vec3 finalRgb = mix(lit, uFogColor, fogFactor);
                fragColor = vec4(finalRgb, 1.0);
            }
        """
    }
}
