package com.matrix.raceforge.core.gpu

import android.opengl.GLES30

/**
 * Shared GLSL ES 3.00 shader library powering both Matrix Raceforge (:builder) and TarmacZero (:app).
 * Features Cook-Torrance GGX PBR, tangent-space normal mapping, 3x3 PCF soft shadows,
 * std140 FrameUniforms UBO, hardware instancing, ACES Filmic bloom post-processing,
 * and GPU offscreen procedural PBR texture synthesis.
 */
object GpuShaderLibrary {

    fun linkProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            throw IllegalStateException("GLSL program link failed: $log")
        }
        return prog
    }

    fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("GLSL compile failed: $log")
        }
        return shader
    }

    const val SHADOW_VS = """#version 300 es
        layout(location=0) in vec3 aPos;
        layout(location=5) in vec4 aInstPosScale;
        layout(location=6) in vec4 aInstYawTint;

        uniform mat4 uLightVP;
        uniform mat4 uModel;
        uniform int uInstanced;

        void main() {
            vec3 local = aPos;
            vec4 worldPos;
            if (uInstanced == 1) {
                float c = cos(aInstYawTint.x);
                float s = sin(aInstYawTint.x);
                vec3 p = local * aInstPosScale.w;
                vec3 rot = vec3(p.x * c + p.z * s, p.y, -p.x * s + p.z * c);
                worldPos = vec4(rot + aInstPosScale.xyz, 1.0);
            } else {
                worldPos = uModel * vec4(local, 1.0);
            }
            gl_Position = uLightVP * worldPos;
        }
    """

    const val SHADOW_FS = """#version 300 es
        precision mediump float;
        void main() {
            // Depth-only pass
        }
    """

    const val PBR_VS = """#version 300 es
        layout(location=0) in vec3 aPos;
        layout(location=1) in vec3 aNormal;
        layout(location=2) in vec2 aUv;
        layout(location=3) in vec3 aTangent;
        layout(location=4) in vec3 aColor;
        layout(location=5) in vec4 aInstPosScale;
        layout(location=6) in vec4 aInstYawTint;

        layout(std140) uniform FrameBlock {
            mat4 uVP;
            mat4 uLightVP;
            vec4 uCamPos;
            vec4 uLightDir;
            vec4 uSunColor;
            vec4 uSkyColor;
            vec4 uGroundColor;
            vec4 uShadowParams; // x: enabled(0/1), y: invRes, z: bias, w: timeSec
        };

        uniform mat4 uModel;
        uniform int uInstanced;

        out vec3 vWorldPos;
        out vec3 vNormal;
        out vec3 vTangent;
        out vec2 vUv;
        out vec3 vColor;
        out vec4 vLightSpacePos;

        void main() {
            vec4 wp;
            vec3 nrm;
            vec3 tan;
            vec3 col = aColor;
            if (uInstanced == 1) {
                float c = cos(aInstYawTint.x);
                float s = sin(aInstYawTint.x);
                vec3 p = aPos * aInstPosScale.w;
                vec3 rotP = vec3(p.x * c + p.z * s, p.y, -p.x * s + p.z * c);
                wp = vec4(rotP + aInstPosScale.xyz, 1.0);
                nrm = vec3(aNormal.x * c + aNormal.z * s, aNormal.y, -aNormal.x * s + aNormal.z * c);
                tan = vec3(aTangent.x * c + aTangent.z * s, aTangent.y, -aTangent.x * s + aTangent.z * c);
                col *= aInstYawTint.yzw;
            } else {
                wp = uModel * vec4(aPos, 1.0);
                mat3 nm = mat3(uModel);
                nrm = nm * aNormal;
                tan = nm * aTangent;
            }
            vWorldPos = wp.xyz;
            vNormal = normalize(nrm);
            vTangent = normalize(tan);
            vUv = aUv;
            vColor = col;
            vLightSpacePos = uLightVP * wp;
            gl_Position = uVP * wp;
        }
    """

    const val PBR_FS = """#version 300 es
        precision highp float;

        layout(std140) uniform FrameBlock {
            mat4 uVP;
            mat4 uLightVP;
            vec4 uCamPos;
            vec4 uLightDir;
            vec4 uSunColor;
            vec4 uSkyColor;
            vec4 uGroundColor;
            vec4 uShadowParams;
        };

        uniform sampler2D uAlbedoTex;
        uniform sampler2D uNormalTex;
        uniform sampler2D uShadowTex;
        uniform int uUseTextures;
        uniform int uShadingMode; // 0=PBR, 1=Albedo, 2=Normals, 3=RoughMetal, 4=Slope, 5=WireOverlay
        uniform float uRoughness;
        uniform float uMetallic;
        uniform float uEmissive;
        uniform vec3 uTint;
        uniform vec2 uUvScale;

        in vec3 vWorldPos;
        in vec3 vNormal;
        in vec3 vTangent;
        in vec2 vUv;
        in vec3 vColor;
        in vec4 vLightSpacePos;

        out vec4 fragColor;

        const float PI = 3.14159265359;

        float distributionGGX(vec3 N, vec3 H, float roughness) {
            float a = roughness * roughness;
            float a2 = a * a;
            float ndh = max(dot(N, H), 0.0);
            float ndh2 = ndh * ndh;
            float denom = (ndh2 * (a2 - 1.0) + 1.0);
            return a2 / max(PI * denom * denom, 0.0001);
        }

        float geometrySchlickGGX(float ndv, float roughness) {
            float r = roughness + 1.0;
            float k = (r * r) / 8.0;
            return ndv / max(ndv * (1.0 - k) + k, 0.0001);
        }

        float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
            return geometrySchlickGGX(max(dot(N, V), 0.0), roughness) *
                   geometrySchlickGGX(max(dot(N, L), 0.0), roughness);
        }

        vec3 fresnelSchlick(float cosTheta, vec3 F0) {
            return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
        }

        float computeShadowPCF(vec4 lightSpacePos, vec3 N, vec3 L) {
            if (uShadowParams.x < 0.5) return 0.0;
            vec3 proj = lightSpacePos.xyz / max(lightSpacePos.w, 0.0001);
            proj = proj * 0.5 + 0.5;
            if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 0.0;
            float bias = max(uShadowParams.z * (1.0 - dot(N, L)), uShadowParams.z * 0.28);
            float texel = uShadowParams.y;
            float shadow = 0.0;
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    float d = texture(uShadowTex, proj.xy + vec2(float(x), float(y)) * texel).r;
                    shadow += (proj.z - bias > d) ? 1.0 : 0.0;
                }
            }
            return shadow / 9.0;
        }

        void main() {
            vec2 uv = vUv * uUvScale;
            vec3 baseColor = vColor * uTint;
            vec3 N = normalize(vNormal);
            float rough = clamp(uRoughness, 0.08, 0.98);
            float metal = clamp(uMetallic, 0.0, 1.0);

            if (uUseTextures == 1) {
                vec3 texAlb = texture(uAlbedoTex, uv).rgb;
                baseColor = mix(baseColor, baseColor * (texAlb * 1.45), 0.55);
                vec3 nMap = texture(uNormalTex, uv).xyz * 2.0 - 1.0;
                vec3 T = normalize(vTangent - N * dot(N, vTangent));
                vec3 B = cross(N, T);
                mat3 TBN = mat3(T, B, N);
                N = normalize(mix(N, normalize(TBN * nMap), 0.72));
            }

            if (uShadingMode == 1) {
                fragColor = vec4(baseColor, 1.0);
                return;
            }
            if (uShadingMode == 2) {
                fragColor = vec4(N * 0.5 + 0.5, 1.0);
                return;
            }
            if (uShadingMode == 3) {
                fragColor = vec4(rough, metal, 0.15, 1.0);
                return;
            }
            if (uShadingMode == 4) {
                float slope = 1.0 - clamp(N.y, 0.0, 1.0);
                vec3 c = mix(vec3(0.15, 0.80, 0.48), vec3(1.00, 0.69, 0.12), smoothstep(0.08, 0.25, slope));
                c = mix(c, vec3(0.92, 0.18, 0.16), smoothstep(0.25, 0.48, slope));
                fragColor = vec4(c, 1.0);
                return;
            }

            // Linear workflow Cook-Torrance GGX lighting (HDR output)
            vec3 albedoLin = pow(max(baseColor, vec3(0.001)), vec3(2.2));
            vec3 V = normalize(uCamPos.xyz - vWorldPos);
            vec3 L = normalize(uLightDir.xyz);
            vec3 H = normalize(V + L);

            vec3 F0 = mix(vec3(0.04), albedoLin, metal);
            float NDF = distributionGGX(N, H, rough);
            float G = geometrySmith(N, V, L, rough);
            vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

            vec3 num = NDF * G * F;
            float den = 4.0 * max(dot(N, V), 0.0) * max(dot(N, L), 0.0) + 0.0001;
            vec3 spec = num / den;

            vec3 kD = (vec3(1.0) - F) * (1.0 - metal);
            float ndl = max(dot(N, L), 0.0);
            float shadow = computeShadowPCF(vLightSpacePos, N, L);

            vec3 radiance = uSunColor.rgb * 2.35;
            vec3 direct = (kD * albedoLin / PI + spec) * radiance * ndl * (1.0 - shadow * 0.72);

            float hemiFactor = N.y * 0.5 + 0.5;
            vec3 envIrr = mix(uGroundColor.rgb, uSkyColor.rgb, hemiFactor);
            vec3 ambient = envIrr * albedoLin * (1.0 - metal * 0.55) * 0.65;

            // Subtle Fresnel rim highlight for vehicle silhouettes and edges
            float rim = pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 3.6);
            vec3 rimCol = uSkyColor.rgb * rim * mix(0.18, 0.45, metal);

            vec3 emissiveCol = albedoLin * uEmissive;
            vec3 hdrColor = ambient + direct + rimCol + emissiveCol;
            fragColor = vec4(hdrColor, 1.0);
        }
    """

    const val LINE_VS = """#version 300 es
        layout(location=0) in vec3 aPos;
        uniform mat4 uVP;
        void main() {
            gl_Position = uVP * vec4(aPos, 1.0);
        }
    """

    const val LINE_FS = """#version 300 es
        precision mediump float;
        uniform vec4 uColor;
        out vec4 fragColor;
        void main() {
            fragColor = uColor;
        }
    """

    const val SKY_VS = """#version 300 es
        out vec2 vUv;
        void main() {
            vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
            vUv = pos * 0.5 + 0.5;
            gl_Position = vec4(pos, 0.9999, 1.0);
        }
    """

    const val SKY_FS = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        uniform vec3 uTopColor;
        uniform vec3 uHorizonColor;
        uniform vec3 uBottomColor;
        out vec4 fragColor;
        void main() {
            float h = clamp(vUv.y, 0.0, 1.0);
            vec3 col = (h >= 0.45)
                ? mix(uHorizonColor, uTopColor, smoothstep(0.45, 1.0, h))
                : mix(uBottomColor, uHorizonColor, smoothstep(0.0, 0.45, h));
            fragColor = vec4(pow(col, vec3(2.2)), 1.0);
        }
    """

    const val POST_VS = """#version 300 es
        out vec2 vUv;
        void main() {
            vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
            vUv = pos * 0.5 + 0.5;
            gl_Position = vec4(pos, 0.0, 1.0);
        }
    """

    const val BLOOM_EXTRACT_FS = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        uniform sampler2D uHdrTex;
        uniform float uThreshold;
        out vec4 fragColor;
        void main() {
            vec3 c = texture(uHdrTex, vUv).rgb;
            float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
            float k = smoothstep(uThreshold, uThreshold + 0.45, luma);
            fragColor = vec4(c * k, 1.0);
        }
    """

    const val BLUR_FS = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        uniform sampler2D uSrcTex;
        uniform vec2 uDir;
        out vec4 fragColor;
        void main() {
            vec3 sum = texture(uSrcTex, vUv).rgb * 0.227027;
            sum += texture(uSrcTex, vUv + uDir * 1.384615).rgb * 0.316216;
            sum += texture(uSrcTex, vUv - uDir * 1.384615).rgb * 0.316216;
            sum += texture(uSrcTex, vUv + uDir * 3.230769).rgb * 0.070270;
            sum += texture(uSrcTex, vUv - uDir * 3.230769).rgb * 0.070270;
            fragColor = vec4(sum, 1.0);
        }
    """

    const val ACES_COMPOSITE_FS = """#version 300 es
        precision mediump float;
        in vec2 vUv;
        uniform sampler2D uHdrTex;
        uniform sampler2D uBloomTex;
        uniform float uBloomStrength;
        uniform float uExposure;
        uniform int uToneMap; // 1 = ACES HDR, 0 = raw debug passthrough
        out vec4 fragColor;

        vec3 acesFilm(vec3 x) {
            const float a = 2.51;
            const float b = 0.03;
            const float c = 2.43;
            const float d = 0.59;
            const float e = 0.14;
            return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
        }

        void main() {
            vec3 hdr = texture(uHdrTex, vUv).rgb;
            if (uToneMap == 1) {
                vec3 bloom = texture(uBloomTex, vUv).rgb;
                vec3 mapped = acesFilm((hdr + bloom * uBloomStrength) * uExposure);
                fragColor = vec4(pow(mapped, vec3(1.0 / 2.2)), 1.0);
            } else {
                fragColor = vec4(clamp(hdr, 0.0, 1.0), 1.0);
            }
        }
    """

    const val BAKE_ALBEDO_FS = """#version 300 es
        precision highp float;
        in vec2 vUv;
        uniform int uPreset;
        uniform float uSeed;
        out vec4 fragColor;

        float hash21(vec2 p) {
            p = fract(p * vec2(123.34, 456.21) + uSeed * 0.17);
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float tileNoise(vec2 uv, float freq) {
            vec2 g = uv * freq;
            vec2 i = floor(g);
            vec2 f = fract(g);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(mod(i, freq));
            float b = hash21(mod(i + vec2(1.0, 0.0), freq));
            float c = hash21(mod(i + vec2(0.0, 1.0), freq));
            float d = hash21(mod(i + vec2(1.0, 1.0), freq));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }

        void main() {
            float n1 = tileNoise(vUv, 16.0);
            float n2 = tileNoise(vUv, 48.0);
            float n = n1 * 0.55 + n2 * 0.45;
            vec3 col = vec3(n);
            if (uPreset == 0) { // Asphalt
                float v = 0.15 + n * 0.14;
                col = vec3(v, v + 0.01, v + 0.02);
            } else if (uPreset == 1) { // Gravel
                float v = 0.34 + n * 0.34;
                col = vec3(v, v * 0.90, v * 0.78);
            } else if (uPreset == 2) { // Sand
                float ripple = sin((vUv.x * 12.0 + vUv.y * 4.0) * 6.28318) * 0.04;
                col = vec3(0.76, 0.63, 0.42) + ripple + (n - 0.5) * 0.10;
            } else if (uPreset == 3) { // Grass
                col = vec3(0.18 + n1 * 0.08, 0.38 + n * 0.22, 0.16 + n2 * 0.06);
            } else if (uPreset == 4) { // Concrete
                vec2 g = abs(fract(vUv * 4.0) - 0.5);
                float seam = (g.x > 0.48 || g.y > 0.48) ? -0.14 : 0.0;
                float v = 0.58 + n * 0.14 + seam;
                col = vec3(v, v + 0.01, v + 0.02);
            } else if (uPreset == 5) { // Carbon weave
                vec2 cell = floor(vUv * 24.0);
                float weave = mod(cell.x + cell.y, 2.0);
                float v = (weave < 0.5 ? 0.11 : 0.22) + n2 * 0.05;
                col = vec3(v, v + 0.01, v + 0.02);
            } else if (uPreset == 6) { // Hazard
                float stripe = step(0.5, fract((vUv.x + vUv.y) * 4.0));
                col = mix(vec3(0.10, 0.12, 0.14), vec3(0.96, 0.65, 0.12), stripe);
            } else { // Checker
                vec2 c = floor(vUv * 8.0);
                float chk = mod(c.x + c.y, 2.0);
                col = vec3(mix(0.11, 0.94, chk));
            }
            fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
        }
    """

    const val BAKE_NORMAL_FS = """#version 300 es
        precision highp float;
        in vec2 vUv;
        uniform sampler2D uAlbedoTex;
        uniform float uTexelSize;
        uniform float uStrength;
        out vec4 fragColor;

        float luma(vec2 uv) {
            vec3 c = texture(uAlbedoTex, fract(uv)).rgb;
            return dot(c, vec3(0.299, 0.587, 0.114));
        }

        void main() {
            float dx = (luma(vUv + vec2(uTexelSize, 0.0)) - luma(vUv - vec2(uTexelSize, 0.0))) * uStrength;
            float dy = (luma(vUv + vec2(0.0, uTexelSize)) - luma(vUv - vec2(0.0, uTexelSize))) * uStrength;
            vec3 n = normalize(vec3(-dx, -dy, 1.0));
            fragColor = vec4(n * 0.5 + 0.5, 1.0);
        }
    """
}
