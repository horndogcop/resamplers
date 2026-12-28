// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp

/**
 * Configuration parameters for separable Gaussian unsharp mask sharpening.
 *
 * @property enabled Whether sharpening is actively applied.
 * @property amount Sharpening strength multiplier (0.0 to 2.0).
 * @property radiusPx Gaussian blur sigma radius in pixels (0.5 to 5.0).
 * @property threshold Minimum 8-bit difference threshold before high-pass delta is applied (0 to 32).
 * @property luminanceOnly Whether sharpening modifies perceptual luminance only, avoiding chromatic fringing.
 */
data class UnsharpMaskConfig(
    val enabled: Boolean = false,
    val amount: Float = 0.5f,
    val radiusPx: Float = 1.0f,
    val threshold: Int = 4,
    val luminanceOnly: Boolean = true,
) {
    init {
        require(amount.isFinite() && amount in MIN_AMOUNT..MAX_AMOUNT) {
            "amount must be in $MIN_AMOUNT..$MAX_AMOUNT"
        }
        require(radiusPx.isFinite() && radiusPx in MIN_RADIUS_PX..MAX_RADIUS_PX) {
            "radiusPx must be in $MIN_RADIUS_PX..$MAX_RADIUS_PX"
        }
        require(threshold in MIN_THRESHOLD..MAX_THRESHOLD) {
            "threshold must be in $MIN_THRESHOLD..$MAX_THRESHOLD"
        }
    }

    companion object {
        const val MIN_AMOUNT = 0.0f
        const val MAX_AMOUNT = 2.0f
        const val MIN_RADIUS_PX = 0.5f
        const val MAX_RADIUS_PX = 5.0f
        const val MIN_THRESHOLD = 0
        const val MAX_THRESHOLD = 32
    }
}

/**
 * Pure-Kotlin separable Gaussian Unsharp Mask post-filter.
 * Operates in perceptual 0..255 units for intuitive threshold matching,
 * supports luminance-only sharpening to prevent chromatic noise, and preserves alpha.
 */
object UnsharpMask {
    fun apply(source: PixelImage, config: UnsharpMaskConfig): PixelImage {
        if (!config.enabled || config.amount <= 0f) {
            return source.copy(rgba = source.rgba.copyOf())
        }

        val w = source.width
        val h = source.height
        val count = w * h
        val kernel = buildGaussianKernel(config.radiusPx.toDouble())
        val radius = kernel.size / 2

        val r = FloatArray(count)
        val g = FloatArray(count)
        val b = FloatArray(count)
        for (i in 0 until count) {
            val o = i * 4
            r[i] = PixelOps.byteToInt(source.rgba[o]).toFloat()
            g[i] = PixelOps.byteToInt(source.rgba[o + 1]).toFloat()
            b[i] = PixelOps.byteToInt(source.rgba[o + 2]).toFloat()
        }

        val out = source.rgba.copyOf()
        val amount = config.amount
        val threshold = config.threshold.toFloat()

        if (config.luminanceOnly) {
            val luma = FloatArray(count) { i ->
                0.2126f * r[i] + 0.7152f * g[i] + 0.0722f * b[i]
            }
            val blurred = gaussianBlur2D(luma, w, h, kernel, radius)
            for (i in 0 until count) {
                val o = i * 4
                if (PixelOps.byteToInt(source.rgba[o + 3]) == 0) continue
                val diff = luma[i] - blurred[i]
                if (abs(diff) < threshold) continue
                val delta = diff * amount
                out[o] = PixelOps.clampByte((r[i] + delta) / 255f)
                out[o + 1] = PixelOps.clampByte((g[i] + delta) / 255f)
                out[o + 2] = PixelOps.clampByte((b[i] + delta) / 255f)
            }
        } else {
            val br = gaussianBlur2D(r, w, h, kernel, radius)
            val bg = gaussianBlur2D(g, w, h, kernel, radius)
            val bb = gaussianBlur2D(b, w, h, kernel, radius)
            for (i in 0 until count) {
                val o = i * 4
                if (PixelOps.byteToInt(source.rgba[o + 3]) == 0) continue
                val dr = r[i] - br[i]
                val dg = g[i] - bg[i]
                val db = b[i] - bb[i]
                if (abs(dr) >= threshold) {
                    out[o] = PixelOps.clampByte((r[i] + dr * amount) / 255f)
                }
                if (abs(dg) >= threshold) {
                    out[o + 1] = PixelOps.clampByte((g[i] + dg * amount) / 255f)
                }
                if (abs(db) >= threshold) {
                    out[o + 2] = PixelOps.clampByte((b[i] + db * amount) / 255f)
                }
            }
        }

        return source.copy(rgba = out)
    }

    private fun buildGaussianKernel(sigma: Double): FloatArray {
        val radius = ceil(3.0 * sigma).toInt().coerceAtLeast(1)
        val size = radius * 2 + 1
        val kernel = FloatArray(size)
        val twoSigmaSq = 2.0 * sigma * sigma
        var sum = 0.0
        for (i in -radius..radius) {
            val v = exp(-(i * i) / twoSigmaSq)
            kernel[i + radius] = v.toFloat()
            sum += v
        }
        val inv = (1.0 / sum).toFloat()
        for (i in kernel.indices) {
            kernel[i] *= inv
        }
        return kernel
    }

    private fun gaussianBlur2D(
        input: FloatArray,
        width: Int,
        height: Int,
        kernel: FloatArray,
        radius: Int,
    ): FloatArray {
        val tmp = FloatArray(width * height)
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                var sum = 0f
                for (k in -radius..radius) {
                    val sx = PixelOps.mirrorIndex(x + k, width)
                    sum += input[rowOff + sx] * kernel[k + radius]
                }
                tmp[rowOff + x] = sum
            }
        }

        val out = FloatArray(width * height)
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                var sum = 0f
                for (k in -radius..radius) {
                    val sy = PixelOps.mirrorIndex(y + k, height)
                    sum += tmp[sy * width + x] * kernel[k + radius]
                }
                out[rowOff + x] = sum
            }
        }
        return out
    }
}
