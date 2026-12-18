package com.searchlauncher.app.data

import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Telephony
import com.searchlauncher.app.ui.hasUsageStatsPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Fills an empty recents row on a fresh install, so the launcher is useful before it has seen a
 * single launch.
 *
 * Without Usage Access it puts in the phone's default apps (dialer, messages, camera, browser,
 * ...). Once Usage Access is granted it swaps those for the apps Android says were used most over
 * the last two weeks, which works on day one because Android keeps that history from before the
 * install. Real launches always go in front of seeded apps, and an install that already had history
 * is left alone.
 */
class RecentsSeeder(
  private val context: Context,
  private val history: HistoryRepository,
  private val defaultApps: () -> List<String> = { defaultAppPackages(context) },
  private val mostUsedApps: () -> List<String> = { mostUsedPackages(context) },
  private val hasUsageAccess: () -> Boolean = { hasUsageStatsPermission(context) },
) {
  private val prefs = context.getSharedPreferences(Prefs.History.FILE, Context.MODE_PRIVATE)

  private val _showUsagePill = MutableStateFlow(false)
  /** Whether the "Show your most used apps" pill belongs above the recents row. */
  val showUsagePill: StateFlow<Boolean> = _showUsagePill

  /**
   * Seeds or upgrades the seed. Cheap after the first real seed, so call it on every launcher
   * resume: that is how a grant made in system settings gets noticed.
   */
  @Synchronized
  fun refresh() {
    var source = prefs.getString(Prefs.History.SEED_SOURCE, null)
    if (source == null) {
      source =
        if (history.historyIds.value.isEmpty()) {
          history.replaceSeeds(defaultApps().take(SEED_COUNT))
          SOURCE_DEFAULTS
        } else {
          SOURCE_NONE
        }
      setSource(source)
    }
    if (source == SOURCE_DEFAULTS && hasUsageAccess()) {
      val used = mostUsedApps()
      if (used.isNotEmpty()) {
        history.replaceSeeds(used.take(SEED_COUNT))
        source = SOURCE_USAGE
        setSource(source)
      }
    }
    _showUsagePill.value =
      source == SOURCE_DEFAULTS &&
        !prefs.getBoolean(Prefs.History.SEED_PILL_DISMISSED, false) &&
        !hasUsageAccess()
  }

  fun dismissUsagePill() {
    prefs.edit().putBoolean(Prefs.History.SEED_PILL_DISMISSED, true).apply()
    _showUsagePill.value = false
  }

  private fun setSource(source: String) {
    prefs.edit().putString(Prefs.History.SEED_SOURCE, source).apply()
  }

  companion object {
    /** More than one row's worth, since favorites and the row width decide how many show. */
    const val SEED_COUNT = 12
    const val SOURCE_DEFAULTS = "defaults"
    const val SOURCE_USAGE = "usage"
    const val SOURCE_NONE = "none"
  }
}

private const val USAGE_WINDOW_MS = 14L * 24 * 60 * 60 * 1000

/**
 * Launchable apps by foreground time over the last two weeks, most used first. Leaves out this app
 * and every home screen app, since the old launcher is usually the most "used" app of all.
 */
fun mostUsedPackages(context: Context, nowMs: Long = System.currentTimeMillis()): List<String> {
  val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
  val stats =
    try {
      manager.queryAndAggregateUsageStats(nowMs - USAGE_WINDOW_MS, nowMs)
    } catch (e: Exception) {
      // Throws on some devices while the user is locked, or when access was just revoked.
      return emptyList()
    }
  val pm = context.packageManager
  val homeApps =
    pm
      .queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
        PackageManager.MATCH_DEFAULT_ONLY,
      )
      .mapTo(HashSet()) { it.activityInfo.packageName }
  return rankByForegroundTime(
    stats.values,
    exclude = homeApps + context.packageName,
    isLaunchable = { pm.getLaunchIntentForPackage(it) != null },
  )
}

internal fun rankByForegroundTime(
  stats: Collection<UsageStats>,
  exclude: Set<String>,
  isLaunchable: (String) -> Boolean,
): List<String> =
  rankPackages(stats.map { it.packageName to it.totalTimeInForeground }, exclude, isLaunchable)

/** Package names with any foreground time, most first, minus [exclude] and unlaunchable ones. */
internal fun rankPackages(
  foregroundMs: List<Pair<String, Long>>,
  exclude: Set<String>,
  isLaunchable: (String) -> Boolean,
): List<String> =
  foregroundMs
    .filter { (pkg, ms) -> ms > 0 && pkg !in exclude }
    .groupBy({ it.first }, { it.second })
    .mapValues { (_, times) -> times.sum() }
    .entries
    .sortedByDescending { it.value }
    .map { it.key }
    .filter(isLaunchable)

/**
 * The apps the phone uses for calls, messages, photos, the web, mail and maps, in that order. Only
 * real handlers count: a chooser (several apps, no default) is skipped.
 */
fun defaultAppPackages(context: Context): List<String> {
  val pm = context.packageManager
  fun handler(intent: Intent): String? {
    val info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) ?: return null
    val pkg = info.activityInfo?.packageName ?: return null
    // "android" is the system chooser that resolves when there is no default.
    return pkg.takeIf { it != "android" && pm.getLaunchIntentForPackage(it) != null }
  }
  val candidates =
    listOf(
      handler(Intent(Intent.ACTION_DIAL)),
      runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull(),
      handler(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
      handler(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
      handler(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))),
      handler(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))),
    )
  return candidates
    .filterNotNull()
    .filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
    .distinct()
}
