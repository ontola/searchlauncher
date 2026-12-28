package com.searchlauncher.app.ui.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import java.lang.ref.WeakReference
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension

/** A toolbar button of an add-on: its browser action, or its page action where it shows one. */
internal data class AddonAction(
  val extension: WebExtension,
  val action: WebExtension.Action,
  val pageAction: Boolean,
) {
  val name: String
    get() = action.title?.takeUnless(String::isBlank) ?: extension.metaData.name ?: extension.id
}

/** An add-on's popup, shown in a sheet over the browser window that asked for it. */
internal class AddonPopup(
  val extension: WebExtension,
  val session: GeckoSession,
  private val host: WeakReference<Activity>,
) {
  /** Whether a sheet holds [session]; if so the sheet closes it once its view lets go. */
  var shown = false

  fun belongsTo(activity: Activity) = host.get() === activity
}

/**
 * Add-on buttons and popups (#265). The ⋮ menu shows each add-on's button with its badge; a tap
 * opens the add-on's popup (uBlock Origin's panel, for example) in a sheet.
 *
 * Gecko reports an add-on's default button to the add-on's own delegate, and the per-tab changes
 * (uBlock's blocked count is per tab) to a delegate on each session, so every page registers its
 * own map of overrides here.
 */
internal object GeckoAddonActions {
  private const val TAG = "GeckoAddonActions"

  private val defaults = mutableStateMapOf<String, AddonAction>()
  private val extensions = mutableMapOf<String, WebExtension>()
  private val pages =
    mutableListOf<
      Pair<WeakReference<GeckoSession>, SnapshotStateMap<String, WebExtension.Action>>
    >()

  var popup by mutableStateOf<AddonPopup?>(null)
    private set

  private fun key(extension: WebExtension, pageAction: Boolean) =
    extension.id + if (pageAction) "|page" else "|browser"

  /** Starts listening to an installed, enabled add-on. Safe to call again for the same one. */
  fun register(context: Context, extension: WebExtension) {
    if (extension.isBuiltIn) return
    val app = context.applicationContext
    extensions[extension.id] = extension
    extension.setActionDelegate(Defaults)
    extension.setTabDelegate(Tabs(app))
    pages.removeAll { it.first.get() == null }
    for ((session, overrides) in pages) session.get()?.let { listen(it, overrides, extension) }
  }

  /** Forgets an add-on that was removed or turned off. */
  fun unregister(extension: WebExtension) {
    extensions.remove(extension.id)
    for (pageAction in listOf(false, true)) {
      val key = key(extension, pageAction)
      defaults.remove(key)
      for ((_, overrides) in pages) overrides.remove(key)
    }
    if (popup?.extension?.id == extension.id) closePopup()
  }

  /** Called for each page's session, so badges and per-tab states reach [overrides]. */
  fun attach(session: GeckoSession, overrides: SnapshotStateMap<String, WebExtension.Action>) {
    pages.removeAll { it.first.get().let { known -> known == null || known === session } }
    pages += WeakReference(session) to overrides
    for (extension in extensions.values) listen(session, overrides, extension)
  }

  /** A page that closes; a window that took the same session over keeps its own entry. */
  fun detach(session: GeckoSession, overrides: Map<String, WebExtension.Action>) {
    pages.removeAll { (known, map) ->
      known.get() == null || (known.get() === session && map === overrides)
    }
  }

