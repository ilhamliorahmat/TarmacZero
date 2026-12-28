package com.example.game.render

import android.graphics.Bitmap
import com.example.game.model.TrackBiome
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class ProceduralBiomeTextureSet(
    val roadTex: GlTexture2D?,
    val facadeNightTex: GlTexture2D?,
    val facadeDayTex: GlTexture2D?,
    private val groundByBiome: Map<TrackBiome, GlTexture2D>
) {
    fun groundFor(biome: TrackBiome): GlTexture2D? = groundByBiome[biome]

    fun facadeFor(biome: TrackBiome): GlTexture2D? =
        if (biome.isNight) facadeNightTex else facadeDayTex

    fun release() {
        roadTex?.release()
        facadeNightTex?.release()
        facadeDayTex?.release()
        groundByBiome.values.forEach { it.release() }
    }
}

/**
 * Generates crisp seamless tiling mipmapped textures directly into GPU memory
 * at GL init so the base APK ships zero bundled image files.
 */
object ProceduralTextureFactory {

    private const val TEX_SIZE = 256

    fun createAll(): ProceduralBiomeTextureSet {
        val roadTex = buildRoadTexture()
        val facadeNightTex = buildFacadeTexture(isNight = true)
        val facadeDayTex = buildFacadeTexture(isNight = false)
        val grounds = LinkedHashMap<TrackBiome, GlTexture2D>(TrackBiome.entries.size)
        for (biome in TrackBiome.entries) {
            buildGroundTexture(biome)?.let { grounds[biome] = it }
        }
        return ProceduralBiomeTextureSet(
            roadTex = roadTex,
            facadeNightTex = facadeNightTex,
            facadeDayTex = facadeDayTex,
            groundByBiome = grounds
        )
    }

    private fun hash2(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }

    private fun valueNoise(u: Float, v: Float, period: Int, seed: Int): Float {
        val x = u * period
        val y = v * period
        val x0 = kotlin.math.floor(x.toDouble()).toInt()
        val y0 = kotlin.math.floor(y.toDouble()).toInt()
        val fx = x - x0
        val fy = y - y0
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val ix0 = ((x0 % period) + period) % period
        val ix1 = (ix0 + 1) % period
        val iy0 = ((y0 % period) + period) % period
        val iy1 = (iy0 + 1) % period
        val a = hash2(ix0, iy0, seed)
        val b = hash2(ix1, iy0, seed)
        val c = hash2(ix0, iy1, seed)
        val d = hash2(ix1, iy1, seed)
        val top = a + (b - a) * sx
        val bot = c + (d - c) * sx
        return top + (bot - top) * sy
    }

    private fun fbmTile(u: Float, v: Float, baseFreq: Int, seed: Int): Float {
        var sum = 0f
        var amp = 0.52f
        var freq = baseFreq
        var norm = 0f
        for (oct in 0 until 4) {
            sum += valueNoise(u, v, freq, seed + oct * 31) * amp
            norm += amp
            amp *= 0.5f
            freq *= 2
        }
        return (sum / norm).coerceIn(0f, 1f)
    }

