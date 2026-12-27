package com.searchlauncher.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.searchlauncher.app.SearchLauncherApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = SearchLauncherApp::class)
class CustomAppNamesTest {
  private lateinit var context: Context

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    CustomAppNames.replaceAll(context, emptyMap())
  }

  @After
  fun tearDown() {
    CustomAppNames.replaceAll(context, emptyMap())
  }

  @Test
  fun cleanTrimsCollapsesAndCuts() {
    assertEquals("Mail app", CustomAppNames.clean("  Mail \n  app "))
    assertNull(CustomAppNames.clean("   "))
    assertNull(CustomAppNames.clean(null))
    assertEquals(CustomAppNames.MAX_LENGTH, CustomAppNames.clean("x".repeat(200))!!.length)
  }

  @Test
  fun setStoresAndSurvivesACacheReset() {
    assertTrue(CustomAppNames.set(context, "com.google.android.gm", "Mail", "Gmail"))
    CustomAppNames.resetCacheForTests()
    assertEquals("Mail", CustomAppNames.nameFor(context, "com.google.android.gm"))
  }

  @Test
  fun blankOrOriginalNameForgetsTheCustomName() {
    CustomAppNames.set(context, "org.example", "Example two", "Example")
    assertTrue(CustomAppNames.set(context, "org.example", "  ", "Example"))
    assertFalse(CustomAppNames.isRenamed(context, "org.example"))

    CustomAppNames.set(context, "org.example", "Example two", "Example")
    assertTrue(CustomAppNames.set(context, "org.example", "Example", "Example"))
    assertFalse(CustomAppNames.isRenamed(context, "org.example"))

    assertFalse(
      "Nothing changes twice",
      CustomAppNames.set(context, "org.example", null, "Example"),
    )
  }

  @Test
  fun workProfileCopiesKeepTheirOwnName() {
    CustomAppNames.set(context, "org.example", "Personal", "Example")
    CustomAppNames.set(context, "org.example@10", "Work", "Example")
    assertEquals("Personal", CustomAppNames.nameFor(context, "org.example"))
    assertEquals("Work", CustomAppNames.nameFor(context, "org.example@10"))
  }

  @Test
  fun originalNameComesBackFromTheDescription() {
    assertEquals("Gmail", CustomAppNames.originalFromDescription("Gmail"))
    assertEquals(
      "Gmail",
      CustomAppNames.originalFromDescription("Gmail" + CustomAppNames.WORK_SUFFIX),
    )
    assertNull(CustomAppNames.originalFromDescription(null))
  }

  @Test
  fun renamedAppIsFoundByBothNames() {
    CustomAppNames.set(context, "com.google.android.gm", "Mail", "Gmail")
    val repository = SearchRepository(context)
    val doc =
      AppSearchDocument(
        namespace = "apps",
        id = "com.google.android.gm",
        score = 2,
        name = "Mail",
        description = "Gmail",
      )
    val snapshot = listOf(repository.wrap(doc))

    for (query in listOf("mail", "gma", "gmail")) {
      val ranked =
        SearchRanker.rankCandidates(
          query = query,
          snapshot = snapshot,
          includeSearchShortcuts = false,
          usageStats = emptyMap(),
          queryUsageStats = emptyMap(),
          documentByNamespaceAndId = emptyMap(),
        )
      assertEquals("'$query' finds the app", listOf(doc.id), ranked.map { it.first.doc.id })
    }
  }

  @Test
  fun anAppThatIsNotRenamedIsNotFoundByItsCategory() {
    val repository = SearchRepository(context)
    val doc =
      AppSearchDocument(
        namespace = "apps",
        id = "org.example.game",
        score = 2,
        name = "Chess",
        description = "Game",
      )
    val ranked =
      SearchRanker.rankCandidates(
        query = "game",
        snapshot = listOf(repository.wrap(doc)),
        includeSearchShortcuts = false,
        usageStats = emptyMap(),
        queryUsageStats = emptyMap(),
        documentByNamespaceAndId = emptyMap(),
      )
    assertTrue(ranked.isEmpty())
  }
}
