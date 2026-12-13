package com.searchlauncher.app.ui.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintedPixelsTest {
  private val white = 0xFFFFFFFF.toInt()
  private val nearWhite = 0xFFFAFBF9.toInt()
  private val black = 0xFF000000.toInt()

  @Test
  fun `a single flat colour is not content`() {
    assertFalse(PaintedPixels.showsContent(1200, 2195) { _, _ -> white })
  }

  @Test
  fun `slight shading of one colour is not content`() {
    assertFalse(
      PaintedPixels.showsContent(1200, 2195) { x, _ -> if (x % 2 == 0) white else nearWhite }
    )
  }

  @Test
  fun `text on a background is content`() {
    // Dark lines of "text" every 100 pixels down a white page.
    assertTrue(
      PaintedPixels.showsContent(1200, 2195) { _, y -> if (y % 100 < 30) black else white }
    )
  }

  @Test
  fun `a small picture on an otherwise blank page is content`() {
    assertTrue(
      PaintedPixels.showsContent(1200, 2195) { x, y ->
        if (x in 300..700 && y in 400..800) 0xFF3366CC.toInt() else white
      }
    )
  }

  @Test
  fun `one stray pixel is not content`() {
    val samples = IntArray(PaintedPixels.GRID * PaintedPixels.GRID) { white }
    samples[10] = black
    assertFalse(PaintedPixels.showsContent(samples))
  }

  @Test
  fun `an empty frame is not content`() {
    assertFalse(PaintedPixels.showsContent(0, 0) { _, _ -> black })
    assertFalse(PaintedPixels.showsContent(IntArray(0)))
  }
}
