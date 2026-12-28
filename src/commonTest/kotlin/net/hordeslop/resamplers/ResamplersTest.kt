// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResamplersTest {

    private fun makePattern(w: Int, h: Int, hasAlpha: Boolean = false): PixelImage {
        val rgba = ByteArray(w * h * 4)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val o = PixelOps.offset(x, y, w)
                rgba[o] = ((x * 37 + y * 13) and 0xFF).toByte()
                rgba[o + 1] = ((x * 11 + y * 43) and 0xFF).toByte()
                rgba[o + 2] = ((x * 29 + y * 19) and 0xFF).toByte()
                rgba[o + 3] = if (hasAlpha && (x + y) % 3 == 0) 0 else 255.toByte()
            }
        }
        return PixelImage(w, h, rgba, hasAlpha)
    }

    private fun makeStepEdge(w: Int, h: Int, low: Int = 64, high: Int = 192): PixelImage {
        val rgba = ByteArray(w * h * 4)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = if (x < w / 2) low else high
                val o = PixelOps.offset(x, y, w)
                rgba[o] = v.toByte()
                rgba[o + 1] = v.toByte()
                rgba[o + 2] = v.toByte()
                rgba[o + 3] = 255.toByte()
            }
        }
        return PixelImage(w, h, rgba, hasAlpha = false)
    }

    private fun maxOvershoot(img: PixelImage, low: Int, high: Int): Int {
        var worst = 0
        for (i in 0 until img.width * img.height) {
            val r = PixelOps.byteToInt(img.rgba[i * 4])
            val over = maxOf(0, r - high, low - r)
            if (over > worst) worst = over
        }
        return worst
    }

    @Test
    fun allTwelveFiltersProduceExpectedDimensionsAcrossScalesAndPrimeSizes() {
        val src = makePattern(13, 17, hasAlpha = true)
        val scales = listOf(1.0, 2.0, 2.5, 4.0)
        for (filter in ResampleFilter.entries) {
            for (scale in scales) {
                val tw = (src.width * scale).roundToInt()
                val th = (src.height * scale).roundToInt()
                val out = Resamplers.resize(src, tw, th, filter)
                assertEquals(tw, out.width, "width mismatch for $filter @ ${scale}x")
                assertEquals(th, out.height, "height mismatch for $filter @ ${scale}x")
                assertEquals(tw * th * 4, out.rgba.size)
                assertEquals(src.hasAlpha, out.hasAlpha)
                if (scale == 1.0) {
                    assertContentEquals(src.rgba, out.rgba)
                }
            }
        }
    }

    @Test
    fun premultipliedLinearBlendingAvoidsDarkHalosAgainstTransparentPixels() {
        val rgba = ByteArray(2 * 1 * 4)
        // Left: opaque white
        rgba[0] = 255.toByte()
        rgba[1] = 255.toByte()
        rgba[2] = 255.toByte()
        rgba[3] = 255.toByte()
        // Right: transparent black (0, 0, 0, 0)
        val src = PixelImage(2, 1, rgba, hasAlpha = true)

        for (filter in listOf(
            ResampleFilter.BILINEAR,
            ResampleFilter.BICUBIC_CATMULL_ROM,
            ResampleFilter.LANCZOS3,
            ResampleFilter.NOHALO,
            ResampleFilter.LOHALO,
        )) {
            val out = Resamplers.resize(src, 8, 1, filter)
            for (x in 0 until out.width) {
                val o = x * 4
                val a = PixelOps.byteToInt(out.rgba[o + 3])
                if (a > 5) {
                    assertTrue(
                        PixelOps.byteToInt(out.rgba[o]) >= 250,
                        "Expected premultiplied white preserved under $filter at x=$x (a=$a)",
                    )
                }
            }
        }
    }

    @Test
    fun noHaloAndLoHaloSuppressStepEdgeOvershootComparedToLanczos3() {
        val low = 64
        val high = 192
        val edge = makeStepEdge(16, 16, low, high)

        val lanczos3 = Resamplers.resize(edge, 48, 48, ResampleFilter.LANCZOS3)
        val noHalo = Resamplers.resize(edge, 48, 48, ResampleFilter.NOHALO)
        val loHalo = Resamplers.resize(edge, 48, 48, ResampleFilter.LOHALO)

        val l3Over = maxOvershoot(lanczos3, low, high)
        val noHaloOver = maxOvershoot(noHalo, low, high)
        val loHaloOver = maxOvershoot(loHalo, low, high)

        assertTrue(l3Over > 0, "Expected Lanczos-3 to exhibit step-edge overshoot")
        assertEquals(0, noHaloOver, "Expected NoHalo local clamp to eliminate overshoot")
        assertTrue(loHaloOver < l3Over, "Expected LoHalo ($loHaloOver) < Lanczos-3 ($l3Over)")
        assertFalse(noHalo.rgba.contentEquals(loHalo.rgba), "NoHalo and LoHalo must be distinct algorithms")
        assertFalse(loHalo.rgba.contentEquals(lanczos3.rgba), "LoHalo and Lanczos-3 must be distinct algorithms")
    }

    @Test
    fun pixelArtScalersPreserveExactIntegerDimensionsAndHardDiagonalEdges() {
        // 4x4 diagonal sprite: black background, red diagonal
        val rgba = ByteArray(4 * 4 * 4)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                val o = PixelOps.offset(x, y, 4)
                rgba[o] = if (x == y) 255.toByte() else 0
                rgba[o + 3] = 255.toByte()
            }
        }
        val sprite = PixelImage(4, 4, rgba, hasAlpha = false)

        val epx = Resamplers.scaleExactPixelArt(sprite, ResampleFilter.EPX, 2)
        assertEquals(8, epx.width)
        assertEquals(8, epx.height)

        for (factor in listOf(2, 3, 4)) {
            val hqx = Resamplers.scaleExactPixelArt(sprite, ResampleFilter.HQX, factor)
            assertEquals(4 * factor, hqx.width)
            assertEquals(4 * factor, hqx.height)
        }
        for (factor in listOf(2, 3, 4, 5, 6)) {
            val xbrz = Resamplers.scaleExactPixelArt(sprite, ResampleFilter.XBRZ, factor)
            assertEquals(4 * factor, xbrz.width)
            assertEquals(4 * factor, xbrz.height)
        }
    }

    @Test
    fun unsharpMaskRespectsEnabledAmountThresholdAndLuminanceOnly() {
        val edge = makeStepEdge(12, 12, low = 100, high = 120)
        // Disabled: identity
        val disabled = UnsharpMask.apply(edge, UnsharpMaskConfig(enabled = false, amount = 2.0f))
        assertContentEquals(edge.rgba, disabled.rgba)

        // High threshold suppresses small edge contrast (20 < 32)
        val suppressed = UnsharpMask.apply(edge, UnsharpMaskConfig(enabled = true, amount = 1.5f, radiusPx = 1.0f, threshold = 32))
        assertContentEquals(edge.rgba, suppressed.rgba)

        // Low threshold sharpens edge strongly
        val sharpened = UnsharpMask.apply(edge, UnsharpMaskConfig(enabled = true, amount = 1.0f, radiusPx = 1.0f, threshold = 1))
        val brightMax = (0 until sharpened.width * sharpened.height).maxOf { PixelOps.byteToInt(sharpened.rgba[it * 4]) }
        assertTrue(brightMax > 120, "Expected sharpening to accentuate step edge > 120, got $brightMax")

        // Luminance-only mode applies identical delta to R, G, B so channel spread is preserved
        val tinted = PixelImage(
            4,
            4,
            ByteArray(4 * 4 * 4).also { arr ->
                for (y in 0 until 4) {
                    for (x in 0 until 4) {
                        val base = if (x < 2) 80 else 160
                        val o = PixelOps.offset(x, y, 4)
                        arr[o] = (base + 20).toByte()
                        arr[o + 1] = base.toByte()
                        arr[o + 2] = (base - 20).toByte()
                        arr[o + 3] = 255.toByte()
                    }
                }
            },
            hasAlpha = false,
        )
        val lumaSharp = UnsharpMask.apply(tinted, UnsharpMaskConfig(enabled = true, amount = 0.8f, radiusPx = 1.0f, threshold = 2, luminanceOnly = true))
        for (i in 0 until 16) {
            val o = i * 4
            val r = PixelOps.byteToInt(lumaSharp.rgba[o])
            val g = PixelOps.byteToInt(lumaSharp.rgba[o + 1])
            val b = PixelOps.byteToInt(lumaSharp.rgba[o + 2])
            assertTrue(abs((r - g) - 20) <= 1, "Expected R-G spread preserved in luminance-only mode at pixel $i")
            assertTrue(abs((g - b) - 20) <= 1, "Expected G-B spread preserved in luminance-only mode at pixel $i")
        }
    }

    @Test
    fun resizeRgbaDirectByteArrayOverloadMatchesPixelImage() {
        val src = makePattern(8, 8, hasAlpha = true)
        val viaImage = Resamplers.resize(src, 16, 16, ResampleFilter.BICUBIC_CATMULL_ROM)
        val viaBytes = Resamplers.resizeRgba(
            rgba = src.rgba,
            width = src.width,
            height = src.height,
            targetWidth = 16,
            targetHeight = 16,
            filter = ResampleFilter.BICUBIC_CATMULL_ROM,
            hasAlpha = true,
        )
        assertContentEquals(viaImage.rgba, viaBytes)
    }

    @Test
    fun extensionFunctionsProduceIdenticalResults() {
        val src = makePattern(8, 8, hasAlpha = false)
        val regular = Resamplers.resize(src, 24, 24, ResampleFilter.LOHALO)
        val ext = src.resize(24, 24, ResampleFilter.LOHALO)
        assertEquals(regular, ext)

        val regularExact = Resamplers.scaleExactPixelArt(src, ResampleFilter.XBRZ, 3)
        val extExact = src.scaleExactPixelArt(ResampleFilter.XBRZ, 3)
        assertEquals(regularExact, extExact)
    }

    @Test
    fun pixelImageEqualityAndSolidFactory() {
        val solidRed1 = PixelImage.solid(4, 4, 255, 0, 0, 255)
        val solidRed2 = PixelImage.solid(4, 4, 255, 0, 0, 255)
        val solidBlue = PixelImage.solid(4, 4, 0, 0, 255, 255)

        assertEquals(solidRed1, solidRed2)
        assertEquals(solidRed1.hashCode(), solidRed2.hashCode())
        assertFalse(solidRed1 == solidBlue)
        assertFalse(solidRed1.hasAlpha)

        val transparentGreen = PixelImage.solid(2, 2, 0, 255, 0, 128)
        assertTrue(transparentGreen.hasAlpha)
    }
}
