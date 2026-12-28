// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal const val ROBIDOUX_B = 0.37821575509399867 // 12 / (19 + 9 * sqrt(2))
internal const val ROBIDOUX_C = 0.31089212245300067 // 113 / (58 + 216 * sqrt(2))
internal const val MITCHELL_B = 1.0 / 3.0
internal const val MITCHELL_C = 1.0 / 3.0
private const val ALPHA_EPSILON = 1e-6f

internal class PremulBuffer(
    val width: Int,
    val height: Int,
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
    val a: FloatArray,
) {
    fun toPixelImage(hasAlpha: Boolean): PixelImage {
        val out = ByteArray(width * height * 4)
        for (i in 0 until width * height) {
            val alpha = a[i].coerceIn(0f, 1f)
            val o = i * 4
            if (alpha <= ALPHA_EPSILON) {
                continue
            }
            out[o] = PixelOps.linearToSrgb((r[i] / alpha).coerceIn(0f, 1f))
            out[o + 1] = PixelOps.linearToSrgb((g[i] / alpha).coerceIn(0f, 1f))
            out[o + 2] = PixelOps.linearToSrgb((b[i] / alpha).coerceIn(0f, 1f))
            out[o + 3] = PixelOps.clampByte(alpha)
        }
        return PixelImage(width = width, height = height, rgba = out, hasAlpha = hasAlpha)
    }

    companion object {
        fun from(image: PixelImage): PremulBuffer {
            val count = image.width * image.height
            val r = FloatArray(count)
            val g = FloatArray(count)
            val b = FloatArray(count)
            val a = FloatArray(count)
            for (i in 0 until count) {
                val o = i * 4
                val alpha = PixelOps.byteToInt(image.rgba[o + 3]) / 255f
                a[i] = alpha
                if (alpha > 0f) {
                    r[i] = PixelOps.srgbToLinear(image.rgba[o]) * alpha
                    g[i] = PixelOps.srgbToLinear(image.rgba[o + 1]) * alpha
                    b[i] = PixelOps.srgbToLinear(image.rgba[o + 2]) * alpha
                }
            }
            return PremulBuffer(image.width, image.height, r, g, b, a)
        }
    }
}

internal fun bilinearWeight(x: Double): Double {
    val ax = abs(x)
    return if (ax < 1.0) 1.0 - ax else 0.0
}

internal fun keysCubic(x: Double, b: Double, c: Double): Double {
    val ax = abs(x)
    return when {
        ax < 1.0 -> (
            (12.0 - 9.0 * b - 6.0 * c) * ax * ax * ax +
                (-18.0 + 12.0 * b + 6.0 * c) * ax * ax +
                (6.0 - 2.0 * b)
            ) / 6.0
        ax < 2.0 -> (
            (-b - 6.0 * c) * ax * ax * ax +
                (6.0 * b + 30.0 * c) * ax * ax +
                (-12.0 * b - 48.0 * c) * ax +
                (8.0 * b + 24.0 * c)
            ) / 6.0
        else -> 0.0
    }
}

private fun sinc(x: Double): Double {
    if (abs(x) < 1e-8) return 1.0
    val px = PI * x
    return sin(px) / px
}

internal fun lanczos(x: Double, a: Double): Double {
    val ax = abs(x)
    return if (ax >= a) 0.0 else sinc(ax) * sinc(ax / a)
}

internal fun resizeNearest(source: PixelImage, targetWidth: Int, targetHeight: Int): PixelImage {
    val out = ByteArray(targetWidth * targetHeight * 4)
    val scaleX = source.width.toDouble() / targetWidth.toDouble()
    val scaleY = source.height.toDouble() / targetHeight.toDouble()
    for (y in 0 until targetHeight) {
        val sy = floor((y + 0.5) * scaleY).toInt().coerceIn(0, source.height - 1)
        for (x in 0 until targetWidth) {
            val sx = floor((x + 0.5) * scaleX).toInt().coerceIn(0, source.width - 1)
            val si = PixelOps.offset(sx, sy, source.width)
            val di = PixelOps.offset(x, y, targetWidth)
            out[di] = source.rgba[si]
            out[di + 1] = source.rgba[si + 1]
            out[di + 2] = source.rgba[si + 2]
            out[di + 3] = source.rgba[si + 3]
        }
    }
    return PixelImage(targetWidth, targetHeight, out, source.hasAlpha)
}

private data class TapWeights(
    val indices: IntArray,
    val weights: FloatArray,
)

