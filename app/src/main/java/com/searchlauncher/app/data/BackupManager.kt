package com.searchlauncher.app.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.datastore.preferences.core.edit
import com.searchlauncher.app.ui.dataStore
import com.searchlauncher.app.util.rethrowIfCancellation
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject

class BackupManager(
  private val context: Context,
  private val snippetsRepository: SnippetsRepository,
  private val searchShortcutRepository: SearchShortcutRepository,
  private val favoritesRepository: FavoritesRepository,
  private val historyRepository: HistoryRepository,
  private val wallpaperRepository: WallpaperRepository,
  private val widgetRepository: WidgetRepository,
  private val searchRepository: SearchRepository,
) {
  companion object {
    const val BACKUP_VERSION = 5
    private const val FAVICON_SIZE = 192
    private const val MAX_FAVICON_BYTES = 256 * 1024
    private const val MAX_FAVICON_DIMENSION = 512
    private const val MAX_IMAGE_SIZE = 10 * 1024 * 1024 // 10MB limit
    private val WIDGET_DATASTORE_KEYS = setOf("widgets_data", "widget_ids")
  }

  data class ExportResult(val itemsCount: Int, val bytesWritten: Long)

  private fun shortcutSearchHistory(): ShortcutSearchHistoryRepository? =
    (context.applicationContext as? com.searchlauncher.app.SearchLauncherApp)
      ?.shortcutSearchHistoryOrNull

  suspend fun exportBackup(
    outputStream: OutputStream,
    includeWallpapers: Boolean,
  ): Result<ExportResult> =
    withContext(Dispatchers.IO) {
      try {
        android.util.Log.d("BackupManager", "Starting export...")
        val bookmarks = searchRepository.exportBookmarks()
        // Using BufferedWriter and JsonWriter for memory efficiency
        val countedOutput = ByteCountingOutputStream(outputStream)
        val jsonWriter = android.util.JsonWriter(countedOutput.writer(Charsets.UTF_8).buffered())
        val itemsCount =
          jsonWriter.use { writer ->
            writer.setIndent("  ")
            writer.beginObject()

            writer.name("version").value(BACKUP_VERSION)

            writer.name("bookmarks").beginArray()
            bookmarks.forEach { bookmark ->
              writer.beginObject()
              writer.name("url").value(bookmark.url)
              writer.name("title").value(bookmark.title)
              writer.endObject()
            }
            writer.endArray()

            // Icons live outside AppSearch. Include one cached image per bookmarked host, even
            // when wallpapers are excluded; restoring a backup must not require visiting the sites.
            writer.name("bookmarkFavicons").beginObject()
            bookmarks
              .distinctBy { faviconHost(it.url) }
              .forEach { bookmark ->
                val host = faviconHost(bookmark.url) ?: return@forEach
                val icon = searchRepository.loadFavicon(bookmark.url) ?: return@forEach
                encodeFavicon(icon)?.let { writer.name(host).value(it) }
              }
            writer.endObject()

            // 1. Export Snippets
            android.util.Log.d("BackupManager", "Exporting Snippets...")
            writer.name("snippets")
            writer.beginArray()
            var snippetsCount = 0
            snippetsRepository.items.value.forEach { item ->
              writer.beginObject()
              writer.name("alias").value(item.alias)
              writer.name("content").value(item.content)
              writer.endObject()
              snippetsCount++
            }
            writer.endArray()

            // 2. Export Search Shortcuts
            android.util.Log.d("BackupManager", "Exporting Shortcuts...")
            writer.name("searchShortcuts")
            writer.beginArray()
            var shortcutsCount = 0
            searchShortcutRepository.items.value.forEach { shortcut ->
              writer.beginObject()
              writer.name("id").value(shortcut.id)
              writer.name("alias").value(shortcut.alias)
              writer.name("urlTemplate").value(shortcut.urlTemplate)
              writer.name("description").value(shortcut.description)
              shortcut.color?.let { writer.name("color").value(it) }
              shortcut.suggestionUrl?.let { writer.name("suggestionUrl").value(it) }
              shortcut.packageName?.let { writer.name("packageName").value(it) }
              writer.endObject()
              shortcutsCount++
            }
            writer.endArray()
            writer
              .name("searchShortcutOrderManual")
              .value(searchShortcutRepository.manualOrder.value)

            // 3. Export Favorites
            android.util.Log.d("BackupManager", "Exporting Favorites...")
            writer.name("favorites")
            writer.beginArray()
            var favoritesCount = 0
            favoritesRepository.getFavoriteIds().forEach { id ->
              writer.value(id)
              favoritesCount++
            }
            writer.endArray()

            writer.name("customAppNames").beginObject()
            CustomAppNames.all(context).forEach { (id, name) -> writer.name(id).value(name) }
            writer.endObject()

            writer.name("searchOptionFavorites")
            writer.beginArray()
            favoritesRepository.getSearchOptionIds().forEach { id ->
              writer.value(id)
              favoritesCount++
            }
            writer.endArray()

            // 4. Export History
            android.util.Log.d("BackupManager", "Exporting History...")
            writer.name("history")
            writer.beginArray()
            var historyCount = 0
            historyRepository.historyIds.value.forEach { id ->
              writer.value(id)
              historyCount++
            }
            writer.endArray()

            // Searches sent into apps through shortcuts, see ShortcutSearchHistory.
            writer.name("shortcutSearches")
            writer.beginArray()
            shortcutSearchHistory()?.entries?.value?.forEach { entry ->
              writer.beginObject()
              writer.name("shortcut").value(entry.shortcutId)
              writer.name("term").value(entry.term)
              writer.name("count").value(entry.count.toLong())
              writer.name("at").value(entry.lastUsedMs)
              writer.endObject()
            }
            writer.endArray()

            // 5. Export Wallpapers (Base64)
            var wallpapersCount = 0
            if (includeWallpapers) {
              android.util.Log.d("BackupManager", "Exporting Wallpapers...")
              writer.name("wallpapers")
              writer.beginArray()
              wallpaperRepository.wallpapers.value.forEach { uri ->
                try {
                  val file = File(uri.path ?: return@forEach)
                  if (file.exists()) {
                    val bytes = file.readBytes()
                    if (bytes.size <= MAX_IMAGE_SIZE) {
                      val base64 =
                        android.util.Base64.encodeToString(bytes, android.util.Base64.DEFAULT)
                      writer.beginObject()
                      writer.name("filename").value(file.name)
                      writer.name("data").value(base64)
                      writer.endObject()
                      wallpapersCount++
                    }
                  }
                } catch (e: Exception) {
                  e.rethrowIfCancellation()
                  e.printStackTrace()
                }
              }
              writer.endArray()
            } else {
              android.util.Log.d("BackupManager", "Skipping Wallpapers (user selection)...")
            }

            // 6. Export Widgets
            android.util.Log.d("BackupManager", "Exporting Widgets...")
            writer.name("widgets")
            writer.beginArray()
            var widgetsCount = 0
            // Fetch widgets before writing
            val widgetsList = widgetRepository.widgets.first()
            val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
            widgetsList.forEach { widget ->
              writer.beginObject()
              writer.name("id").value(widget.id)
              widget.height?.let { writer.name("height").value(it) }
              val provider =
                widget.provider
                  ?: appWidgetManager.getAppWidgetInfo(widget.id)?.provider?.flattenToString()
              provider?.let { writer.name("provider").value(it) }
              writer.endObject()
              widgetsCount++
            }
            writer.endArray()

            // 7. Export Settings (DataStore)
            android.util.Log.d("BackupManager", "Exporting Settings...")
            writer.name("settings")
            writer.beginObject()
            var settingsCount = 0
            val prefs = context.dataStore.data.first()
            prefs.asMap().forEach { entry ->
              val key = entry.key
              val value = entry.value
              if (key.name in WIDGET_DATASTORE_KEYS) return@forEach
              when (value) {
                is String -> {
                  writer.name(key.name).value(value)
                  settingsCount++
                }
                is Int -> {
                  writer.name(key.name).value(value.toLong()) // JsonWriter doesn't have value(Int)
                  settingsCount++
                }
                is Long -> {
                  writer.name(key.name).value(value)
                  settingsCount++
                }
                is Float -> {
                  writer.name(key.name).value(value.toDouble())
                  settingsCount++
                }
                is Double -> {
                  writer.name(key.name).value(value)
                  settingsCount++
                }
                is Boolean -> {
                  writer.name(key.name).value(value)
                  settingsCount++
                }
              }
            }
            writer.endObject()

            writer.endObject() // End root object

            val totalItems =
              bookmarks.size +
                snippetsCount +
                shortcutsCount +
                favoritesCount +
                historyCount +
                wallpapersCount +
                widgetsCount +
                settingsCount

            android.util.Log.d("BackupManager", "Export complete. Total items: $totalItems")
            totalItems
          }
        // The writer has flushed and closed successfully; count bytes, not provider metadata.
        Result.success(ExportResult(itemsCount, countedOutput.bytesWritten))
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("BackupManager", "Export failed", e)
        Result.failure(e)
      }
    }

  private fun encodeFavicon(icon: Bitmap): String? {
    if (icon.isRecycled) return null
    // Memory-cached browser icons may be larger than the on-disk thumbnails.
    val thumbnail = Bitmap.createScaledBitmap(icon, FAVICON_SIZE, FAVICON_SIZE, true)
    try {
      val bytes = ByteArrayOutputStream()
      if (!thumbnail.compress(Bitmap.CompressFormat.PNG, 100, bytes)) return null
      if (bytes.size() > MAX_FAVICON_BYTES) return null
      return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    } finally {
      if (thumbnail !== icon) thumbnail.recycle()
    }
  }

  private fun decodeFavicon(encoded: String): Bitmap? {
    // Bound both compressed data and decoded dimensions before allocating a bitmap.
    if (encoded.length > ((MAX_FAVICON_BYTES + 2) / 3) * 4) return null
    return runCatching {
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        if (bytes.size > MAX_FAVICON_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (
          bounds.outWidth !in 1..MAX_FAVICON_DIMENSION ||
            bounds.outHeight !in 1..MAX_FAVICON_DIMENSION
        )
          return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
      }
      .getOrNull()
  }

  suspend fun importBackup(inputStream: InputStream): Result<ImportStats> =
    withContext(Dispatchers.IO) {
      try {
        val jsonString = inputStream.bufferedReader().use { it.readText() }
        val backupData = JSONObject(jsonString)

        val version = backupData.getInt("version")
        if (version > BACKUP_VERSION) {
          return@withContext Result.failure(
            Exception(
              "Backup file version ($version) is newer than supported version ($BACKUP_VERSION)"
            )
          )
        }

        // Validate bookmarks before changing any existing data. Missing means an older backup.
        val bookmarks =
          backupData.optJSONArray("bookmarks")?.let { entries ->
            List(entries.length()) { index ->
              val entry = entries.getJSONObject(index)
              val url = entry.getString("url").trim()
              require(url.isNotEmpty()) { "Bookmark URL is empty" }
              SearchRepository.SavedBookmark(url, entry.getString("title"))
            }
          }
        if (backupData.has("bookmarks")) requireNotNull(bookmarks) { "Invalid bookmarks section" }
        var bookmarksCount = 0
        bookmarks?.forEach { bookmark ->
          check(searchRepository.saveBookmark(bookmark.url, bookmark.title)) {
            "Could not restore bookmark: ${bookmark.title}"
          }
          bookmarksCount++
        }

        // Only restore images for imported bookmarks. Malformed optional artwork must not
        // prevent the user's bookmarks and settings from being restored.
        val favicons = backupData.optJSONObject("bookmarkFavicons")
        if (favicons != null) {
          bookmarks
            .orEmpty()
            .distinctBy { faviconHost(it.url) }
            .forEach { bookmark ->
              val host = faviconHost(bookmark.url) ?: return@forEach
              val encoded = favicons.opt(host) as? String ?: return@forEach
              val icon = decodeFavicon(encoded) ?: return@forEach
              try {
                searchRepository.saveFavicon(bookmark.url, icon)
              } finally {
                icon.recycle()
              }
            }
        }

        var snippetsCount = 0
        var shortcutsCount = 0
        var favoritesCount = 0
        var historyCount = 0
        var wallpapersCount = 0
        var widgetsCount = 0
        var settingsCount = 0

        // 1. Import Snippets
        if (backupData.has("snippets")) {
          val snippetsArray = backupData.getJSONArray("snippets")
          snippetsRepository.clearAll()
          for (i in 0 until snippetsArray.length()) {
            val obj = snippetsArray.getJSONObject(i)
            snippetsRepository.addItem(obj.getString("alias"), obj.getString("content"))
            snippetsCount++
          }
        }

        // 2. Import Search Shortcuts
        if (backupData.has("searchShortcuts")) {
          val shortcutsArray = backupData.getJSONArray("searchShortcuts")
          val newShortcuts = mutableListOf<SearchShortcut>()
          for (i in 0 until shortcutsArray.length()) {
            val obj = shortcutsArray.getJSONObject(i)
            newShortcuts.add(
              SearchShortcut(
                id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                alias = obj.getString("alias"),
                urlTemplate = obj.getString("urlTemplate"),
                description = obj.getString("description"),
                color = if (obj.has("color")) obj.getLong("color") else null,
                suggestionUrl = obj.optString("suggestionUrl").takeIf { it.isNotEmpty() },
                packageName = obj.optString("packageName").takeIf { it.isNotEmpty() },
              )
            )
            shortcutsCount++
          }
          searchShortcutRepository.replaceAll(
            newShortcuts,
            manualOrder = backupData.optBoolean("searchShortcutOrderManual", false),
          )
        }

        // 3. Import Favorites
        if (backupData.has("favorites")) {
          val favoritesArray = backupData.getJSONArray("favorites")
          val favorites = mutableListOf<String>()
          for (i in 0 until favoritesArray.length()) {
            favorites.add(favoritesArray.getString(i))
            favoritesCount++
          }
          favoritesRepository.replaceAll(favorites)
        }

        // Missing in backups from before app renaming: leave the current names alone then.
        backupData.optJSONObject("customAppNames")?.let { names ->
          val changed =
            CustomAppNames.replaceAll(
              context,
              names.keys().asSequence().associateWith { names.optString(it) },
            )
          if (changed) searchRepository.reindexAppNames()
        }

        if (backupData.has("searchOptionFavorites")) {
          val searchOptionsArray = backupData.getJSONArray("searchOptionFavorites")
          val searchOptions = mutableListOf<String>()
          for (i in 0 until searchOptionsArray.length()) {
            searchOptions.add(searchOptionsArray.getString(i))
            favoritesCount++
          }
          favoritesRepository.replaceSearchOptions(searchOptions)
        }

        // 4. Import History
        if (backupData.has("history")) {
          val historyArray = backupData.getJSONArray("history")
          historyRepository.clearHistory()
          for (i in 0 until historyArray.length()) {
            historyRepository.addHistoryItem(historyArray.getString(i))
            historyCount++
          }
        }

        if (backupData.has("shortcutSearches")) {
          shortcutSearchHistory()
            ?.replaceAll(
              ShortcutSearchHistory.fromJson(backupData.getJSONArray("shortcutSearches"))
            )
        }

        // 5. Import Wallpapers
        if (backupData.has("wallpapers")) {
          val wallpapersArray = backupData.getJSONArray("wallpapers")
          wallpaperRepository.clearAll()
          val wallpaperDir = File(context.filesDir, "wallpapers").apply { if (!exists()) mkdirs() }
          for (i in 0 until wallpapersArray.length()) {
            try {
              val obj = wallpapersArray.getJSONObject(i)
              val filename = obj.getString("filename")
              val base64 = obj.getString("data")
              val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
              File(wallpaperDir, filename).writeBytes(bytes)
              wallpapersCount++
            } catch (e: Exception) {
              e.rethrowIfCancellation()
              e.printStackTrace()
            }
          }
          wallpaperRepository.reload()
        }

        // 6. Import Widgets
        if (backupData.has("widgets")) {
          val widgetsArray = backupData.getJSONArray("widgets")
          val restoredWidgets = mutableListOf<WidgetData>()
          val appWidgetManager = android.appwidget.AppWidgetManager.getInstance(context)
          val appWidgetHost =
            android.appwidget.AppWidgetHost(context, WidgetRepository.APPWIDGET_HOST_ID)
          for (i in 0 until widgetsArray.length()) {
            val obj = widgetsArray.getJSONObject(i)
            val oldId = obj.getInt("id")
            val height = if (obj.has("height")) obj.getInt("height") else null
            val providerName = obj.optString("provider").takeIf { it.isNotEmpty() }
            var restoredId = oldId
            val oldProvider = appWidgetManager.getAppWidgetInfo(oldId)?.provider?.flattenToString()

            if (providerName != null && oldProvider != providerName) {
              val provider = ComponentName.unflattenFromString(providerName)
              val providerInfo =
                provider?.let { component ->
                  appWidgetManager.installedProviders.find { it.provider == component }
                }
              // Widgets with configuration must go through their activity. Leave those as a
              // recoverable placeholder so one tap can bind and configure them correctly.
              if (providerInfo != null && providerInfo.configure == null) {
                val newId = appWidgetHost.allocateAppWidgetId()
                val bound =
                  try {
                    appWidgetManager.bindAppWidgetIdIfAllowed(newId, providerInfo.provider)
                  } catch (e: RuntimeException) {
                    android.util.Log.w("BackupManager", "Could not restore $providerName", e)
                    false
                  }
                if (bound) {
                  restoredId = newId
                } else {
                  appWidgetHost.deleteAppWidgetId(newId)
                }
              }
            }

            restoredWidgets += WidgetData(restoredId, height, providerName)
            widgetsCount++
          }
          widgetRepository.replaceAll(restoredWidgets)
        }

        // 7. Import Settings
        if (backupData.has("settings")) {
          val settingsObj = backupData.getJSONObject("settings")
          context.dataStore.edit { prefs ->
            settingsObj.keys().forEach { keyName ->
              if (keyName in WIDGET_DATASTORE_KEYS) return@forEach
              val value = settingsObj.get(keyName)
              when (value) {
                is String ->
                  prefs[androidx.datastore.preferences.core.stringPreferencesKey(keyName)] = value
                is Int ->
                  prefs[androidx.datastore.preferences.core.intPreferencesKey(keyName)] = value
                is Long ->
                  prefs[androidx.datastore.preferences.core.longPreferencesKey(keyName)] = value
                is Double ->
                  prefs[androidx.datastore.preferences.core.floatPreferencesKey(keyName)] =
                    value.toFloat()
                is Boolean ->
                  prefs[androidx.datastore.preferences.core.booleanPreferencesKey(keyName)] = value
              }
              settingsCount++
            }
          }
        }

        Result.success(
          ImportStats(
            bookmarksCount = bookmarksCount,
            snippetsCount = snippetsCount,
            shortcutsCount = shortcutsCount,
            favoritesCount = favoritesCount,
            historyCount = historyCount,
            wallpapersCount = wallpapersCount,
            widgetsCount = widgetsCount,
            settingsCount = settingsCount,
            backgroundRestored = wallpapersCount > 0,
          )
        )
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        Result.failure(e)
      }
    }

  data class ImportStats(
    val bookmarksCount: Int,
    val snippetsCount: Int,
    val shortcutsCount: Int,
    val favoritesCount: Int,
    val historyCount: Int,
    val wallpapersCount: Int,
    val widgetsCount: Int,
    val settingsCount: Int,
    val backgroundRestored: Boolean,
  )
}

private class ByteCountingOutputStream(output: OutputStream) : FilterOutputStream(output) {
  var bytesWritten = 0L
    private set

  override fun write(value: Int) {
    out.write(value)
    bytesWritten++
  }

  override fun write(bytes: ByteArray, offset: Int, length: Int) {
    out.write(bytes, offset, length)
    bytesWritten += length
  }
}
