package com.searchlauncher.app.ui.browser

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.searchlauncher.app.ui.PreferencesKeys
import com.searchlauncher.app.ui.dataStore
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension

/** Routes Gecko's network requests through the same filter list and settings as WebView. */
internal object GeckoAdBlocking {
  /** Longest a page waits for the ad filtering extension before it loads without it. */
  private const val MAX_WAIT_MS = 3_000L
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var installation: Deferred<Unit>? = null
  private var enabled = true

  /** The extension's open port, through which it learns that its remembered answers are stale. */
  private val ports = mutableSetOf<WebExtension.Port>()
  private var siteSettingsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

  /** Tells the extension to forget its answers, after the list or a setting changed. */
  private fun invalidate() {
    val reset = JSONObject().put("reset", true)
    for (port in ports.toList()) runCatching { port.postMessage(reset) }
  }

  fun prepare(context: Context, ready: () -> Unit) {
    val app = context.applicationContext
    val pending =
      installation
        ?: scope
          .async {
            enabled = app.dataStore.data.first()[PreferencesKeys.AD_BLOCK_ENABLED] ?: true
            // The filter list loads beside the page, never before it: when the cached list is
            // missing or a week old, ensureLoaded downloads it, and pages used to wait for that.
            // On slow mobile data a fresh tab then sat blank for many seconds without even
            // starting its page, and was reported as not responding.
            scope.launch {
              app.dataStore.data.collect {
                val now = it[PreferencesKeys.AD_BLOCK_ENABLED] ?: true
                if (now != enabled) {
                  enabled = now
                  invalidate()
                }
                if (enabled) AdBlocker.ensureLoaded(app)
              }
            }
            scope.launch { AdBlocker.listVersion.collect { invalidate() } }
            val privateMode = Application.getProcessName().endsWith(":incognito")
            val settings = BrowserSiteSettingsStore(app, privateMode)
            if (!privateMode) {
              // Held here: SharedPreferences keeps its listeners only weakly.
              val listener =
                SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> invalidate() }
              siteSettingsListener = listener
              app
                .getSharedPreferences("browser_site_settings", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(listener)
            }
            val controller = GeckoEnvironment.runtime(app).webExtensionController
            val extension =
              controller
                .ensureBuiltIn(
                  "resource://android/assets/ad-blocking/",
                  "ad-blocking@searchlauncher.eu",
                )
                .awaitResult()
            extension.setMessageDelegate(
              object : WebExtension.MessageDelegate {
                override fun onMessage(
                  nativeApp: String,
                  message: Any,
                  sender: WebExtension.MessageSender,
                ): GeckoResult<Any>? {
                  // Only this extension's privileged background script can ask; no content-script
                  // bridge.
                  if (
                    nativeApp != "ad_blocking" || sender.session != null || message !is JSONObject
                  )
                    return null
                  val blocked =
                    enabled &&
                      settings.load(message.optString("pageUrl")).adBlockEnabled &&
                      AdBlocker.shouldBlock(message.optString("url"))
                  return GeckoResult.fromValue(blocked as Any)
                }

                override fun onConnect(port: WebExtension.Port) {
                  // Only the background script connects; content scripts have no such permission.
                  if (port.sender.session != null) return port.disconnect()
                  ports += port
                  port.setDelegate(
                    object : WebExtension.PortDelegate {
                      override fun onDisconnect(port: WebExtension.Port) {
                        ports -= port
                      }
                    }
                  )
                }
              },
              "ad_blocking",
            )
            controller.setAllowedInPrivateBrowsing(extension, true).awaitResult()
            Unit
          }
          .also { installation = it }
    scope.launch {
      // Gecko installs the extension in its own time. Should that stall, pages load without
      // filtering rather than not at all; the installation goes on and filters later requests.
      val settled =
        withTimeoutOrNull(MAX_WAIT_MS) {
          runCatching { pending.await() }
            .onFailure { Log.e("GeckoAdBlocking", "Could not initialize ad filtering", it) }
        }
      if (settled == null)
        Log.w("GeckoAdBlocking", "Ad filtering not ready; loading the page anyway")
      ready()
    }
  }
}

private suspend fun <T : Any> GeckoResult<T>.awaitResult(): T =
  suspendCancellableCoroutine { continuation ->
    accept(
      { value ->
        if (continuation.isActive) {
          if (value != null) continuation.resume(value)
          else
            continuation.resumeWithException(IllegalStateException("Extension returned no result"))
        }
      },
      {
        if (continuation.isActive)
          continuation.resumeWithException(it ?: IllegalStateException("Extension failed"))
      },
    )
  }
