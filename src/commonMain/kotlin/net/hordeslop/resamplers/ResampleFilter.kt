// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

/**
 * Supported 2D image resampling and scaling algorithms.
 *
 * @property displayName Human-readable name of the filter.
 * @property isPixelArt Whether this filter is a pattern-matching pixel-art scaler.
 * @property supportedFactors Fixed integer scaling factors supported natively by this filter.
 */
enum class ResampleFilter(
    val displayName: String,
    val isPixelArt: Boolean = false,
    val supportedFactors: List<Int> = emptyList(),
) {
    /** Fast nearest-neighbor box sampling. */
    NEAREST("Nearest Neighbor", isPixelArt = true),

    /** 2-tap first-order piecewise linear tent filter. */
    BILINEAR("Bilinear"),

    /** 4-tap Keys cubic spline with Catmull-Rom parameterization (B=0, C=0.5). */
    BICUBIC_CATMULL_ROM("Bicubic (Catmull-Rom)"),

    /** 4-tap Keys cubic spline optimized by Mitchell and Netravali (B=1/3, C=1/3). */
    BICUBIC_MITCHELL_NETRAVALI("Bicubic (Mitchell-Netravali)"),

    /** 2-lobe windowed sinc filter. */
    LANCZOS2("Lanczos-2"),

    /** 3-lobe windowed sinc filter offering optimal sharp reconstruction. */
    LANCZOS3("Lanczos-3"),

    /** Robidoux cubic spline clamped to the local 2x2 bilinear envelope (NoHalo). */
    NOHALO("NoHalo (Robidoux)"),

    /** Elliptical Weighted Average (EWA) Robidoux filter for low-aliasing reconstruction. */
    LOHALO("LoHalo (Robidoux EWA)"),

    /** Classic 2x pattern-matching pixel-art magnifier (Scale2x). */
    EPX("EPX (Scale2x)", isPixelArt = true, supportedFactors = listOf(2)),

    /** HQx edge-aware pixel-art scaler with YUV color thresholding. */
    HQX("HQx", isPixelArt = true, supportedFactors = listOf(2, 3, 4)),

    /** xBRZ rule-based scaler with weighted YCbCr corner voting and multi-angle edge blending. */
    XBRZ("xBRZ", isPixelArt = true, supportedFactors = listOf(2, 3, 4, 5, 6)),

    /** New Edge-Directed Interpolation (NEDI) using 4-directional gradient tensors. */
    EDGE_DIRECTED_INTERPOLATION("Edge-Directed Interpolation (NEDI)"),
}
