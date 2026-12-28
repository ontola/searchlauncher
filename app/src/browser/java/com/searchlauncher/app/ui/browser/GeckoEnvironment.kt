package com.searchlauncher.app.ui.browser

import android.app.Application
import android.content.Context
import com.searchlauncher.app.ui.PreferencesKeys
import com.searchlauncher.app.ui.dataStore
import com.searchlauncher.app.util.GeckoCrashService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

/** Created on first browser use, never on the launcher's startup path. One runtime per process. */
internal object GeckoEnvironment {
  /** Longest a page waits for the site icon and appearance extension before it loads. */
  private const val METADATA_WAIT_MS = 3_000L
  private var instance: GeckoRuntime? = null
  private val preferenceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var observingAppearance = false

  /** Apply persisted preference before loading the first document, then track live changes. */
  suspend fun prepareAppearance(context: Context) {
    val app = context.applicationContext
    val settings = runtime(app).settings
    fun apply(mode: Int) {
      settings.preferredColorScheme =
        when (mode) {
          1 -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
          2 -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
          else -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }
    }
    apply(app.dataStore.data.first()[PreferencesKeys.DARK_MODE] ?: 0)
    if (!observingAppearance) {
      observingAppearance = true
      preferenceScope.launch {
        app.dataStore.data
          .map { it[PreferencesKeys.DARK_MODE] ?: 0 }
          .distinctUntilChanged()
          .collect(::apply)
      }
    }
  }

  private var iconExtension:
    org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.WebExtension>? =
    null
  private val sessions = mutableMapOf<Long, GeckoSession>()

  fun runtime(context: Context): GeckoRuntime =
    instance
      ?: run {
        val privateProcess = Application.getProcessName().endsWith(":incognito")
        val profile =
          java.io.File(context.filesDir, if (privateProcess) "gecko-private" else "gecko")
        profile.mkdirs()
        GeckoRuntime.create(
            context.applicationContext,
            GeckoRuntimeSettings.Builder()
              .arguments(arrayOf("-profile", profile.absolutePath))
              // Without a path Gecko reads /data/local/tmp/<package>-geckoview-config.yaml
              // whenever this app is Android's "debug app" (Developer options), even in release.
              // R8 strips the SnakeYAML parser it needs, so that crashed every page open.
              .configFilePath("")
              .remoteDebuggingEnabled(false)
              // Copying every page's console to logcat costs time on chatty pages: debug only.
              .consoleOutput(com.searchlauncher.app.BuildConfig.DEBUG)
              // Without a crash handler a dead GPU or content process left no trace anywhere.
              .crashHandler(GeckoCrashService::class.java)
              .build(),
          )
          .also {
            if (!privateProcess)
              it.webNotificationDelegate = GeckoNotifications(context.applicationContext)
            // Explicitly decline remote subscriptions until a transport is configured. Register
            // the controller so service-worker cleanup can still unsubscribe without hanging.
            it.webPushController.setDelegate(object : org.mozilla.geckoview.WebPushDelegate {})
            instance = it
            GeckoHangRecovery.start(context.applicationContext)
            // Add-ons live in the normal profile only; private tabs run without them.
            if (!privateProcess) GeckoAddons.prepare(context.applicationContext, it)
            val runtime = it
            val app = context.applicationContext
            runtime.configurationChanged(app.resources.configuration)
            app.registerComponentCallbacks(
              object : android.content.ComponentCallbacks {
                override fun onConfigurationChanged(config: android.content.res.Configuration) {
                  runtime.configurationChanged(config)
                }

                override fun onLowMemory() {}
              }
            )
          }
      }

  fun attachMetadata(
    context: Context,
    session: GeckoSession,
    delegate: GeckoFavicons?,
    appearance: GeckoAppearance,
    ready: () -> Unit,
  ) {
    val runtime = runtime(context)
    val extension =
      iconExtension
        ?: runtime.webExtensionController
          .ensureBuiltIn("resource://android/assets/site-icons/", "site-icons@searchlauncher.eu")
          .then { installed ->
            runtime.webExtensionController.setAllowedInPrivateBrowsing(installed!!, true)
          }
          .also { iconExtension = it }
    // The page waits for its icon and appearance bridge, but not for ever: should Gecko never
    // settle the extension, the page loads without it (no site icon or theme colour).
    var proceeded = false
    fun proceed() {
      if (proceeded || !session.isOpen) return
      proceeded = true
      ready()
    }
    android.os
      .Handler(android.os.Looper.getMainLooper())
      .postDelayed(
        {
          if (!proceeded) {
            android.util.Log.w("GeckoFavicons", "Page icon bridge not ready; loading the page")
            proceed()
          }
        },
        METADATA_WAIT_MS,
      )
    extension.accept(
      { installed ->
        if (session.isOpen) {
          if (installed != null) {
            if (delegate != null)
              session.webExtensionController.setMessageDelegate(installed, delegate, "site_icons")
            session.webExtensionController.setMessageDelegate(
              installed,
              appearance,
              "page_appearance",
            )
          }
          proceed()
        }
      },
      { failure ->
        android.util.Log.w("GeckoFavicons", "Could not install page icon bridge", failure)
        proceed()
      },
    )
  }

  // Visibility controls rendering/timers; priority controls how readily Android reclaims a page.
  // Keep a bounded working set protected when the user switches tabs or returns to the launcher.
  // Favorite sites are protected on top of that, however long ago they were shown.
  private val recentSessions = linkedSetOf<GeckoSession>()
  private val favoriteSessions = mutableSetOf<GeckoSession>()

  fun retainRecent(session: GeckoSession) {
    recentSessions.remove(session)
    recentSessions.add(session)
    session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    trimRecent()
  }

  private fun trimRecent() {
    while (recentSessions.count { it !in favoriteSessions } > 6) {
      val oldest = recentSessions.first { it !in favoriteSessions }
      recentSessions.remove(oldest)
      oldest.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
    }
  }

  /** Keeps [session] at high priority while it shows a favorite, without using a recent slot. */
  fun retainFavorite(session: GeckoSession, favorite: Boolean) {
    if (favorite) {
      if (favoriteSessions.add(session)) session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    } else if (favoriteSessions.remove(session)) {
      // Back among ordinary pages: it keeps high priority only as one of the recent ones.
      if (session in recentSessions) trimRecent()
      else session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
    }
  }

  fun releaseRecent(session: GeckoSession) {
    recentSessions.remove(session)
    favoriteSessions.remove(session)
    session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
  }

  fun take(id: Long): GeckoSession? = sessions.remove(id)

  // The opener must return an unopened session to Gecko, which loads it and preserves
  // window.opener.
  fun createPopup(id: Long, privateMode: Boolean, desktopMode: Boolean): GeckoSession =
    GeckoSession(
        GeckoSessionSettings.Builder().usePrivateMode(privateMode).desktopMode(desktopMode).build()
      )
      .also { sessions[id] = it }
}
