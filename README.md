# resamplers (`net.hordeslop.resamplers`)

A fast, zero-dependency Kotlin Multiplatform library for high-quality 2D image resampling, content-adaptive scaling, and pixel-art magnification across **Android**, **JVM**, **iOS**, and **Web (Wasm)**.

All continuous filtering algorithms execute in **premultiplied linear RGB** to eliminate dark fringing and edge halos around transparent pixels, ensuring bit-exact and visually pristine results across all platforms.

---

## Features

- **Zero Runtime Dependencies**: Written entirely in pure Kotlin stdlib. No AWT, Android SDK, or native C/C++ libraries required.
- **100% Platform Portable**: Targets Kotlin Multiplatform (`jvm`, `android`, `iosArm64`, `iosSimulatorArm64`, `wasmJs`, `linuxX64`, `macosArm64`, `mingwX64`).
- **Color & Alpha Accuracy**: Full sRGB gamma transfer function conversion to linear space with alpha premultiplication before resampling, avoiding gamma darkening and alpha bleed.
- **12 Resampling & Scaling Filters**:
  - **Point & Linear**: Nearest Neighbor, Bilinear.
  - **Bicubic Splines**: Catmull-Rom ($B=0, C=0.5$), Mitchell-Netravali ($B=1/3, C=1/3$).
  - **Windowed Sinc**: Lanczos-2, Lanczos-3.
  - **Halo-Minimized (Robidoux)**:
    - **NoHalo**: Robidoux cubic with Locally Bounded Bicubic (LBB) clamping envelope to eradicate ringing.
    - **LoHalo**: Elliptical Weighted Average (EWA) Robidoux filter for sharp, low-aliasing reconstruction.
  - **Pixel-Art Magnification**:
    - **EPX / Scale2x**: Classic 2x pattern-matching pixel-art magnifier.
    - **HQx**: 2x, 3x, and 4x YUV color-threshold edge-aware scaler.
    - **xBRZ**: 2x, 3x, 4x, 5x, and 6x rule-based scaler with weighted YCbCr corner voting and multi-angle slope beveling.
  - **Edge-Directed**:
    - **NEDI**: New Edge-Directed Interpolation using 4-directional gradient tensors to track anisotropic edges.
- **Flexible Data Input**: Resample clean `PixelImage` structures or operate directly on raw packed RGBA `ByteArray` slices.

---

## Supported Algorithms

| Filter | Identifier | Category | Supported Scales | Description |
|---|---|---|---|---|
| Nearest Neighbor | `ResampleFilter.NEAREST` | Point | Arbitrary | Fast box/point sampling. |
| Bilinear | `ResampleFilter.BILINEAR` | Convolution | Arbitrary | First-order tent filter. |
| Bicubic (Catmull-Rom) | `ResampleFilter.BICUBIC_CATMULL_ROM` | Convolution | Arbitrary | Keys cubic spline ($B=0, C=0.5$). |
| Bicubic (Mitchell-Netravali) | `ResampleFilter.BICUBIC_MITCHELL_NETRAVALI` | Convolution | Arbitrary | Optimized balance between blur and ringing ($B=1/3, C=1/3$). |
| Lanczos-2 | `ResampleFilter.LANCZOS2` | Windowed Sinc | Arbitrary | 2-lobe windowed sinc filter. |
| Lanczos-3 | `ResampleFilter.LANCZOS3` | Windowed Sinc | Arbitrary | 3-lobe windowed sinc filter for maximum detail preservation. |
| NoHalo | `ResampleFilter.NOHALO` | Minimised Ringing | Arbitrary | Robidoux spline clamped to the local $2 \times 2$ bilinear envelope. |
| LoHalo (EWA) | `ResampleFilter.LOHALO` | Elliptical EWA | Arbitrary | 2D Elliptical Weighted Average Robidoux filter. |
| EPX (Scale2x) | `ResampleFilter.EPX` | Pixel Art | 2x | Pattern-matching pixel art scaler. |
| HQx | `ResampleFilter.HQX` | Pixel Art | 2x, 3x, 4x | YUV-threshold edge detection with corner smoothing. |
| xBRZ | `ResampleFilter.XBRZ` | Pixel Art | 2x, 3x, 4x, 5x, 6x | Multi-angle slope detection with YCbCr corner voting. |
| NEDI | `ResampleFilter.EDGE_DIRECTED_INTERPOLATION` | Edge-Directed | Arbitrary | New Edge-Directed Interpolation via local gradient tensors. |

---

## Installation (GitHub Packages)

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/horndogcop/resamplers")
            credentials {
                username = providers.gradleProperty("gpr.user").orNull ?: System.getenv("GITHUB_ACTOR")
                password = providers.gradleProperty("gpr.key").orNull ?: System.getenv("GITHUB_TOKEN")
            }
        }
        mavenCentral()
    }
}

// build.gradle.kts
dependencies {
    implementation("net.hordeslop:resamplers:0.1.0")
}
```

---

## Quick Start

### Kotlin

```kotlin
import net.hordeslop.resamplers.PixelImage
import net.hordeslop.resamplers.ResampleFilter
import net.hordeslop.resamplers.Resamplers

// Resample a PixelImage buffer
val image = PixelImage(width = 64, height = 64, rgba = rawRgbaBytes, hasAlpha = true)
val upscaled = Resamplers.resize(
    source = image,
    targetWidth = 256,
    targetHeight = 256,
    filter = ResampleFilter.XBRZ,
    pixelArtScale = 4
)

// Or resample raw RGBA byte arrays directly
val outBytes = Resamplers.resizeRgba(
    rgba = rawRgbaBytes,
    width = 64,
    height = 64,
    targetWidth = 128,
    targetHeight = 128,
    filter = ResampleFilter.LOHALO,
    hasAlpha = true
)
```

### Exact Pixel-Art Scaling

```kotlin
// Exact integer magnification without intermediate reconciliation
val exactSprite = Resamplers.scaleExactPixelArt(
    source = image,
    filter = ResampleFilter.XBRZ,
    scale = 3 // 3x expansion -> 192x192
)
```

---

## Credits & References

The algorithms implemented in this library are based on the work of computer vision, graphics, and emulation researchers:

- **Robidoux & NoHalo / LoHalo**:
  - Nicolas Robidoux, Chantal Racette, Adam Turcotte, Anthony Thyssen. *Resampling Filters in ImageMagick and GIMP*.
  - Nicolas Robidoux. *Locally Bounded Bicubic (LBB) Envelope Principle*.
- **Mitchell & Netravali**:
  - Don P. Mitchell and Arun N. Netravali. *Reconstruction Filters in Computer Graphics*, ACM SIGGRAPH 1988.
- **EPX / Scale2x**:
  - Eric Johnston (LucasArts, 1992) for SCUMM engine games.
  - Andrea Mazzoleni for AdvanceMAME Scale2x.
- **HQx**:
  - Maxim Stepin. *High Quality Scale 2x, 3x, 4x Pixel Art Filters*.
- **xBR / xBRZ**:
  - Hylian (Hyllian) for the original xBR filter.
  - Zenju for xBRZ rule-based scaling, YCbCr corner weighting, and multi-angle edge blending.
- **NEDI**:
  - Xin Li and Michael T. Orchard. *New Edge-Directed Interpolation*, IEEE Transactions on Image Processing, 2001.

---

## License

Dual-licensed under either:

- **Apache License, Version 2.0** (`SPDX-License-Identifier: Apache-2.0`)
- **The Unlicense** (`SPDX-License-Identifier: Unlicense`)

You may choose to use this library under the terms of either license.
