package com.searchlauncher.app.data

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One search the user sent into another app through a search shortcut (`sp daft punk`, …). */
data class ShortcutSearch(
  val shortcutId: String,
  val term: String,
  val count: Int = 1,
  val lastUsedMs: Long,
)

/**
 * The matching and naming rules for remembered shortcut searches, kept free of Android so they can
 * be unit tested.
 */
object ShortcutSearchHistory {
  /** Result ids look like `recent_<shortcut id>|<term>`; shortcut ids never contain `|`. */
  const val ID_PREFIX = "recent_"
  private const val SEPARATOR = '|'

  /** How many searches are kept in all. The least recently used go first. */
  const val MAX_ENTRIES = 300

  /** Fewer typed letters than this would surface half the history, so nothing is offered. */
  const val MIN_QUERY_LENGTH = 2

  /** How many remembered searches one query may add, so they never crowd out everything else. */
  const val MAX_GLOBAL_RESULTS = 3

  /** How many a bare `sp ` lists for its own shortcut. */
  const val MAX_SCOPED_RESULTS = 5

  private const val DAY_MS = 24L * 60 * 60 * 1000

  fun resultId(shortcutId: String, term: String): String = "$ID_PREFIX$shortcutId$SEPARATOR$term"

  /** Shortcut id and term behind a [resultId], or null for any other id. */
  fun parseResultId(id: String): Pair<String, String>? {
    if (!id.startsWith(ID_PREFIX)) return null
    val rest = id.removePrefix(ID_PREFIX)
    val at = rest.indexOf(SEPARATOR)
    if (at <= 0) return null
    val term = rest.substring(at + 1)
    if (term.isBlank()) return null
    return rest.substring(0, at) to term
  }

  /** Trims and collapses whitespace, so `daft punk ` and `daft punk` are one search. */
  fun normalizeTerm(term: String): String = term.trim().replace(Regex("\\s+"), " ")

  private fun key(shortcutId: String, term: String) =
    shortcutId to normalizeTerm(term).lowercase(Locale.ROOT)

  /**
   * [entries] with [term] moved to the front: an existing one (any letter case) counts once more
   * and takes the casing just typed. Capped at [MAX_ENTRIES].
   */
  fun record(
    entries: List<ShortcutSearch>,
    shortcutId: String,
    term: String,
    atMs: Long,
  ): List<ShortcutSearch> {
    val clean = normalizeTerm(term)
    if (clean.isEmpty()) return entries
    val k = key(shortcutId, clean)
    val previous = entries.firstOrNull { key(it.shortcutId, it.term) == k }
    val updated = ShortcutSearch(shortcutId, clean, (previous?.count ?: 0) + 1, atMs)
    return (listOf(updated) + entries.filterNot { key(it.shortcutId, it.term) == k }).take(
      MAX_ENTRIES
    )
  }

  fun remove(entries: List<ShortcutSearch>, shortcutId: String, term: String) =
    key(shortcutId, term).let { k -> entries.filterNot { key(it.shortcutId, it.term) == k } }

  /**
   * How well [query] picks out [term]: the whole term or one of its words must start with it.
   * Looser fuzzy matches are left out, since a remembered search the user did not mean is just
   * noise.
   */
  fun matchScore(query: String, term: String): Int {
    val q = query.trim()
    if (q.isEmpty()) return 0
    val score = com.searchlauncher.app.util.FuzzyMatch.calculateScore(q, term)
    return if (score >= MIN_MATCH_SCORE) score else 0
  }

  /** FuzzyMatch's word-prefix grade; prefix is 90, exact 100. */
  private const val MIN_MATCH_SCORE = 85

  /** Searches run often and lately come first; neither outweighs how well the text matched. */
  fun usageBonus(entry: ShortcutSearch, nowMs: Long): Int {
    val countBonus = minOf(entry.count, 5) * 8
    val age = nowMs - entry.lastUsedMs
    val recencyBonus =
      when {
        age < DAY_MS -> 40
        age < 7 * DAY_MS -> 25
        age < 30 * DAY_MS -> 10
        else -> 0
      }
    return countBonus + recencyBonus
  }

  /**
   * Remembered searches for a query typed without a shortcut key (`daft`), best first, with their
   * scores. Only shortcuts in [availableIds] are offered, so a removed one's searches stay hidden.
   */
  fun globalMatches(
    entries: List<ShortcutSearch>,
    query: String,
    availableIds: Set<String>,
    nowMs: Long,
  ): List<Pair<ShortcutSearch, Int>> {
    if (query.trim().length < MIN_QUERY_LENGTH) return emptyList()
    return entries
      .asSequence()
      .filter { it.shortcutId in availableIds }
      .mapNotNull { entry ->
        val match = matchScore(query, entry.term)
        if (match == 0) null
        else entry to RankingScores.SHORTCUT_HISTORY_BASE + match + usageBonus(entry, nowMs)
      }
      .sortedByDescending { it.second }
      .take(MAX_GLOBAL_RESULTS)
      .toList()
  }

