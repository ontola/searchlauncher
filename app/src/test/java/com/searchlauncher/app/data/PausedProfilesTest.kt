package com.searchlauncher.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PausedProfilesTest {
  private val paused = setOf(10L)

  @Test
  fun hidesOnlyItemsOfThePausedProfile() {
    assertTrue(PausedProfiles.isHidden("apps", "com.slack@10", paused))
    assertTrue(PausedProfiles.isHidden("shortcuts", "com.slack@10/chat@x", paused))
    assertFalse(PausedProfiles.isHidden("apps", "com.slack", paused))
    assertFalse(PausedProfiles.isHidden("apps", "com.slack@11", paused))
    assertFalse(PausedProfiles.isHidden("shortcuts", "com.slack/chat@10", paused))
  }

  @Test
  fun otherNamespacesAreNeverHidden() {
    // Contacts and web pages can contain '@' without being profile items.
    assertFalse(PausedProfiles.isHidden("contacts", "joe@10", paused))
    assertFalse(PausedProfiles.isHidden("web_bookmarks", "mailto:a@10", paused))
  }

  @Test
  fun nothingIsHiddenWhenNoProfileIsPaused() {
    assertFalse(PausedProfiles.isHidden("apps", "com.slack@10", emptySet()))
  }

  @Test
  fun filterVisibleDropsPausedApps() {
    val personal =
      SearchResult.App(
        id = "com.slack",
        title = "Slack",
        subtitle = null,
        icon = null,
        packageName = "com.slack",
      )
    val work = personal.copy(id = "com.slack@10", subtitle = "Work profile")
    assertEquals(listOf(personal), PausedProfiles.filterVisible(listOf(personal, work), paused))
    assertEquals(
      listOf(personal, work),
      PausedProfiles.filterVisible(listOf(personal, work), emptySet()),
    )
  }
}
