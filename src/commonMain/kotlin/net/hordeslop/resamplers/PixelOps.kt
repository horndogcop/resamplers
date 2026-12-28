// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin RGBA pixel, index clamping, and color-space helpers for resampling algorithms.
 * All continuous resamplers convert sRGB to linear RGB before filtering and convert back
 * via high-precision lookup tables to ensure gamma-correct interpolation without dark halos.
 */
internal object PixelOps {
    private const val SRGB_LINEAR_THRESHOLD = 0.04045
    private const val LINEAR_SRGB_THRESHOLD = 0.0031308
    private const val BYTE_SCALE = 255.0

    private val srgbToLinearLut: FloatArray = FloatArray(256) { i ->
        val c = i / BYTE_SCALE
        val linear = if (c <= SRGB_LINEAR_THRESHOLD) {
            c / 12.92
        } else {
            ((c + 0.055) / 1.055).pow(2.4)
        }
        linear.toFloat()
    }

    private const val LINEAR_LUT_SIZE = 4096

    private val linearToSrgbLut: ByteArray = ByteArray(LINEAR_LUT_SIZE + 1) { i ->
        val c = i.toDouble() / LINEAR_LUT_SIZE.toDouble()
        val srgb = if (c <= LINEAR_SRGB_THRESHOLD) {
            c * 12.92
        } else {
            1.055 * c.pow(1.0 / 2.4) - 0.055
        }
        clampByte(srgb.toFloat())
    }

    fun offset(x: Int, y: Int, width: Int): Int = (y * width + x) * 4

    fun byteToInt(value: Byte): Int = value.toInt() and 0xFF

    fun clampByte(value: Float): Byte =
        (value.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()

    fun clampIntToByte(value: Int): Byte = value.coerceIn(0, 255).toByte()

    fun srgbToLinear(byteValue: Byte): Float = srgbToLinearLut[byteToInt(byteValue)]

    fun linearToSrgb(linearValue: Float): Byte {
        val idx = (linearValue.coerceIn(0f, 1f) * LINEAR_LUT_SIZE).roundToInt()
        return linearToSrgbLut[idx]
    }

    /** Reflects an out-of-bounds index cleanly into [0, size - 1] without repeating the edge pixel. */
    fun mirrorIndex(index: Int, size: Int): Int {
        if (size <= 1) return 0
        var idx = index
        while (idx < 0 || idx >= size) {
            idx = if (idx < 0) -idx - 1 else (2 * size - 1) - idx
        }
        return idx
    }
}
