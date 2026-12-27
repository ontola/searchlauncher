package com.searchlauncher.app.data

import android.content.Context

/**
 * Names the user gave apps, such as "Mail" for Gmail (issue #258).
 *
 * Keyed by app id ([ProfileItemIds.packageKey]), so a work-profile copy can have its own name. The
 * name replaces the app's own label everywhere an app shows (results, favorites, the app list),
 * because those all come from the index. The original label stays searchable: [AppIndexer] puts it
 * in the description and [SearchRepository.wrap] matches on both.
 *
 * Read on every index build, so it is cached in memory after the first read.
 */
object CustomAppNames {
  /** Longest name kept. Anything longer is cut, so a pasted paragraph can't break the layout. */
  const val MAX_LENGTH = 60

  @Volatile private var cache: Map<String, String>? = null

  fun all(context: Context): Map<String, String> =
    cache
      ?: synchronized(this) {
        cache
          ?: prefs(context)
            .all
            .mapNotNull { (id, value) -> (value as? String)?.let { id to it } }
            .toMap()
            .also { cache = it }
      }

  fun nameFor(context: Context, id: String): String? = all(context)[id]

  fun isRenamed(context: Context, id: String): Boolean = id in all(context)

  /**
   * Saves [name] for [id], or forgets it when [name] is blank or equals [originalName]. Returns
   * whether anything changed.
   */
  fun set(context: Context, id: String, name: String?, originalName: String? = null): Boolean {
    val cleaned = clean(name)
    val keep = cleaned != null && cleaned != originalName
    synchronized(this) {
      val current = all(context)
      val next = if (keep) current + (id to cleaned!!) else current - id
      if (next == current) return false
      prefs(context).edit().apply { if (keep) putString(id, cleaned) else remove(id) }.apply()
      cache = next
    }
    return true
  }

  /** Replaces every name, as a backup restore does. Returns whether anything changed. */
  fun replaceAll(context: Context, names: Map<String, String>): Boolean {
    val cleaned = names.mapNotNull { (id, name) -> clean(name)?.let { id to it } }.toMap()
    synchronized(this) {
      if (all(context) == cleaned) return false
      prefs(context)
        .edit()
        .clear()
        .apply { cleaned.forEach { (id, name) -> putString(id, name) } }
        .apply()
      cache = cleaned
    }
    return true
  }

  /** Trimmed, cut to [MAX_LENGTH], or null when nothing is left. */
  internal fun clean(name: String?): String? =
    name?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_LENGTH)?.trim()?.ifEmpty { null }

  /**
   * The app's own label, read back from the description [AppIndexer] writes for a renamed app
   * ("Gmail", or "Gmail · Work profile").
   */
  internal fun originalFromDescription(description: String?): String? =
    description?.substringBefore(WORK_SUFFIX)?.trim()?.ifEmpty { null }

  internal const val WORK_SUFFIX = " · Work profile"

  /** For tests: forget the in-memory copy so the next read goes back to disk. */
  internal fun resetCacheForTests() {
    cache = null
  }

  private fun prefs(context: Context) =
    context.getSharedPreferences(Prefs.CustomAppNames.FILE, Context.MODE_PRIVATE)
}
