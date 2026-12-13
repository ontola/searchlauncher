package com.searchlauncher.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.searchlauncher.app.SearchLauncherApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = SearchLauncherApp::class)
class ShortcutSearchHistoryTest {
  private val day = 24L * 60 * 60 * 1000
  private val now = 100 * day

  private val spotify =
    SearchShortcut(
      id = "spotify",
      alias = "sp",
      urlTemplate = "spotify:search:%s",
      description = "Spotify",
      packageName = "com.spotify.music",
    )
  private val youtube =
    SearchShortcut(
      id = "youtube",
      alias = "y",
      urlTemplate = "https://www.youtube.com/results?search_query=%s",
      description = "YouTube",
    )

  private fun content(id: String, deepLink: String = "https://example.com") =
    SearchResult.Content(
      id = id,
      namespace = SearchOptions.NAMESPACE,
      title = "",
      subtitle = null,
      icon = null,
      packageName = "android",
      deepLink = deepLink,
    )

  @Test
  fun resultIdRoundTrips() {
    val id = ShortcutSearchHistory.resultId("spotify", "daft punk | live")
    assertEquals("spotify" to "daft punk | live", ShortcutSearchHistory.parseResultId(id))
    assertNull(ShortcutSearchHistory.parseResultId("shortcut_sp"))
    assertNull(ShortcutSearchHistory.parseResultId("recent_spotify|"))
  }

  @Test
  fun recordMergesSameSearchIgnoringCaseAndSpacing() {
    var entries = ShortcutSearchHistory.record(emptyList(), "spotify", "daft punk", 1)
    entries = ShortcutSearchHistory.record(entries, "youtube", "cats", 2)
    entries = ShortcutSearchHistory.record(entries, "spotify", "  Daft   Punk ", 3)
    assertEquals(2, entries.size)
    assertEquals(ShortcutSearch("spotify", "Daft Punk", 2, 3), entries.first())
  }

  @Test
  fun recordKeepsTheNewestWithinTheCap() {
    var entries = emptyList<ShortcutSearch>()
    repeat(ShortcutSearchHistory.MAX_ENTRIES + 5) {
      entries = ShortcutSearchHistory.record(entries, "spotify", "song $it", it.toLong())
    }
    assertEquals(ShortcutSearchHistory.MAX_ENTRIES, entries.size)
    assertEquals("song ${ShortcutSearchHistory.MAX_ENTRIES + 4}", entries.first().term)
  }

  @Test
  fun globalMatchesNeedAPrefixOfTheTermOrAWord() {
    val entries =
      listOf(
        ShortcutSearch("spotify", "daft punk", 1, now),
        ShortcutSearch("youtube", "best of daft punk", 1, now),
        ShortcutSearch("youtube", "cats", 1, now),
      )
    val ids = setOf("spotify", "youtube")
    val terms = ShortcutSearchHistory.globalMatches(entries, "daft", ids, now).map { it.first.term }
    assertEquals(listOf("daft punk", "best of daft punk"), terms)
    assertTrue(ShortcutSearchHistory.globalMatches(entries, "aft", ids, now).isEmpty())
    assertTrue(ShortcutSearchHistory.globalMatches(entries, "d", ids, now).isEmpty())
  }

  @Test
  fun globalMatchesSkipShortcutsThatAreGone() {
    val entries = listOf(ShortcutSearch("spotify", "daft punk", 1, now))
    assertTrue(
      ShortcutSearchHistory.globalMatches(entries, "daft", setOf("youtube"), now).isEmpty()
    )
  }

  @Test
  fun oftenAndRecentlyUsedRankHigher() {
    val entries =
      listOf(
        ShortcutSearch("youtube", "daft punk old", 1, now - 90 * day),
        ShortcutSearch("spotify", "daft punk", 4, now - day / 2),
      )
    val matches =
      ShortcutSearchHistory.globalMatches(entries, "daft", setOf("spotify", "youtube"), now)
    assertEquals("daft punk", matches.first().first.term)
    assertTrue(matches.all { it.second < RankingScores.CUSTOM_SHORTCUT_WITH_SEARCH_TERM })
  }

