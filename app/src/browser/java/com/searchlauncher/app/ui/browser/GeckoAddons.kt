package com.searchlauncher.app.ui.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Add-ons from addons.mozilla.org in the built-in browser (#208, phase 1).
 *
 * Gecko keeps installed add-ons in the profile and starts them with the runtime, which is only
 * created on first browser use, so add-ons never slow down the launcher itself. This object adds
 * the parts Gecko leaves to the app: the install and update permission prompts, catching add-on
 * downloads on AMO, and a daily update check. Buttons, popups and options pages are in
 * [GeckoAddonActions].
 */
internal object GeckoAddons {
  private const val TAG = "GeckoAddons"
  private const val PREFS = "gecko_addons"
  private const val LAST_UPDATE_CHECK = "last_update_check"
  private val UPDATE_INTERVAL_MS = TimeUnit.HOURS.toMillis(24)

  /** Where "Find add-ons" goes: AMO's Android listing, which only shows add-ons that work here. */
  const val STORE_URL = "https://addons.mozilla.org/android/"

  /** The browser activity on screen, for permission prompts. Prompts with no window are refused. */
  private var foreground: WeakReference<Activity>? = null

  /** Bumped whenever an add-on is installed, removed, enabled or disabled, for lists to reload. */
  var revision by mutableIntStateOf(0)
    private set

  fun attach(activity: Activity) {
    foreground = WeakReference(activity)
  }

  fun detach(activity: Activity) {
    if (foreground?.get() === activity) foreground = null
  }

  /** The browser window on screen, if it can still show something. */
  fun foregroundActivity(): Activity? =
    foreground?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

  /** Called once when the runtime is created. */
  fun prepare(context: Context, runtime: GeckoRuntime) {
    val app = context.applicationContext
    val controller = runtime.webExtensionController
    controller.promptDelegate = Prompts
    controller.setAddonManagerDelegate(
      object : WebExtensionController.AddonManagerDelegate {
        override fun onInstalled(extension: WebExtension) {
          if (extension.metaData.enabled) GeckoAddonActions.register(app, extension)
          changed()
        }

        override fun onUninstalled(extension: WebExtension) {
          GeckoAddonActions.unregister(extension)
          changed()
        }

        override fun onEnabled(extension: WebExtension) {
          GeckoAddonActions.register(app, extension)
          changed()
        }

        override fun onDisabled(extension: WebExtension) {
          GeckoAddonActions.unregister(extension)
          changed()
        }

        override fun onInstallationFailed(
          extension: WebExtension?,
          exception: WebExtension.InstallException,
        ) {
          Log.w(TAG, "Add-on install failed: ${exception.code}")
        }
      }
    )
    controller
      .list()
      .accept(
        { list ->
          for (extension in list.orEmpty())
            if (!extension.isBuiltIn && extension.metaData.enabled)
              GeckoAddonActions.register(app, extension)
        },
        { Log.w(TAG, "Could not list add-ons for their buttons", it) },
      )
    checkForUpdates(app, controller)
  }

  private fun changed() {
    revision++
  }

  /**
   * Whether a link is an add-on package on AMO. Only AMO: it signs every add-on, and Gecko refuses
   * unsigned ones anyway.
   */
  fun isInstallUrl(uri: Uri): Boolean {
    if (uri.scheme != "https") return false
    val host = uri.host ?: return false
    val amo = host == "addons.mozilla.org" || host == "addons.cdn.mozilla.net"
    val path = uri.path.orEmpty()
    return amo && (path.endsWith(".xpi") || "/downloads/file/" in path)
  }

  /** Installs the add-on at [url]. Gecko shows our permission prompt before anything is added. */
  fun install(activity: Activity, url: String) {
    attach(activity)
    val app = activity.applicationContext
    GeckoEnvironment.runtime(app)
      .webExtensionController
      .install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER)
      .accept(
        { extension ->
          val name = extension?.metaData?.name ?: "Add-on"
          Toast.makeText(app, "$name added", Toast.LENGTH_SHORT).show()
          changed()
        },
        { failure ->
          val cancelled =
            (failure as? WebExtension.InstallException)?.code ==
              WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED
          if (!cancelled) {
            Log.w(TAG, "Could not install add-on", failure)
            Toast.makeText(app, installErrorMessage(failure), Toast.LENGTH_LONG).show()
          }
        },
      )
  }

  /** Add-ons the user installed, without our own built-in ones. */
  fun list(context: Context): GeckoResult<List<WebExtension>> =
    GeckoEnvironment.runtime(context.applicationContext).webExtensionController.list().map { list ->
      list.orEmpty().filter { !it.isBuiltIn }.sortedBy { it.metaData.name?.lowercase() }
    }

  fun setEnabled(context: Context, extension: WebExtension, enabled: Boolean) {
    val controller = GeckoEnvironment.runtime(context.applicationContext).webExtensionController
    val result =
      if (enabled) controller.enable(extension, WebExtensionController.EnableSource.USER)
      else controller.disable(extension, WebExtensionController.EnableSource.USER)
    result.accept({ changed() }, { Log.w(TAG, "Could not change add-on state", it) })
  }

  fun uninstall(context: Context, extension: WebExtension) {
    GeckoEnvironment.runtime(context.applicationContext)
      .webExtensionController
      .uninstall(extension)
      .accept({ changed() }, { Log.w(TAG, "Could not remove add-on", it) })
  }

  private fun checkForUpdates(context: Context, controller: WebExtensionController) {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    if (now - prefs.getLong(LAST_UPDATE_CHECK, 0L) < UPDATE_INTERVAL_MS) return
    prefs.edit().putLong(LAST_UPDATE_CHECK, now).apply()
    controller
      .list()
      .accept(
        { list ->
          for (extension in list.orEmpty()) {
            if (extension.isBuiltIn) continue
            controller
              .update(extension)
              .accept(
                { updated -> if (updated != null) changed() },
                { Log.w(TAG, "Update check failed for ${extension.id}", it) },
              )
          }
        },
        { Log.w(TAG, "Could not list add-ons for updates", it) },
      )
  }

  private object Prompts : WebExtensionController.PromptDelegate {
    override fun onInstallPromptRequest(
      extension: WebExtension,
      permissions: Array<String>,
      origins: Array<String>,
      dataCollectionPermissions: Array<String>,
    ): GeckoResult<WebExtension.PermissionPromptResponse> {
      val result = GeckoResult<WebExtension.PermissionPromptResponse>()
      val deny = WebExtension.PermissionPromptResponse(false, false, false)
      val activity = foreground?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
      if (activity == null) {
        result.complete(deny)
        return result
      }
      val name = extension.metaData.name ?: "this add-on"
      val lines = AddonPermissions.describe(permissions, origins)
      AlertDialog.Builder(activity)
        .setTitle("Add $name?")
        .setMessage(
          if (lines.isEmpty()) "It doesn't ask for any special permissions."
          else "It will be able to:\n\n" + lines.joinToString("\n") { "• $it" }
        )
        .setNegativeButton("Cancel") { _, _ -> result.complete(deny) }
        .setOnCancelListener { result.complete(deny) }
        .setPositiveButton("Add") { _, _ ->
          result.complete(WebExtension.PermissionPromptResponse(true, false, false))
        }
        .show()
      return result
    }

    override fun onUpdatePrompt(
      extension: WebExtension,
      newPermissions: Array<String>,
      newOrigins: Array<String>,
      newDataCollectionPermissions: Array<String>,
    ): GeckoResult<AllowOrDeny> {
      val activity = foreground?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
      // No window to ask in: keep the current version. The next daily check asks again.
      if (activity == null) return GeckoResult.fromValue(AllowOrDeny.DENY)
      val result = GeckoResult<AllowOrDeny>()
      val name = extension.metaData.name ?: "An add-on"
      val lines = AddonPermissions.describe(newPermissions, newOrigins)
      AlertDialog.Builder(activity)
        .setTitle("Update $name?")
        .setMessage("The new version also wants to:\n\n" + lines.joinToString("\n") { "• $it" })
        .setNegativeButton("Not now") { _, _ -> result.complete(AllowOrDeny.DENY) }
        .setOnCancelListener { result.complete(AllowOrDeny.DENY) }
        .setPositiveButton("Update") { _, _ -> result.complete(AllowOrDeny.ALLOW) }
        .show()
      return result
    }

    // Optional permissions an add-on asks for later are refused until phase 2 can show where the
    // request came from.
    override fun onOptionalPrompt(
      extension: WebExtension,
      permissions: Array<String>,
      origins: Array<String>,
      dataCollectionPermissions: Array<String>,
    ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.DENY)
  }

  private fun installErrorMessage(failure: Throwable?): String {
    val code = (failure as? WebExtension.InstallException)?.code
    return when (code) {
      WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE ->
        "Couldn't download the add-on. Check your connection and try again."
      WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE ->
        "This add-on doesn't work in this version of the browser."
      WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED,
      WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE ->
        "This add-on isn't signed by Mozilla, so it can't be installed."
      WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED ->
        "Mozilla has blocked this add-on."
      else -> "Couldn't add this add-on."
    }
  }
}