private fun buildAxisTaps(
    srcSize: Int,
    dstSize: Int,
    radius: Double,
    kernel: (Double) -> Double,
): Array<TapWeights> {
    val scale = srcSize.toDouble() / dstSize.toDouble()
    val filterScale = max(1.0, scale)
    val support = radius * filterScale

    return Array(dstSize) { dst ->
        val center = (dst + 0.5) * scale - 0.5
        val start = floor(center - support).toInt()
        val end = ceil(center + support).toInt()
        val count = end - start + 1
        val indices = IntArray(count)
        val rawWeights = DoubleArray(count)
        var sum = 0.0
        for (k in 0 until count) {
            val srcIdx = start + k
            indices[k] = srcIdx.coerceIn(0, srcSize - 1)
            val w = kernel((srcIdx - center) / filterScale)
            rawWeights[k] = w
            sum += w
        }
        val weights = FloatArray(count)
        val invSum = if (abs(sum) > 1e-12) 1.0 / sum else 0.0
        for (k in 0 until count) {
            weights[k] = if (invSum == 0.0) (if (k == count / 2) 1f else 0f) else (rawWeights[k] * invSum).toFloat()
        }
        TapWeights(indices, weights)
    }
}

internal fun resizeSeparable(
    source: PixelImage,
    targetWidth: Int,
    targetHeight: Int,
    radius: Double,
    kernel: (Double) -> Double,
): PixelImage {
    val buf = PremulBuffer.from(source)
    val resampled = resampleSeparable(buf, targetWidth, targetHeight, radius, kernel)
    return resampled.toPixelImage(source.hasAlpha)
}

internal fun resampleSeparable(
    src: PremulBuffer,
    targetWidth: Int,
    targetHeight: Int,
    radius: Double,
    kernel: (Double) -> Double,
): PremulBuffer {
    val xTaps = buildAxisTaps(src.width, targetWidth, radius, kernel)
    val yTaps = buildAxisTaps(src.height, targetHeight, radius, kernel)

    // Pass 1: horizontal
    val tmpCount = targetWidth * src.height
    val tr = FloatArray(tmpCount)
    val tg = FloatArray(tmpCount)
    val tb = FloatArray(tmpCount)
    val ta = FloatArray(tmpCount)

    for (y in 0 until src.height) {
        val rowOff = y * src.width
        val dstRowOff = y * targetWidth
        for (x in 0 until targetWidth) {
            val tap = xTaps[x]
            var sr = 0f
            var sg = 0f
            var sb = 0f
            var sa = 0f
            for (k in tap.indices.indices) {
                val idx = rowOff + tap.indices[k]
                val w = tap.weights[k]
                sr += src.r[idx] * w
                sg += src.g[idx] * w
                sb += src.b[idx] * w
                sa += src.a[idx] * w
            }
            val di = dstRowOff + x
            tr[di] = sr
            tg[di] = sg
            tb[di] = sb
            ta[di] = sa
        }
    }

    // Pass 2: vertical
    val outCount = targetWidth * targetHeight
    val or = FloatArray(outCount)
    val og = FloatArray(outCount)
    val ob = FloatArray(outCount)
    val oa = FloatArray(outCount)

    for (y in 0 until targetHeight) {
        val tap = yTaps[y]
        val dstRowOff = y * targetWidth
        for (x in 0 until targetWidth) {
            var sr = 0f
            var sg = 0f
            var sb = 0f
            var sa = 0f
            for (k in tap.indices.indices) {
                val idx = tap.indices[k] * targetWidth + x
                val w = tap.weights[k]
                sr += tr[idx] * w
                sg += tg[idx] * w
                sb += tb[idx] * w
                sa += ta[idx] * w
            }
            val di = dstRowOff + x
            or[di] = sr
            og[di] = sg
            ob[di] = sb
            oa[di] = sa
        }
    }

    return PremulBuffer(targetWidth, targetHeight, or, og, ob, oa)
}

