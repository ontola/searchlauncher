package com.searchlauncher.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which indexed items belong to a paused profile. A work profile that is turned off ("Pause work
 * apps", quiet mode) keeps its apps installed, so they stay in the index and come back as soon as
 * the profile is turned on again; they are only left out of what we show.
 */
object PausedProfiles {
  /** Namespaces whose ids carry a profile serial (see [ProfileItemIds]). */
  private val PROFILE_NAMESPACES = setOf("apps", "shortcuts")

  fun isHidden(namespace: String, id: String, pausedSerials: Set<Long>): Boolean {
    if (pausedSerials.isEmpty() || namespace !in PROFILE_NAMESPACES) return false
    val serial = ProfileItemIds.serial(id) ?: return false
    return serial in pausedSerials
  }

  fun <T : SearchResult> filterVisible(results: List<T>, pausedSerials: Set<Long>): List<T> {
    if (pausedSerials.isEmpty()) return results
    return results.filterNot { isHidden(it.namespace, it.id, pausedSerials) }
  }
}

/**
 * Tracks the serials of profiles in quiet mode. Private Space is left to [PrivateSpaceManager]: its
 * apps are never indexed.
 */
class PausedProfilesTracker(private val context: Context) {
  private val _pausedSerials = MutableStateFlow<Set<Long>>(emptySet())
  val pausedSerials: StateFlow<Set<Long>> = _pausedSerials.asStateFlow()

  @Volatile private var started = false

  private val receiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        refresh()
      }
    }

  fun start() {
    if (started) return
    started = true
    val filter =
      IntentFilter().apply {
        addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
        addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          addAction(Intent.ACTION_PROFILE_AVAILABLE)
          addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
        }
      }
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
      } else {
        @Suppress("UnspecifiedRegisterReceiverFlag") context.registerReceiver(receiver, filter)
      }
    } catch (e: Exception) {
      Log.w(TAG, "Failed to listen for profile changes", e)
    }
    refresh()
  }

  fun refresh() {
    try {
      val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
      val userManager = context.getSystemService(UserManager::class.java) ?: return
      val me = Process.myUserHandle()
      val paused = mutableSetOf<Long>()
      for (profile in launcherApps.profiles) {
        if (profile == me) continue
        if (PrivateSpaceProfiles.isPrivate(launcherApps, profile)) continue
        if (userManager.isQuietModeEnabled(profile)) {
          val serial = userManager.getSerialNumberForUser(profile)
          if (serial >= 0) paused.add(serial)
        }
      }
      _pausedSerials.value = paused
    } catch (e: Exception) {
      Log.w(TAG, "Failed to read paused profiles", e)
    }
  }

  companion object {
    private const val TAG = "PausedProfiles"
  }
}
