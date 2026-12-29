package com.matrix.raceforge.core.texture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfTextureSlot
import com.matrix.raceforge.core.world.MrfBuilders
import java.nio.ByteBuffer

/**
 * Android CPU bitmap decoder and texture baker with strict max-dimension downsampling.
 */
object MrfTextureProcessor {
    const val DEFAULT_MAX_DIM = 256

    fun decodeImageToMrfTexture(
        name: String,
        bytes: ByteArray,
        slot: MrfTextureSlot = MrfTextureSlot.ALBEDO,
        maxDim: Int = DEFAULT_MAX_DIM
    ): MrfTexture {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            throw IllegalArgumentException("Selected file is not a readable image.")
        }
        var sample = 1
        while (boundsOpts.outWidth / sample > maxDim * 2 || boundsOpts.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: throw IllegalArgumentException("Failed to decode image bytes.")

        val targetDim = powerOfTwoFloor(maxDim.coerceIn(32, 512))
        val scaled = if (raw.width != targetDim || raw.height != targetDim) {
            Bitmap.createScaledBitmap(raw, targetDim, targetDim, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }

        val argbBuf = ByteBuffer.allocate(scaled.width * scaled.height * 4)
        scaled.copyPixelsToBuffer(argbBuf)
        val rgba = argbBuf.array()
        val w = scaled.width
        val h = scaled.height
        scaled.recycle()

        val cleanName = name.substringBeforeLast('.').ifBlank { "texture" }.take(40)
        return MrfTexture(cleanName, slot, w, h, rgba)
    }

    fun deriveNormalMap(albedo: MrfTexture, strength: Float = 2.0f): MrfTexture =
        MrfBuilders.buildNormalMapFromAlbedo(albedo, strength)

    private fun powerOfTwoFloor(v: Int): Int {
        var p = 1
        while (p * 2 <= v) p *= 2
        return p
    }
}
