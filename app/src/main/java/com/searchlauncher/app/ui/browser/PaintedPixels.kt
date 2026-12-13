package com.searchlauncher.app.ui.browser

import kotlin.math.abs

/**
 * Tells a frame that shows a page apart from an empty one, from a grid of sampled pixels.
 *
 * Gecko can draw a page again without telling us (no first-contentful-paint after it reset its
 * paint status). The tab's preview then stays over a live page: users saw a frozen picture with one
 * scrollable row of pixels below it, where the 540px-wide preview, scaled to the screen's width,
 * fell a pixel or two short of the view's height. Looking at what the compositor actually shows
 * settles whether the cover can go. A frame of a single colour (an unpainted surface, the clear
 * colour, a blank page) is not taken as content, so a page that really is not drawing keeps its
 * cover and goes on to the not-responding handling.
 */
internal object PaintedPixels {
  /** Samples per side of the grid. */
  const val GRID = 24

  /** Per-channel difference that counts as another colour, above scaling and dithering noise. */
  private const val TOLERANCE = 24

  /** Share of samples that must differ from the most common colour to count as content. */
  private const val MIN_OTHER_SHARE = 0.01

  /**
   * Whether the [width] by [height] frame shows more than a single flat colour. [pixelAt] returns
   * an ARGB colour; it is only asked for [GRID] by [GRID] points.
   */
  fun showsContent(width: Int, height: Int, pixelAt: (x: Int, y: Int) -> Int): Boolean {
    if (width <= 0 || height <= 0) return false
    val samples = IntArray(GRID * GRID)
    var i = 0
    for (row in 0 until GRID) {
      val y = ((row + 0.5) * height / GRID).toInt().coerceIn(0, height - 1)
      for (column in 0 until GRID) {
        val x = ((column + 0.5) * width / GRID).toInt().coerceIn(0, width - 1)
        samples[i++] = pixelAt(x, y)
      }
    }
    return showsContent(samples)
  }

  /** As above, for colours already sampled. */
  fun showsContent(samples: IntArray): Boolean {
    if (samples.isEmpty()) return false
    // Most common colour, bucketed so that near-identical shades count together.
    val counts = HashMap<Int, Int>()
    var dominantBucket = 0
    var dominantCount = 0
    for (color in samples) {
      val bucket = color and 0x00F0F0F0
      val count = (counts[bucket] ?: 0) + 1
      counts[bucket] = count
      if (count > dominantCount) {
        dominantCount = count
        dominantBucket = bucket
      }
    }
    val dominant = samples.first { it and 0x00F0F0F0 == dominantBucket }
    val others = samples.count { differs(it, dominant) }
    return others >= maxOf(2, (samples.size * MIN_OTHER_SHARE).toInt())
  }

  private fun differs(a: Int, b: Int): Boolean =
    abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > TOLERANCE ||
      abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > TOLERANCE ||
      abs((a and 0xFF) - (b and 0xFF)) > TOLERANCE
}
