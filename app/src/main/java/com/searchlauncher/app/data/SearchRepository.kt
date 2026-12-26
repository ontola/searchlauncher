package com.searchlauncher.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.util.Log
import androidx.appsearch.app.AppSearchSession
import androidx.appsearch.app.PutDocumentsRequest
import androidx.appsearch.app.RemoveByDocumentIdRequest
import androidx.appsearch.app.SearchSpec
import androidx.appsearch.app.SetSchemaRequest
import androidx.appsearch.localstorage.LocalStorage
import androidx.datastore.preferences.core.edit
import com.google.common.util.concurrent.ListenableFuture
import com.searchlauncher.app.SearchLauncherApp
import com.searchlauncher.app.ui.PreferencesKeys
import com.searchlauncher.app.ui.browser.toSearchResult
import com.searchlauncher.app.ui.dataStore
import com.searchlauncher.app.util.FuzzyMatch
import com.searchlauncher.app.util.SystemUtils
import com.searchlauncher.app.util.TextFold
import com.searchlauncher.app.util.rethrowIfCancellation
import com.searchlauncher.app.util.traceAsyncSection
import com.searchlauncher.app.util.traceSection
import io.sentry.Sentry
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val USAGE_KEY_SEPARATOR = "\u001F"
private const val QUERY_USAGE_FULL_QUERY_POINTS = 100
private const val INDEXING_INTERACTIVE_SEARCH_PAUSE_MS = 1200L
private const val INDEXING_INTERACTIVE_SEARCH_POLL_MS = 80L
private const val APPSEARCH_PUT_BATCH_SIZE = 50
private const val APPS_REFRESH_DEBOUNCE_MS = 750L

/** Editing one contact fires several provider notifications; wait for the burst to settle. */
private const val CONTACTS_REFRESH_DEBOUNCE_MS = 2000L
private const val CALENDAR_REFRESH_DEBOUNCE_MS = 1500L
private const val DOWNLOADS_REFRESH_DEBOUNCE_MS = 1500L

data class SearchableDocument(
  val doc: AppSearchDocument,
  val nameLower: String,
  val targetWords: List<String>,
  val acronym: String,
  val namespaceInt: Int,
  val normalizedPhone: String?,
  val charMask: Long,
  val contactLookupKey: String? = null,
  val contactId: Long = 0L,
  val packageName: String? = null,
  val photoUri: String? = null,
  val phoneNumbers: String? = null, // Extra search metadata
  /**
   * The lowercased name with its accents, set only when it differs from the accent-folded
   * [nameLower]. Used to rank results whose accents match the query slightly higher.
   */
  val nameAccented: String? = null,
)

class SearchRepository(private val context: Context) : BaseRepository() {
  @Volatile private var documentByNamespaceAndId: Map<String, SearchableDocument> = emptyMap()

  @Volatile private var searchShortcutDocuments: List<AppSearchDocument> = emptyList()

  @Volatile
  internal var documentSnapshot: List<SearchableDocument> = emptyList()
    set(value) {
      searchShortcutDocuments =
        value.filter { it.doc.namespace == "search_shortcuts" }.map { it.doc }
      field = value
      documentByNamespaceAndId =
        value.associateBy { documentLookupKey(it.doc.namespace, it.doc.id) }
    }

  private var appSearchSession: AppSearchSession? = null
  @Volatile private var pauseIndexingUntilMs: Long = 0L
  /** Serializes durable-index rebuilds so load/rebuild never observe mid-wipe state. */
  private val indexWriteMutex = Mutex()
  private val faviconWriteMutex = Mutex()

  private fun calculateCharMask(text: String): Long {
    return SearchRanker.calculateCharMask(text)
  }

  internal fun wrap(doc: AppSearchDocument): SearchableDocument {
    val searchableText =
      if (
        doc.namespace == "snippets" ||
          doc.namespace == "app_shortcuts" ||
          doc.namespace == "downloads" ||
          doc.namespace == "calendar"
      ) {
        listOf(doc.name, doc.description.orEmpty()).joinToString(" ")
      } else if (doc.namespace == "apps" && CustomAppNames.isRenamed(context, doc.id)) {
        // A renamed app is found by its new name and by its own label.
        listOfNotNull(doc.name, CustomAppNames.originalFromDescription(doc.description))
          .joinToString(" ")
      } else {
        doc.name
      }
    val accentedLower = searchableText.lowercase()
    val nameLower = TextFold.fold(accentedLower)
    val words = nameLower.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val acronym = words.mapNotNull { it.firstOrNull() }.joinToString("")
    val charMask = calculateCharMask(nameLower)

    val nsInt =
      when (doc.namespace) {
        "apps" -> 1
        "app_shortcuts" -> 2
        "web_bookmarks" -> 3
        "shortcuts" -> 4
        "contacts" -> 5
        "static_shortcuts" -> 6
        "search_shortcuts" -> 7
        "snippets" -> 8
        "web_saved" -> 9
        "downloads" -> 10
        "calendar" -> 11
        else -> 0
      }

    var normalizedPhone: String? = null
    var contactLookupKey: String? = null
    var contactId: Long = 0L
    var packageName: String? = null
    var photoUri: String? = null
    var phoneNumbers: String = ""

    when (nsInt) {
      5 -> { // contacts
        contactLookupKey = doc.id.substringBefore("/")
        contactId = doc.id.substringAfter("/").toLongOrNull() ?: 0L
        val rawDesc = doc.description ?: ""
        photoUri = rawDesc.substringBefore("|").takeIf { it.isNotEmpty() }
        phoneNumbers = rawDesc.substringAfter("|")
        normalizedPhone = phoneNumbers.replace(Regex("[^0-9+]"), "")
      }
      1,
      4,
      6 -> { // apps, shortcuts, static_shortcuts
        packageName = ProfileItemIds.packageName(doc.id)
      }
    }

    return SearchableDocument(
      doc,
      nameLower,
      words,
      acronym,
      nsInt,
      normalizedPhone,
      charMask,
      contactLookupKey,
      contactId,
      packageName,
      photoUri,
      phoneNumbers,
      nameAccented = accentedLower.takeIf { it != nameLower },
    )
  }

  private fun replaceCollection(namespace: String, documents: List<AppSearchDocument>) {
    replaceCollections(mapOf(namespace to documents))
  }

  /** Atomically swap one or more namespaces in the live search snapshot. */
  internal fun replaceCollections(updates: Map<String, List<AppSearchDocument>>) {
    if (updates.isEmpty()) return
    val wrappedByNamespace = updates.mapValues { (_, docs) -> docs.map { wrap(it) } }
    synchronized(this) {
      val filtered = documentSnapshot.filter { it.doc.namespace !in updates.keys }
      documentSnapshot =
        (filtered + wrappedByNamespace.values.flatten()).sortedBy { it.namespaceInt }
    }
  }

  /**
   * Replaces only the documents whose ids are in [replaceIds] inside [namespace], leaving every
   * other namespace (and other ids in this one) searchable.
   */
  internal fun replaceDocumentsInNamespace(
    namespace: String,
    replaceIds: Set<String>,
    documents: List<AppSearchDocument>,
  ) {
    synchronized(this) {
      val filtered =
        documentSnapshot.filter { it.doc.namespace != namespace || it.doc.id !in replaceIds }
      documentSnapshot = (filtered + documents.map { wrap(it) }).sortedBy { it.namespaceInt }
    }
  }

  /**
   * Indexing UI is only shown when search cannot serve an existing snapshot. Background rebuilds
   * keep the old index live and swap when ready, so users should not notice them.
   */
  internal fun markIndexingStarted() {
    if (documentSnapshot.isEmpty()) {
      _isIndexing.value = true
    }
  }

  internal fun markIndexingFinished() {
    _isIndexing.value = false
  }

  fun noteInteractiveSearch(query: String) {
    if (query.isNotBlank()) {
      pauseIndexingUntilMs =
        maxOf(
          pauseIndexingUntilMs,
          System.currentTimeMillis() + INDEXING_INTERACTIVE_SEARCH_PAUSE_MS,
        )
    }
  }

  private suspend fun pauseIndexingIfSearchIsActive() {
    while (true) {
      currentCoroutineContext().ensureActive()
      val remainingMs = pauseIndexingUntilMs - System.currentTimeMillis()
      if (remainingMs <= 0) return
      delay(remainingMs.coerceAtMost(INDEXING_INTERACTIVE_SEARCH_POLL_MS))
    }
  }

  /**
   * Removes AppSearch docs in [namespace] whose ids are not in [keepIds]. Used after puts so the
   * durable store never goes empty while a new collection is building.
   */
  private suspend fun removeMissingDocuments(
    session: AppSearchSession,
    namespace: String,
    keepIds: Set<String>,
  ) {
    try {
      val searchSpec =
        SearchSpec.Builder().addFilterNamespaces(namespace).setResultCountPerPage(1000).build()
      val searchResults = session.search("", searchSpec)
      var page = searchResults.nextPageAsync.await()
      val idsToRemove = mutableListOf<String>()
      while (page.isNotEmpty()) {
        page.forEach { result ->
          val id = result.genericDocument.id
          if (id !in keepIds) {
            idsToRemove.add(id)
          }
        }
        page = searchResults.nextPageAsync.await()
      }
      if (idsToRemove.isNotEmpty()) {
        val removeRequest = RemoveByDocumentIdRequest.Builder(namespace).addIds(idsToRemove).build()
        session.removeAsync(removeRequest).await()
        android.util.Log.d(
          "SearchRepository",
          "Removed ${idsToRemove.size} stale docs from $namespace",
        )
      }
    } catch (e: Exception) {
      e.rethrowIfCancellation()
      android.util.Log.e("SearchRepository", "Failed to cleanup stale docs in $namespace", e)
      Sentry.captureException(e)
    }
  }

  private suspend fun putDocuments(session: AppSearchSession, documents: List<AppSearchDocument>) {
    if (documents.isEmpty()) return
    documents.chunked(APPSEARCH_PUT_BATCH_SIZE).forEach { chunk ->
      pauseIndexingIfSearchIsActive()
      try {
        session.putAsync(PutDocumentsRequest.Builder().addDocuments(chunk).build()).await()
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to put batch of indexed documents", e)
        Sentry.captureException(e)
      }
    }
  }

  private val smartActionManager = SmartActionManager(context)
  private val contactActionsRepository = ContactActionsRepository(context)
  private val iconGenerator = SearchIconGenerator(context)
  private val iconRepository = IconRepository(context)
  private val searchResultFactory = SearchResultFactory(context, iconRepository, iconGenerator)
  private val appIndexer = AppIndexer(context)
  private val shortcutIndexer = ShortcutIndexer(context)
  private val contactIndexer = ContactIndexer(context)
  private val snippetIndexer = SnippetIndexer(context)
  private val downloadIndexer = DownloadIndexer(context)
  private val calendarIndexer = CalendarIndexer(context)
  val privateSpace = PrivateSpaceManager(context)
  /** Work profiles that are turned off; their apps stay indexed but are not shown. */
  private val pausedProfiles = PausedProfilesTracker(context)

  private val storageReady = kotlinx.coroutines.CompletableDeferred<Unit>()

  private val _isInitialized = kotlinx.coroutines.flow.MutableStateFlow(false)
  val isInitialized: kotlinx.coroutines.flow.StateFlow<Boolean> = _isInitialized

  private val _isIndexing = kotlinx.coroutines.flow.MutableStateFlow(false)
  val isIndexing: kotlinx.coroutines.flow.StateFlow<Boolean> = _isIndexing

