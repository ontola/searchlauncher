package com.searchlauncher.app.ui.components

import com.searchlauncher.app.ui.HomeGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetPullTrackerTest {
  @Test
  fun pullOnTheRightIsTheRightSwipe() {
    val tracker = WidgetPullTracker(thresholdPx = 100f)
    tracker.onDown(0.8f)
    assertNull(tracker.onOverscroll(60f))
    assertEquals(HomeGesture.SwipeDownRight, tracker.onOverscroll(60f))
  }

  @Test
  fun pullOnTheLeftIsTheLeftSwipe() {
    val tracker = WidgetPullTracker(thresholdPx = 100f)
    tracker.onDown(0.2f)
    assertEquals(HomeGesture.SwipeDownLeft, tracker.onOverscroll(120f))
  }

  @Test
  fun firesOncePerTouch() {
    val tracker = WidgetPullTracker(thresholdPx = 100f)
    tracker.onDown(0.8f)
    assertEquals(HomeGesture.SwipeDownRight, tracker.onOverscroll(120f))
    assertNull(tracker.onOverscroll(500f))
    tracker.onDown(0.1f)
    assertEquals(HomeGesture.SwipeDownLeft, tracker.onOverscroll(120f))
  }

  @Test
  fun upwardMovementResetsThePull() {
    val tracker = WidgetPullTracker(thresholdPx = 100f)
    tracker.onDown(0.8f)
    assertNull(tracker.onOverscroll(80f))
    assertNull(tracker.onOverscroll(-5f))
    assertNull(tracker.onOverscroll(80f))
  }
}
