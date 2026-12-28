// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.abs
import kotlin.math.sqrt

internal fun resizePixelArt(
    source: PixelImage,
    targetWidth: Int,
    targetHeight: Int,
    reconcileFilter: ResampleFilter,
    exactScaler: (PixelImage) -> PixelImage,
): PixelImage {
    val scaled = exactScaler(source)
    if (scaled.width == targetWidth && scaled.height == targetHeight) {
        return scaled
    }
    val safeReconcile = if (reconcileFilter.supportedFactors.isNotEmpty()) {
        ResampleFilter.BICUBIC_CATMULL_ROM
    } else {
        reconcileFilter
    }
    return Resamplers.resize(scaled, targetWidth, targetHeight, safeReconcile)
}

private fun readArgb(img: PixelImage, x: Int, y: Int): Int {
    val cx = x.coerceIn(0, img.width - 1)
    val cy = y.coerceIn(0, img.height - 1)
    val o = PixelOps.offset(cx, cy, img.width)
    val r = PixelOps.byteToInt(img.rgba[o])
    val g = PixelOps.byteToInt(img.rgba[o + 1])
    val b = PixelOps.byteToInt(img.rgba[o + 2])
    val a = PixelOps.byteToInt(img.rgba[o + 3])
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

private fun writeArgb(out: ByteArray, width: Int, x: Int, y: Int, argb: Int) {
    val o = PixelOps.offset(x, y, width)
    out[o] = ((argb ushr 16) and 0xFF).toByte()
    out[o + 1] = ((argb ushr 8) and 0xFF).toByte()
    out[o + 2] = (argb and 0xFF).toByte()
    out[o + 3] = ((argb ushr 24) and 0xFF).toByte()
}

private fun blendArgb(c1: Int, c2: Int, w1: Int, w2: Int): Int {
    val total = w1 + w2
    val a1 = (c1 ushr 24) and 0xFF
    val a2 = (c2 ushr 24) and 0xFF
    val aOut = (a1 * w1 + a2 * w2 + total / 2) / total
    if (aOut == 0) return 0
    val denom = a1 * w1 + a2 * w2
    val r1 = (c1 ushr 16) and 0xFF
    val g1 = (c1 ushr 8) and 0xFF
    val b1 = c1 and 0xFF
    val r2 = (c2 ushr 16) and 0xFF
    val g2 = (c2 ushr 8) and 0xFF
    val b2 = c2 and 0xFF
    val r = if (denom > 0) (r1 * a1 * w1 + r2 * a2 * w2 + denom / 2) / denom else 0
    val g = if (denom > 0) (g1 * a1 * w1 + g2 * a2 * w2 + denom / 2) / denom else 0
    val b = if (denom > 0) (b1 * a1 * w1 + b2 * a2 * w2 + denom / 2) / denom else 0
    return (aOut.coerceIn(0, 255) shl 24) or
        (r.coerceIn(0, 255) shl 16) or
        (g.coerceIn(0, 255) shl 8) or
        b.coerceIn(0, 255)
}

/** Exact EPX / Scale2x pixel-art 2x expansion. */
internal fun scaleEpx2x(source: PixelImage): PixelImage {
    val outW = source.width * 2
    val outH = source.height * 2
    val out = ByteArray(outW * outH * 4)

    for (y in 0 until source.height) {
        for (x in 0 until source.width) {
            val p = readArgb(source, x, y)
            val b = readArgb(source, x, y - 1)
            val d = readArgb(source, x - 1, y)
            val f = readArgb(source, x + 1, y)
            val h = readArgb(source, x, y + 1)

            val e0: Int
            val e1: Int
            val e2: Int
            val e3: Int
            if (b != h && d != f) {
                e0 = if (d == b) d else p
                e1 = if (b == f) f else p
                e2 = if (d == h) d else p
                e3 = if (h == f) f else p
            } else {
                e0 = p
                e1 = p
                e2 = p
                e3 = p
            }

            val ox = x * 2
            val oy = y * 2
            writeArgb(out, outW, ox, oy, e0)
            writeArgb(out, outW, ox + 1, oy, e1)
            writeArgb(out, outW, ox, oy + 1, e2)
            writeArgb(out, outW, ox + 1, oy + 1, e3)
        }
    }
    return PixelImage(outW, outH, out, source.hasAlpha)
}

private fun yuvDifferent(c1: Int, c2: Int): Boolean {
    if (c1 == c2) return false
    val a1 = (c1 ushr 24) and 0xFF
    val a2 = (c2 ushr 24) and 0xFF
    if (abs(a1 - a2) > 48) return true
    val dr = ((c1 ushr 16) and 0xFF) - ((c2 ushr 16) and 0xFF)
    val dg = ((c1 ushr 8) and 0xFF) - ((c2 ushr 8) and 0xFF)
    val db = (c1 and 0xFF) - (c2 and 0xFF)
    val dy = abs(0.299 * dr + 0.587 * dg + 0.114 * db)
    val du = abs(-0.169 * dr - 0.331 * dg + 0.500 * db)
    val dv = abs(0.500 * dr - 0.419 * dg - 0.081 * db)
    return dy > 48.0 || du > 7.0 || dv > 6.0
}

/**
 * HQx (2x / 3x / 4x) YUV-threshold edge-aware pixel-art scaler.
 * Uses the 8-neighbor YUV similarity bitmask to bevel diagonal corners while keeping
 * flat pixel-art regions sharp and unblended.
 */
internal fun scaleHqx(source: PixelImage, factor: Int): PixelImage {
    val outW = source.width * factor
    val outH = source.height * factor
    val out = ByteArray(outW * outH * 4)

    for (y in 0 until source.height) {
        for (x in 0 until source.width) {
            val c = readArgb(source, x, y)
            val nw = readArgb(source, x - 1, y - 1)
            val n = readArgb(source, x, y - 1)
            val ne = readArgb(source, x + 1, y - 1)
            val w = readArgb(source, x - 1, y)
            val e = readArgb(source, x + 1, y)
            val sw = readArgb(source, x - 1, y + 1)
            val s = readArgb(source, x, y + 1)
            val se = readArgb(source, x + 1, y + 1)

            val eqNW = !yuvDifferent(c, nw)
            val eqN = !yuvDifferent(c, n)
            val eqNE = !yuvDifferent(c, ne)
            val eqW = !yuvDifferent(c, w)
            val eqE = !yuvDifferent(c, e)
            val eqSW = !yuvDifferent(c, sw)
            val eqS = !yuvDifferent(c, s)
            val eqSE = !yuvDifferent(c, se)

            // Classic HQx corner blend weights per quadrant
            val nwBlend = when {
                !yuvDifferent(n, w) && !eqN && !eqW -> blendArgb(n, w, 1, 1)
                eqN && eqW && !eqNW -> blendArgb(c, nw, 3, 1)
                !yuvDifferent(n, w) && (eqNE || eqSW) -> blendArgb(c, n, 1, 3)
                else -> c
            }
            val neBlend = when {
                !yuvDifferent(n, e) && !eqN && !eqE -> blendArgb(n, e, 1, 1)
                eqN && eqE && !eqNE -> blendArgb(c, ne, 3, 1)
                !yuvDifferent(n, e) && (eqNW || eqSE) -> blendArgb(c, n, 1, 3)
                else -> c
            }
            val swBlend = when {
                !yuvDifferent(s, w) && !eqS && !eqW -> blendArgb(s, w, 1, 1)
                eqS && eqW && !eqSW -> blendArgb(c, sw, 3, 1)
                !yuvDifferent(s, w) && (eqNW || eqSE) -> blendArgb(c, s, 1, 3)
                else -> c
            }
            val seBlend = when {
                !yuvDifferent(s, e) && !eqS && !eqE -> blendArgb(s, e, 1, 1)
                eqS && eqE && !eqSE -> blendArgb(c, se, 3, 1)
                !yuvDifferent(s, e) && (eqNE || eqSW) -> blendArgb(c, s, 1, 3)
                else -> c
            }

            val ox = x * factor
            val oy = y * factor
            for (dy in 0 until factor) {
                val vMid = dy * 2 == factor - 1
                val top = dy * 2 < factor - 1
                for (dx in 0 until factor) {
                    val hMid = dx * 2 == factor - 1
                    val left = dx * 2 < factor - 1
                    val px = when {
                        factor == 2 -> when {
                            top && left -> nwBlend
                            top && !left -> neBlend
                            !top && left -> swBlend
                            else -> seBlend
                        }
                        vMid && hMid -> c
                        top && left -> if (dx == 0 && dy == 0) nwBlend else blendArgb(c, nwBlend, 1, 1)
                        top && !hMid && !left -> if (dx == factor - 1 && dy == 0) neBlend else blendArgb(c, neBlend, 1, 1)
                        !vMid && !top && left -> if (dx == 0 && dy == factor - 1) swBlend else blendArgb(c, swBlend, 1, 1)
                        !vMid && !top && !hMid && !left -> if (dx == factor - 1 && dy == factor - 1) seBlend else blendArgb(c, seBlend, 1, 1)
                        else -> c
                    }
                    writeArgb(out, outW, ox + dx, oy + dy, px)
                }
            }
        }
    }
    return PixelImage(outW, outH, out, source.hasAlpha)
}

private fun ycbcrDist(c1: Int, c2: Int): Double {
    if (c1 == c2) return 0.0
    val a1 = (c1 ushr 24) and 0xFF
    val a2 = (c2 ushr 24) and 0xFF
    val da = abs(a1 - a2).toDouble()
    val dr = (((c1 ushr 16) and 0xFF) - ((c2 ushr 16) and 0xFF)).toDouble()
    val dg = (((c1 ushr 8) and 0xFF) - ((c2 ushr 8) and 0xFF)).toDouble()
    val db = ((c1 and 0xFF) - (c2 and 0xFF)).toDouble()
    val y = 0.2627 * dr + 0.6780 * dg + 0.0593 * db
    val cb = (db - y) / 1.8814
    val cr = (dr - y) / 1.4746
    return sqrt(y * y + cb * cb + cr * cr) + da * 0.5
}

private fun colorEqXbrz(c1: Int, c2: Int): Boolean = ycbcrDist(c1, c2) < 30.0

/**
 * xBRZ (2x–6x) edge-directed pixel-art scaler with weighted YCbCr corner voting
 * and steep/shallow slope beveling across each `factor x factor` output block.
 */
internal fun scaleXbrz(source: PixelImage, factor: Int): PixelImage {
    val outW = source.width * factor
    val outH = source.height * factor
    val out = ByteArray(outW * outH * 4)

    val domThreshold = 3.6
    val steepThreshold = 2.2

    for (y in 0 until source.height) {
        for (x in 0 until source.width) {
            val e = readArgb(source, x, y)
            // 3x3 + outer stencil for 4-corner voting
            val b = readArgb(source, x, y - 1)
            val d = readArgb(source, x - 1, y)
            val f = readArgb(source, x + 1, y)
            val h = readArgb(source, x, y + 1)
            val a = readArgb(source, x - 1, y - 1)
            val c = readArgb(source, x + 1, y - 1)
            val g = readArgb(source, x - 1, y + 1)
            val i = readArgb(source, x + 1, y + 1)

            val ox = x * factor
            val oy = y * factor
            // Start with flat source color block.
            for (dy in 0 until factor) {
                for (dx in 0 until factor) {
                    writeArgb(out, outW, ox + dx, oy + dy, e)
                }
            }

            // Helper to apply xBRZ corner bevel on rotated local quadrant.
            fun applyCorner(
                nTop: Int,
                nSide: Int,
                nDiag: Int,
                nOppDiag: Int,
                nOppTop: Int,
                nOppSide: Int,
                flipX: Boolean,
                flipY: Boolean,
            ) {
                if (nTop == e || nSide == e) return
                val jg = ycbcrDist(nDiag, nOppTop) + ycbcrDist(nDiag, nOppSide) +
                    ycbcrDist(nOppDiag, nTop) + ycbcrDist(nOppDiag, nSide) +
                    4.0 * ycbcrDist(e, nTop)
                val fk = ycbcrDist(nTop, nSide) + ycbcrDist(nTop, nDiag) +
                    ycbcrDist(nSide, nDiag) + 4.0 * ycbcrDist(nTop, nSide)
                if (jg >= fk) return

                val doLine = !colorEqXbrz(nTop, nSide) && ycbcrDist(e, nTop) > 0.0 && ycbcrDist(e, nSide) > 0.0
                val blendColor = if (ycbcrDist(e, nTop) <= ycbcrDist(e, nSide)) nTop else nSide
                val fg = ycbcrDist(nSide, nDiag)
                val dg = ycbcrDist(nTop, nDiag)
                val isDominant = jg * domThreshold < fk

                val useSteep = fg * steepThreshold <= dg && !colorEqXbrz(nTop, nOppDiag)
                val useShallow = dg * steepThreshold <= fg && !colorEqXbrz(nSide, nOppDiag)

                val threshold = if (isDominant) factor * 0.65 else factor * 0.45
                for (dy in 0 until factor) {
                    for (dx in 0 until factor) {
                        val dist = when {
                            useSteep && !useShallow -> dx * 2.0 + dy * 1.0
                            useShallow && !useSteep -> dx * 1.0 + dy * 2.0
                            else -> (dx + dy).toDouble()
                        }
                        val edgeDelta = threshold - dist
                        if (edgeDelta > -0.5) {
                            val alphaW = when {
                                edgeDelta >= 0.5 -> 255
                                !doLine && isDominant -> 255
                                else -> ((edgeDelta + 0.5) * 255.0).toInt().coerceIn(0, 255)
                            }
                            val px = if (alphaW >= 255) blendColor else blendArgb(e, blendColor, 255 - alphaW, alphaW)
                            val tx = if (flipX) factor - 1 - dx else dx
                            val ty = if (flipY) factor - 1 - dy else dy
                            writeArgb(out, outW, ox + tx, oy + ty, px)
                        }
                    }
                }
            }

            // Bottom-right, bottom-left, top-right, top-left corners
            applyCorner(f, h, i, a, d, b, flipX = true, flipY = true)
            applyCorner(h, d, g, c, b, f, flipX = false, flipY = true)
            applyCorner(b, f, c, g, h, d, flipX = true, flipY = false)
            applyCorner(d, b, a, i, f, h, flipX = false, flipY = false)
        }
    }
    return PixelImage(outW, outH, out, source.hasAlpha)
}