  private val _indexUpdated = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 1)
  val indexUpdated: kotlinx.coroutines.flow.SharedFlow<Unit> = _indexUpdated

  private val _searchableContentChanged =
    kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
      extraBufferCapacity = 1,
      onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
  /**
   * Fires when something outside the launcher (a new contact, a calendar event, a download) has
   * been re-indexed. Unlike [indexUpdated] it does not fire for favicons or usage, so the search
   * screen can re-run the typed query on it without churning while the user types.
   */
  val searchableContentChanged: kotlinx.coroutines.flow.SharedFlow<Unit> = _searchableContentChanged

  private val _favorites = kotlinx.coroutines.flow.MutableStateFlow<List<SearchResult>>(emptyList())
  val favorites: kotlinx.coroutines.flow.StateFlow<List<SearchResult>> = _favorites

  init {
    // The browser keeps tabs on pinned sites open before others; it reads the same list.
    com.searchlauncher.app.ui.browser.FavoriteSites.source = { _favorites.value }
  }

  private val _recentItems =
    kotlinx.coroutines.flow.MutableStateFlow<List<SearchResult>>(emptyList())
  val recentItems: kotlinx.coroutines.flow.StateFlow<List<SearchResult>> = _recentItems

  // Remember how many history items actually fit on this device's screen
  private var observedHistoryLimit: Int
    get() =
      context
        .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
        .getInt(Prefs.Launcher.OBSERVED_HISTORY_LIMIT, 10)
    set(value) {
      context
        .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
        .edit()
        .putInt(Prefs.Launcher.OBSERVED_HISTORY_LIMIT, value)
        .apply()
    }

  fun updateObservedHistoryLimit(limit: Int) {
    if (limit > 0 && limit > observedHistoryLimit) {
      // Only increase the limit persistently if we found more space.
      // This prevents temporary layout fluctuations from shrinking the cache.
      observedHistoryLimit = limit
      _indexUpdated.tryEmit(Unit) // Trigger refresh to fill new slots
    }
  }

  private val usageStats = java.util.concurrent.ConcurrentHashMap<String, Int>()
  private val queryUsageStats = java.util.concurrent.ConcurrentHashMap<String, Int>()

  private val _usageRevision = kotlinx.coroutines.flow.MutableStateFlow(0)
  /**
   * Bumped whenever [usageStats] changes. The map itself is not observable, so UI that orders by
   * usage collects this and re-reads the counts it needs.
   */
  val usageRevision: kotlinx.coroutines.flow.StateFlow<Int> = _usageRevision

  /** Total launch count for a result, ignoring which query led to it. */
  fun globalUsage(namespace: String, id: String): Int = getGlobalUsageCount(namespace, id)

  suspend fun getContactChatActions(contact: SearchResult.Contact): List<ContactChatAction> =
    contactActionsRepository.getContactActions(contact)

  fun launchContactChatAction(contact: SearchResult.Contact, action: ContactChatAction): Boolean =
    contactActionsRepository.launchContactAction(contact, action)

  suspend fun initialize(): Result<Unit> =
    safeCall("SearchRepository", "Error initializing") {
      withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        loadUsageStats()
        markIndexingStarted()
        // Load cached favorites and history immediately for instant UI
        _favorites.value = loadResultsFromCache(true)
        val cachedHistory = loadResultsFromCache(false)
        // Strictly honor the observed limit for the initial frame to prevent jumpiness
        _recentItems.value = cachedHistory.take(observedHistoryLimit)

        // The persisted snapshot can serve typing before AppSearch opens or checks its schema.
        val loadStart = System.currentTimeMillis()
        val fastCacheLoaded = loadFastIndexCache()
        if (fastCacheLoaded) {
          _isInitialized.value = true
          markIndexingFinished()
          android.util.Log.d(
            "SearchRepository",
            "Cached search ready in ${System.currentTimeMillis() - startTime}ms",
          )
        }

        val sessionFuture =
          LocalStorage.createSearchSessionAsync(
            LocalStorage.SearchContext.Builder(context, "searchlauncher_db").build()
          )
        appSearchSession = sessionFuture.await()

        try {
          val launcherApps =
            context.getSystemService(Context.LAUNCHER_APPS_SERVICE)
              as android.content.pm.LauncherApps
          launcherApps.registerCallback(
            launcherCallback,
            android.os.Handler(android.os.Looper.getMainLooper()),
          )

          registerContactsObserver()
          registerCalendarObserver()
          registerDownloadsObserver()
          privateSpace.start()
          pausedProfiles.start()
          scope.launch {
            // Re-run an open search and refresh the drawer when work apps are paused or resumed.
            pausedProfiles.pausedSerials.drop(1).collect { _searchableContentChanged.emit(Unit) }
          }

          // Pre-cache SearchLauncher's own icon for internal actions
          scope.launch {
            try {
              iconRepository.cacheAppIcon(context.packageName, "launcher_app_icon")
            } catch (e: Exception) {
              e.rethrowIfCancellation()
              e.printStackTrace()
            }
          }
        } catch (e: Exception) {
          e.rethrowIfCancellation()
          e.printStackTrace()
        }

        val setSchemaRequest =
          SetSchemaRequest.Builder().addDocumentClasses(AppSearchDocument::class.java).build()
        appSearchSession?.setSchemaAsync(setSchemaRequest)?.await()

        // Trigger history metadata refresh IMMEDIATELY.
        _indexUpdated.emit(Unit)

        if (fastCacheLoaded) {
          // Still load genuine AppSearch index async to ensure correctness
          scope.launch {
            loadFromIndex()
            storageReady.complete(Unit)
          }
        } else {
          loadFromIndex()
          storageReady.complete(Unit)
          android.util.Log.d(
            "SearchRepository",
            "loadFromIndex took ${System.currentTimeMillis() - loadStart}ms",
          )

          _isInitialized.value = true
          markIndexingFinished()

          android.util.Log.d(
            "SearchRepository",
            "Early Initialization (ready for UI) took ${System.currentTimeMillis() - startTime}ms",
          )
        }

        // Eagerly sync favorites and history metadata whenever IDs or the index changes
        scope.launch {
          val app = context.applicationContext as SearchLauncherApp
          kotlinx.coroutines.flow
            .combine(
              app.favoritesRepository.favoriteIds,
              app.historyRepository.historyIds,
              indexUpdated,
              pausedProfiles.pausedSerials,
            ) { favIds, histIds, _, paused ->
              Triple(favIds, histIds, paused)
            }
            .collect { (favIds, histIds, paused) ->
              getResults(favIds).let {
                _favorites.value = it
                saveResultsToCache(it, isFavorites = true)
              }
              // Recent apps from a paused work profile come back once it is turned on again.
              getResults(histIds, limit = observedHistoryLimit + 10).let {
                _recentItems.value = PausedProfiles.filterVisible(it, paused)
                saveResultsToCache(it, isFavorites = false)
              }
            }
        }

        // Perform full re-indexing in background to refresh any changes after a quiet window
        scope.launch {
          delay(2000) // Give the UI 2 seconds to load icons and settle

          val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
          val lastReindex = prefs.getLong(Prefs.Launcher.LAST_REINDEX_TIMESTAMP, 0L)
          val currentTime = System.currentTimeMillis()
          // Re-index only if empty or older than 4 hours
          val isStale = (currentTime - lastReindex) > (12 * 60 * 60 * 1000)
          val hasDocs = documentSnapshot.isNotEmpty()

          if (hasDocs && !isStale) {
            android.util.Log.d(
              "SearchRepository",
              "Index is fresh (last: $lastReindex), skipping re-index",
            )
            // Anything can change while we aren't running, so the freshness window alone would
            // hide it for hours. Cheap fingerprint checks catch that. Apps included: the catalog
            // moves while the launcher is dead, and the launcher being dead is exactly what
            // installing or updating one does to it.
            refreshAppsIfChanged()
            refreshContactsIfChanged()
            refreshCalendarIfChanged()
            refreshDownloadsIfChanged()
            return@launch
          }

          // Rebuild in the background while the live snapshot stays searchable.
          // Only surface indexing UI when there is no existing index to serve.
          markIndexingStarted()
          val backgroundStart = System.currentTimeMillis()

          try {
            indexWriteMutex.withLock {
              val appsStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              // Also refreshes dynamic and static shortcuts for the current catalog.
              indexApps()
              android.util.Log.d(
                "SearchRepository",
                "indexApps took ${System.currentTimeMillis() - appsStart}ms",
              )

              val customStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              indexCustomShortcuts()
              android.util.Log.d(
                "SearchRepository",
                "indexCustomShortcuts took ${System.currentTimeMillis() - customStart}ms",
              )

              val contactsStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              indexContacts()
              android.util.Log.d(
                "SearchRepository",
                "indexContacts took ${System.currentTimeMillis() - contactsStart}ms",
              )

              val calendarStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              indexCalendar()
              android.util.Log.d(
                "SearchRepository",
                "indexCalendar took ${System.currentTimeMillis() - calendarStart}ms",
              )

              val downloadsStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              indexDownloads()
              android.util.Log.d(
                "SearchRepository",
                "indexDownloads took ${System.currentTimeMillis() - downloadsStart}ms",
              )

              val snippetsStart = System.currentTimeMillis()
              pauseIndexingIfSearchIsActive()
              indexSnippets()
              android.util.Log.d(
                "SearchRepository",
                "indexSnippets took ${System.currentTimeMillis() - snippetsStart}ms",
              )
            }

            android.util.Log.d(
              "SearchRepository",
              "Background Re-indexing took ${System.currentTimeMillis() - backgroundStart}ms",
            )
            saveFastIndexCache()
            prefs
              .edit()
              .putLong(Prefs.Launcher.LAST_REINDEX_TIMESTAMP, System.currentTimeMillis())
              .apply()
            _indexUpdated.emit(Unit)
          } finally {
            markIndexingFinished()
          }
        }
      }
    }

  private suspend fun loadFromIndex() =
    withContext(IndexingDispatchers.limited) {
      val session = appSearchSession ?: return@withContext
      try {
        indexWriteMutex.withLock {
          val searchSpec =
            SearchSpec.Builder()
              .setTermMatch(SearchSpec.TERM_MATCH_PREFIX)
              .setResultCountPerPage(1000)
              .build()

          val searchResults = session.search("", searchSpec)
          val allDocs = mutableListOf<AppSearchDocument>()

          var page = searchResults.nextPageAsync.await()
          while (page.isNotEmpty()) {
            if (documentSnapshot.isNotEmpty()) pauseIndexingIfSearchIsActive()
            allDocs.addAll(
              page.mapNotNull { it.genericDocument.toDocumentClass(AppSearchDocument::class.java) }
            )
            page = searchResults.nextPageAsync.await()
          }

          // Never clobber a usable live snapshot with an empty durable read (e.g. mid-rebuild).
          if (allDocs.isEmpty() && documentSnapshot.isNotEmpty()) {
            android.util.Log.w(
              "SearchRepository",
              "Ignoring empty AppSearch load; keeping live search snapshot",
            )
            return@withLock
          }

          documentSnapshot = allDocs.map { wrap(it) }.sortedBy { it.namespaceInt }
          updateAppsCache()
          saveFastIndexCache()
          _indexUpdated.emit(Unit)
          android.util.Log.d("SearchRepository", "Loaded ${allDocs.size} documents from index")
        }
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to load from index", e)
        Sentry.captureException(e)
      }
    }

  internal suspend fun loadFastIndexCache(): Boolean =
    withContext(Dispatchers.IO) {
      try {
        val file = File(context.cacheDir, "fast_index_cache.json")
        if (!file.exists()) return@withContext false

        val jsonString = file.readText()
        val jsonArray = JSONArray(jsonString)
        val allDocs = mutableListOf<AppSearchDocument>()

        for (i in 0 until jsonArray.length()) {
          val obj = jsonArray.getJSONObject(i)
          allDocs.add(
            AppSearchDocument(
              namespace = obj.optString("namespace", "apps"),
              id = obj.getString("id"),
              score = obj.optInt("score", 0),
              name = obj.getString("name"),
              intentUri = if (obj.has("intentUri")) obj.getString("intentUri") else null,
              description = if (obj.has("description")) obj.getString("description") else null,
              isAction = obj.optBoolean("isAction", false),
              iconResId = obj.optLong("iconResId", 0L),
            )
          )
        }

        documentSnapshot = allDocs.map { wrap(it) }.sortedBy { it.namespaceInt }
        updateAppsCache()
        true
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to load fast index cache", e)
        false
      }
    }

  internal suspend fun saveFastIndexCache() =
    withContext(Dispatchers.IO) {
      try {
        val allDocs = documentSnapshot.map { it.doc }
        val jsonArray = JSONArray()

        for (doc in allDocs) {
          val obj = JSONObject()
          obj.put("namespace", doc.namespace)
          obj.put("id", doc.id)
          obj.put("score", doc.score)
          obj.put("name", doc.name)
          if (doc.intentUri != null) obj.put("intentUri", doc.intentUri)
          if (doc.description != null) obj.put("description", doc.description)
          obj.put("isAction", doc.isAction)
          obj.put("iconResId", doc.iconResId)
          jsonArray.put(obj)
        }

        val tempFile = File(context.cacheDir, "fast_index_cache.tmp")
        val file = File(context.cacheDir, "fast_index_cache.json")
        tempFile.writeText(jsonArray.toString())
        tempFile.renameTo(file)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to save fast index cache", e)
      }
    }

  // packageNames: if null, full catalog rebuild; if provided, only those packages are queried
  // and swapped. Package-changed callbacks used to rebuild every app, every shortcut, and every
  // APK's static shortcuts — that is what made a single Play Store update hitch the UI.
  private suspend fun indexApps(packageNames: List<String>? = null) =
    withContext(IndexingDispatchers.limited) {
      android.util.Log.d(
        "SearchRepository",
        if (packageNames == null) "Indexing apps..."
        else "Indexing apps for ${packageNames.size} package(s)...",
      )
      val session = appSearchSession ?: return@withContext

      val apps = appIndexer.buildDocuments(::pauseIndexingIfSearchIsActive, packageNames)

      if (packageNames == null) {
        if (apps.isNotEmpty()) {
          putDocuments(session, apps)
          removeMissingDocuments(session, "apps", apps.map { it.id }.toSet())
          replaceCollection("apps", apps)
          // Recorded only for a full rebuild, and only once one has actually landed: a partial
          // update leaves the rest of the catalog untouched, so it has no business claiming the
          // whole of it is accounted for.
          appIndexer.readFingerprint()?.let {
            context
              .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
              .edit()
              .putString(Prefs.Launcher.APPS_FINGERPRINT, it)
              .apply()
          }
        } else {
          android.util.Log.w(
            "SearchRepository",
            "indexApps: No apps found. Skipping update to prevent accidental wipe.",
          )
        }
      } else {
        val foundIds = apps.map { it.id }.toSet()
        val missingIds =
          documentSnapshot
            .filter {
              it.doc.namespace == "apps" && it.packageName in packageNames && it.doc.id !in foundIds
            }
            .map { it.doc.id }
        // AppIndexer maps per-package query failures to an empty list, so "not in foundIds" is not
        // the same as "uninstalled". Only drop packages we can confirm are gone.
        val removedIds = missingIds.filterNot { isAppIdentityPresent(it) }
        putDocuments(session, apps)
        if (removedIds.isNotEmpty()) {
          try {
            session
              .removeAsync(RemoveByDocumentIdRequest.Builder("apps").addIds(removedIds).build())
              .await()
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            android.util.Log.e("SearchRepository", "Failed to remove uninstalled apps", e)
            Sentry.captureException(e)
          }
        }
        replaceDocumentsInNamespace("apps", (foundIds + removedIds).toSet(), apps)
      }

      try {
        indexShortcuts(packageNames)
        indexStaticShortcuts(packageNames)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error updating shortcuts after indexApps", e)
        Sentry.captureException(e)
      }
      updateAppsCache()
      _indexUpdated.emit(Unit)
    }

  // packageNames: if null, full re-index using all known apps; if provided, partial update for
  // just those packages (used by onShortcutsChanged to avoid re-querying every installed app).
  suspend fun indexShortcuts(packageNames: List<String>? = null) =
    withContext(IndexingDispatchers.limited) {
      val session = appSearchSession ?: return@withContext

      val isFullReindex = packageNames == null
      val packages =
        packageNames
          ?: (documentSnapshot.filter { it.namespaceInt == 1 }.mapNotNull { it.packageName } +
              (context.applicationContext as SearchLauncherApp)
                .favoritesRepository
                .favoriteIds
                .value
                .filter { it.startsWith("shortcuts/") }
                .map { ProfileItemIds.packageName(it.removePrefix("shortcuts/")) })
            .distinct()

      // Build first while the live snapshot still serves the previous shortcuts.
      val newShortcuts =
        shortcutIndexer.buildDynamicDocuments(packages, ::pauseIndexingIfSearchIsActive)
          ?: return@withContext

      putDocuments(session, newShortcuts)

      if (isFullReindex) {
        removeMissingDocuments(session, "shortcuts", newShortcuts.map { it.id }.toSet())
        replaceCollection("shortcuts", newShortcuts)
      } else {
        val previousIds =
          documentSnapshot
            .asSequence()
            .filter { sdoc -> sdoc.doc.namespace == "shortcuts" && sdoc.packageName in packages }
            .map { it.doc.id }
            .toSet()
        val keepIds = newShortcuts.map { it.id }.toSet()
        val staleIds = previousIds - keepIds
        if (staleIds.isNotEmpty()) {
          try {
            val removeRequest =
              RemoveByDocumentIdRequest.Builder("shortcuts").addIds(staleIds).build()
            session.removeAsync(removeRequest).await()
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            android.util.Log.e(
              "SearchRepository",
              "Failed to remove stale shortcuts for packages",
              e,
            )
          }
        }
        synchronized(this@SearchRepository) {
          val filtered =
            documentSnapshot.filter { sdoc ->
              sdoc.doc.namespace != "shortcuts" || sdoc.packageName !in packages
            }
          documentSnapshot = (filtered + newShortcuts.map { wrap(it) }).sortedBy { it.namespaceInt }
        }
      }

      _indexUpdated.emit(Unit)
    }

  suspend fun indexCustomShortcuts() =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val session = appSearchSession ?: return@withContext

      // Build first; put; remove stale; then atomically swap both namespaces in memory.
      val allDocs = shortcutIndexer.buildCustomDocuments()
      putDocuments(session, allDocs)

      val searchShortcutIds =
        allDocs.asSequence().filter { it.namespace == "search_shortcuts" }.map { it.id }.toSet()
      val appShortcutIds =
        allDocs.asSequence().filter { it.namespace == "app_shortcuts" }.map { it.id }.toSet()
      removeMissingDocuments(session, "search_shortcuts", searchShortcutIds)
      removeMissingDocuments(session, "app_shortcuts", appShortcutIds)

      replaceCollections(
        mapOf(
          "search_shortcuts" to allDocs.filter { it.namespace == "search_shortcuts" },
          "app_shortcuts" to allDocs.filter { it.namespace == "app_shortcuts" },
        )
      )
    }

  suspend fun indexStaticShortcuts(packageNames: List<String>? = null) =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val session = appSearchSession ?: return@withContext
      val docs = shortcutIndexer.buildStaticDocuments(::pauseIndexingIfSearchIsActive, packageNames)

      putDocuments(session, docs)
      if (packageNames == null) {
        removeMissingDocuments(session, "static_shortcuts", docs.map { it.id }.toSet())
        replaceCollection("static_shortcuts", docs)
      } else {
        val previousIds =
          documentSnapshot
            .asSequence()
            .filter { sdoc ->
              sdoc.doc.namespace == "static_shortcuts" &&
                packageNames.any { sdoc.doc.id.startsWith("$it/") }
            }
            .map { it.doc.id }
            .toSet()
        val keepIds = docs.map { it.id }.toSet()
        val staleIds = previousIds - keepIds
        if (staleIds.isNotEmpty()) {
          try {
            session
              .removeAsync(
                RemoveByDocumentIdRequest.Builder("static_shortcuts").addIds(staleIds).build()
              )
              .await()
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            android.util.Log.e(
              "SearchRepository",
              "Failed to remove stale static shortcuts for packages",
              e,
            )
          }
        }
        synchronized(this@SearchRepository) {
          val filtered =
            documentSnapshot.filter { sdoc ->
              sdoc.doc.namespace != "static_shortcuts" ||
                packageNames.none { sdoc.doc.id.startsWith("$it/") }
            }
          documentSnapshot = (filtered + docs.map { wrap(it) }).sortedBy { it.namespaceInt }
        }
      }
    }

  /** Coalesces the burst of change notifications an account sync produces into one rebuild. */
  private var contactsRefreshJob: kotlinx.coroutines.Job? = null

  private val contactsObserver =
    object :
      android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
      override fun onChange(selfChange: Boolean) = onChange(selfChange, null)

      override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
        contactsRefreshJob?.cancel()
        contactsRefreshJob =
          scope.launch {
            delay(CONTACTS_REFRESH_DEBOUNCE_MS)
            android.util.Log.d("SearchRepository", "Contacts changed, re-indexing")
            refreshContacts()
          }
      }
    }

  /**
   * Registering needs READ_CONTACTS, which may only be granted after startup, so this is retried
   * from [indexContacts] and must not register twice.
   */
  @Volatile private var contactsObserverRegistered = false

  @Synchronized
  private fun registerContactsObserver() {
    if (contactsObserverRegistered) return
    try {
      context.contentResolver.registerContentObserver(
        ContactsContract.Contacts.CONTENT_URI,
        // The provider notifies on the authority root as well as on individual contacts.
        true,
        contactsObserver,
      )
      contactsObserverRegistered = true
    } catch (e: SecurityException) {
      // Expected while the permission is missing or the provider does not exist on this device.
      android.util.Log.w("SearchRepository", "Cannot observe contacts", e)
    } catch (e: Exception) {
      android.util.Log.e("SearchRepository", "Failed to observe contacts", e)
      Sentry.captureException(e)
    }
  }

  /** Rebuilds the contacts namespace and republishes the snapshot to the UI. */
  private suspend fun refreshContacts() {
    indexWriteMutex.withLock { indexContacts() }
    saveFastIndexCache()
    _indexUpdated.emit(Unit)
    _searchableContentChanged.emit(Unit)
  }

  /** Rebuilds contacts only when the provider reports a different set than we last indexed. */
  private suspend fun refreshContactsIfChanged() =
    withContext(Dispatchers.IO) {
      if (
        context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) !=
          android.content.pm.PackageManager.PERMISSION_GRANTED
      ) {
        return@withContext
      }
      val fingerprint = contactIndexer.readFingerprint() ?: return@withContext
      val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
      if (fingerprint == prefs.getString(Prefs.Launcher.CONTACTS_FINGERPRINT, null))
        return@withContext

      android.util.Log.d("SearchRepository", "Contacts changed while away, re-indexing")
      refreshContacts()
    }

  /**
   * Called when the launcher comes back to the foreground. Change notifications are not reliable
   * while we sit in the background (cached processes can be frozen, the observer may not be
   * registered yet), and adding a contact in another app is exactly that situation, so compare the
   * cheap fingerprint instead of waiting for the next restart.
   */
  fun onLauncherResumed() {
    if (!storageReady.isCompleted) return
    // An observer-triggered rebuild is already on its way.
    if (contactsRefreshJob?.isActive == true) return
    scope.launch {
      try {
        refreshContactsIfChanged()
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.w("SearchRepository", "Contacts resume check failed", e)
      }
    }
  }

  suspend fun indexContacts() =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val session = appSearchSession ?: return@withContext
      val permission = context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
      if (permission != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        android.util.Log.w("SearchRepository", "READ_CONTACTS permission denied")
        return@withContext
      }
      // Without this a permission granted after startup indexes once and then never sees changes.
      registerContactsObserver()
      android.util.Log.d("SearchRepository", "Indexing contacts...")

      // Read before building: a change landing mid-build then leaves us with the older
      // fingerprint, so the next startup rebuilds rather than silently skipping the update.
      val fingerprint = contactIndexer.readFingerprint()
      val contacts = contactIndexer.buildDocuments(::pauseIndexingIfSearchIsActive)

      if (contacts.isNotEmpty()) {
        android.util.Log.d("SearchRepository", "Indexed ${contacts.size} contacts")
        putDocuments(session, contacts)
        removeMissingDocuments(session, "contacts", contacts.map { it.id }.toSet())
        replaceCollection("contacts", contacts)
        context
          .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
          .edit()
          .putString(Prefs.Launcher.CONTACTS_FINGERPRINT, fingerprint)
          .apply()
      } else {
        // Keep the previous contacts snapshot if the provider returns nothing — avoids wiping
        // on transient provider failures while a background rebuild is running.
        android.util.Log.d("SearchRepository", "No contacts found to index")
      }
    }

  /** Coalesces calendar provider bursts into one rebuild. */
  private var calendarRefreshJob: kotlinx.coroutines.Job? = null

  private val calendarObserver =
    object :
      android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
      override fun onChange(selfChange: Boolean) = onChange(selfChange, null)

      override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
        calendarRefreshJob?.cancel()
        calendarRefreshJob =
          scope.launch {
            delay(CALENDAR_REFRESH_DEBOUNCE_MS)
            android.util.Log.d("SearchRepository", "Calendar changed, re-indexing")
            refreshCalendar()
          }
      }
    }

  private fun registerCalendarObserver() {
    try {
      context.contentResolver.registerContentObserver(
        CalendarContract.Events.CONTENT_URI,
        true,
        calendarObserver,
      )
    } catch (e: SecurityException) {
      // Expected while the permission is missing or the provider does not exist on this device.
      android.util.Log.w("SearchRepository", "Cannot observe calendar", e)
    } catch (e: Exception) {
      android.util.Log.e("SearchRepository", "Failed to observe calendar", e)
      Sentry.captureException(e)
    }
  }

  private suspend fun refreshCalendar() {
    indexWriteMutex.withLock { indexCalendar() }
    saveFastIndexCache()
    _indexUpdated.emit(Unit)
    _searchableContentChanged.emit(Unit)
  }

  private suspend fun refreshCalendarIfChanged() =
    withContext(Dispatchers.IO) {
      if (
        context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) !=
          android.content.pm.PackageManager.PERMISSION_GRANTED
      ) {
        return@withContext
      }
      val fingerprint = calendarIndexer.readFingerprint() ?: return@withContext
      val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
      if (fingerprint == prefs.getString(Prefs.Launcher.CALENDAR_FINGERPRINT, null))
        return@withContext

      android.util.Log.d("SearchRepository", "Calendar changed while away, re-indexing")
      refreshCalendar()
    }

  suspend fun indexCalendar() =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val session = appSearchSession ?: return@withContext
      val permission = context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)
      if (permission != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        android.util.Log.w("SearchRepository", "READ_CALENDAR permission denied")
        removeMissingDocuments(session, CalendarIndexer.NAMESPACE, emptySet())
        replaceCollection(CalendarIndexer.NAMESPACE, emptyList())
        return@withContext
      }
      android.util.Log.d("SearchRepository", "Indexing calendar...")
      val fingerprint = calendarIndexer.readFingerprint()
      val events = calendarIndexer.buildDocuments(::pauseIndexingIfSearchIsActive)
      android.util.Log.d("SearchRepository", "Indexed ${events.size} calendar events")
      putDocuments(session, events)
      removeMissingDocuments(session, CalendarIndexer.NAMESPACE, events.map { it.id }.toSet())
      replaceCollection(CalendarIndexer.NAMESPACE, events)
      context
        .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
        .edit()
        .putString(Prefs.Launcher.CALENDAR_FINGERPRINT, fingerprint)
        .apply()
    }

  /** MediaStore notifies often during a download; wait for the burst to settle. */
  private var downloadsRefreshJob: kotlinx.coroutines.Job? = null

  private val downloadsObserver =
    object :
      android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
      override fun onChange(selfChange: Boolean) = onChange(selfChange, null)

      override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
        downloadsRefreshJob?.cancel()
        downloadsRefreshJob =
          scope.launch {
            delay(DOWNLOADS_REFRESH_DEBOUNCE_MS)
            android.util.Log.d("SearchRepository", "Downloads changed, re-indexing")
            refreshDownloads()
          }
      }
    }

  private fun registerDownloadsObserver() {
    try {
      context.contentResolver.registerContentObserver(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        true,
        downloadsObserver,
      )
    } catch (e: Exception) {
      android.util.Log.e("SearchRepository", "Failed to observe downloads", e)
      Sentry.captureException(e)
    }
  }

  /**
   * Public so granting the Downloads folder can re-index on the spot rather than on next resume.
   */
  suspend fun refreshDownloads() {
    indexWriteMutex.withLock { indexDownloads() }
    saveFastIndexCache()
    _indexUpdated.emit(Unit)
    _searchableContentChanged.emit(Unit)
  }

  private suspend fun refreshAppsIfChanged() =
    withContext(IndexingDispatchers.limited) {
      val fingerprint = appIndexer.readFingerprint() ?: return@withContext
      val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
      if (fingerprint == prefs.getString(Prefs.Launcher.APPS_FINGERPRINT, null)) return@withContext

      android.util.Log.d("SearchRepository", "Apps changed while away, re-indexing")
      indexWriteMutex.withLock { indexApps() }
    }

  private suspend fun refreshDownloadsIfChanged() =
    withContext(Dispatchers.IO) {
      val fingerprint = downloadIndexer.readFingerprint() ?: return@withContext
      val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
      if (fingerprint == prefs.getString(Prefs.Launcher.DOWNLOADS_FINGERPRINT, null))
        return@withContext

      android.util.Log.d("SearchRepository", "Downloads changed while away, re-indexing")
      refreshDownloads()
    }

  suspend fun indexDownloads() =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val session = appSearchSession ?: return@withContext
      android.util.Log.d("SearchRepository", "Indexing downloads...")
      val fingerprint = downloadIndexer.readFingerprint()
      val files = downloadIndexer.buildDocuments(::pauseIndexingIfSearchIsActive)
      android.util.Log.d("SearchRepository", "Indexed ${files.size} downloads")
      putDocuments(session, files)
      removeMissingDocuments(session, DownloadIndexer.NAMESPACE, files.map { it.id }.toSet())
      replaceCollection(DownloadIndexer.NAMESPACE, files)
      context
        .getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
        .edit()
        .putString(Prefs.Launcher.DOWNLOADS_FINGERPRINT, fingerprint)
        .apply()
    }

  suspend fun resetIndex() =
    withContext(Dispatchers.IO) {
      if (appSearchSession == null) return@withContext
      try {
        // Keep serving the existing snapshot while the new index builds; only show the
        // indexing indicator when there is nothing searchable yet.
        withContext(Dispatchers.Main) { markIndexingStarted() }

        // Clear manual usage persistence
        resetUsageStats()
        getFavoritesCacheFile().delete()
        _favorites.value = emptyList() // Explicitly clear favorites

        // Clear timestamp to ensure future "fresh" checks fail until we are done
        val prefs = context.getSharedPreferences(Prefs.Launcher.FILE, Context.MODE_PRIVATE)
        prefs.edit().remove(Prefs.Launcher.LAST_REINDEX_TIMESTAMP).apply()

        // Rebuild in place: each indexer puts new docs, removes stale ones, then atomically
        // swaps its namespace in the live snapshot. Bookmarks/web_saved are left untouched.
        indexWriteMutex.withLock {
          indexApps()
          indexCustomShortcuts()
          indexContacts()
          indexCalendar()
          indexDownloads()
          indexSnippets()
        }

        prefs
          .edit()
          .putLong(Prefs.Launcher.LAST_REINDEX_TIMESTAMP, System.currentTimeMillis())
          .apply()
        saveFastIndexCache()
        _indexUpdated.emit(Unit)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error during resetIndex", e)
        Sentry.captureException(e)
      } finally {
        withContext(Dispatchers.Main) { markIndexingFinished() }
      }
    }

  suspend fun resetAppData() =
    withContext(Dispatchers.IO) {
      val session = appSearchSession ?: return@withContext
      try {
        // Full wipe intentionally clears the live snapshot; indexing UI is expected here.
        withContext(Dispatchers.Main) { _isIndexing.value = true }

        // Clear all local state
        resetUsageStats()
        val app = context.applicationContext as SearchLauncherApp

        // Wipe all repositories
        app.favoritesRepository.clear()
        app.historyRepository.clearHistory()
        app.shortcutSearchHistory.clear()
        app.wallpaperRepository.clearAll()
        app.snippetsRepository.clearAll()
        app.widgetRepository.clearAllWidgets()

        // Clear caches and memory
        getFavoritesCacheFile().delete()
        getHistoryCacheFile().delete()
        _favorites.value = emptyList()
        _recentItems.value = emptyList()
        documentSnapshot = emptyList()
        File(context.cacheDir, "fast_index_cache.json").delete()

        indexWriteMutex.withLock {
          // Full AppSearch wipe
          val setSchemaRequest = SetSchemaRequest.Builder().setForceOverride(true).build()
          session.setSchemaAsync(setSchemaRequest).await()

          val initSchemaRequest =
            SetSchemaRequest.Builder().addDocumentClasses(AppSearchDocument::class.java).build()
          session.setSchemaAsync(initSchemaRequest).await()

          // Re-index core only. indexApps also refreshes dynamic and static shortcuts.
          indexApps()
          indexCustomShortcuts()
        }

        // Reset first run flag and clear wallpaper URI to reveal system wallpaper
        context.dataStore.edit { preferences ->
          preferences[com.searchlauncher.app.ui.PreferencesKeys.IS_FIRST_RUN] = true
          preferences.remove(com.searchlauncher.app.ui.PreferencesKeys.BACKGROUND_LAST_IMAGE_URI)
        }

        // Signal update
        _indexUpdated.emit(Unit)

        android.util.Log.d("SearchRepository", "Full app data reset completed")
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error during resetAppData", e)
        Sentry.captureException(e)
      } finally {
        withContext(Dispatchers.Main) { markIndexingFinished() }
      }
    }

  suspend fun getResults(ids: List<String>, limit: Int = 100): List<SearchResult> =
    withContext(Dispatchers.IO) {
      if (ids.isEmpty()) return@withContext emptyList()
      // Accept both namespaced keys (`namespace/id`) and legacy bare app package ids.
      val targetKeys = ids.take(limit).map { FavoriteKeys.normalize(it) }
      val parsedKeys = targetKeys.mapNotNull { key -> FavoriteKeys.parse(key)?.let { key to it } }

      // 1. Try Memory Cache (namespace + id)
      val resolved = linkedMapOf<String, AppSearchDocument>()
      for ((key, nsAndId) in parsedKeys) {
        val (namespace, id) = nsAndId
        documentByNamespaceAndId[documentLookupKey(namespace, id)]?.let { resolved[key] = it.doc }
      }

      // 2. Fetch missing from DB, scoped to each key's namespace
      val missing = parsedKeys.filter { (key, _) -> key !in resolved }
      if (missing.isNotEmpty() && appSearchSession != null) {
        val byNamespace = missing.groupBy({ it.second.first }, { it.first to it.second.second })
        for ((namespace, entries) in byNamespace) {
          try {
            val req =
              androidx.appsearch.app.GetByDocumentIdRequest.Builder(namespace)
                .addIds(entries.map { it.second })
                .build()
            val resp = appSearchSession?.getByDocumentIdAsync(req)?.await()
            resp?.successes?.forEach { (id, gDoc) ->
              val doc = gDoc.toDocumentClass(AppSearchDocument::class.java)
              val key = FavoriteKeys.of(namespace, id)
              if (key in targetKeys) {
                resolved[key] = doc
              }
            }
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            // Ignore failures for specific namespaces
            Sentry.captureException(e)
          }
        }
      }

      targetKeys.mapNotNull { key ->
        resolved[key]?.let { convertDocumentToResult(wrap(it), 100, saveToDisk = true) }
      }
    }

  suspend fun getSearchShortcuts(limit: Int = 100): List<SearchResult> =
    withContext(Dispatchers.IO) {
      try {
        if (limit <= 0) return@withContext emptyList()
        val app = context.applicationContext as? SearchLauncherApp
        val configured = app?.searchShortcutRepository?.items?.value
        // The index lags a removal until indexCustomShortcuts has run again, so a shortcut the user
        // just removed in settings would otherwise keep being offered under every query.
        val configuredIds = configured?.mapTo(HashSet()) { "search_${it.id}" }
        val shortcuts =
          if (configuredIds == null) searchShortcutDocuments
          else searchShortcutDocuments.filter { it.id in configuredIds }

        val results =
          if (shortcuts.isEmpty()) {
            val repoShortcuts = configured ?: emptyList()
            val sortedRepoShortcuts =
              SearchOptions.rankByUsage(repoShortcuts, { it.id }, { it.description }) { id ->
                getGlobalUsageCount(SearchOptions.NAMESPACE, id)
              }
            sortedRepoShortcuts.take(limit).map { shortcut ->
              val cacheKey = "search_shortcut_${shortcut.id}"
              var icon = iconRepository.getMemory(cacheKey)
              if (icon == null) {
                icon = iconGenerator.getShortcutIcon(shortcut)
                if (icon != null) {
                  iconRepository.putMemory(cacheKey, icon)
                }
              }
              SearchResult.SearchIntent(
                id = shortcut.id,
                namespace = "search_shortcuts",
                title = shortcut.description,
                subtitle = shortcut.searchHint,
                icon = icon,
                trigger = shortcut.alias,
                rankingScore = 0,
              )
            }
          } else {
            val sortedShortcuts =
              SearchOptions.rankByUsage(shortcuts, { it.id }, { it.name }) { id ->
                getGlobalUsageCount(SearchOptions.NAMESPACE, id)
              }
            sortedShortcuts
              .take(limit)
              .map { doc ->
                convertDocumentToResult(wrap(doc), 100, allowIpc = false, allowDisk = false)
              }
              .filterIsInstance<SearchResult.SearchIntent>()
          }

        return@withContext results.take(limit)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error getting search shortcuts", e)
        Sentry.captureException(e)
        return@withContext emptyList()
      }
    }

  suspend fun reportUsage(
    namespace: String,
    id: String,
    query: String? = null,
    wasFirstResult: Boolean = false,
  ) =
    withContext(Dispatchers.IO) {
      val session = appSearchSession
      try {
        android.util.Log.d(
          "SearchRepository",
          "reportUsage: namespace=$namespace, id=$id, query=$query",
        )

        // Only report usage to AppSearch for documents that are actually in the index. Many results
        // are built on the fly (search shortcut suggestions, widgets, default actions, calculator)
        // and AppSearch rejects those with "Failed to find DocumentId by key".
        if (
          session != null && documentByNamespaceAndId.containsKey(documentLookupKey(namespace, id))
        ) {
          try {
            val request =
              androidx.appsearch.app.ReportUsageRequest.Builder(namespace, id)
                .setUsageTimestampMillis(System.currentTimeMillis())
                .build()
            session.reportUsageAsync(request).await()
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            // Best effort: the in-memory snapshot can briefly list a document the index lost.
            android.util.Log.w(
              "SearchRepository",
              "AppSearch reportUsage failed for $namespace:$id",
              e,
            )
          }
        }

        // Persistent history for apps
        if (namespace == "apps") {
          (context.applicationContext as SearchLauncherApp).historyRepository.addHistoryItem(id)
          _indexUpdated.emit(Unit)
        }

        // Manual usage persistence. Global usage is deliberately weak during ranking; query usage
        // captures "when I type these letters, prefer this result".
        val storedId = canonicalUsageId(namespace, id)
        val usageKey = usageKey(namespace, storedId)
        usageStats[usageKey] = (usageStats[usageKey] ?: 0) + 1
        _usageRevision.update { it + 1 }
        normalizedUsageQuery(query)?.let { normalizedQuery ->
          recordQueryUsage(normalizedQuery, namespace, storedId)
        }
        saveUsageStats()

        // Only invalidate the cache if we picked a result that wasn't first
        // (meaning the order might change next time)
        if (!wasFirstResult && query != null && query.isNotEmpty()) {
          // Cache logic removed
        }
        if (id.startsWith("smart_action_url_")) {
          val url = id.removePrefix("smart_action_url_").trim()
          scope.launch {
            android.util.Log.d("SearchRepository", "Found smart action URL, indexing: $url")
            indexWebUrl(url)
          }
        }
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error reporting usage", e)
        Sentry.captureException(e)
      }
    }

  fun reportUsageAsync(
    namespace: String,
    id: String,
    query: String? = null,
    wasFirstResult: Boolean = false,
  ) {
    scope.launch { reportUsage(namespace, id, query, wasFirstResult) }
  }

  suspend fun indexWebUrl(url: String, title: String? = null) =
    withContext(Dispatchers.IO) {
      val session =
        appSearchSession
          ?: run {
            android.util.Log.e("SearchRepository", "indexWebUrl: session is null")
            return@withContext
          }

      val trimmedUrl = url.trim()
      if (trimmedUrl.isEmpty()) return@withContext

      if (!isWebHistoryEnabled()) {
        android.util.Log.d("SearchRepository", "Web history storage is disabled in settings")
        return@withContext
      }

      // A saved bookmark already represents this page (under a title the user chose); recording it
      // as history too would show the same page twice in search results.
      if (
        documentByNamespaceAndId.containsKey(
          documentLookupKey("web_saved", savedBookmarkId(trimmedUrl))
        )
      ) {
        return@withContext
      }

      val displayTitle =
        title ?: trimmedUrl.removePrefix("https://").removePrefix("http://").removeSuffix("/")

      val doc =
        AppSearchDocument(
          namespace = "web_bookmarks",
          id = "web_${trimmedUrl.hashCode()}",
          name = displayTitle,
          score = 1,
          intentUri = if (!trimmedUrl.startsWith("http")) "https://$trimmedUrl" else trimmedUrl,
          description = trimmedUrl,
        )

      try {
        android.util.Log.d(
          "SearchRepository",
          "Actually putting web doc into AppSearch: ${doc.id} ($trimmedUrl)",
        )
        val request = PutDocumentsRequest.Builder().addDocuments(doc).build()
        val result = session.putAsync(request).await()

        if (result.isSuccess) {
          android.util.Log.d("SearchRepository", "Successfully indexed $trimmedUrl")
        } else {
          android.util.Log.e("SearchRepository", "Failed to index $trimmedUrl: ${result.failures}")
        }

        synchronized(this) {
          val filtered = documentSnapshot.filter { it.doc.id != doc.id }
          documentSnapshot = (filtered + wrap(doc)).sortedBy { it.namespaceInt }
        }
        saveFastIndexCache()
        _indexUpdated.emit(Unit)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Exception in indexWebUrl for $trimmedUrl", e)
        Sentry.captureException(e)
      }
    }

  data class SavedBookmark(val url: String, val title: String)

  /** Read durable bookmarks, including entries not yet loaded into the search snapshot. */
  suspend fun exportBookmarks(): List<SavedBookmark> =
    withContext(Dispatchers.IO) {
      val session = checkNotNull(appSearchSession) { "Search is still starting; try again shortly" }
      val results =
        session.search("", SearchSpec.Builder().addFilterNamespaces("web_saved").build())
      try {
        val bookmarks = mutableListOf<SavedBookmark>()
        var page = results.nextPageAsync.await()
        while (page.isNotEmpty()) {
          page.forEach {
            val doc = it.genericDocument.toDocumentClass(AppSearchDocument::class.java)
            bookmarks +=
              SavedBookmark(
                doc.description.orEmpty().ifBlank {
                  requireNotNull(doc.intentUri) { "Bookmark has no URL" }
                },
                doc.name,
              )
          }
          page = results.nextPageAsync.await()
        }
        bookmarks
      } finally {
        results.close()
      }
    }

  /**
   * Explicitly bookmarks a page from the browser. Unlike [indexWebUrl] this ignores the
   * store-web-history preference (it's a deliberate user action, not passive tracking) and lands in
   * its own namespace, so "Remove all web history" leaves saved bookmarks alone.
   *
   * Returns false if the bookmark could not be stored.
   */
  suspend fun saveBookmark(url: String, title: String? = null): Boolean =
    withContext(Dispatchers.IO) {
      val session = appSearchSession ?: return@withContext false

      val trimmedUrl = url.trim()
      if (trimmedUrl.isEmpty()) return@withContext false

      val displayTitle =
        title?.takeIf { it.isNotBlank() }
          ?: trimmedUrl.removePrefix("https://").removePrefix("http://").removeSuffix("/")

      val doc =
        AppSearchDocument(
          namespace = "web_saved",
          id = savedBookmarkId(trimmedUrl),
          name = displayTitle,
          score = 1,
          intentUri = if (!trimmedUrl.startsWith("http")) "https://$trimmedUrl" else trimmedUrl,
          description = trimmedUrl,
        )

      try {
        val request = PutDocumentsRequest.Builder().addDocuments(doc).build()
        val result = session.putAsync(request).await()

        if (!result.isSuccess) {
          android.util.Log.e(
            "SearchRepository",
            "Failed to save bookmark $trimmedUrl: ${result.failures}",
          )
          return@withContext false
        }

        synchronized(this) {
          val filtered = documentSnapshot.filter { it.doc.id != doc.id }
          documentSnapshot = (filtered + wrap(doc)).sortedBy { it.namespaceInt }
        }
        saveFastIndexCache()
        _indexUpdated.emit(Unit)
        true
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Exception saving bookmark $trimmedUrl", e)
        Sentry.captureException(e)
        false
      }
    }

  /**
   * Saves [url] as a bookmark and pins it, which is how a tab becomes a site favorite without
   * pinning the tab id itself — that id would dangle the moment the tab closed.
   */
  suspend fun saveAndFavoriteBookmark(url: String, title: String? = null): Boolean {
    if (!saveBookmark(url, title)) return false
    val app = context.applicationContext as? SearchLauncherApp ?: return true
    app.favoritesRepository.addFavorite("web_saved", savedBookmarkId(url.trim()))
    return true
  }

  /**
   * Pins or unpins [result], including a tab dragged onto favorites: that writes a bookmark and
   * pins the bookmark rather than the tab id.
   */
  suspend fun pinOrUnpinFavorite(
    result: SearchResult,
    treatFavoritedSitesAsApps: Boolean,
  ): Boolean {
    val app = context.applicationContext as? SearchLauncherApp ?: return false
    return when (val plan = pinFavoritePlan(result, _favorites.value, treatFavoritedSitesAsApps)) {
      is PinFavoritePlan.Unpin -> {
        app.favoritesRepository.removeKeys(plan.keys)
        true
      }
      is PinFavoritePlan.Toggle -> {
        app.favoritesRepository.toggleFavorite(plan.result)
        true
      }
      is PinFavoritePlan.BookmarkAndPin -> saveAndFavoriteBookmark(plan.url, plan.title)
    }
  }

  /**
   * Stores a page's favicon so history and bookmark results can show it instead of a generic globe.
   *
   * Honours the web-history preference: writing an icon file for every visited host would leave a
   * record of browsing on disk that the user asked not to keep. Bookmarked sites are always stored,
   * since saving them is a deliberate action.
   */
  suspend fun saveFavicon(url: String, icon: Bitmap) =
    withContext(Dispatchers.IO) {
      val trimmedUrl = url.trim()
      val host = faviconHost(trimmedUrl) ?: return@withContext
      val cacheKey = faviconCacheKey(host)

      // A visit may redirect to another path on the bookmarked site. Icons are shared per host,
      // so the history opt-out must not prevent that visit from repairing a saved favorite.
      val isBookmarked =
        documentSnapshot.any {
          it.doc.namespace == "web_saved" && faviconHost(it.doc.intentUri.orEmpty()) == host
        }
      if (!isBookmarked && !isWebHistoryEnabled()) return@withContext

      faviconWriteMutex.withLock {
        // Compare the same pixels we persist, not the source dimensions or the file's age. A
        // changed favicon should update immediately; repeated identical callbacks do no disk IO.
        val ownedIcon = normalizedFavicon(icon) ?: return@withLock
        val previous = loadFavicon(trimmedUrl)
        if (previous != null && ownedIcon.sameAs(previous) && iconRepository.hasOnDisk(cacheKey)) {
          ownedIcon.recycle()
          return@withLock
        }
        val drawable = BitmapDrawable(context.resources, ownedIcon)
        iconRepository.putMemory(cacheKey, drawable)
        iconRepository.saveToDisk(cacheKey, drawable, force = true)
        // Existing favorites/recents may already hold the fallback globe. Re-resolve their icons.
        _indexUpdated.emit(Unit)
      }
    }

  /** Cached only: restoring an open tab never makes an extra network request. */
  suspend fun loadFavicon(url: String): Bitmap? =
    withContext(Dispatchers.IO) {
      val host = faviconHost(url) ?: return@withContext null
      val key = faviconCacheKey(host)
      val drawable =
        iconRepository.getMemory(key)
          ?: iconRepository.loadFromDisk(key)?.also { iconRepository.putMemory(key, it) }
      (drawable as? BitmapDrawable)?.bitmap
    }

  /** Defaults to enabled if the preference can't be read, matching the setting's own default. */
  private suspend fun isWebHistoryEnabled(): Boolean =
    try {
      context.dataStore.data.map { it[PreferencesKeys.STORE_WEB_HISTORY] ?: true }.first()
    } catch (e: Exception) {
      e.rethrowIfCancellation()
      android.util.Log.e("SearchRepository", "Error reading store_web_history pref", e)
      Sentry.captureException(e)
      true
    }

  private val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO)

  private val pendingAppPackages = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
  @Volatile private var pendingFullAppReindex = false
  private val appsRefreshGuard = Any()
  @Volatile private var appsRefreshRunning = false
  private var appsRefreshJob: kotlinx.coroutines.Job? = null

  /**
   * Coalesces launcher package events. A job that drains pending state and then exits can lose an
   * event that arrived after the drain but while the job was still marked active; enqueue and
   * "should I start a worker?" share [appsRefreshGuard], and the worker restarts from `finally` if
   * anything landed during shutdown.
   */
  private fun scheduleAppsRefresh(packageName: String? = null) {
    synchronized(appsRefreshGuard) {
      if (packageName == null) pendingFullAppReindex = true
      else pendingAppPackages[packageName] = true
      if (appsRefreshRunning) return
      appsRefreshRunning = true
      appsRefreshJob = scope.launch { drainAppsRefresh() }
    }
  }

  private suspend fun drainAppsRefresh() {
    try {
      while (true) {
        delay(APPS_REFRESH_DEBOUNCE_MS)
        val (full, packages) =
          synchronized(appsRefreshGuard) {
            val drainedFull = pendingFullAppReindex
            pendingFullAppReindex = false
            val drainedPackages = pendingAppPackages.keys.toList()
            pendingAppPackages.clear()
            drainedFull to drainedPackages
          }
        if (!full && packages.isEmpty()) return
        indexWriteMutex.withLock { if (full) indexApps() else indexApps(packages) }
        // An install or removal can change which shortcuts have anything to open, and the
        // shortcut index is built from that answer, so it has to be rebuilt alongside the apps.
        val app = context.applicationContext as SearchLauncherApp
        val wasLaunchable = app.searchShortcutRepository.launchable.value
        app.searchShortcutRepository.refreshAvailability()
        if (app.searchShortcutRepository.launchable.value != wasLaunchable) indexCustomShortcuts()
      }
    } finally {
      synchronized(appsRefreshGuard) {
        if (pendingFullAppReindex || pendingAppPackages.isNotEmpty()) {
          appsRefreshJob = scope.launch { drainAppsRefresh() }
        } else {
          appsRefreshRunning = false
        }
      }
    }
  }

  private fun isAppIdentityPresent(id: String): Boolean {
    if (!ProfileItemIds.hasProfile(id))
      return try {
        val apps =
          context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
        apps.isPackageEnabled(id, android.os.Process.myUserHandle())
      } catch (_: Exception) {
        true
      }
    val user = ProfileItemIds.user(context, id) ?: return false
    return try {
      val apps =
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
      apps.isPackageEnabled(ProfileItemIds.packageName(id), user)
    } catch (_: Exception) {
      true
    }
  }

  fun refreshPinnedShortcut(packageName: String) {
    scope.launch {
      storageReady.await()
      indexWriteMutex.withLock { indexShortcuts(listOf(packageName)) }
    }
  }

  /**
   * True when [packageName] is still installed for any profile we can see. Binder failures return
   * true so a transient PackageManager error cannot wipe a still-installed app from search.
   */
  internal fun isPackagePresent(packageName: String): Boolean {
    val launcherApps =
      context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
    for (profile in launcherApps.profiles) {
      if (PrivateSpaceProfiles.isPrivate(launcherApps, profile)) continue
      try {
        if (launcherApps.isPackageEnabled(packageName, profile)) return true
      } catch (_: Exception) {
        // Not installed for this profile, or the query failed — try the next one.
      }
    }
    return try {
      context.packageManager.getApplicationInfo(packageName, 0)
      true
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
      false
    } catch (_: Exception) {
      true
    }
  }

  private val launcherCallback =
    object : android.content.pm.LauncherApps.Callback() {
      override fun onPackageRemoved(packageName: String, user: android.os.UserHandle) {
        android.util.Log.d("SearchRepository", "onPackageRemoved: $packageName")
        scheduleAppsRefresh(packageName)
        iconRepository.invalidateShortcutIcons(packageName)
        iconRepository.invalidateSearchShortcutIcons()
        privateSpace.refresh()
      }

      override fun onPackageAdded(packageName: String, user: android.os.UserHandle) {
        android.util.Log.d("SearchRepository", "onPackageAdded: $packageName")
        scheduleAppsRefresh(packageName)
        iconRepository.invalidateSearchShortcutIcons()
        scope.launch { iconRepository.cacheAppIcon(packageName) }
        privateSpace.refresh()
      }

      override fun onPackageChanged(packageName: String, user: android.os.UserHandle) {
        scheduleAppsRefresh(packageName)
        scope.launch {
          iconRepository.cacheAppIcon(packageName)
          iconRepository.invalidateShortcutIcons(packageName)
        }
        privateSpace.refresh()
      }

      override fun onPackagesAvailable(
        packageNames: Array<out String>?,
        user: android.os.UserHandle,
        replacing: Boolean,
      ) {
        if (packageNames.isNullOrEmpty()) scheduleAppsRefresh()
        else packageNames.forEach { scheduleAppsRefresh(it) }
        privateSpace.refresh()
        pausedProfiles.refresh()
      }

      override fun onPackagesUnavailable(
        packageNames: Array<out String>?,
        user: android.os.UserHandle,
        replacing: Boolean,
      ) {
        if (packageNames.isNullOrEmpty()) scheduleAppsRefresh()
        else packageNames.forEach { scheduleAppsRefresh(it) }
        privateSpace.refresh()
        pausedProfiles.refresh()
      }

      override fun onShortcutsChanged(
        packageName: String,
        shortcuts: List<android.content.pm.ShortcutInfo>,
        user: android.os.UserHandle,
      ) {
        scope.launch {
          iconRepository.invalidateShortcutIcons(packageName)
          indexWriteMutex.withLock { indexShortcuts(listOf(packageName)) }
        }
      }
    }

  suspend fun removeBookmark(id: String, namespace: String = "web_bookmarks") =
    withContext(Dispatchers.IO) {
      val session = appSearchSession ?: return@withContext
      try {
        val request =
          androidx.appsearch.app.RemoveByDocumentIdRequest.Builder(namespace).addIds(id).build()
        val result = session.removeAsync(request).await()
        if (result.isSuccess) {
          android.util.Log.d(
            "SearchRepository",
            "Successfully removed bookmark from AppSearch: $id",
          )
        } else {
          android.util.Log.e(
            "SearchRepository",
            "AppSearch failed to remove bookmark $id: ${result.failures}",
          )
        }

        synchronized(this) {
          documentSnapshot =
            documentSnapshot.filter { !(it.doc.id == id && it.doc.namespace == namespace) }
        }
        saveFastIndexCache()
        _indexUpdated.emit(Unit)
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to remove bookmark: $id", e)
        Sentry.captureException(e)
      }
    }

  suspend fun clearWebHistory() =
    withContext(Dispatchers.IO) {
      val session = appSearchSession ?: return@withContext
      try {
        val removeSpec = SearchSpec.Builder().addFilterNamespaces("web_bookmarks").build()
        session.removeAsync("", removeSpec).await()

        synchronized(this) {
          documentSnapshot = documentSnapshot.filter { it.doc.namespace != "web_bookmarks" }
        }
        // Drop favicons for sites that only history referenced; saved bookmarks keep theirs.
        iconRepository.clearFavicons(
          keepKeys =
            documentSnapshot
              .asSequence()
              .filter { it.doc.namespace == "web_saved" }
              .mapNotNull { it.doc.intentUri?.let(::faviconHost) }
              .map(::faviconCacheKey)
              .toSet()
        )
        saveFastIndexCache()
        _indexUpdated.emit(Unit)
        android.util.Log.d("SearchRepository", "Cleared all web history")
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Failed to clear web history", e)
        Sentry.captureException(e)
      }
    }

  // indexContacts - Removed

  /** Persists a snippet then rebuilds the snippets namespace so search sees it immediately. */
  suspend fun saveSnippet(alias: String, content: String, previousAlias: String? = null) {
    val app = context.applicationContext as SearchLauncherApp
    if (previousAlias != null) {
      app.snippetsRepository.updateItem(previousAlias, alias, content)
    } else {
      app.snippetsRepository.addItem(alias, content)
    }
    indexSnippets()
  }

  /** Removes a snippet then rebuilds the snippets namespace so search drops it immediately. */
  suspend fun deleteSnippet(alias: String) {
    val app = context.applicationContext as SearchLauncherApp
    app.snippetsRepository.deleteItem(alias)
    indexSnippets()
  }

  suspend fun indexSnippets() =
    withContext(IndexingDispatchers.limited) {
      pauseIndexingIfSearchIsActive()
      val docs = snippetIndexer.buildDocuments()

      try {
        val session = appSearchSession
        if (session != null) {
          putDocuments(session, docs)
          removeMissingDocuments(session, "snippets", docs.map { it.id }.toSet())
        }
        // Keep the in-memory snapshot in sync even if AppSearch is not ready yet, so a snippet
        // added from Settings is searchable without waiting for a full reindex or restart.
        replaceCollection("snippets", docs)
        android.util.Log.d("SearchRepository", "Indexed ${docs.size} snippets")
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        e.printStackTrace()
        android.util.Log.e("SearchRepository", "Failed to index snippets", e)
        Sentry.captureException(e)
      }
    }

  private val _allApps = kotlinx.coroutines.flow.MutableStateFlow<List<SearchResult>>(emptyList())
  val allApps: kotlinx.coroutines.flow.Flow<List<SearchResult>> =
    _allApps.combine(pausedProfiles.pausedSerials) { apps, paused ->
      PausedProfiles.filterVisible(apps, paused)
    }

  /**
   * Gives the app [app] the name [name], or its own label back when [name] is null or blank, and
   * re-indexes that app so the name shows everywhere straight away.
   */
  suspend fun renameApp(app: SearchResult.App, name: String?) {
    val original = originalAppName(app)
    if (!CustomAppNames.set(context, app.id, name, original)) return
    indexApps(listOf(app.packageName))
  }

  /** The app's own label, whether or not the user renamed it. */
  fun originalAppName(app: SearchResult.App): String? =
    if (CustomAppNames.isRenamed(context, app.id)) {
      CustomAppNames.originalFromDescription(app.subtitle)
    } else {
      app.title
    }

  /** Re-indexes every app, after custom names were replaced wholesale (a backup restore). */
  suspend fun reindexAppNames() = indexApps(null)

  private suspend fun updateAppsCache() {
    // Conversion is memory-only; launching one IO coroutine per app costs more than the work.
    val apps =
      documentSnapshot
        .filter { it.namespaceInt == 1 }
        .distinctBy { it.doc.id }
        .sortedBy { it.nameLower }
        .map { convertDocumentToResult(it, 0, allowIpc = false, allowDisk = false) }
    _allApps.emit(apps)
  }

  /**
   * Searches for apps, shortcuts, and other items.
   *
   * @param query The search query.
   * @param limit Max number of results to return. -1 for no limit.
   * @param includeSuggestions Wait for network suggestions when enabled. UI callers should use
   *   [searchAppUpdates] to receive local matches before the network response.
   */
  suspend fun searchApps(
    query: String,
    limit: Int = -1,
    includeSuggestions: Boolean = true,
    includeSearchShortcuts: Boolean = true,
  ): Result<List<SearchResult>> =
    searchAppsInternal(query, limit, includeSuggestions, includeSearchShortcuts)

  /** Publishes local matches first, then an updated list if network suggestions arrive. */
  fun searchAppUpdates(
    query: String,
    limit: Int = -1,
    includeSuggestions: Boolean = true,
    includeSearchShortcuts: Boolean = true,
  ): Flow<List<SearchResult>> = channelFlow {
    var localResults: List<SearchResult>? = null
    val finalResults =
      searchAppsInternal(query, limit, includeSuggestions, includeSearchShortcuts) {
          localResults = it
          send(it)
        }
        .getOrThrow()
    if (finalResults != localResults) send(finalResults)
  }

  private suspend fun searchAppsInternal(
    query: String,
    limit: Int,
    includeSuggestions: Boolean,
    includeSearchShortcuts: Boolean,
    onLocalResults: (suspend (List<SearchResult>) -> Unit)? = null,
  ): Result<List<SearchResult>> =
    safeCall("SearchRepository", "Error searching apps") {
      withContext(Dispatchers.IO) {
        traceAsyncSection("SL:SearchRepository.searchApps") {
          val startTime = System.currentTimeMillis()
          if (query.isEmpty()) return@withContext emptyList()

          // searchCache.clear() - Removed

          val results = mutableListOf<SearchResult>()

          // 1. Custom Shortcuts (Triggers) - Priority 1
          val customShortcutMatches =
            if (includeSearchShortcuts) {
              traceAsyncSection("SL:SearchRepository.customShortcuts") {
                findMatchingCustomShortcut(query)
              }
            } else {
              emptyList<SearchResult>() to null
            }
          val customShortcutResults = customShortcutMatches.first
          val matchedShortcut = customShortcutMatches.second
          results.addAll(customShortcutResults)

          // 2. Smart Actions
          val smartActions =
            traceSection("SL:SearchRepository.smartActions") {
              smartActionManager.checkSmartActions(query)
            }
          results.addAll(smartActions)

          // 3. Pages open in the browser right now, matched live rather than from the index.
          results.addAll(traceSection("SL:SearchRepository.openTabs") { searchOpenTabs(query) })

          // 3b. Searches run earlier through a shortcut ("daft" finds a past Spotify search).
          val shortcutHistory =
            if (includeSearchShortcuts) {
              traceSection("SL:SearchRepository.shortcutHistory") {
                shortcutHistoryResults(query, matchedShortcut)
              }
            } else {
              emptyList()
            }
          results.addAll(shortcutHistory)
          val rememberedTerms = shortcutHistory.mapTo(mutableSetOf()) { it.title.lowercase() }

          // 4. In-memory Index Search (including Apps, Shortcuts, Contacts, Snippets)
          val excludedAliases =
            customShortcutResults
              .filterIsInstance<SearchResult.SearchIntent>()
              .mapNotNull { it.trigger }
              .toSet()

          val indexResults =
            traceAsyncSection("SL:SearchRepository.performInMemorySearch") {
              performInMemorySearch(query, excludedAliases, limit, includeSearchShortcuts)
            }
          results.addAll(indexResults)

          results.addAll(
            traceSection("SL:SearchRepository.privateSpace") { privateSpace.searchHits(query) }
          )

          // Send a sorted snapshot before HTTP work; later additions must not mutate that list.
          onLocalResults?.invoke(results.sortedByDescending { it.rankingScore })

          // 5. Suggestions (only when search shortcuts / suggestions are enabled)
          if (
            includeSearchShortcuts &&
              includeSuggestions &&
              matchedShortcut?.suggestionUrl != null &&
              query.contains(" ")
          ) {
            val searchTerm = query.substringAfter(" ")
            if (searchTerm.isNotEmpty()) {
              try {
                val suggestions =
                  traceAsyncSection("SL:SearchRepository.fetchSuggestions") {
                    fetchSuggestions(matchedShortcut.suggestionUrl, searchTerm)
                  }
                suggestions.forEach { suggestion ->
                  // Already listed as a remembered search, which runs the same thing.
                  if (suggestion.lowercase() in rememberedTerms) return@forEach
                  val icon =
                    iconGenerator.getColoredSearchIcon(matchedShortcut.color, matchedShortcut.alias)
                  val urlFormatted = matchedShortcut.urlForQuery(suggestion)

                  results.add(
                    SearchResult.Content(
                      id = "suggestion_${matchedShortcut.alias}_$suggestion",
                      namespace = "search_shortcuts",
                      title = suggestion,
                      subtitle = "${matchedShortcut.description} Suggestion",
                      icon = icon,
                      packageName = matchedShortcut.packageName ?: "android",
                      deepLink = urlFormatted,
                      rankingScore = RankingScores.SUGGESTION,
                    )
                  )
                }
              } catch (e: Exception) {
                e.rethrowIfCancellation()
                SystemUtils.logError("SearchRepository", "Error processing suggestions", e)
              }
            }
          }

          traceSection("SL:SearchRepository.sortResults") {
            results.sortByDescending { it.rankingScore }
          }

          // searchCache write removed

          val duration = System.currentTimeMillis() - startTime
          android.util.Log.d(
            "SearchRepository",
            "searchApps for '$query' took ${duration}ms, results: ${results.size}",
          )

          results
        }
      }
    }

  /**
   * Matches [query] against the pages currently open in the browser.
   *
   * These are read straight from the live tab list rather than the index: a tab exists only while
   * it is open, and re-indexing on every navigation to keep up would be both wasteful and wrong
   * once the tab is closed. Blank tabs have nothing to match on and are skipped.
   */
  private fun searchOpenTabs(query: String): List<SearchResult> {
    // With the built-in browser off, a tab left from before cannot be opened, so it is not offered.
    if (!com.searchlauncher.app.ui.browser.BuiltInBrowser.enabled) return emptyList()
    val tabs = com.searchlauncher.app.ui.browser.BrowserTabStore.tabs?.items ?: return emptyList()
    return tabs.mapNotNull { tab ->
      val result = tab.toSearchResult(context) ?: return@mapNotNull null
      val address = tab.url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
      val title = tab.title?.takeUnless(String::isBlank)
      // Either the page's name or its address can be what the user remembers it by.
      val score =
        maxOf(
          title?.let { FuzzyMatch.calculateScore(query, it) } ?: 0,
          FuzzyMatch.calculateScore(query, address),
        )
      if (score < RankingScores.BROWSER_TAB_MIN_SCORE) return@mapNotNull null
      result.copy(rankingScore = RankingScores.BROWSER_TAB_BASE + score)
    }
  }

  /**
   * Remembered shortcut searches for [query]: those of [matchedShortcut] while its key and a space
   * are typed (`sp `, `sp da`), otherwise any whose text the query starts (`daft`).
   */
  private fun shortcutHistoryResults(
    query: String,
    matchedShortcut: SearchShortcut?,
  ): List<SearchResult> {
    val app = context.applicationContext as? SearchLauncherApp ?: return emptyList()
    val history = app.shortcutSearchHistoryOrNull ?: return emptyList()
    if (!history.enabled.value) return emptyList()
    val entries = history.entries.value
    if (entries.isEmpty()) return emptyList()
    val now = System.currentTimeMillis()
    val scoped = matchedShortcut != null && query.contains(' ')
    val shortcuts =
      if (scoped) mapOf(matchedShortcut!!.id to matchedShortcut)
      else app.searchShortcutRepository.launchable.value.associateBy { it.id }
    val matches =
      if (scoped) {
        ShortcutSearchHistory.scopedMatches(
          entries,
          matchedShortcut!!.id,
          query.substringAfter(' '),
          now,
        )
      } else {
        ShortcutSearchHistory.globalMatches(entries, query, shortcuts.keys, now)
      }
    return matches.mapNotNull { (entry, score) ->
      val shortcut = shortcuts[entry.shortcutId] ?: return@mapNotNull null
      SearchResult.Content(
        id = ShortcutSearchHistory.resultId(shortcut.id, entry.term),
        namespace = SearchOptions.NAMESPACE,
        title = entry.term,
        subtitle =
          "${shortcut.shortLabel ?: shortcut.description} · " +
            ShortcutSearchHistory.relativeAge(entry.lastUsedMs, now),
        icon = iconGenerator.getShortcutIcon(shortcut),
        packageName = shortcut.packageName ?: "android",
        deepLink = shortcut.urlForQuery(entry.term),
        rankingScore = score,
      )
    }
  }

  private suspend fun findMatchingCustomShortcut(
    query: String
  ): Pair<List<SearchResult>, SearchShortcut?> {
    if (query.isEmpty()) return emptyList<SearchResult>() to null

    val parts = query.split(" ", limit = 2)
    val trigger = parts[0]
    val searchTerm = if (parts.size > 1) parts[1] else ""

    val app =
      context.applicationContext as? SearchLauncherApp ?: return emptyList<SearchResult>() to null
    var shortcut =
      app.searchShortcutRepository.launchable.value.find {
        it.alias.equals(trigger, ignoreCase = true)
      }

    if (shortcut == null) {
      // Fallback to defaults (e.g. for widgets shortcut if not in DB yet), but not to one the user
      // removed.
      shortcut =
        com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts.find {
          it.alias.equals(trigger, ignoreCase = true) &&
            !app.searchShortcutRepository.isDismissed(it.id)
        }
    }

    if (shortcut == null) return emptyList<SearchResult>() to null

    // Ignore reserved triggers that are now handled by smart actions
    if (
      trigger.equals("call", ignoreCase = true) ||
        trigger.equals("sms", ignoreCase = true) ||
        trigger.equals("mailto", ignoreCase = true)
    ) {
      return emptyList<SearchResult>() to null
    }

    // Special handling for Widget Search
    if (shortcut.id == "widget_search") {
      return try {
        val appWidgetManager =
          context.getSystemService(Context.APPWIDGET_SERVICE) as? android.appwidget.AppWidgetManager

        if (appWidgetManager == null) return emptyList<SearchResult>() to shortcut

        val installedProviders = appWidgetManager.installedProviders

        // searchCache check removed

        val matchingWidgets =
          if (searchTerm.isBlank()) {
            installedProviders
          } else {
            installedProviders.filter {
              TextFold.containsFolded(
                it.loadLabel(context.packageManager).toString(),
                searchTerm,
              ) || it.provider.packageName.contains(searchTerm, ignoreCase = true)
            }
          }

        matchingWidgets.map { info ->
          val widgetLabel = info.loadLabel(context.packageManager)
          val providerName = info.provider.flattenToString()
          val widgetIcon = info.loadIcon(context, 0)

          SearchResult.Content(
            id = "widget_${providerName}",
            namespace = "widgets",
            title = widgetLabel,
            subtitle = "${info.minWidth}x${info.minHeight} dp",
            icon = widgetIcon,
            packageName = info.provider.packageName,
            deepLink =
              "intent:#Intent;action=com.searchlauncher.action.BIND_WIDGET;S.component=$providerName;end",
            rankingScore = RankingScores.WIDGET_RESULT,
          )
        } to shortcut
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        SystemUtils.logError("SearchRepository", "Error looking up widgets", e)
        emptyList<SearchResult>() to shortcut
      }
    }

    val results = mutableListOf<SearchResult>()
    val icon = iconGenerator.getShortcutIcon(shortcut)

    val url = shortcut.urlForQuery(searchTerm)

    // Determine UX based on match type
    val isExactMatch = parts.size == 1 // e.g. "y"
    val subtitle =
      if (isExactMatch) {
        "Press Space to search"
      } else if (searchTerm.isBlank()) {
        "Type your query..."
      } else {
        "Search Shortcut"
      }

    val deepLink =
      if (isExactMatch) {
        "intent:#Intent;action=com.searchlauncher.action.APPEND_SPACE;end"
      } else {
        url // An activated shortcut can open even before a search term is entered.
      }

    results.add(
      SearchResult.Content(
        id = "shortcut_${shortcut.alias}",
        namespace = "search_shortcuts",
        title =
          if (!isExactMatch && searchTerm.isBlank()) {
            val label = shortcut.shortLabel ?: shortcut.description
            "Search in $label"
          } else if (isExactMatch) shortcut.description else "${shortcut.description}: $searchTerm",
        subtitle = subtitle,
        icon = icon,
        packageName = shortcut.packageName ?: "android",
        deepLink = deepLink, // Use custom deepLink
        rankingScore =
          if (isExactMatch) RankingScores.CUSTOM_SHORTCUT_TRIGGER_ONLY
          else RankingScores.CUSTOM_SHORTCUT_WITH_SEARCH_TERM,
      )
    )

    return results to shortcut
  }

  private suspend fun performInMemorySearch(
    query: String,
    excludedAliases: Set<String>,
    limit: Int,
    includeSearchShortcuts: Boolean,
  ): List<SearchResult> {
    val startTime = System.currentTimeMillis()

    val snapshot = documentSnapshot
    val favoriteKeys =
      (context.applicationContext as? SearchLauncherApp)
        ?.favoritesRepository
        ?.favoriteIds
        ?.value
        ?.mapTo(HashSet()) { FavoriteKeys.normalize(it) } ?: emptySet()
    val rankStart = System.currentTimeMillis()
    val candidates =
      traceSection("SL:SearchRepository.rankCandidates") {
        SearchRanker.rankCandidates(
          query = query,
          snapshot = snapshot,
          includeSearchShortcuts = includeSearchShortcuts,
          usageStats = usageStats,
          queryUsageStats = queryUsageStats,
          documentByNamespaceAndId = documentByNamespaceAndId,
          favoriteKeys = favoriteKeys,
          pausedProfileSerials = pausedProfiles.pausedSerials.value,
        )
      }
    android.util.Log.v(
      "SearchRepository",
      "  [Timing] Ranking ${snapshot.size} docs took ${System.currentTimeMillis() - rankStart}ms",
    )

    val appSearchResults = mutableListOf<SearchResult>()
    val conversionLimit = if (limit > 0) limit else 50

    val conversionStart = System.currentTimeMillis()
    traceAsyncSection("SL:SearchRepository.convertResults") {
      for ((sdoc, score) in candidates.take(conversionLimit * 2)) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val searchResult =
          convertDocumentToResult(
            sdoc,
            score,
            query,
            saveToDisk = false,
            allowIpc = false, // Force fast path
            allowDisk = false, // Force fast path
          )

        if (searchResult is SearchResult.SearchIntent && searchResult.trigger in excludedAliases) {
          continue
        }

        if (searchResult is SearchResult.SearchIntent && query.isNotBlank()) {
          appSearchResults.add(searchResult.copy(title = "${searchResult.title}: $query"))
        } else {
          appSearchResults.add(searchResult)
        }

        if (limit > 0 && appSearchResults.size >= limit) break
      }
    }
    android.util.Log.v(
      "SearchRepository",
      "  [Timing] Conversion of ${appSearchResults.size} results took ${System.currentTimeMillis() - conversionStart}ms",
    )

    android.util.Log.d(
      "SearchRepository",
      "performInMemorySearch for '$query' took ${System.currentTimeMillis() - startTime}ms, candidates: ${candidates.size}, results: ${appSearchResults.size}",
    )

    return appSearchResults
  }

  private suspend fun fetchSuggestions(urlTemplate: String, query: String): List<String> =
    withContext(Dispatchers.IO) {
      val suggestions = mutableListOf<String>()
      try {
        val urlString = urlTemplate.replace("%s", java.net.URLEncoder.encode(query, "UTF-8"))
        val url = URL(urlString)
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 500 // Reduced from 1000
        connection.readTimeout = 500 // Reduced from 1000

        if (connection.responseCode == HttpURLConnection.HTTP_OK) {
          val response = connection.inputStream.bufferedReader().use { it.readText() }
          val jsonArray = JSONArray(response)
          if (jsonArray.length() > 1) {
            val suggestionsArray = jsonArray.getJSONArray(1)
            for (i in 0 until suggestionsArray.length()) {
              suggestions.add(suggestionsArray.getString(i))
              if (suggestions.size >= 5) break
            }
          }
        }
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        // Log error
      }
      suggestions
    }

  fun trimMemory(level: Int) {
    if (
      level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
        level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
    ) {
      iconRepository.clearMemory()
      android.util.Log.d("SearchRepository", "Evicted icon cache on trim memory level $level")
    }
  }

  // Delegation method for icon generation
  fun getColoredSearchIcon(color: Long?, text: String? = null): Drawable? {
    return iconGenerator.getColoredSearchIcon(color, text)
  }

  private suspend fun convertDocumentToResult(
    sdoc: SearchableDocument,
    rankingScore: Int,
    query: String? = null,
    saveToDisk: Boolean = false,
    allowIpc: Boolean = true,
    allowDisk: Boolean = true,
  ): SearchResult =
    searchResultFactory.create(sdoc, rankingScore, query, saveToDisk, allowIpc, allowDisk)

  private fun saveResultsToCache(results: List<SearchResult>, isFavorites: Boolean) {
    scope.launch(Dispatchers.IO) {
      try {
        val file = if (isFavorites) getFavoritesCacheFile() else getHistoryCacheFile()
        val array = JSONArray()
        results.forEach { res ->
          val obj = JSONObject()
          obj.put("id", res.id)
          obj.put("namespace", res.namespace)
          obj.put("title", res.title)
          obj.put("subtitle", res.subtitle ?: "")
          val typeStr =
            when (res) {
              is SearchResult.App -> "App"
              is SearchResult.Shortcut -> "Shortcut"
              is SearchResult.Content -> "Content"
              is SearchResult.SearchIntent -> "SearchIntent"
              is SearchResult.Contact -> "Contact"
              is SearchResult.Snippet -> "Snippet"
              is SearchResult.IndexingIndicator -> "IndexingIndicator"
              // Open tabs are transient and could not be rebuilt from a cache file anyway, so
              // they are never written to one.
              is SearchResult.BrowserTab -> return@forEach
              is SearchResult.PrivateSpace -> return@forEach
            }
          obj.put("type", typeStr)

          when (res) {
            is SearchResult.App -> {
              if (res.isPrivate) return@forEach
              obj.put("packageName", res.packageName)
            }
            is SearchResult.Shortcut -> {
              obj.put("intentUri", res.intentUri)
              obj.put("packageName", res.packageName)
            }
            is SearchResult.Content -> {
              obj.put("deepLink", res.deepLink)
              obj.put("packageName", res.packageName)
            }
            is SearchResult.SearchIntent -> obj.put("trigger", res.trigger)
            is SearchResult.Contact -> {
              obj.put("lookupKey", res.lookupKey)
              obj.put("contactId", res.contactId)
              obj.put("photoUri", res.photoUri ?: "")
            }
            is SearchResult.Snippet -> {
              obj.put("alias", res.alias)
              obj.put("content", res.content)
            }
            is SearchResult.IndexingIndicator,
            is SearchResult.BrowserTab,
            is SearchResult.PrivateSpace -> {
              // Nothing to store
            }
          }
          array.put(obj)
          iconRepository.saveToDisk(res.id, res.icon)
        }
        file.writeText(array.toString())
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        e.printStackTrace()
      }
    }
  }

  internal fun loadResultsFromCache(isFavorites: Boolean): List<SearchResult> {
    val file = if (isFavorites) getFavoritesCacheFile() else getHistoryCacheFile()
    if (!file.exists()) return emptyList()
    return try {
      val array = JSONArray(file.readText())
      val results = mutableListOf<SearchResult>()
      for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val id = obj.getString("id")
        val ns = obj.getString("namespace")
        val title = obj.getString("title")
        val sub = obj.optString("subtitle", "").takeIf { it.isNotEmpty() }
        // Site icons are shared per host. An old per-result startup thumbnail may still be
        // the globe (or a previous site logo), so prefer the current favicon on the first frame.
        val siteIcon =
          if (ns == "web_saved" || ns == "web_bookmarks") {
            faviconHost(obj.optString("deepLink"))?.let {
              iconRepository.loadFromDisk(faviconCacheKey(it))
            }
          } else null
        val icon = siteIcon ?: iconRepository.loadFromDisk(id)
        val res =
          when (obj.getString("type")) {
            "App" ->
              SearchResult.App(
                id,
                ns,
                title,
                sub,
                icon,
                packageName = obj.optString("packageName", id),
              )
            "Shortcut" ->
              SearchResult.Shortcut(
                id,
                ns,
                title,
                sub,
                icon,
                packageName = obj.optString("packageName", ""),
                intentUri = obj.getString("intentUri"),
              )
            "Content" ->
              SearchResult.Content(
                id,
                ns,
                title,
                sub,
                icon,
                packageName = obj.optString("packageName", ""),
                deepLink = obj.getString("deepLink"),
              )
            "SearchIntent" ->
              SearchResult.SearchIntent(
                id,
                ns,
                title,
                sub,
                icon,
                trigger = obj.getString("trigger"),
              )
            "Contact" ->
              SearchResult.Contact(
                id,
                ns,
                title,
                sub,
                icon,
                lookupKey = obj.getString("lookupKey"),
                contactId = obj.getLong("contactId"),
                photoUri = obj.optString("photoUri", "").takeIf { it.isNotEmpty() },
              )
            "Snippet" ->
              SearchResult.Snippet(
                id,
                ns,
                title,
                sub,
                icon,
                alias = obj.getString("alias"),
                content = obj.getString("content"),
              )
            else -> null
          }
        if (res != null) results.add(res)
      }
      results
    } catch (e: Exception) {
      e.printStackTrace()
      emptyList()
    }
  }

  // --- Persistence for Instant Favorites ---

  private fun documentLookupKey(namespace: String, id: String): String =
    "$namespace$USAGE_KEY_SEPARATOR$id"

  /** Deterministic per-URL id, so re-saving a page updates its bookmark instead of duplicating. */
  private fun savedBookmarkId(url: String): String = "saved_${url.hashCode()}"

  private fun usageKey(namespace: String, id: String): String = "$namespace$USAGE_KEY_SEPARATOR$id"

  private fun queryUsageKeyPrefix(query: String, namespace: String): String =
    "$query$USAGE_KEY_SEPARATOR$namespace$USAGE_KEY_SEPARATOR"

  private fun queryUsageKey(query: String, namespace: String, id: String): String =
    "${queryUsageKeyPrefix(query, namespace)}$id"

  private fun normalizedUsageQuery(query: String?): String? =
    query?.trim()?.lowercase()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }

  private fun searchShortcutAliasToId(alias: String): String? =
    (context.applicationContext as? SearchLauncherApp)
      ?.searchShortcutRepository
      ?.items
      ?.value
      ?.find { it.alias.equals(alias, ignoreCase = true) }
      ?.id

  private fun canonicalUsageId(namespace: String, id: String): String =
    if (namespace == SearchOptions.NAMESPACE) {
      SearchOptions.canonicalId(id, ::searchShortcutAliasToId)
    } else {
      id
    }

  private fun getGlobalUsageCount(namespace: String, id: String): Int {
    if (namespace != SearchOptions.NAMESPACE) {
      return usageStats[usageKey(namespace, id)] ?: usageStats[id] ?: 0
    }
    for (alias in SearchOptions.usageIdAliases(id, ::searchShortcutAliasToId)) {
      usageStats[usageKey(namespace, alias)]?.let {
        return it
      }
      usageStats[alias]?.let {
        return it
      }
    }
    return 0
  }

  private fun recordQueryUsage(query: String, namespace: String, id: String) {
    val queryLength = query.length.coerceAtLeast(1)
    for (prefixLength in 1..queryLength) {
      val prefix = query.take(prefixLength)
      val points = ((prefixLength * QUERY_USAGE_FULL_QUERY_POINTS) + queryLength - 1) / queryLength
      val key = queryUsageKey(prefix, namespace, id)
      if (prefix == query) {
        clearCompetingQueryUsage(prefix, namespace, id)
        queryUsageStats[key] = RankingScores.QUERY_USAGE_POINTS_CAP
      } else {
        queryUsageStats[key] =
          ((queryUsageStats[key] ?: 0) + points).coerceAtMost(RankingScores.QUERY_USAGE_POINTS_CAP)
      }
    }
  }

  private fun clearCompetingQueryUsage(query: String, namespace: String, selectedId: String) {
    val selectedKey = queryUsageKey(query, namespace, selectedId)
    val keyPrefix = queryUsageKeyPrefix(query, namespace)
    queryUsageStats.keys
      .filter { key -> key.startsWith(keyPrefix) && key != selectedKey }
      .forEach { key -> queryUsageStats.remove(key) }
  }

  private fun getUsageStatsFile() = File(context.filesDir, "usage_stats.json")

  private fun getQueryUsageStatsFile() = File(context.filesDir, "query_usage_stats.json")

  private fun saveUsageStats() {
    try {
      val usageObj = JSONObject()
      usageStats.forEach { (key, value) -> usageObj.put(key, value) }
      getUsageStatsFile().writeText(usageObj.toString())

      val queryUsageObj = JSONObject()
      queryUsageStats.forEach { (key, value) -> queryUsageObj.put(key, value) }
      getQueryUsageStatsFile().writeText(queryUsageObj.toString())
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  private fun resetUsageStats() {
    usageStats.clear()
    queryUsageStats.clear()
    _usageRevision.update { it + 1 }
    getUsageStatsFile().delete()
    getQueryUsageStatsFile().delete()
  }

  private fun loadUsageStats() {
    loadUsageStatsFile(getUsageStatsFile(), usageStats)
    loadUsageStatsFile(getQueryUsageStatsFile(), queryUsageStats)
    _usageRevision.update { it + 1 }
  }

  private fun loadUsageStatsFile(
    file: File,
    target: java.util.concurrent.ConcurrentHashMap<String, Int>,
  ) {
    if (!file.exists()) return
    try {
      val json = JSONObject(file.readText())
      val keys = json.keys()
      while (keys.hasNext()) {
        val key = keys.next()
        target[key] = json.getInt(key)
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  private fun getFavoritesCacheFile() = File(context.filesDir, "favorites_metadata.json")

  private fun getHistoryCacheFile() = File(context.filesDir, "history_cache.json")

  suspend fun clearIconCache() {
    iconRepository.clearMemory()
    iconRepository.clearDisk()
    // Re-index shortcuts to rebuild the disk cache.
    withContext(Dispatchers.IO) {
      try {
        android.util.Log.d("SearchRepository", "Rebuilding icon cache...")

        // Re-index shortcuts first; indexing writes shortcut icons to disk.
        indexShortcuts()
        indexStaticShortcuts()

        // Rebuild app icons on disk without retaining every bitmap in memory.
        val launcherApps =
          context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as android.content.pm.LauncherApps
        val profiles = launcherApps.profiles
        var iconCount = 0

        for (profile in profiles) {
          if (PrivateSpaceProfiles.isPrivate(launcherApps, profile)) continue
          try {
            val activityList = launcherApps.getActivityList(null, profile)
            for (info in activityList) {
              val pkg = info.componentName.packageName
              val id = ProfileItemIds.packageKey(context, pkg, profile)
              val key = if (ProfileItemIds.hasProfile(id)) "profile_app_$id" else "appicon_$pkg"
              try {
                val appIcon = info.getBadgedIcon(context.resources.displayMetrics.densityDpi)
                iconRepository.saveToDisk(key, appIcon, force = true)
                iconCount++
              } catch (e: Exception) {
                // PackageManager can only supply a personal-profile fallback.
                if (ProfileItemIds.hasProfile(id)) continue
                try {
                  val appIcon = context.packageManager.getApplicationIcon(pkg)
                  iconRepository.saveToDisk("appicon_$pkg", appIcon, force = true)
                  iconCount++
                } catch (e2: Exception) {
                  // Ignore
                }
              }
            }
          } catch (e: Exception) {
            e.rethrowIfCancellation()
            android.util.Log.e("SearchRepository", "Error loading icons for profile", e)
          }
        }

        android.util.Log.d("SearchRepository", "Rebuilt icon cache: $iconCount app icons")
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        android.util.Log.e("SearchRepository", "Error rebuilding icon cache", e)
      }
    }
  }

  // checkSmartActions extracted to SmartActionManager

  suspend fun loadIcon(result: SearchResult): Drawable? =
    withContext(Dispatchers.IO) {
      if (result is SearchResult.PrivateSpace || (result is SearchResult.App && result.isPrivate)) {
        return@withContext result.icon
      }
      val sdoc =
        documentSnapshot.find { it.doc.id == result.id && it.doc.namespace == result.namespace }
      if (sdoc == null) return@withContext null

      val res =
        convertDocumentToResult(
          sdoc,
          result.rankingScore,
          saveToDisk = true,
          allowIpc = true,
          allowDisk = true,
        )
      res.icon
    }
}

private suspend fun <T> ListenableFuture<T>.await(): T {
  return suspendCancellableCoroutine { continuation ->
    addListener(
      {
        try {
          continuation.resume(get())
        } catch (e: Exception) {
          continuation.resumeWithException(e)
        }
      },
      { it.run() },
    )
    continuation.invokeOnCancellation { cancel(false) }
  }
}