  private fun listen(
    session: GeckoSession,
    overrides: SnapshotStateMap<String, WebExtension.Action>,
    extension: WebExtension,
  ) {
    session.webExtensionController.setActionDelegate(
      extension,
      object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
          extension: WebExtension,
          session: GeckoSession?,
          action: WebExtension.Action,
        ) {
          overrides[key(extension, false)] = action
        }

        override fun onPageAction(
          extension: WebExtension,
          session: GeckoSession?,
          action: WebExtension.Action,
        ) {
          overrides[key(extension, true)] = action
        }
      },
    )
  }

  /**
   * The buttons for a page, its own badges laid over each add-on's defaults. A page action only
   * counts while the add-on shows it on this page.
   */
  fun buttons(overrides: Map<String, WebExtension.Action>): List<AddonAction> =
    defaults
      .map { (key, default) ->
        overrides[key]?.let { default.copy(action = it.withDefault(default.action)) } ?: default
      }
      .filter { it.extension.metaData.enabled && (!it.pageAction || it.action.enabled == true) }
      .sortedBy { it.name.lowercase() }

  fun click(activity: Activity, button: AddonAction) {
    // A popup opened from this tap belongs to the window it was tapped in.
    GeckoAddons.attach(activity)
    button.action.click()
  }

  private fun openPopup(extension: WebExtension): GeckoResult<GeckoSession>? {
    val activity = GeckoAddons.foregroundActivity() ?: return null
    closePopup()
    val session = GeckoSession(GeckoSessionSettings.Builder().build())
    session.contentDelegate =
      object : GeckoSession.ContentDelegate {
        // window.close() in the popup, which uBlock and others call after an action.
        override fun onCloseRequest(session: GeckoSession) {
          if (popup?.session === session) closePopup()
        }
      }
    session.open(GeckoEnvironment.runtime(activity))
    popup = AddonPopup(extension, session, WeakReference(activity))
    return GeckoResult.fromValue(session)
  }

  fun closePopup() {
    val current = popup ?: return
    popup = null
    // A sheet that holds the session first lets go of it in its view, then closes it.
    if (!current.shown && current.session.isOpen) current.session.close()
  }

  /** Opens an add-on's settings page in a browser tab. */
  fun openOptions(context: Context, extension: WebExtension) {
    val url = extension.metaData.optionsPageUrl ?: return
    closePopup()
    context.startActivity(
      Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .setClass(context, BrowserActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }

  private object Defaults : WebExtension.ActionDelegate {
    override fun onBrowserAction(
      extension: WebExtension,
      session: GeckoSession?,
      action: WebExtension.Action,
    ) {
      if (extension.id in extensions)
        defaults[key(extension, false)] = AddonAction(extension, action, false)
    }

    override fun onPageAction(
      extension: WebExtension,
      session: GeckoSession?,
      action: WebExtension.Action,
    ) {
      if (extension.id in extensions)
        defaults[key(extension, true)] = AddonAction(extension, action, true)
    }

    override fun onTogglePopup(
      extension: WebExtension,
      action: WebExtension.Action,
    ): GeckoResult<GeckoSession>? {
      if (popup?.extension?.id == extension.id) {
        closePopup()
        return null
      }
      return openPopup(extension)
    }

    override fun onOpenPopup(
      extension: WebExtension,
      action: WebExtension.Action,
    ): GeckoResult<GeckoSession>? = openPopup(extension)
  }

  /** tabs.create and runtime.openOptionsPage, used by popups for their dashboards and loggers. */
  private class Tabs(private val app: Context) : WebExtension.TabDelegate {
    override fun onNewTab(
      source: WebExtension,
      createDetails: WebExtension.CreateTabDetails,
    ): GeckoResult<GeckoSession>? {
      val activity = GeckoAddons.foregroundActivity() ?: return null
      closePopup()
      val tab =
        BrowserTabStore.addBackgroundTab(createDetails.url ?: "about:blank") {
          BrowserTabTasks.close(activity, it.id)
        }
      // Gecko opens and loads the session it gets back, like a page's own popup window.
      val session = GeckoEnvironment.createPopup(tab.id, false, tab.desktopMode)
      BrowserTabTasks.open(activity, tab.id)
      return GeckoResult.fromValue(session)
    }

    override fun onOpenOptionsPage(source: WebExtension) {
      runCatching { openOptions(app, source) }
        .onFailure { Log.w(TAG, "Could not open add-on settings", it) }
    }
  }
}
