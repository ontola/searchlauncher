package com.searchlauncher.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallpaperSwipeTargetTest {
  @Test
  fun `a single wallpaper does not animate on a swipe`() {
    assertNull(wallpaperSwipeTarget(currentPage = 1000, delta = 1, imageCount = 1))
    assertNull(wallpaperSwipeTarget(currentPage = 1000, delta = -1, imageCount = 1))
  }

  @Test
  fun `no wallpapers does not animate`() {
    assertNull(wallpaperSwipeTarget(currentPage = 1000, delta = 1, imageCount = 0))
  }

  @Test
  fun `several wallpapers move one page per swipe`() {
    assertEquals(1001, wallpaperSwipeTarget(currentPage = 1000, delta = 1, imageCount = 2))
    assertEquals(999, wallpaperSwipeTarget(currentPage = 1000, delta = -1, imageCount = 3))
  }

  @Test
  fun `no request means no move`() {
    assertNull(wallpaperSwipeTarget(currentPage = 1000, delta = 0, imageCount = 3))
  }

  @Test
  fun `the target stays inside the pager`() {
    assertEquals(Int.MAX_VALUE - 1, wallpaperSwipeTarget(Int.MAX_VALUE - 1, 1, 2))
    assertEquals(0, wallpaperSwipeTarget(0, -1, 2))
  }
}
