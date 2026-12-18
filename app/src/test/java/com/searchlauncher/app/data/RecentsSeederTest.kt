package com.searchlauncher.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class RecentsSeederTest {
  private lateinit var context: Context
  private var access = false
  private var used = listOf("whatsapp", "maps", "camera")

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences(Prefs.History.FILE, Context.MODE_PRIVATE).edit().clear().commit()
  }

  private fun seeder(history: HistoryRepository) =
    RecentsSeeder(
      context,
      history,
      defaultApps = { listOf("dialer", "sms", "camera") },
      mostUsedApps = { used },
      hasUsageAccess = { access },
    )

  @Test
  fun `fresh install without access gets default apps and the pill`() {
    val history = HistoryRepository(context)
    val seeder = seeder(history)
    seeder.refresh()

    assertEquals(listOf("dialer", "sms", "camera"), history.historyIds.value)
    assertTrue(seeder.showUsagePill.value)
  }

  @Test
  fun `granting access swaps defaults for most used apps and hides the pill`() {
    val history = HistoryRepository(context)
    val seeder = seeder(history)
    seeder.refresh()
    access = true
    seeder.refresh()

    assertEquals(listOf("whatsapp", "maps", "camera"), history.historyIds.value)
    assertFalse(seeder.showUsagePill.value)
  }

  @Test
  fun `launches made before the grant stay in front`() {
    val history = HistoryRepository(context)
    val seeder = seeder(history)
    seeder.refresh()
    history.addHistoryItem("sms")
    history.addHistoryItem("game")
    access = true
    seeder.refresh()

    assertEquals(listOf("game", "sms", "whatsapp", "maps", "camera"), history.historyIds.value)
  }

  @Test
  fun `an install that already had history is left alone`() {
    val history = HistoryRepository(context)
    history.addHistoryItem("mine")
    val seeder = seeder(history)
    access = true
    seeder.refresh()

    assertEquals(listOf("mine"), history.historyIds.value)
    assertFalse(seeder.showUsagePill.value)
  }

  @Test
  fun `a dismissed pill stays hidden`() {
    val history = HistoryRepository(context)
    val seeder = seeder(history)
    seeder.refresh()
    seeder.dismissUsagePill()
    seeder.refresh()

    assertFalse(seeder.showUsagePill.value)
    assertEquals(listOf("dialer", "sms", "camera"), history.historyIds.value)
  }

  @Test
  fun `no usage data keeps the defaults and tries again later`() {
    val history = HistoryRepository(context)
    val seeder = seeder(history)
    seeder.refresh()
    access = true
    used = emptyList()
    seeder.refresh()
    assertEquals(listOf("dialer", "sms", "camera"), history.historyIds.value)

    used = listOf("whatsapp")
    seeder.refresh()
    assertEquals(listOf("whatsapp"), history.historyIds.value)
  }

  @Test
  fun `seeds sit behind the oldest real entry`() {
    val planned =
      planSeededHistory(
        current = listOf(HistoryEntry("real", 5000L), HistoryEntry("oldSeed", 1000L)),
        oldSeeds = setOf("oldSeed"),
        newSeeds = listOf("a", "real", "b"),
        nowMs = 9000L,
      )
    assertEquals(
      listOf(HistoryEntry("real", 5000L), HistoryEntry("a", 4000L), HistoryEntry("b", 3000L)),
      planned,
    )
  }

  @Test
  fun `ranking sums foreground time and drops excluded and unlaunchable apps`() {
    val ranked =
      rankPackages(
        listOf("a" to 10L, "b" to 50L, "a" to 45L, "home" to 999L, "zero" to 0L, "svc" to 70L),
        exclude = setOf("home"),
        isLaunchable = { it != "svc" },
      )
    assertEquals(listOf("a", "b"), ranked)
  }
}
