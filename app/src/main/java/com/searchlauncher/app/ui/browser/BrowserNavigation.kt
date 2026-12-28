package com.searchlauncher.app.ui.browser

import com.searchlauncher.app.util.webAddressUrl
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * Whether a released tab swipe should switch tabs, given how far it travelled ([offsetPx]) and how
 * fast it was going when it left ([velocityPxPerSecond], positive rightwards).
 *
 * Distance *or* speed, the way a photo viewer pages: a slow drag has to cover ground, a flick does
 * not. [commitDistanceCapPx] is what stops the distance being a share of the viewport all the way
 * up — on a tablet that share is a reach rather than a swipe.
 *
 * All in pixels, so the caller resolves dp against its own density and this stays testable.
 */
internal fun shouldCommitTabSwipe(
  offsetPx: Float,
  velocityPxPerSecond: Float,
  viewportWidthPx: Int,
  commitFraction: Float,
  commitDistanceCapPx: Float,
  flingVelocityPx: Float,
): Boolean {
  if (offsetPx == 0f) return false
  val distance = min(viewportWidthPx * commitFraction, commitDistanceCapPx)
  if (abs(offsetPx) >= distance) return true
  // Only in the direction the tab actually moved: a flick back towards where it came from is the
  // user putting it down, not asking for the next one.
  return abs(velocityPxPerSecond) >= flingVelocityPx && sign(velocityPxPerSecond) == sign(offsetPx)
}

/**
 * The tab Chrome's Ctrl+1..9 mean, given the [ordinal] of the digit (0 for "1") and how many tabs
 * there are. Ctrl+9 is the last tab whatever the count; the rest are positions, and a position past
 * the end names no tab at all.
 */
internal fun tabIndexForNumberKey(ordinal: Int, tabCount: Int): Int? {
  if (tabCount <= 0) return null
  if (ordinal == 8) return tabCount - 1
  return ordinal.takeIf { it in 0 until tabCount }
}

internal fun browserDestination(input: String): String {
  // An internal empty tab is a destination, never a web search.
  if (input.trim().equals("about:blank", ignoreCase = true)) return "about:blank"
  // An add-on's own page, such as its settings, opened from the add-ons list (#265).
  if (input.trim().startsWith("moz-extension://", ignoreCase = true)) return input.trim()
  // An add-on's own page, such as its settings, opened from the add-ons list (#265).
  if (input.trim().startsWith("moz-extension://", ignoreCase = true)) return input.trim()
  webAddressUrl(input)?.let {
    return it
  }
  val encoded = URLEncoder.encode(input.trim(), StandardCharsets.UTF_8.toString())
  return "https://www.google.com/search?q=$encoded"
}

/**
 * Parameters that identify how you arrived at a page rather than which page it is. Stripped before
 * comparing, because a bookmark saved from one campaign link and the same page reached from another
 * are the same place — and a raw string comparison would say otherwise, which is exactly when a
 * duplicate tab appears.
 */
private val TRACKING_PARAMS =
  setOf(
    "gclid",
    "dclid",
    "gbraid",
    "wbraid",
    "fbclid",
    "msclkid",
    "yclid",
    "igshid",
    "mc_cid",
    "mc_eid",
    "_ga",
  )

private fun String.isTrackingParam(): Boolean {
  val name = substringBefore('=').lowercase()
  return name in TRACKING_PARAMS || name.startsWith("utm_") || name.startsWith("gad_")
}

/**
 * What makes two addresses the same page, for deciding whether one is already open.
 *
 * Deliberately not the URL itself. Scheme is dropped because http and https are the same page
 * reached two ways; the fragment because it is a position within a page rather than another one;
 * `www.`, a trailing slash and query order because none of them change where you end up. The port
 * is kept — two servers on one host are two different places.
 *
 * Domains are *not* collapsed: one site is many pages, and treating them as one would mean tapping
 * a bookmark and landing somewhere you did not ask for.
 */
internal fun browserTabMatchKey(url: String): String {
  val trimmed = url.trim()
  val uri = runCatching { URI(trimmed) }.getOrNull()
  val host = uri?.host?.lowercase()?.removePrefix("www.") ?: return trimmed.lowercase()
  val authority = if (uri.port > 0) "$host:${uri.port}" else host
  val path = (uri.path ?: "").trimEnd('/')
  val query =
    uri.rawQuery
      ?.split('&')
      ?.filter { it.isNotBlank() && !it.isTrackingParam() }
      ?.sorted()
      ?.joinToString("&")
      .orEmpty()
  return if (query.isEmpty()) "$authority$path" else "$authority$path?$query"
}

/**
 * Which of [tabUrls] is already showing [url], or -1. Matched against where each tab is *now*
 * rather than what it was opened with: a tab that has since been navigated elsewhere is not showing
 * that page any more, and asking for it should open it afresh.
 */
internal fun indexOfTabShowing(tabUrls: List<String>, url: String): Int {
  val key = browserTabMatchKey(url)
  return tabUrls.indexOfFirst { browserTabMatchKey(it) == key }
}
