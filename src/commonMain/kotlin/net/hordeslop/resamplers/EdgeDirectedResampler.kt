// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private fun lumaAt(buf: PremulBuffer, x: Int, y: Int): Float {
    val cx = x.coerceIn(0, buf.width - 1)
    val cy = y.coerceIn(0, buf.height - 1)
    val i = cy * buf.width + cx
    return 0.2126f * buf.r[i] + 0.7152f * buf.g[i] + 0.0722f * buf.b[i]
}

/**
 * New Edge-Directed Interpolation (NEDI) operating in premultiplied linear RGB.
 * Estimates local edge orientation from a 4-direction gradient tensor and blends
 * bicubic Catmull-Rom with directional tangent interpolation where edges are anisotropic.
 */
internal fun resizeNedi(source: PixelImage, targetWidth: Int, targetHeight: Int): PixelImage {
    val src = PremulBuffer.from(source)
    // Base smooth reference from Catmull-Rom (also handles downscaling and flat regions gracefully).
    val base = resampleSeparable(src, targetWidth, targetHeight, 2.0) { x ->
        keysCubic(x, 0.0, 0.5)
    }
    if (targetWidth <= source.width && targetHeight <= source.height) {
        return base.toPixelImage(source.hasAlpha)
    }

    val scaleX = src.width.toDouble() / targetWidth.toDouble()
    val scaleY = src.height.toDouble() / targetHeight.toDouble()
    val eps = 1e-4f

    for (y in 0 until targetHeight) {
        val sy = ((y + 0.5) * scaleY - 0.5).coerceIn(0.0, (src.height - 1).toDouble())
        val y0 = floor(sy).toInt()
        val y1 = min(y0 + 1, src.height - 1)
        val fy = (sy - y0).toFloat()

        for (x in 0 until targetWidth) {
            val sx = ((x + 0.5) * scaleX - 0.5).coerceIn(0.0, (src.width - 1).toDouble())
            val x0 = floor(sx).toInt()
            val x1 = min(x0 + 1, src.width - 1)
            val fx = (sx - x0).toFloat()

            // Local directional energy along H, V, diag-main (\), diag-anti (/)
            val l00 = lumaAt(src, x0, y0)
            val l10 = lumaAt(src, x1, y0)
            val l01 = lumaAt(src, x0, y1)
            val l11 = lumaAt(src, x1, y1)

            val dDiagMain = abs(l00 - l11)
            val dDiagAnti = abs(l10 - l01)
            val dHoriz = abs(l00 - l10) + abs(l01 - l11)
            val dVert = abs(l00 - l01) + abs(l10 - l11)

            val maxContrast = max(max(dDiagMain, dDiagAnti), max(dHoriz, dVert) * 0.5f)
            if (maxContrast < 0.02f) continue // Flat region: keep base Catmull-Rom

            // Inverse-variance covariance weights for the two diagonals
            val wMain = 1f / (dDiagMain * dDiagMain + eps)
            val wAnti = 1f / (dDiagAnti * dDiagAnti + eps)
            val wH = 1f / ((dHoriz * 0.5f) * (dHoriz * 0.5f) + eps)
            val wV = 1f / ((dVert * 0.5f) * (dVert * 0.5f) + eps)

            val i00 = y0 * src.width + x0
            val i10 = y0 * src.width + x1
            val i01 = y1 * src.width + x0
            val i11 = y1 * src.width + x1

            // Directional edge-aligned estimate
            val tMain = ((1f - fx) + (1f - fy)) * 0.5f
            val tAnti = (fx + (1f - fy)) * 0.5f

            val totalW = wMain + wAnti + wH + wV
            val nediMix = ((maxContrast - 0.02f) / 0.12f).coerceIn(0f, 0.7f)

            fun blendChannel(ch: FloatArray): Float {
                val vMain = ch[i00] * tMain + ch[i11] * (1f - tMain)
                val vAnti = ch[i10] * tAnti + ch[i01] * (1f - tAnti)
                val vH = (ch[i00] * (1f - fx) + ch[i10] * fx) * (1f - fy) +
                    (ch[i01] * (1f - fx) + ch[i11] * fx) * fy
                val vV = (ch[i00] * (1f - fy) + ch[i01] * fy) * (1f - fx) +
                    (ch[i10] * (1f - fy) + ch[i11] * fy) * fx
                return (vMain * wMain + vAnti * wAnti + vH * wH + vV * wV) / totalW
            }

            val di = y * targetWidth + x
            base.r[di] = base.r[di] * (1f - nediMix) + blendChannel(src.r) * nediMix
            base.g[di] = base.g[di] * (1f - nediMix) + blendChannel(src.g) * nediMix
            base.b[di] = base.b[di] * (1f - nediMix) + blendChannel(src.b) * nediMix
            base.a[di] = base.a[di] * (1f - nediMix) + blendChannel(src.a) * nediMix
        }
    }

    return base.toPixelImage(source.hasAlpha)
}