  @Test
  fun scopedMatchesListTheShortcutsOwnSearches() {
    val entries =
      listOf(
        ShortcutSearch("spotify", "lofi", 1, now - day),
        ShortcutSearch("youtube", "daft punk", 1, now),
        ShortcutSearch("spotify", "daft punk", 1, now),
      )
    val bare = ShortcutSearchHistory.scopedMatches(entries, "spotify", "", now)
    assertEquals(listOf("daft punk", "lofi"), bare.map { it.first.term })
    val typed = ShortcutSearchHistory.scopedMatches(entries, "spotify", "da", now)
    assertEquals(listOf("daft punk"), typed.map { it.first.term })
    // The shortcut's own row already searches exactly what is typed.
    assertTrue(ShortcutSearchHistory.scopedMatches(entries, "spotify", "Daft Punk", now).isEmpty())
    assertTrue(typed.all { it.second > RankingScores.SUGGESTION })
  }

  @Test
  fun searchForReadsTheTermFromEachKindOfResult() {
    val shortcuts = listOf(spotify, youtube)
    assertEquals(
      spotify to "daft punk",
      ShortcutSearchHistory.searchFor(content("shortcut_sp"), "sp daft punk ", shortcuts),
    )
    assertEquals(
      youtube to "get lucky",
      ShortcutSearchHistory.searchFor(content("suggestion_y_get lucky"), "y get", shortcuts),
    )
    assertEquals(
      spotify to "lofi",
      ShortcutSearchHistory.searchFor(content("recent_spotify|lofi"), "lo", shortcuts),
    )
    // A bare key only adds a space; nothing was searched.
    assertNull(
      ShortcutSearchHistory.searchFor(
        content("shortcut_sp", "intent:#Intent;action=com.searchlauncher.action.APPEND_SPACE;end"),
        "sp",
        shortcuts,
      )
    )
    assertNull(ShortcutSearchHistory.searchFor(content("shortcut_sp"), "sp ", shortcuts))
  }

  @Test
  fun rememberedSearchCountsAsUseOfItsShortcut() {
    assertEquals("spotify", SearchOptions.canonicalId("recent_spotify|daft punk"))
  }

  @Test
  fun shortcutForResultIdFindsRememberedSearches() {
    assertEquals(
      spotify,
      ShortcutLaunch.shortcutForResultId("recent_spotify|daft punk", listOf(youtube, spotify)),
    )
  }

  @Test
  fun relativeAgeReadsNaturally() {
    assertEquals("today", ShortcutSearchHistory.relativeAge(now - 1000, now))
    assertEquals("yesterday", ShortcutSearchHistory.relativeAge(now - day - 1, now))
    assertEquals("3 days ago", ShortcutSearchHistory.relativeAge(now - 3 * day, now))
    assertEquals("3 weeks ago", ShortcutSearchHistory.relativeAge(now - 21 * day, now))
  }

  @Test
  fun repositoryPersistsAndForgetsWhenTurnedOff() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = ShortcutSearchHistoryRepository(context)
    repo.clear()
    repo.setEnabled(true)
    repo.record("spotify", "daft punk", now)
    assertEquals(
      listOf("daft punk"),
      ShortcutSearchHistoryRepository(context).entries.value.map { it.term },
    )

    repo.remove("spotify", "DAFT PUNK")
    assertTrue(repo.entries.value.isEmpty())

    repo.record("spotify", "lofi", now)
    repo.setEnabled(false)
    assertTrue(repo.entries.value.isEmpty())
    repo.record("spotify", "ignored", now)
    assertTrue(ShortcutSearchHistoryRepository(context).entries.value.isEmpty())
    repo.setEnabled(true)
  }

  @Test
  fun jsonRoundTrips() {
    val entries = listOf(ShortcutSearch("spotify", "daft punk", 3, 42))
    assertEquals(entries, ShortcutSearchHistory.fromJson(ShortcutSearchHistory.toJson(entries)))
  }
}
