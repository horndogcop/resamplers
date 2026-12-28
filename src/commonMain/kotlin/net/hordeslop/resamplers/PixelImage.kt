// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.resamplers

/**
 * Platform-independent, immutable 2D image buffer holding uncompressed RGBA pixel data.
 *
 * @property width Horizontal image dimension in pixels (must be > 0).
 * @property height Vertical image dimension in pixels (must be > 0).
 * @property rgba Packed 8-bit RGBA byte array of length at least `width * height * 4`.
 * @property hasAlpha Whether the image buffer uses or contains non-opaque alpha values.
 */
data class PixelImage(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val hasAlpha: Boolean = true,
) {
    init {
        require(width > 0) { "width must be positive, got $width" }
        require(height > 0) { "height must be positive, got $height" }
        val requiredBytes = width * height * 4
        require(rgba.size >= requiredBytes) {
            "rgba byte array size (${rgba.size}) must be at least $requiredBytes for ${width}x${height} image"
        }
    }

    /** Returns a deep copy of this [PixelImage] with a cloned [rgba] array. */
    fun copy(
        width: Int = this.width,
        height: Int = this.height,
        rgba: ByteArray = this.rgba.copyOf(),
        hasAlpha: Boolean = this.hasAlpha,
    ): PixelImage = PixelImage(width, height, rgba, hasAlpha)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PixelImage) return false
        if (width != other.width || height != other.height || hasAlpha != other.hasAlpha) return false
        return rgba.contentEquals(other.rgba)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + hasAlpha.hashCode()
        result = 31 * result + rgba.contentHashCode()
        return result
    }

    companion object {
        /** Creates a solid-color [PixelImage] with dimensions [width] x [height]. */
        fun solid(width: Int, height: Int, r: Int, g: Int, b: Int, a: Int = 255): PixelImage {
            require(width > 0 && height > 0)
            val bytes = ByteArray(width * height * 4)
            val rb = (r and 0xFF).toByte()
            val gb = (g and 0xFF).toByte()
            val bb = (b and 0xFF).toByte()
            val ab = (a and 0xFF).toByte()
            for (i in 0 until width * height) {
                val o = i * 4
                bytes[o] = rb
                bytes[o + 1] = gb
                bytes[o + 2] = bb
                bytes[o + 3] = ab
            }
            return PixelImage(width, height, bytes, hasAlpha = a < 255)
        }
    }
}
