package com.searchlauncher.app.ui.browser

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.searchlauncher.app.SearchLauncherApp
import com.searchlauncher.app.util.GeckoCrashService
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

internal class GeckoPage(
  private val activity: BrowserActivity,
  val tab: BrowserTab,
  private val privateMode: Boolean,
  private val onClose: () -> Unit,
) {
  private val saved by lazy { activity.getSharedPreferences("gecko-tabs", Context.MODE_PRIVATE) }
  private val initialUrl =
    if (!privateMode && tab.url == "about:blank")
      saved.getString("url:${tab.id}", null) ?: tab.installedApp?.startUrl ?: tab.url
    else tab.url
  /** The same tab's page from the window this one replaces, if that window was only recreated. */
  private var predecessor: GeckoPage? = if (privateMode) null else handedOver.remove(tab.id)
  private var awaitingInitialLocation: Boolean =
    predecessor?.awaitingInitialLocation ?: (initialUrl != "about:blank")
  private val suppliedSession: GeckoSession? = predecessor?.session ?: GeckoEnvironment.take(tab.id)
  val session: GeckoSession =
    suppliedSession
      ?: GeckoSession(
        GeckoSessionSettings.Builder()
          .usePrivateMode(privateMode)
          .displayMode(appDisplayMode(initialUrl))
          .desktopMode(tab.desktopMode)
          .build()
      )
  private val favicons = if (privateMode) null else GeckoFavicons(activity, tab, session)
  private val appearance = GeckoAppearance(activity, tab, session)

  /** This tab's own add-on button states, such as uBlock's blocked count (#265). */
  val addonActions: SnapshotStateMap<String, org.mozilla.geckoview.WebExtension.Action> =
    mutableStateMapOf<String, org.mozilla.geckoview.WebExtension.Action>().apply {
      predecessor?.addonActions?.let { putAll(it) }
    }

  init {
    if (!privateMode) GeckoAddonActions.attach(session, addonActions)
  }

  var view: GeckoView? = null
  var awaitingPaint: Boolean by mutableStateOf(predecessor?.awaitingPaint ?: true)
    private set

  /**
   * Whether the tab preview may cover the page while [awaitingPaint]. The preview is there to hide
   * Gecko's blank surface when a page comes (back) on screen. When Gecko resets its paint while the
   * page is already on screen and drawn, mostly mid-scroll on pages with ads, the preview is a
   * picture from another scroll position (often the top of the page) and Gecko usually keeps
   * drawing under it, so the page seems to jump back and stop scrolling. Then the cover stays down
   * and only the stuck-paint watch runs.
   */
  var coverWanted: Boolean by mutableStateOf(predecessor?.coverWanted ?: true)
    private set

  /** When Gecko last dropped its paint, for hang reports. */
  private var awaitingPaintSince: Long =
    predecessor?.awaitingPaintSince ?: SystemClock.elapsedRealtime()

  /** Shown on screen, between ON_START and ON_STOP: the only time a missing paint is a problem. */
  var shown: Boolean by mutableStateOf(false)
    private set

  /**
   * Set when the page has been on screen without a paint for long enough to call it stuck. The
   * preview cover is still up then, which is what a "hung" browser looks like: a soft picture of
   * the page that does not react, because the live page under it never drew.
   */
  var notResponding: Boolean by mutableStateOf(false)
    private set

  /**
   * When drawing was restarted for the current stuck episode ([restartDrawing]), so that it is
   * tried only once and a paint after it can be told apart from one that came by itself.
   */
  private var drawingRestartedAt: Long? = null

  /**
   * Set while a page that has not drawn anything asks to open another app (the "Open another app?"
   * question is up). Nothing is going to paint then, so the stuck-paint watch leaves it alone.
   */
  var leavingForApp: Boolean by mutableStateOf(false)
    private set

  /** Whether the page's first address was handed to Gecko yet, for hang reports. */
  private var pageRequested: Boolean = predecessor?.pageRequested ?: (suppliedSession != null)

  /** The automatic Sentry report for the current stuck episode, linked from the user's report. */
  var hangEventId: String? = null
    private set

  // A live session reports these on change only, so a page taking one over starts from what its
  // predecessor last heard rather than from defaults Gecko will never correct.
  var loading: Boolean by mutableStateOf(predecessor?.loading ?: false)
  var progress: Int by mutableStateOf(predecessor?.progress ?: 0)
  var canGoBack: Boolean by mutableStateOf(predecessor?.canGoBack ?: false)
  var canGoForward: Boolean by mutableStateOf(predecessor?.canGoForward ?: false)
  var fullscreen: Boolean by mutableStateOf(predecessor?.fullscreen ?: false)
  var webAppManifest: InstalledWebApp? by mutableStateOf(predecessor?.webAppManifest)
    private set

  val inAppScope: Boolean
    get() = !privateMode && tab.installedApp?.contains(tab.url) == true

  var error: String? by mutableStateOf(predecessor?.error)
  var showDownloads by mutableStateOf(false)
  private var closeDownloadTab = false
  private var hasRenderedDocument: Boolean = predecessor?.hasRenderedDocument ?: false
  private var failedUrl: String? = predecessor?.failedUrl
  /** Host of the last page loaded on purpose (typed, searched, shared), see [mayLeaveForApp]. */
  private var chosenHost: String? =
    predecessor?.chosenHost ?: Uri.parse(initialUrl).host.takeIf { initialUrl != "about:blank" }
  private var captureRunning = false
  private var scrollCapture: Job? = null
  private var touching = false
  private var previewDirty = false
  private var navigationGeneration = 0
  private var loadGeneration = 0
  private val captureCallbacks = mutableListOf<() -> Unit>()
  private var state: GeckoSession.SessionState? = predecessor?.state
  private var killed: Boolean = predecessor?.killed ?: false
  private var lastAutomaticRecoveryAt: Long? = null
  private var recoveryJob: Job? = null
  private var closed = false
  /** When this page was last put on screen, see [onPaintStatusReset]. */
  private var shownSince: Long? = null
  /** When this page was last hidden, for the reload log. */
  private var hiddenSince: Long? = null

  // What Gecko told us about painting since its last paint status reset, for hang reports.
  private var paintResets = 0
  private var lastPaintResetAt: Long? = null
  private var compositesSinceReset = 0
  private val ignoredPaintSignals = mutableListOf<String>()
  private var lastPixelCheck = "none"
  private var lastPixelCheckAt = 0L
  private var pixelCheckRunning = false
  /** Covers lifted by [checkPixels] this page, reported to Sentry only the first time. */
  private var coversLiftedByPixels = 0

  /**
   * Counts composites while the cover is up, and asks [checkPixels] whether they show the page.
   * Only registered while waiting for a paint: Gecko sends a message per frame while it is.
   */
  private val compositeCallback = Runnable {
    compositesSinceReset++
    if (awaitingPaint && shown && !loading) checkPixelsSoon()
  }
  private var compositeCallbackRegistered = false

  init {
    // Its state has been copied; holding on would keep the destroyed window alive.
    predecessor = null
    // A page taken over while still waiting for its paint keeps watching for one.
    if (awaitingPaint && suppliedSession != null) watchComposites(true)
    tab.url = initialUrl
    session.scrollDelegate =
      object : GeckoSession.ScrollDelegate {
        override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
          schedulePreview()
        }
      }
    session.selectionActionDelegate = org.mozilla.geckoview.BasicSelectionActionDelegate(activity)
    session.progressDelegate =
      object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
          if (awaitingInitialLocation && url == "about:blank") return
          webAppManifest = null
          favicons?.onNavigation()
          if (Uri.parse(tab.url).host != Uri.parse(url).host) tab.favicon = null
          appearance.onNavigation(url)
          tab.url = url
          session.settings.displayMode = appDisplayMode(url)
          navigationGeneration++
          tab.pageDrawn = false
          loading = true
          leavingForApp = false
          error = null
          failedUrl = null
          progress = 0
          pageStartedAt = SystemClock.elapsedRealtime()
          pagePainted = false
        }

        override fun onProgressChange(session: GeckoSession, value: Int) {
          progress = value
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
          loading = false
          logTiming(if (success) "page stop" else "page failed")
          pageStartedAt = 0L
          if (success) {
            recordHistory()
            schedulePreview()
          }
        }

        override fun onSessionStateChange(
          session: GeckoSession,
          sessionState: GeckoSession.SessionState,
        ) {
          if (!(awaitingInitialLocation && sessionState.currentUrl() == "about:blank")) {
            state = sessionState
            if (sessionState.currentUrl() == tab.url) persistSoon()
          }
        }
      }
    session.contentDelegate =
      object : GeckoSession.ContentDelegate {
        override fun onWebAppManifest(session: GeckoSession, manifest: org.json.JSONObject) {
          if (!privateMode) webAppManifest = InstalledWebApp.fromManifest(manifest, tab.url)
        }

        override fun onTitleChange(session: GeckoSession, title: String?) {
          tab.title = title
          activity.publishTaskDescription(title, tab.favicon, tab.frameColorArgb)
        }

        override fun onPaintStatusReset(session: GeckoSession) {
          // A page on screen that had drawn (or was already uncovered for an earlier reset) keeps
          // showing what Gecko draws; see [coverWanted].
          // Resets that come with showing the page again are left alone: those want the cover.
          val shownFor = shownSince?.let { SystemClock.elapsedRealtime() - it } ?: 0L
          val onScreen =
            shownFor >= SHOWN_BEFORE_UNCOVERED_RESET_MS &&
              hasRenderedDocument &&
              !loading &&
              !awaitingInitialLocation
          coverWanted = !(onScreen && (!awaitingPaint || !coverWanted))
          awaitingPaint = true
          awaitingPaintSince = SystemClock.elapsedRealtime()
          tab.pageDrawn = false
          paintResets++
          lastPaintResetAt = awaitingPaintSince
          compositesSinceReset = 0
          ignoredPaintSignals.clear()
          lastPixelCheck = "none"
          watchComposites(true)
        }

        override fun onFirstComposite(session: GeckoSession) {
          // Resuming an already rendered document can reuse its layers without another FCP.
          // FIRST_PAINT is also the signal GeckoView uses to remove coverUntilFirstPaint.
          if (hasRenderedDocument && !loading && !awaitingInitialLocation) {
            painted("first_composite")
            schedulePreview()
          } else if (awaitingPaint) {
            ignoredPaintSignals +=
              "first_composite(rendered=$hasRenderedDocument loading=$loading " +
                "initial=$awaitingInitialLocation)"
          }
        }

        override fun onFirstContentfulPaint(session: GeckoSession) {
          if (awaitingInitialLocation) {
            if (awaitingPaint) ignoredPaintSignals += "first_contentful_paint(initial=true)"
            return
          }
          painted("first_contentful_paint")
          if (!pagePainted) logTiming("first paint")
          pagePainted = true
          if (tab.url != "about:blank") hasRenderedDocument = true
          schedulePreview()
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
          fullscreen = fullScreen
        }

        override fun onCloseRequest(session: GeckoSession) {
          activity.finishAndRemoveTask()
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
          val type = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }
          if (!privateMode && type?.value?.startsWith("application/x-xpinstall") == true) {
            GeckoAddons.install(activity, response.uri)
            return
          }
          saveGeckoDownload(activity, response)
          loading = false
          progress = 100
          error = null
          closeDownloadTab = !hasRenderedDocument
          showDownloads = true
        }

        override fun onCrash(session: GeckoSession) {
          processStopped("The page process crashed. Reload to try again.", wasKilled = false)
        }

        override fun onKill(session: GeckoSession) {
          // onKill does not tell us why the process was terminated (including OEM policies).
          processStopped("The page was stopped. Reload to continue.", wasKilled = true)
          recoverIfNeeded()
        }

        override fun onContextMenu(
          session: GeckoSession,
          screenX: Int,
          screenY: Int,
          element: GeckoSession.ContentDelegate.ContextElement,
        ) {
          val link = element.linkUri ?: return
          if (Uri.parse(link).scheme !in listOf("http", "https")) return
          AlertDialog.Builder(activity)
            .setTitle(link)
            .setItems(arrayOf("Open in new tab", "Copy link")) { _, index ->
              if (index == 0 && !privateMode)
                activity.startActivity(BrowserActivity.createIntent(activity, link))
              else if (index == 0) session.loadUri(link)
              else
                (activity.getSystemService(Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager)
                  .setPrimaryClip(android.content.ClipData.newPlainText("Link", link))
            }
            .show()
        }
      }
    session.navigationDelegate =
      object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
          session: GeckoSession,
          url: String?,
          perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
          hasUserGesture: Boolean,
        ) {
          if (url != null) {
            // Gecko announces its empty startup document before load/restore commits.
            if (awaitingInitialLocation && url == "about:blank") return
            awaitingInitialLocation = false
            appearance.onNavigation(url)
            if (Uri.parse(tab.url).host != Uri.parse(url).host) tab.favicon = null
            tab.url = url
            session.settings.displayMode = appDisplayMode(url)
            if (tab.favicon == null) favicons?.restoreCached()
            retainIfFavorite()
            session.flushSessionState()
          }
        }

        override fun onCanGoBack(session: GeckoSession, value: Boolean) {
          canGoBack = value
        }

        override fun onCanGoForward(session: GeckoSession, value: Boolean) {
          canGoForward = value
        }

        override fun onLoadRequest(
          session: GeckoSession,
          request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
          val uri = Uri.parse(request.uri)
          if (!privateMode && GeckoAddons.isInstallUrl(uri)) {
            GeckoAddons.install(activity, request.uri)
            if (!hasRenderedDocument) loading = false
            return GeckoResult.deny()
          }
          if (uri.scheme in listOf("http", "https")) {
            // loadUri is an explicit choice to use this browser (pasted URL, search result,
            // external browser intent). Redispatching it can open a site's app, which may then
            // download in its own Chrome Custom Tab. Only website-initiated app links may leave.
            // Script/redirect handoffs remain allowed for login flows such as DigiD.
            // Not back to the site the user opened here, though: that is where sign-in ends up.
            if (request.isDirectNavigation) chosenHost = uri.host
            else if (mayLeaveForApp(uri, chosenHost) && openVerifiedAppLink(activity, uri)) {
              leftForApp(uri, opened = true)
              return GeckoResult.deny()
            }
            return null
          }
          // moz-extension: add-on pages, such as settings pages opened from an add-on (#265).
          if (uri.scheme in listOf("about", "data", "blob", "resource", "moz-extension"))
            return null
          if (uri.scheme in listOf("file", "content", "javascript")) return GeckoResult.deny()
          val answer = GeckoResult<AllowOrDeny>()
          if (!hasRenderedDocument) leavingForApp = true
          AlertDialog.Builder(activity)
            .setTitle("Open another app?")
            .setMessage("${Uri.parse(tab.url).host ?: "This page"} wants to open an external app.")
            .setNegativeButton("Cancel") { _, _ ->
              answer.complete(AllowOrDeny.DENY)
              leftForApp(uri, opened = false)
            }
            .setOnCancelListener {
              answer.complete(AllowOrDeny.DENY)
              leftForApp(uri, opened = false)
            }
            .setPositiveButton("Open") { _, _ ->
              val opened =
                runCatching {
                    val external =
                      if (uri.scheme == "intent")
                        Intent.parseUri(request.uri, Intent.URI_INTENT_SCHEME)
                      else Intent(Intent.ACTION_VIEW, uri)
                    external.component = null
                    external.selector = null
                    external.action = Intent.ACTION_VIEW
                    external.flags = 0
                    external.addCategory(Intent.CATEGORY_BROWSABLE)
                    require(external.data?.scheme !in listOf("file", "content", "javascript"))
                    activity.startActivity(external)
                  }
                  .isSuccess
              if (!opened)
                Toast.makeText(activity, "No app could open this link", Toast.LENGTH_LONG).show()
              answer.complete(AllowOrDeny.DENY)
              leftForApp(uri, opened)
            }
            .show()
          return answer
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
          // Keep private data in this process; multi-window private browsing is a later experiment.
          if (privateMode) {
            Toast.makeText(
                activity,
                "Private popup windows are not supported in this experiment",
                Toast.LENGTH_LONG,
              )
              .show()
            return null
          }
          val next =
            BrowserTabStore.addBackgroundTab(uri) { BrowserTabTasks.close(activity, it.id) }
          // A popup belongs to the page that opened it, so it asks for the same kind of site.
          next.desktopMode = tab.desktopMode
          val popup = GeckoEnvironment.createPopup(next.id, false, next.desktopMode)
          BrowserTabTasks.open(activity, next.id)
          return GeckoResult.fromValue(popup)
        }

        override fun onLoadError(
          session: GeckoSession,
          uri: String?,
          failure: WebRequestError,
        ): GeckoResult<String>? {
          failedUrl = uri ?: tab.url
          tab.url = failedUrl!!
          error = "${failedUrl}\n\nCheck your connection and try again. (Error ${failure.code})"
          loading = false
          return null
        }
      }
  }

  /**
   * A navigation of this page went to another app (or was meant to) instead of loading here.
   *
   * A page that shows a document keeps showing it. One that never drew anything stays blank, and
   * the stuck-paint watch used to call that "not responding" (Q-Park: its payment return page
   * redirects to a qpark:// link, in a tab the bank app opened just for that redirect). Like
   * Chrome, a tab that only existed to pass the link on closes once the app has opened. Otherwise
   * the page says what happened instead of staying blank.
   */
  private fun leftForApp(target: Uri, opened: Boolean) {
    leavingForApp = false
    if (hasRenderedDocument || closed) return
    loading = false
    BrowserReloadLog.record(
      activity,
      if (opened) "page handed to another app" else "page wanted another app",
      target.scheme ?: "unknown",
    )
    if (opened && !canGoBack) {
      activity.finishAndRemoveTask()
      return
    }
    failedUrl = tab.url
    error =
      if (opened) "This page continued in another app and has nothing to show here."
      else
        "This page wanted to continue in another app (${target.scheme}:) and has nothing to show here."
  }

  fun appDisplayMode(url: String = tab.url): Int {
    val app = tab.installedApp?.takeIf { !privateMode && it.contains(url) }
    return when (app?.display) {
      "fullscreen" -> GeckoSessionSettings.DISPLAY_MODE_FULLSCREEN
      "standalone" -> GeckoSessionSettings.DISPLAY_MODE_STANDALONE
      else -> GeckoSessionSettings.DISPLAY_MODE_BROWSER
    }
  }

  fun reload() {
    if (error != null || !session.isOpen) retry()
    else if (!awaitingInitialLocation) session.reload()
  }

  fun retry() {
    val url = failedUrl ?: tab.url
    navigate(url, restoreHistory = true)
  }

  private fun processStopped(message: String, wasKilled: Boolean) {
    killed = wasKilled
    scrollCapture?.cancel()
    android.util.Log.w(
      "GeckoRecovery",
      "Page process ${if (wasKilled) "killed" else "crashed"}; resumed=${activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)}",
    )
    BrowserReloadLog.record(
      activity,
      if (wasKilled) "page process killed" else "page process crashed",
      reloadContext(),
    )
    failedUrl = failedUrl ?: tab.url
    navigationGeneration++
    loadGeneration++
    tab.pageDrawn = false
    fullscreen = false
    loading = false
    error = message
  }

  /** Restore discarded pages on demand, never respawn background tabs or loop on a bad page. */
  fun recoverIfNeeded() {
    if (!killed || closed || recoveryJob?.isActive == true) return
    recoveryJob =
      activity.lifecycleScope.launch {
        // Let Gecko finish closing the old session before reopening it.
        yield()
        if (
          !killed || closed || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
          return@launch
        val now = SystemClock.elapsedRealtime()
        if (lastAutomaticRecoveryAt?.let { now - it < 30_000 } == true) return@launch
        lastAutomaticRecoveryAt = now
        android.util.Log.i("GeckoRecovery", "Restoring killed foreground page")
        retry()
      }
  }

  /** Pinned sites stay at high priority while hidden, for as long as Android has the memory. */
  private fun retainIfFavorite() {
    if (!privateMode) GeckoEnvironment.retainFavorite(session, FavoriteSites.covers(tab))
  }

  private fun reloadContext(): String {
    val hidden = hiddenSince?.let { "hidden ${(SystemClock.elapsedRealtime() - it) / 1000}s" }
    val memory =
      runCatching {
          val info = android.app.ActivityManager.MemoryInfo()
          (activity.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
            .getMemoryInfo(info)
          "free ${info.availMem / (1024 * 1024)}MB${if (info.lowMemory) " (low)" else ""}"
        }
        .getOrNull()
    val favorite = if (FavoriteSites.covers(tab)) "favorite" else null
    val tabs = BrowserTabStore.tabs?.items?.size?.let { "$it tabs" }
    return listOfNotNull(hidden ?: "visible", favorite, tabs, memory).joinToString(", ")
  }

  private fun painted(source: String) {
    val restartedAt = drawingRestartedAt
    if (restartedAt != null && !notResponding) {
      val after = (SystemClock.elapsedRealtime() - restartedAt) / 1000
      BrowserReloadLog.record(activity, "page painted after restart", "after ${after}s")
      PageHangReport.reportRecovered(
        diagnostics(includeUrl = !privateMode) +
          mapOf("painted_after_restart_s" to after.toString(), "painted_by" to source)
      )
    }
    awaitingPaint = false
    coverWanted = true
    tab.pageDrawn = true
    watchComposites(false)
    if (notResponding) {
      BrowserReloadLog.record(activity, "page painted again", "after ${stuckSeconds()}s ($source)")
    }
    notResponding = false
    hangEventId = null
    drawingRestartedAt = null
  }

  private fun watchComposites(watch: Boolean) {
    if (watch == compositeCallbackRegistered) return
    runCatching {
      if (watch) session.compositorController.addDrawCallback(compositeCallback)
      else session.compositorController.removeDrawCallback(compositeCallback)
      compositeCallbackRegistered = watch
    }
  }

  /** [checkPixels] from a composite or a touch, at most a few times a second. */
  private fun checkPixelsSoon() {
    if (pixelCheckRunning) return
    if (SystemClock.elapsedRealtime() - lastPixelCheckAt < PIXEL_CHECK_INTERVAL_MS) return
    activity.lifecycleScope.launch { checkPixels() }
  }

  /**
   * Looks at what the compositor shows under the cover, and lifts the cover when that is the page.
   *
   * Gecko does not always send a first-contentful-paint after resetting its paint status (seen on
   * luma.com, Gecko 157): the page drew again and scrolled, but the preview stayed over it, so the
   * browser looked frozen with one live row of pixels at the bottom. Returns true when the cover
   * was lifted.
   */
  suspend fun checkPixels(): Boolean {
    val currentView = view
    if (!awaitingPaint || closed || pixelCheckRunning || !session.isOpen) return false
    if (currentView == null || !currentView.isShown || !shown) return false
    pixelCheckRunning = true
    lastPixelCheckAt = SystemClock.elapsedRealtime()
    val resets = paintResets
    val result =
      try {
        withTimeoutOrNull(1_000) {
          suspendCancellableCoroutine<Result<Boolean>> { continuation ->
            runCatching {
                currentView
                  .capturePixels()
                  .accept(
                    { bitmap ->
                      activity.lifecycleScope.launch(Dispatchers.Default) {
                        val content =
                          bitmap?.let { frame ->
                            try {
                              PaintedPixels.showsContent(frame.width, frame.height) { x, y ->
                                frame.getPixel(x, y)
                              }
                            } finally {
                              frame.recycle()
                            }
                          } ?: false
                        if (continuation.isActive) continuation.resume(Result.success(content))
                      }
                    },
                    { failure ->
                      if (continuation.isActive)
                        continuation.resume(Result.failure(failure ?: Exception("capture failed")))
                    },
                  )
              }
              .onFailure { if (continuation.isActive) continuation.resume(Result.failure(it)) }
          }
        }
      } finally {
        pixelCheckRunning = false
      }
    lastPixelCheck =
      when {
        result == null -> "timeout"
        result.isFailure -> "failed: ${result.exceptionOrNull()?.javaClass?.simpleName}"
        result.getOrDefault(false) -> "content"
        else -> "blank"
      } + " after ${(SystemClock.elapsedRealtime() - awaitingPaintSince) / 1000}s"
    if (result?.getOrNull() != true || !awaitingPaint || closed || resets != paintResets) {
      return false
    }
    android.util.Log.w("GeckoHang", "Page drawn without a paint callback; lifting the cover")
    BrowserReloadLog.record(
      activity,
      "page drawn without paint callback",
      "after ${stuckSeconds()}s",
    )
    if (coversLiftedByPixels++ == 0) {
      PageHangReport.reportCoverLifted(diagnostics(includeUrl = !privateMode))
    }
    painted("pixel_check")
    schedulePreview()
    return true
  }

  /**
   * First response to a page that stopped drawing: detach the view from the session and attach it
   * again, which makes Gecko set up its compositor afresh, and wake the page's rendering. Reports
   * showed pages that lost their paint mid-scroll and never composited again while everything else
   * was fine, which is what a compositor that lost its surface (or its GPU process) looks like.
   *
   * Returns false when there is nothing to restart or it was already tried this episode; the caller
   * then shows the not-responding bar straight away.
   */
  fun restartDrawing(): Boolean {
    if (drawingRestartedAt != null || !awaitingPaint || closed || !session.isOpen) return false
    val currentView = view ?: return false
    drawingRestartedAt = SystemClock.elapsedRealtime()
    android.util.Log.w("GeckoHang", "Page not painted after ${stuckSeconds()}s, restarting drawing")
    BrowserReloadLog.record(activity, "restarting drawing", "after ${stuckSeconds()}s")
    runCatching {
      currentView.releaseSession()
      currentView.setSession(session)
      session.setActive(false)
      session.setActive(shown)
    }
    return true
  }

  private fun stuckSeconds(): Long = (SystemClock.elapsedRealtime() - awaitingPaintSince) / 1000

  /** Called once the page has been [shown] without a paint for the not-responding threshold. */
  fun markNotResponding() {
    if (notResponding || !awaitingPaint || closed) return
    notResponding = true
    val details = diagnostics(includeUrl = !privateMode)
    android.util.Log.w("GeckoHang", "Page not painted: $details")
    BrowserReloadLog.record(activity, "page not responding", reloadContext())
    hangEventId = PageHangReport.reportAutomatically(details)
  }

  /**
   * What the page and its Gecko session are doing, for hang reports. The address is left out unless
   * asked for: automatic reports carry it except in private browsing, where only the host goes.
   */
  fun diagnostics(includeUrl: Boolean): Map<String, String> {
    val now = SystemClock.elapsedRealtime()
    val currentView = view
    return buildMap {
      if (includeUrl) put("page_url", tab.url)
      put("page_host", Uri.parse(tab.url).host ?: Uri.parse(tab.url).scheme ?: "none")
      put("awaiting_paint", awaitingPaint.toString())
      put("awaiting_paint_s", ((now - awaitingPaintSince) / 1000).toString())
      put("not_responding", notResponding.toString())
      put("page_drawn", tab.pageDrawn.toString())
      put("cover_wanted", coverWanted.toString())
      put("has_rendered_document", hasRenderedDocument.toString())
      put("awaiting_initial_location", awaitingInitialLocation.toString())
      put("page_requested", pageRequested.toString())
      put("leaving_for_app", leavingForApp.toString())
      put("loading", loading.toString())
      put("progress", progress.toString())
      put("error", error ?: "none")
      put("session_open", session.isOpen.toString())
      put("process_killed", killed.toString())
      put("shown", shown.toString())
      put("lifecycle", activity.lifecycle.currentState.name)
      put("hidden_for_s", hiddenSince?.let { ((now - it) / 1000).toString() } ?: "0")
      put(
        "view",
        currentView?.let {
          "${it.width}x${it.height} shown=${it.isShown} attached=${it.isAttachedToWindow}"
        } ?: "none",
      )
      put(
        "surface",
        if (com.searchlauncher.app.BuildConfig.GECKO_SURFACE_VIEW) "SurfaceView" else "TextureView",
      )
      put("preview", tab.snapshot?.let { "${it.width}x${it.height}" } ?: "none")
      put("gecko", org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION)
      put("drawing_restarted", (drawingRestartedAt != null).toString())
      put("paint_resets", paintResets.toString())
      put(
        "since_paint_reset_s",
        lastPaintResetAt?.let { ((now - it) / 1000).toString() } ?: "never",
      )
      put("composites_since_reset", compositesSinceReset.toString())
      put("ignored_paint_signals", ignoredPaintSignals.joinToString("; ").ifEmpty { "none" })
      put("pixel_check", lastPixelCheck)
      put("covers_lifted_by_pixels", coversLiftedByPixels.toString())
      // How far the preview, scaled to the view's width, falls short of the view's height: the
      // strip of live page visible below a cover that should have gone.
      val snapshot = tab.snapshot
      if (currentView != null && snapshot != null && snapshot.width > 0 && currentView.width > 0) {
        val coverHeight = snapshot.height.toFloat() * currentView.width / snapshot.width
        put("cover_gap_px", (currentView.height - coverHeight).toInt().toString())
      }
      put("last_child_crash", GeckoCrashService.lastCrash(activity) ?: "none")
      put("context", reloadContext())
    }
  }

  fun setVisible(visible: Boolean) {
    shown = visible
    shownSince = if (visible) shownSince ?: SystemClock.elapsedRealtime() else null
    hiddenSince = if (visible) null else hiddenSince ?: SystemClock.elapsedRealtime()
    retainIfFavorite()
    if (visible) GeckoEnvironment.retainRecent(session)
    else {
      touching = false
      scrollCapture?.cancel()
      // Coming back to a page that has not drawn yet shows its preview, not a blank surface.
      coverWanted = true
    }
    if (!privateMode) {
      if (visible) BrowserCrashGuard.shown(activity, tab.id)
      else BrowserCrashGuard.hidden(activity, tab.id)
    }
    if (session.isOpen) {
      session.setActive(visible)
      // Add-on popups act on "the active tab", which Gecko only knows when told.
      if (!privateMode)
        GeckoEnvironment.runtime(activity).webExtensionController.setTabActive(session, visible)
    }
  }

  /** A killed/crashed Gecko session is closed: loadUri alone just queues forever. */
  fun navigate(url: String, restoreHistory: Boolean = false) {
    killed = false
    val reopening = !session.isOpen
    val history = state?.takeIf { reopening && restoreHistory && it.currentUrl() == url }
    val generation = ++loadGeneration
    failedUrl = null
    error = null
    drawingRestartedAt = null
    loading = true
    progress = 0
    if (Uri.parse(tab.url).host != Uri.parse(url).host) tab.favicon = null
    tab.url = url
    awaitingInitialLocation = url != "about:blank"
    leavingForApp = false
    pageRequested = true
    if (reopening) {
      navigationGeneration++
      tab.pageDrawn = false
      view?.releaseSession()
      session.open(GeckoEnvironment.runtime(activity))
      view?.setSession(session)
      view?.coverUntilFirstPaint(tab.pageBackgroundArgb)
      setVisible(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
      preparePage {
        if (generation == loadGeneration) {
          if (history != null) session.restoreState(history) else session.loadUri(url)
        }
      }
    } else session.loadUri(url)
  }

  fun dismissDownloads() {
    showDownloads = false
    if (closeDownloadTab) {
      closeDownloadTab = false
      activity.finishAndRemoveTask()
    }
  }

  fun start() {
    val runtime = GeckoEnvironment.runtime(activity)
    if (!session.isOpen) session.open(runtime)
    setVisible(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    favicons?.restoreCached()
    if (suppliedSession == null && initialUrl != "about:blank") {
      // Until Gecko starts the page this is loading too, not a page that stopped drawing: on a slow
      // phone the first page of a fresh process can take seconds before Gecko reports anything.
      loading = true
      progress = 0
    }
    val generation = ++loadGeneration
    preparePage { if (generation == loadGeneration) loadInitialPage() }
  }

  private fun preparePage(ready: () -> Unit) {
    val startedAt = SystemClock.elapsedRealtime()
    activity.lifecycleScope.launch {
      GeckoEnvironment.prepareAppearance(activity)
      val appearanceAt = SystemClock.elapsedRealtime()
      if (!session.isOpen || closed) return@launch
      // Both extensions install side by side: on a cold start each can take a while, and the
      // page used to wait for the one and then for the other.
      var adBlockingMs = -1L
      var metadataMs = -1L
      fun proceed() {
        if (adBlockingMs < 0 || metadataMs < 0 || !session.isOpen || closed) return
        Log.i(
          TIMING_TAG,
          "prepared in ${SystemClock.elapsedRealtime() - startedAt} ms (appearance " +
            "${appearanceAt - startedAt}, ad filtering $adBlockingMs, metadata $metadataMs)",
        )
        ready()
      }
      GeckoAdBlocking.prepare(activity) {
        adBlockingMs = SystemClock.elapsedRealtime() - appearanceAt
        proceed()
      }
      GeckoEnvironment.attachMetadata(activity, session, favicons, appearance) {
        metadataMs = SystemClock.elapsedRealtime() - appearanceAt
        proceed()
      }
    }
  }

  private var pageStartedAt = 0L
  private var pagePainted = false

  /** Load times in logcat (tag GeckoTiming), to compare sites and builds on a real phone. */
  private fun logTiming(event: String) {
    if (pageStartedAt == 0L) return
    Log.i(
      TIMING_TAG,
      "$event after ${SystemClock.elapsedRealtime() - pageStartedAt} ms: ${Uri.parse(tab.url).host}",
    )
  }

  private val persistHandler = android.os.Handler(android.os.Looper.getMainLooper())
  private val persistNow = Runnable { persist() }

  /**
   * Gecko reports a new session state on every scroll and form change. Serialising the whole
   * history and rewriting the tab file each time cost main-thread time during page loads, so
   * changes are written at most once every [PERSIST_DELAY_MS]. Leaving the browser still writes at
   * once (see [persist]'s other callers).
   */
  private fun persistSoon() {
    persistHandler.removeCallbacks(persistNow)
    persistHandler.postDelayed(persistNow, PERSIST_DELAY_MS)
  }

  private fun loadInitialPage() {
    if (suppliedSession != null) return
    pageRequested = true
    val restored =
      if (!privateMode)
        runCatching {
            GeckoSession.SessionState.fromString(saved.getString("state:${tab.id}", null))
          }
          .getOrNull()
      else null
    // An empty/stale history snapshot must not replace the separately saved destination.
    if (restored != null && !BrowserCrashGuard.mayRestore(activity, tab.id)) {
      // The app froze or crashed while this page was up: open its address fresh, once.
      BrowserReloadLog.record(activity, "tab opened fresh after crash", reloadContext())
      session.loadUri(initialUrl)
    } else if (restored != null && restored.currentUrl() == initialUrl) {
      // This tab had a live page before; whatever ended it, the page now loads again.
      BrowserReloadLog.record(activity, "tab restored from saved state", reloadContext())
      session.restoreState(restored)
    } else session.loadUri(initialUrl)
  }

  /**
   * Observe without consuming: Gecko still owns scrolling, pinch zoom, links and text selection.
   */
  fun onTouch(event: android.view.MotionEvent) {
    when (event.actionMasked) {
      android.view.MotionEvent.ACTION_DOWN -> {
        touching = true
        scrollCapture?.cancel()
      }
      android.view.MotionEvent.ACTION_UP,
      android.view.MotionEvent.ACTION_CANCEL -> {
        touching = false
        if (previewDirty) schedulePreview()
        // Someone scrolling a page that looks frozen: see whether it is only our cover.
        if (awaitingPaint && !loading) checkPixelsSoon()
      }
    }
  }

  private fun schedulePreview() {
    previewDirty = true
    scrollCapture?.cancel()
    if (touching || closed || privateMode) return
    scrollCapture =
      activity.lifecycleScope.launch {
        // A paused finger is not an idle page. Fling scroll callbacks also postpone this work.
        delay(500)
        if (!touching && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
          previewDirty = false
          capture()
        }
      }
  }

  /** Capture while visible, before another window/overlay can suspend the compositor. */
  suspend fun captureBeforeTransition() {
    withTimeoutOrNull(500) {
      suspendCancellableCoroutine<Unit> { continuation ->
        capture { if (continuation.isActive) continuation.resume(Unit) }
      }
    }
  }

  fun capture(onComplete: () -> Unit = {}) {
    if (captureRunning) {
      captureCallbacks += onComplete
      return
    }
    val currentView = view
    if (
      closed || privateMode || !tab.pageDrawn || currentView?.isShown != true || !session.isOpen
    ) {
      onComplete()
      return
    }
    captureRunning = true
    captureCallbacks += onComplete
    val generation = navigationGeneration
    fun complete() {
      captureRunning = false
      val callbacks = captureCallbacks.toList()
      captureCallbacks.clear()
      callbacks.forEach { it() }
    }
    try {
      currentView
        .capturePixels()
        .accept(
          { bitmap ->
            if (bitmap == null) complete()
            else {
              // Pixel readback is asynchronous, but resizing used to run on the UI thread.
              // Keep bitmap ownership explicit even if navigation/destruction cancels the job.
              activity.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                var preview: android.graphics.Bitmap? = null
                var adopted = false
                try {
                  withContext(Dispatchers.Default) {
                    val width = bitmap.width.coerceAtMost(540)
                    val height =
                      (bitmap.height.toFloat() * width / bitmap.width).toInt().coerceAtLeast(1)
                    preview =
                      android.graphics.Bitmap.createScaledBitmap(bitmap, width, height, true)
                  }
                  if (
                    !closed &&
                      generation == navigationGeneration &&
                      currentView.isShown &&
                      tab.pageDrawn
                  ) {
                    if (touching) schedulePreview()
                    else {
                      tab.snapshot = preview
                      adopted = true
                    }
                  }
                } finally {
                  if (!adopted && preview !== bitmap) preview?.recycle()
                  if (!adopted || preview !== bitmap) bitmap.recycle()
                  complete()
                }
              }
            }
          },
          { failure ->
            android.util.Log.w("GeckoPreview", "Could not capture tab preview", failure)
            // Retain the last drawn frame; never replace it with a blank capture on suspension.
            complete()
          },
        )
    } catch (failure: Exception) {
      android.util.Log.w("GeckoPreview", "Compositor unavailable for preview", failure)
      complete()
    }
  }

  fun persist() {
    persistHandler.removeCallbacks(persistNow)
    if (privateMode) return
    saved
      .edit()
      .putString("url:${tab.id}", tab.url)
      .putString("state:${tab.id}", state?.takeIf { it.currentUrl() == tab.url }?.toString())
      .apply()
  }

  fun close() {
    persistHandler.removeCallbacks(persistNow)
    watchComposites(false)
    closed = true
    recoveryJob?.cancel()
    scrollCapture?.cancel()
    favicons?.close()
    GeckoEnvironment.releaseRecent(session)
    GeckoAddonActions.detach(session, addonActions)
    session.close()
  }

  /**
   * Keeps this tab's page alive for the window that is about to replace this one.
   *
   * Android destroys and recreates a window for configuration changes it does not hand to the
   * activity (and for theme overlay changes, which cannot be handed over at all). Closing the
   * session there meant every such recreation reloaded the page from its saved history: lost scroll
   * position, form input and app state, which is what an open tab "randomly reloading" looked like.
   * The session is not tied to a window, so the next page for this tab adopts it.
   *
   * A page nobody claims (the tab was closed meanwhile) is closed after a grace period.
   */
  fun handOver() {
    if (privateMode || !session.isOpen) {
      close()
      return
    }
    watchComposites(false)
    closed = true
    recoveryJob?.cancel()
    scrollCapture?.cancel()
    favicons?.close()
    view = null
    handedOver.put(tab.id, this)?.takeIf { it !== this }?.close()
    android.os
      .Handler(android.os.Looper.getMainLooper())
      .postDelayed(
        { if (handedOver[tab.id] === this) handedOver.remove(tab.id)?.close() },
        UNCLAIMED_HANDOVER_MS,
      )
  }

  fun forget() {
    saved.edit().remove("url:${tab.id}").remove("state:${tab.id}").apply()
  }

  private fun recordHistory() {
    if (privateMode || Uri.parse(tab.url).scheme !in listOf("http", "https")) return
    val url = tab.url
    val title = tab.title
    activity.lifecycleScope.launch {
      (activity.application as SearchLauncherApp).searchRepositoryOrNull?.indexWebUrl(url, title)
    }
  }

  companion object {
    private const val TIMING_TAG = "GeckoTiming"
    private const val PERSIST_DELAY_MS = 1_000L
    /** Least time between two [checkPixels] runs started by composites or touches. */
    private const val PIXEL_CHECK_INTERVAL_MS = 700L
    /** How long a page must have been on screen before a paint reset leaves the cover down. */
    private const val SHOWN_BEFORE_UNCOVERED_RESET_MS = 1_500L
    private const val UNCLAIMED_HANDOVER_MS = 10_000L
    private val handedOver = mutableMapOf<Long, GeckoPage>()
  }
}

private fun GeckoSession.SessionState.currentUrl(): String? =
  runCatching { getOrNull(currentIndex)?.uri }.getOrNull()

/** Desktop sites send a desktop user agent and lay out at desktop width, like Firefox's toggle. */
internal fun GeckoSessionSettings.Builder.desktopMode(
  enabled: Boolean
): GeckoSessionSettings.Builder =
  userAgentMode(
      if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
      else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
    )
    .viewportMode(
      if (enabled) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
      else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    )

/** Switches a live session; the current page needs a reload to be asked for again. */
internal fun GeckoSession.setDesktopMode(enabled: Boolean) {
  settings.userAgentMode =
    if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
    else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
  settings.viewportMode =
    if (enabled) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
    else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
}