  /**
   * Remembered searches of one shortcut while its key is typed: all of them, newest first, for a
   * bare `sp `, and those that match for `sp da`. A search identical to what is typed is left out,
   * since the shortcut's own row already runs exactly that.
   */
  fun scopedMatches(
    entries: List<ShortcutSearch>,
    shortcutId: String,
    term: String,
    nowMs: Long,
  ): List<Pair<ShortcutSearch, Int>> {
    val typed = normalizeTerm(term)
    val own = entries.filter { it.shortcutId == shortcutId }
    val matches =
      if (typed.isEmpty()) {
        own.sortedByDescending { it.lastUsedMs }.map { it to RankingScores.SHORTCUT_HISTORY_SCOPED }
      } else {
        own
          .filterNot { it.term.equals(typed, ignoreCase = true) }
          .mapNotNull { entry ->
            val match = matchScore(typed, entry.term)
            if (match == 0) null
            else
              entry to
                RankingScores.SHORTCUT_HISTORY_SCOPED + (match - 85) + usageBonus(entry, nowMs) / 10
          }
          .sortedByDescending { it.second }
      }
    return matches.take(MAX_SCOPED_RESULTS)
  }

  /**
   * The shortcut and search behind a launched result, for the history to remember:
   * `shortcut_<alias>` with a term after the key, a suggestion under a shortcut, or a remembered
   * search run again. Null for anything else, including a bare key that only adds a space.
   */
  fun searchFor(
    result: SearchResult,
    query: String,
    shortcuts: List<SearchShortcut>,
  ): Pair<SearchShortcut, String>? {
    if (result !is SearchResult.Content || result.namespace != SearchOptions.NAMESPACE) return null
    val deepLink = result.deepLink ?: return null
    if (deepLink.startsWith("intent:")) return null
    parseResultId(result.id)?.let { (shortcutId, term) ->
      return shortcuts.firstOrNull { it.id == shortcutId }?.let { it to term }
    }
    val shortcut = ShortcutLaunch.shortcutForResultId(result.id, shortcuts) ?: return null
    val term =
      if (result.id.startsWith("suggestion_"))
        result.id.removePrefix("suggestion_${shortcut.alias}_")
      else {
        val parts = query.trim().split(" ", limit = 2)
        if (parts.size < 2 || !parts[0].equals(shortcut.alias, ignoreCase = true)) return null
        parts[1]
      }
    return normalizeTerm(term).takeIf { it.isNotEmpty() }?.let { shortcut to it }
  }

  /** "today", "yesterday", "3 days ago", … for a result's subtitle. */
  fun relativeAge(lastUsedMs: Long, nowMs: Long): String {
    val days = ((nowMs - lastUsedMs).coerceAtLeast(0) / DAY_MS).toInt()
    return when {
      days == 0 -> "today"
      days == 1 -> "yesterday"
      days < 7 -> "$days days ago"
      days < 14 -> "last week"
      days < 60 -> "${days / 7} weeks ago"
      else -> "${days / 30} months ago"
    }
  }

  fun toJson(entries: List<ShortcutSearch>): JSONArray =
    JSONArray().apply {
      entries.forEach { e ->
        put(
          JSONObject()
            .put("shortcut", e.shortcutId)
            .put("term", e.term)
            .put("count", e.count)
            .put("at", e.lastUsedMs)
        )
      }
    }

  fun fromJson(array: JSONArray): List<ShortcutSearch> =
    (0 until array.length()).mapNotNull { i ->
      val o = array.optJSONObject(i) ?: return@mapNotNull null
      val shortcutId = o.optString("shortcut")
      val term = normalizeTerm(o.optString("term"))
      if (shortcutId.isEmpty() || term.isEmpty()) null
      else ShortcutSearch(shortcutId, term, o.optInt("count", 1).coerceAtLeast(1), o.optLong("at"))
    }
}

/**
 * Remembers searches sent through search shortcuts, so typing part of one later offers it again.
 * Kept only on the device, in its own preferences file.
 */
class ShortcutSearchHistoryRepository(context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences(Prefs.ShortcutSearchHistory.FILE, Context.MODE_PRIVATE)

  private val _entries = MutableStateFlow(load())
  /** Newest first. */
  val entries: StateFlow<List<ShortcutSearch>> = _entries

  private val _enabled =
    MutableStateFlow(prefs.getBoolean(Prefs.ShortcutSearchHistory.ENABLED, true))
  val enabled: StateFlow<Boolean> = _enabled

  private fun load(): List<ShortcutSearch> {
    val raw = prefs.getString(Prefs.ShortcutSearchHistory.ENTRIES, null) ?: return emptyList()
    return runCatching { ShortcutSearchHistory.fromJson(JSONArray(raw)) }.getOrDefault(emptyList())
  }

  @Synchronized
  private fun update(transform: (List<ShortcutSearch>) -> List<ShortcutSearch>) {
    val next = transform(_entries.value)
    if (next == _entries.value) return
    _entries.value = next
    prefs
      .edit()
      .putString(Prefs.ShortcutSearchHistory.ENTRIES, ShortcutSearchHistory.toJson(next).toString())
      .apply()
  }

  /** Does nothing while the setting is off. */
  fun record(shortcutId: String, term: String, atMs: Long = System.currentTimeMillis()) {
    if (!_enabled.value) return
    update { ShortcutSearchHistory.record(it, shortcutId, term, atMs) }
  }

  fun remove(shortcutId: String, term: String) = update {
    ShortcutSearchHistory.remove(it, shortcutId, term)
  }

  fun clear() = update { emptyList() }

  /** Replaces everything, for restoring a backup. */
  fun replaceAll(entries: List<ShortcutSearch>) = update {
    entries.take(ShortcutSearchHistory.MAX_ENTRIES)
  }

  /** Turning it off also forgets what was kept, so off means nothing is stored. */
  fun setEnabled(enabled: Boolean) {
    _enabled.value = enabled
    prefs.edit().putBoolean(Prefs.ShortcutSearchHistory.ENABLED, enabled).apply()
    if (!enabled) clear()
  }
}
