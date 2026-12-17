package com.searchlauncher.app.ui

import com.searchlauncher.app.data.SearchResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIntentRunsQueryTest {

  private val google =
    SearchResult.SearchIntent(
      id = "google",
      namespace = "search_shortcuts",
      title = "Google",
      subtitle = null,
      icon = null,
      trigger = "g",
    )

  @Test
  fun anUnrelatedQueryIsSearchedEvenWhenOtherResultsMatch() {
    // Typing atomic.place, scrolling up to Google and pressing Enter should search Google for it.
    assertTrue(searchIntentRunsQuery(google, "atomic.place", fallbackMode = false))
  }

  @Test
  fun theAliasExpandsIntoASubSearch() {
    assertFalse(searchIntentRunsQuery(google, "g", fallbackMode = false))
    assertFalse(searchIntentRunsQuery(google, "G ", fallbackMode = false))
  }

  @Test
  fun partOfTheTitleExpandsIntoASubSearch() {
    assertFalse(searchIntentRunsQuery(google, "goo", fallbackMode = false))
  }

  @Test
  fun withNoOtherMatchesEveryQueryIsSearched() {
    assertTrue(searchIntentRunsQuery(google, "goo", fallbackMode = true))
  }

  @Test
  fun anEmptyQueryNeverSearches() {
    assertFalse(searchIntentRunsQuery(google, "", fallbackMode = false))
    assertFalse(searchIntentRunsQuery(google, "  ", fallbackMode = true))
  }
}
