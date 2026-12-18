package com.searchlauncher.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(val id: String, val lastUsedMs: Long)

class HistoryRepository(context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences(Prefs.History.FILE, Context.MODE_PRIVATE)

  private val _historyIds = MutableStateFlow<List<String>>(emptyList())
  /** Ordered list of recently used ids, newest first. */
  val historyIds: StateFlow<List<String>> = _historyIds

  private val _historyEntries = MutableStateFlow<List<HistoryEntry>>(emptyList())
  val historyEntries: StateFlow<List<HistoryEntry>> = _historyEntries

  init {
    loadHistory()
  }

  private fun loadHistory() {
    val jsonString = prefs.getString(Prefs.History.IDS, null)
    if (jsonString == null) return
    try {
      val array = JSONArray(jsonString)
      val times = loadTimes()
      val now = System.currentTimeMillis()
      val entries = mutableListOf<HistoryEntry>()
      for (i in 0 until array.length()) {
        val id = array.getString(i)
        // Missing times keep list order: each older slot is one second earlier.
        val at = times[id] ?: (now - i * 1000L)
        entries.add(HistoryEntry(id, at))
      }
      publish(entries)
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  private fun loadTimes(): Map<String, Long> {
    val raw = prefs.getString(Prefs.History.TIMES, null) ?: return emptyMap()
    return try {
      val obj = JSONObject(raw)
      buildMap { obj.keys().forEach { key -> put(key, obj.optLong(key, 0L)) } }
    } catch (e: Exception) {
      emptyMap()
    }
  }

  /** Records that an app was used. Moves it to the front of the list. */
  fun addHistoryItem(id: String, atMs: Long = System.currentTimeMillis()) {
    val current = _historyEntries.value.toMutableList()
    current.removeAll { it.id == id }
    current.add(0, HistoryEntry(id, atMs))
    publish(current.take(HISTORY_MAX_SIZE))
    save()
    // A launched app is real history now: a later re-seed must not take it out again.
    val seeded = seededIds()
    if (id in seeded) saveSeededIds(seeded - id)
  }

  private fun publish(entries: List<HistoryEntry>) {
    _historyEntries.value = entries
    _historyIds.value = entries.map { it.id }
  }

  private fun save() {
    val array = JSONArray()
    val times = JSONObject()
    _historyEntries.value.forEach { entry ->
      array.put(entry.id)
      times.put(entry.id, entry.lastUsedMs)
    }
    prefs
      .edit()
      .putString(Prefs.History.IDS, array.toString())
      .putString(Prefs.History.TIMES, times.toString())
      .apply()
  }

  fun clearHistory() {
    publish(emptyList())
    prefs
      .edit()
      .remove(Prefs.History.IDS)
      .remove(Prefs.History.TIMES)
      .remove(Prefs.History.SEEDED_IDS)
      .apply()
  }

  /**
   * Swaps the entries [RecentsSeeder] put in earlier for [newSeeds]. Real launches stay in front;
   * seeds sit behind the oldest of them, in the order given.
   */
  fun replaceSeeds(newSeeds: List<String>) {
    val oldSeeds = seededIds()
    if (newSeeds.isEmpty() && oldSeeds.isEmpty()) return
    val planned =
      planSeededHistory(_historyEntries.value, oldSeeds, newSeeds, System.currentTimeMillis())
    publish(planned)
    save()
    val kept = newSeeds.toSet()
    saveSeededIds(planned.map { it.id }.filter { it in kept }.toSet())
  }

  /** Ids in history that were seeded and not launched since. */
  fun seededIds(): Set<String> {
    val raw = prefs.getString(Prefs.History.SEEDED_IDS, null) ?: return emptySet()
    return try {
      val array = JSONArray(raw)
      buildSet { for (i in 0 until array.length()) add(array.getString(i)) }
    } catch (e: Exception) {
      emptySet()
    }
  }

  private fun saveSeededIds(ids: Set<String>) {
    prefs.edit().putString(Prefs.History.SEEDED_IDS, JSONArray(ids.toList()).toString()).apply()
  }

  fun timesById(): Map<String, Long> = _historyEntries.value.associate { it.id to it.lastUsedMs }
}

/**
 * History after replacing [oldSeeds] with [newSeeds]. Seeds that are already real entries are not
 * added twice. Each seed is a second older than the one before, starting below the oldest real
 * entry, so anything launched later sits in front of all of them.
 */
internal fun planSeededHistory(
  current: List<HistoryEntry>,
  oldSeeds: Set<String>,
  newSeeds: List<String>,
  nowMs: Long,
  maxSize: Int = HISTORY_MAX_SIZE,
): List<HistoryEntry> {
  val real = current.filter { it.id !in oldSeeds }
  val realIds = real.mapTo(HashSet()) { it.id }
  val base = real.minOfOrNull { it.lastUsedMs } ?: nowMs
  val seeds =
    newSeeds
      .distinct()
      .filter { it !in realIds }
      .mapIndexed { i, id -> HistoryEntry(id, base - (i + 1) * 1000L) }
  return (real + seeds).take(maxSize)
}

internal const val HISTORY_MAX_SIZE = 20