internal fun resizeNoHalo(source: PixelImage, targetWidth: Int, targetHeight: Int): PixelImage {
    val src = PremulBuffer.from(source)
    val dst = resampleSeparable(src, targetWidth, targetHeight, 2.0) { x ->
        keysCubic(x, ROBIDOUX_B, ROBIDOUX_C)
    }
    val scaleX = src.width.toDouble() / targetWidth.toDouble()
    val scaleY = src.height.toDouble() / targetHeight.toDouble()

    // Clamp each interpolated sample to the local 2x2 bilinear neighborhood extrema (LBB principle)
    // to eliminate step-edge overshoot and ringing while retaining Robidoux sharpness.
    for (y in 0 until targetHeight) {
        val sy = ((y + 0.5) * scaleY - 0.5).coerceIn(0.0, (src.height - 1).toDouble())
        val y0 = floor(sy).toInt()
        val y1 = min(y0 + 1, src.height - 1)
        for (x in 0 until targetWidth) {
            val sx = ((x + 0.5) * scaleX - 0.5).coerceIn(0.0, (src.width - 1).toDouble())
            val x0 = floor(sx).toInt()
            val x1 = min(x0 + 1, src.width - 1)

            val i00 = y0 * src.width + x0
            val i10 = y0 * src.width + x1
            val i01 = y1 * src.width + x0
            val i11 = y1 * src.width + x1

            val minR = min(min(src.r[i00], src.r[i10]), min(src.r[i01], src.r[i11]))
            val maxR = max(max(src.r[i00], src.r[i10]), max(src.r[i01], src.r[i11]))
            val minG = min(min(src.g[i00], src.g[i10]), min(src.g[i01], src.g[i11]))
            val maxG = max(max(src.g[i00], src.g[i10]), max(src.g[i01], src.g[i11]))
            val minB = min(min(src.b[i00], src.b[i10]), min(src.b[i01], src.b[i11]))
            val maxB = max(max(src.b[i00], src.b[i10]), max(src.b[i01], src.b[i11]))
            val minA = min(min(src.a[i00], src.a[i10]), min(src.a[i01], src.a[i11]))
            val maxA = max(max(src.a[i00], src.a[i10]), max(src.a[i01], src.a[i11]))

            val di = y * targetWidth + x
            dst.r[di] = dst.r[di].coerceIn(minR, maxR)
            dst.g[di] = dst.g[di].coerceIn(minG, maxG)
            dst.b[di] = dst.b[di].coerceIn(minB, maxB)
            dst.a[di] = dst.a[di].coerceIn(minA, maxA)
        }
    }
    return dst.toPixelImage(source.hasAlpha)
}

internal fun resizeLoHaloEwa(source: PixelImage, targetWidth: Int, targetHeight: Int): PixelImage {
    val src = PremulBuffer.from(source)
    val count = targetWidth * targetHeight
    val or = FloatArray(count)
    val og = FloatArray(count)
    val ob = FloatArray(count)
    val oa = FloatArray(count)

    val scaleX = src.width.toDouble() / targetWidth.toDouble()
    val scaleY = src.height.toDouble() / targetHeight.toDouble()
    val fx = max(1.0, scaleX)
    val fy = max(1.0, scaleY)
    val supportX = 2.0 * fx
    val supportY = 2.0 * fy

    for (y in 0 until targetHeight) {
        val cy = (y + 0.5) * scaleY - 0.5
        val yStart = floor(cy - supportY).toInt()
        val yEnd = ceil(cy + supportY).toInt()

        for (x in 0 until targetWidth) {
            val cx = (x + 0.5) * scaleX - 0.5
            val xStart = floor(cx - supportX).toInt()
            val xEnd = ceil(cx + supportX).toInt()

            var sr = 0.0
            var sg = 0.0
            var sb = 0.0
            var sa = 0.0
            var wSum = 0.0

            for (sy in yStart..yEnd) {
                val csy = sy.coerceIn(0, src.height - 1)
                val dy = (sy - cy) / fy
                val dy2 = dy * dy
                val rowOff = csy * src.width
                for (sx in xStart..xEnd) {
                    val dx = (sx - cx) / fx
                    val r2 = dx * dx + dy2
                    if (r2 >= 4.0) continue
                    val w = keysCubic(sqrt(r2), ROBIDOUX_B, ROBIDOUX_C)
                    if (w == 0.0) continue
                    val idx = rowOff + sx.coerceIn(0, src.width - 1)
                    sr += src.r[idx] * w
                    sg += src.g[idx] * w
                    sb += src.b[idx] * w
                    sa += src.a[idx] * w
                    wSum += w
                }
            }

            val di = y * targetWidth + x
            if (abs(wSum) > 1e-12) {
                val inv = 1.0 / wSum
                or[di] = (sr * inv).toFloat()
                og[di] = (sg * inv).toFloat()
                ob[di] = (sb * inv).toFloat()
                oa[di] = (sa * inv).toFloat()
            }
        }
    }

    return PremulBuffer(targetWidth, targetHeight, or, og, ob, oa).toPixelImage(source.hasAlpha)
}
