package com.searchlauncher.app.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Extra room above the system's own gesture area. The OS home and recents swipes start at the very
 * bottom edge, but a thumb often lands a little higher, on our keyboard or background. Before the
 * system takes the touch over, the launcher had already seen enough upward movement to open the app
 * drawer, so both fired.
 */
private val BOTTOM_SWIPE_MARGIN = 16.dp

/**
 * A swipe up that starts this close to the bottom of the window is left to the system. Only the
 * swipe up: the OS gestures at the bottom edge are all upward, so swipes down and sideways from
 * there stay ours.
 */
internal fun startsInBottomSwipeSafeZone(distanceToWindowBottomPx: Float, zonePx: Float): Boolean =
  distanceToWindowBottomPx < zonePx

/**
 * Knows where a composable sits in its window, so a touch in local coordinates can be measured
 * against the bottom edge, where the system gestures start.
 */
internal class BottomSwipeSafeZone(private val zonePx: Float) {
  private var coordinates: LayoutCoordinates? = null

  val modifier: Modifier = Modifier.onGloballyPositioned { coordinates = it }

  /**
   * Whether [local] lies in the zone. [slackPx] widens it for callers that only learn the position
   * after the touch slop, when the finger has already moved up from where it went down.
   */
  fun contains(local: Offset, slackPx: Float = 0f): Boolean {
    val layout = coordinates?.takeIf { it.isAttached } ?: return false
    val root = layout.findRootCoordinates()
    val distance = root.size.height - root.localPositionOf(layout, local).y
    return startsInBottomSwipeSafeZone(distance, zonePx + slackPx)
  }
}

/**
 * The bottom band where a swipe up does not open the launcher's swipe-up action: the system gesture
 * area (or the button bar), plus [BOTTOM_SWIPE_MARGIN].
 */
@Composable
internal fun rememberBottomSwipeSafeZone(): BottomSwipeSafeZone {
  val density = LocalDensity.current
  val systemPx =
    maxOf(
      WindowInsets.systemGestures.getBottom(density),
      WindowInsets.mandatorySystemGestures.getBottom(density),
      WindowInsets.navigationBars.getBottom(density),
    )
  val zonePx = systemPx + with(density) { BOTTOM_SWIPE_MARGIN.toPx() }
  return remember(zonePx) { BottomSwipeSafeZone(zonePx) }
}
