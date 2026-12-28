// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

/**
 * Main public entry point for 2D image resampling, content-adaptive scaling, and pixel-art magnification.
 *
 * All continuous filtering algorithms run in premultiplied linear RGB to eliminate edge fringing
 * and dark halos around semi-transparent pixels, ensuring identical and mathematically rigorous
 * output across all platforms.
 */
object Resamplers {

    /**
     * Resizes [source] to `[targetWidth] x [targetHeight]` using [filter].
     *
     * For fixed-factor pixel-art filters ([ResampleFilter.EPX], [ResampleFilter.HQX], [ResampleFilter.XBRZ]),
     * [pixelArtScale] determines the integer expansion factor (clamped to the filter's supported range),
     * and [reconcileFilter] performs any secondary adjustment only when the requested target dimensions
     * differ from the integer-scaled dimensions.
     */
    fun resize(
        source: PixelImage,
        targetWidth: Int,
        targetHeight: Int,
        filter: ResampleFilter,
        pixelArtScale: Int = 2,
        reconcileFilter: ResampleFilter = ResampleFilter.BICUBIC_CATMULL_ROM,
    ): PixelImage {
        require(targetWidth > 0 && targetHeight > 0) {
            "Target dimensions must be positive, got ${targetWidth}x$targetHeight"
        }
        if (source.width == targetWidth && source.height == targetHeight) {
            return source.copy(rgba = source.rgba.copyOf())
        }

        return when (filter) {
            ResampleFilter.NEAREST -> resizeNearest(source, targetWidth, targetHeight)
            ResampleFilter.BILINEAR -> resizeSeparable(source, targetWidth, targetHeight, 1.0, ::bilinearWeight)
            ResampleFilter.BICUBIC_CATMULL_ROM -> resizeSeparable(source, targetWidth, targetHeight, 2.0) { x ->
                keysCubic(x, 0.0, 0.5)
            }
            ResampleFilter.BICUBIC_MITCHELL_NETRAVALI -> resizeSeparable(source, targetWidth, targetHeight, 2.0) { x ->
                keysCubic(x, MITCHELL_B, MITCHELL_C)
            }
            ResampleFilter.LANCZOS2 -> resizeSeparable(source, targetWidth, targetHeight, 2.0) { x ->
                lanczos(x, 2.0)
            }
            ResampleFilter.LANCZOS3 -> resizeSeparable(source, targetWidth, targetHeight, 3.0) { x ->
                lanczos(x, 3.0)
            }
            ResampleFilter.NOHALO -> resizeNoHalo(source, targetWidth, targetHeight)
            ResampleFilter.LOHALO -> resizeLoHaloEwa(source, targetWidth, targetHeight)
            ResampleFilter.EPX -> resizePixelArt(source, targetWidth, targetHeight, reconcileFilter, ::scaleEpx2x)
            ResampleFilter.HQX -> {
                val factor = pixelArtScale.coerceIn(2, 4)
                resizePixelArt(source, targetWidth, targetHeight, reconcileFilter) { img ->
                    scaleHqx(img, factor)
                }
            }
            ResampleFilter.XBRZ -> {
                val factor = pixelArtScale.coerceIn(2, 6)
                resizePixelArt(source, targetWidth, targetHeight, reconcileFilter) { img ->
                    scaleXbrz(img, factor)
                }
            }
            ResampleFilter.EDGE_DIRECTED_INTERPOLATION -> resizeNedi(source, targetWidth, targetHeight)
        }
    }

    /**
     * Exact integer pixel-art scaling helper for discrete 2x-6x upscaling passes.
     */
    fun scaleExactPixelArt(
        source: PixelImage,
        filter: ResampleFilter,
        scale: Int,
    ): PixelImage = when (filter) {
        ResampleFilter.EPX -> scaleEpx2x(source)
        ResampleFilter.HQX -> scaleHqx(source, scale.coerceIn(2, 4))
        ResampleFilter.XBRZ -> scaleXbrz(source, scale.coerceIn(2, 6))
        ResampleFilter.NEAREST -> resizeNearest(source, source.width * scale.coerceAtLeast(1), source.height * scale.coerceAtLeast(1))
        else -> resize(source, source.width * scale.coerceAtLeast(1), source.height * scale.coerceAtLeast(1), filter)
    }

    /**
     * Resizes a raw packed RGBA [ByteArray] buffer directly and returns a new packed RGBA [ByteArray].
     */
    fun resizeRgba(
        rgba: ByteArray,
        width: Int,
        height: Int,
        targetWidth: Int,
        targetHeight: Int,
        filter: ResampleFilter,
        pixelArtScale: Int = 2,
        reconcileFilter: ResampleFilter = ResampleFilter.BICUBIC_CATMULL_ROM,
        hasAlpha: Boolean = true,
    ): ByteArray {
        val input = PixelImage(width = width, height = height, rgba = rgba, hasAlpha = hasAlpha)
        val output = resize(
            source = input,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            filter = filter,
            pixelArtScale = pixelArtScale,
            reconcileFilter = reconcileFilter,
        )
        return output.rgba
    }
}

/** Idiomatic Kotlin extension to resize this [PixelImage]. */
fun PixelImage.resize(
    targetWidth: Int,
    targetHeight: Int,
    filter: ResampleFilter,
    pixelArtScale: Int = 2,
    reconcileFilter: ResampleFilter = ResampleFilter.BICUBIC_CATMULL_ROM,
): PixelImage = Resamplers.resize(this, targetWidth, targetHeight, filter, pixelArtScale, reconcileFilter)

/** Idiomatic Kotlin extension to scale this [PixelImage] by an exact integer factor. */
fun PixelImage.scaleExactPixelArt(
    filter: ResampleFilter,
    scale: Int,
): PixelImage = Resamplers.scaleExactPixelArt(this, filter, scale)