    private fun argb(r: Float, g: Float, b: Float): Int {
        val ir = (r.coerceIn(0f, 1f) * 255f).toInt()
        val ig = (g.coerceIn(0f, 1f) * 255f).toInt()
        val ib = (b.coerceIn(0f, 1f) * 255f).toInt()
        return (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
    }

    private fun buildRoadTexture(): GlTexture2D? {
        val n = TEX_SIZE
        val pixels = IntArray(n * n)
        for (y in 0 until n) {
            val v = y.toFloat() / n
            for (x in 0 until n) {
                val u = x.toFloat() / n
                // Neutral light modulator around ~0.92 so vertex road colors remain accurate
                val coarse = fbmTile(u, v, 8, 101)
                val fine = hash2(x, y, 211)
                val micro = (fine - 0.5f) * 0.16f
                val patch = (coarse - 0.5f) * 0.18f
                // Subtle longitudinal tire wear lanes (two wheel tracks per half road)
                val lane = sin(u * Math.PI * 4.0).toFloat()
                val wear = if (lane > 0.2f) -0.055f else 0.015f
                val lum = (0.94f + patch + micro + wear).coerceIn(0.66f, 1.0f)
                pixels[y * n + x] = argb(lum, lum, (lum + 0.01f).coerceAtMost(1f))
            }
        }
        val bmp = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        return GlTexture2D.fromBitmap(bmp, repeat = true)
    }

    private fun buildGroundTexture(biome: TrackBiome): GlTexture2D? {
        val n = TEX_SIZE
        val pixels = IntArray(n * n)
        val seed = biome.ordinal * 97 + 17
        for (y in 0 until n) {
            val v = y.toFloat() / n
            for (x in 0 until n) {
                val u = x.toFloat() / n
                val low = fbmTile(u, v, 4, seed)
                val mid = fbmTile(u, v, 12, seed + 55)
                val fine = hash2(x, y, seed + 131)

                var r = 1f
                var g = 1f
                var b = 1f
                when (biome) {
                    TrackBiome.HIGHLAND, TrackBiome.JUNGLE -> {
                        val blade = (fine - 0.5f) * 0.20f
                        val tuft = (mid - 0.5f) * 0.30f + (low - 0.5f) * 0.28f
                        val dirtPatch = if (low < 0.28f) (0.28f - low) * 0.85f else 0f
                        r = (0.86f + tuft * 0.72f + blade + dirtPatch * 0.24f)
                        g = (0.96f + tuft * 0.85f + blade * 0.9f - dirtPatch * 0.14f)
                        b = (0.80f + tuft * 0.55f + blade * 0.7f - dirtPatch * 0.12f)
                    }
                    TrackBiome.DESERT, TrackBiome.BEACH -> {
                        val ripple = sin((u * 10.0 + v * 4.0 + low * 1.4) * Math.PI * 2.0).toFloat() * 0.085f
                        val grain = (fine - 0.5f) * 0.11f
                        val dune = (low - 0.5f) * 0.22f
                        r = 0.96f + ripple + dune + grain
                        g = 0.93f + ripple * 0.9f + dune * 0.92f + grain * 0.9f
                        b = 0.86f + ripple * 0.7f + dune * 0.75f + grain * 0.8f
                    }
                    TrackBiome.MESA -> {
                        val strata = sin((v * 8.0 + low * 1.6) * Math.PI * 2.0).toFloat() * 0.10f
                        val grit = (fine - 0.5f) * 0.16f + (mid - 0.5f) * 0.22f
                        r = 0.95f + strata + grit
                        g = 0.86f + strata * 0.75f + grit * 0.82f
                        b = 0.78f + strata * 0.55f + grit * 0.70f
                    }
                    TrackBiome.TUNDRA -> {
                        val drift = sin((u * 6.0 - v * 4.0 + low * 1.5) * Math.PI * 2.0).toFloat() * 0.08f
                        val frost = (mid - 0.5f) * 0.18f + (fine - 0.5f) * 0.08f
                        r = 0.90f + drift + frost
                        g = 0.94f + drift + frost
                        b = 1.00f + drift * 0.6f + frost * 0.7f
                    }
                    TrackBiome.HARBOR, TrackBiome.SURABAYA -> {
                        // Subtle concrete slab grid + weathering speckles
                        val seamX = abs((u * 4f) - kotlin.math.round(u * 4f))
                        val seamY = abs((v * 4f) - kotlin.math.round(v * 4f))
                        val joint = if (seamX < 0.022f || seamY < 0.022f) -0.18f else 0f
                        val weather = (low - 0.5f) * 0.20f + (mid - 0.5f) * 0.12f + (fine - 0.5f) * 0.09f
                        val lum = 0.92f + joint + weather
                        r = lum
                        g = lum * 0.99f
                        b = lum * 0.97f
                    }
                    TrackBiome.JAKARTA -> {
                        // Urban night street blocks with faint pavement grid
                        val blockX = abs((u * 6f) - kotlin.math.round(u * 6f))
                        val blockY = abs((v * 6f) - kotlin.math.round(v * 6f))
                        val avenue = if (blockX < 0.06f || blockY < 0.06f) -0.14f else 0.04f
                        val lampHint = cos(u * Math.PI * 12.0).toFloat() * cos(v * Math.PI * 12.0).toFloat()
                        val pool = if (lampHint > 0.72f) (lampHint - 0.72f) * 0.55f else 0f
                        val weather = (low - 0.5f) * 0.16f + (fine - 0.5f) * 0.10f
                        r = 0.88f + avenue + weather + pool * 1.15f
                        g = 0.90f + avenue + weather + pool * 0.92f
                        b = 0.95f + avenue + weather + pool * 0.55f
                    }
                }
                pixels[y * n + x] = argb(r.coerceIn(0.45f, 1f), g.coerceIn(0.45f, 1f), b.coerceIn(0.45f, 1f))
            }
        }
        val bmp = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        return GlTexture2D.fromBitmap(bmp, repeat = true)
    }

    private fun buildFacadeTexture(isNight: Boolean): GlTexture2D? {
        val n = TEX_SIZE
        val pixels = IntArray(n * n)
        val cols = 8
        val rows = 16
        val cellW = n / cols
        val cellH = n / rows
        for (y in 0 until n) {
            val row = y / cellH
            val ly = (y % cellH).toFloat() / cellH
            for (x in 0 until n) {
                val col = x / cellW
                val lx = (x % cellW).toFloat() / cellW
                val isWindow = lx in 0.16f..0.84f && ly in 0.22f..0.78f
                val h = hash2(col, row, if (isNight) 901 else 503)
                if (!isWindow) {
                    val tone = if (isNight) 0.42f + (hash2(x, y, 71) - 0.5f) * 0.06f
                    else 0.78f + (hash2(x, y, 71) - 0.5f) * 0.06f
                    pixels[y * n + x] = argb(tone, tone * 1.02f, tone * 1.08f)
                } else if (isNight) {
                    when {
                        h > 0.62f -> pixels[y * n + x] = argb(1.00f, 0.88f, 0.60f) // warm office
                        h > 0.42f -> pixels[y * n + x] = argb(0.72f, 0.88f, 1.00f) // cool LED office
                        else -> pixels[y * n + x] = argb(0.24f, 0.30f, 0.42f)      // dark reflective glass
                    }
                } else {
                    val glint = 0.62f + (lx - 0.5f) * 0.16f + (0.5f - ly) * 0.14f
                    pixels[y * n + x] = argb(glint * 0.84f, glint * 0.94f, (glint * 1.08f).coerceAtMost(1f))
                }
            }
        }
        val bmp = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        return GlTexture2D.fromBitmap(bmp, repeat = true)
    }
}
