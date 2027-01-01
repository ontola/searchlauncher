package com.searchlauncher.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import com.searchlauncher.app.data.FavoritesRepository
import com.searchlauncher.app.data.HistoryRepository
import com.searchlauncher.app.data.Prefs
import com.searchlauncher.app.data.SearchRepository
import com.searchlauncher.app.data.SnippetsRepository
import com.searchlauncher.app.data.WallpaperRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class SearchLauncherApp : Application() {

  lateinit var searchRepository: SearchRepository
    private set

  lateinit var snippetsRepository: SnippetsRepository
    private set

  lateinit var favoritesRepository: FavoritesRepository
    private set

  lateinit var searchShortcutRepository: com.searchlauncher.app.data.SearchShortcutRepository
    private set

  lateinit var widgetRepository: com.searchlauncher.app.data.WidgetRepository
    private set

  lateinit var wallpaperRepository: WallpaperRepository
    private set

  lateinit var historyRepository: HistoryRepository
    private set

  lateinit var shortcutSearchHistory: com.searchlauncher.app.data.ShortcutSearchHistoryRepository
    private set

  lateinit var recentsSeeder: com.searchlauncher.app.data.RecentsSeeder
    private set

  /**
   * The repositories above exist only in the main process. The private browser runs in
   * `:incognito`, where [onCreate] returns before constructing any of them, so anything that can be
   * composed in either process has to ask through these rather than touch the `lateinit` properties
   * and crash on the way in.
   */
  val searchRepositoryOrNull: SearchRepository?
    get() = if (::searchRepository.isInitialized) searchRepository else null

  val favoritesRepositoryOrNull: FavoritesRepository?
    get() = if (::favoritesRepository.isInitialized) favoritesRepository else null

  val historyRepositoryOrNull: HistoryRepository?
    get() = if (::historyRepository.isInitialized) historyRepository else null

  val shortcutSearchHistoryOrNull: com.searchlauncher.app.data.ShortcutSearchHistoryRepository?
    get() = if (::shortcutSearchHistory.isInitialized) shortcutSearchHistory else null

  override fun onCreate() {
    super.onCreate()
    // Bind InputMethodManager now so the first keyboard show is not also a ServiceManager lookup.
    getSystemService(Context.INPUT_METHOD_SERVICE)
    // Only the main process owns indexes and repositories. Private browsing and Gecko's renderer,
    // GPU and crash-helper services must not open the same on-device index concurrently.
    if (Application.getProcessName() != packageName) return

    searchRepository = SearchRepository(this)
    snippetsRepository = SnippetsRepository(this)
    favoritesRepository = FavoritesRepository(this)
    searchShortcutRepository = com.searchlauncher.app.data.SearchShortcutRepository(this)
    widgetRepository = com.searchlauncher.app.data.WidgetRepository(this)
    wallpaperRepository = WallpaperRepository(this)
    historyRepository = HistoryRepository(this)
    shortcutSearchHistory = com.searchlauncher.app.data.ShortcutSearchHistoryRepository(this)
    recentsSeeder = com.searchlauncher.app.data.RecentsSeeder(this, historyRepository)
    com.searchlauncher.app.ui.browser.BuiltInBrowser.keepInSync(this)
    com.searchlauncher.app.ui.browser.DesktopSites.keepInSync(this)
    CoroutineScope(Dispatchers.IO).launch { wallpaperRepository.normalizeStoredWallpapers() }
    CoroutineScope(Dispatchers.IO).launch { searchRepository.initialize() }
    CoroutineScope(Dispatchers.IO).launch { recentsSeeder.refresh() }
    // Every add, edit, removal or reset of a search shortcut has to reach the search index, or a
    // removed shortcut keeps turning up in results until the next full reindex.
    CoroutineScope(Dispatchers.IO).launch {
      searchShortcutRepository.launchable.drop(1).collect {
        searchRepository.indexCustomShortcuts()
      }
    }
    checkConsentAndInitSentry()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    if (::searchRepository.isInitialized) {
      searchRepository.trimMemory(level)
    }
    // Browser tabs outlive their activity so the launcher can swipe back into them; their page
    // previews are a few megabytes each and are worth giving back under real memory pressure.
    //
    // Only under real pressure, though: TRIM_MEMORY_UI_HIDDEN arrives every single time the app is
    // backgrounded, so trimming on any level at all meant every trip to the home screen threw away
    // every preview and the tabs overview came back showing nothing but site icons.
    val underMemoryPressure =
      level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
    if (underMemoryPressure) {
      com.searchlauncher.app.ui.browser.BrowserTabStore.trimSnapshots()
      com.searchlauncher.app.ui.browser.HomeSwipePreview.image = null
    }
  }

  private fun checkConsentAndInitSentry() {
    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    if (prefs.contains(KEY_CONSENT_GRANTED)) {
      val granted = prefs.getBoolean(KEY_CONSENT_GRANTED, false)
      if (granted) {
        initSentry()
      }
    }
  }

  fun setConsent(granted: Boolean) {
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_CONSENT_GRANTED, granted)
      .apply()

    if (granted) {
      initSentry()
    }
  }

  fun hasAskedForConsent(): Boolean {
    return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).contains(KEY_CONSENT_GRANTED)
  }

  fun isConsentGranted(): Boolean {
    return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(KEY_CONSENT_GRANTED, false)
  }

  fun hasAskedDefaultLauncher(): Boolean {
    return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(KEY_ASKED_DEFAULT_LAUNCHER, false)
  }

  fun setAskedDefaultLauncher() {
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(KEY_ASKED_DEFAULT_LAUNCHER, true)
      .apply()
  }

  fun hasAskedDefaultBrowser(): Boolean =
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean("asked_default_browser", false)

  fun setAskedDefaultBrowser() {
    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean("asked_default_browser", true)
      .apply()
  }

  /**
   * Starts the Sentry client. Crash reporting calls this after consent. Send feedback calls it for
   * that one report even when crash reporting is off, and closes the client afterwards.
   */
  fun ensureCrashReporter() {
    initSentry()
  }

  private fun initSentry() {
    if (!io.sentry.Sentry.isEnabled()) {
      io.sentry.android.core.SentryAndroid.init(this) { options ->
        // Our own GlitchTip (monitor.ontola.io, Hetzner in Germany). It speaks the Sentry protocol.
        options.dsn = "https://77ff6804077143e59633c85bc5028ba4@monitor.ontola.io/1"
        options.environment = if (BuildConfig.DEBUG) "debug" else "release"
        options.isSendDefaultPii = false
        options.release = "$packageName@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
        options.beforeSend =
          io.sentry.SentryOptions.BeforeSendCallback { event, _ ->
            // Coroutine cancellation is normal control flow, not an error worth a report.
            if (event.throwable is kotlinx.coroutines.CancellationException) {
              return@BeforeSendCallback null
            }
            event.setTag("git_hash", BuildConfig.GIT_HASH)
            event.setTag("build_date", BuildConfig.BUILD_DATE)
            event
          }
      }
    }
  }

  companion object {
    private const val PREFS_NAME = Prefs.Privacy.FILE
    private const val KEY_CONSENT_GRANTED = Prefs.Privacy.CONSENT_GRANTED
    private const val KEY_ASKED_DEFAULT_LAUNCHER = Prefs.Privacy.ASKED_DEFAULT_LAUNCHER
  }
}
