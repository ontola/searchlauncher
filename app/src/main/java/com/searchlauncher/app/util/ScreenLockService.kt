package com.searchlauncher.app.util

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Lets a home-screen gesture lock the phone (SEARCHLAUNCHER-N, "tap to lock").
 *
 * Android only lets a regular app lock the screen through an accessibility service
 * ([AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN]) or a device admin. The device admin route
 * forces the PIN on the next unlock and blocks fingerprint and face, so this uses the service. It
 * asks for no events and cannot read window content: its only use is that one global action.
 */
class ScreenLockService : AccessibilityService() {

  override fun onServiceConnected() {
    super.onServiceConnected()
    current = WeakReference(this)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

  override fun onInterrupt() = Unit

  override fun onUnbind(intent: Intent?): Boolean {
    if (current.get() === this) current = WeakReference(null)
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    if (current.get() === this) current = WeakReference(null)
    super.onDestroy()
  }

  companion object {
    @Volatile private var current: WeakReference<ScreenLockService> = WeakReference(null)

    /** Locks the screen. False when the user has not turned the service on (or it was killed). */
    fun lock(): Boolean = current.get()?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true

    /** Whether the user has turned the service on in the system's accessibility settings. */
    fun isEnabled(context: Context): Boolean {
      val enabled =
        Settings.Secure.getString(
          context.contentResolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
      val component = ComponentName(context, ScreenLockService::class.java)
      return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
    }

    /**
     * Opens the system's accessibility settings, on this app's service where the phone supports
     * that, so the user can turn it on.
     */
    fun openSettings(context: Context) {
      val component = ComponentName(context, ScreenLockService::class.java).flattenToString()
      val detail =
        Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
          .putExtra(Intent.EXTRA_COMPONENT_NAME, component)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      val list =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      try {
        context.startActivity(detail)
      } catch (_: Exception) {
        try {
          context.startActivity(list)
        } catch (_: Exception) {}
      }
    }
  }
}
