package com.searchlauncher.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomSwipeSafeZoneTest {
  @Test
  fun swipeStartingInsideTheZoneIsLeftToTheSystem() {
    assertTrue(startsInBottomSwipeSafeZone(distanceToWindowBottomPx = 30f, zonePx = 120f))
  }

  @Test
  fun swipeStartingAboveTheZoneStaysOurs() {
    assertFalse(startsInBottomSwipeSafeZone(distanceToWindowBottomPx = 400f, zonePx = 120f))
    assertFalse(startsInBottomSwipeSafeZone(distanceToWindowBottomPx = 120f, zonePx = 120f))
  }
}
