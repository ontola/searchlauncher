package com.searchlauncher.app.data

/**
 * Central registry of the launcher's `SharedPreferences` files and their keys.
 *
 * Async, user-facing settings live in DataStore (see [com.searchlauncher.app.ui.PreferencesKeys]);
 * this object covers the remaining `SharedPreferences`-backed state — per-store, so it's clear
 * which file owns which value.
 *
 * IMPORTANT: every string here names data persisted on users' devices. Changing a value orphans
 * existing data, so treat these constants as immutable; add new ones rather than renaming.
 */
object Prefs {

  /** Privacy/consent flags, written before any DataStore access. */
  object Privacy {
    const val FILE = "privacy_prefs"
    const val CONSENT_GRANTED = "consent_granted"
    const val ASKED_DEFAULT_LAUNCHER = "asked_default_launcher"
  }

  /** The in-flight query, persisted so it can be restored across short app exits. */
  object ActiveSearch {
    const val FILE = "active_search"
    const val QUERY = "active_query"
    const val QUERY_TIME = "active_query_time"
  }

  /**
   * Miscellaneous launcher state.
   *
   * Note: [MIN_ICON_SIZE] and [LOCK_PORTRAIT] mirror DataStore settings of the same name; they are
   * kept here only as synchronous boot caches so the first frame can size icons and lock
   * orientation without waiting on DataStore.
   */
  object Launcher {
    const val FILE = "search_launcher_prefs"
    const val MIN_ICON_SIZE = "min_icon_size"
    /**
     * Mirrors the DataStore [com.searchlauncher.app.ui.PreferencesKeys.LOCK_PORTRAIT] setting so
     * [com.searchlauncher.app.ui.MainActivity] can lock orientation on the first frame of a cold
     * start, before the async DataStore read completes.
     */
    const val LOCK_PORTRAIT = "lock_portrait"
    const val OBSERVED_HISTORY_LIMIT = "observed_history_limit"
    const val LAST_REINDEX_TIMESTAMP = "last_reindex_timestamp"
    const val APPS_FINGERPRINT = "apps_fingerprint"
    const val CONTACTS_FINGERPRINT = "contacts_fingerprint"
    const val CALENDAR_FINGERPRINT = "calendar_fingerprint"
    const val DOWNLOADS_FINGERPRINT = "downloads_fingerprint"
    /** Persisted SAF grant for the Downloads folder; see [DownloadIndexer]. */
    const val DOWNLOADS_TREE_URI = "downloads_tree_uri"
  }

  /** Measured soft-keyboard height, cached to avoid layout jump on the next launch. */
  object Window {
    const val FILE = "window_prefs"
    const val KEYBOARD_HEIGHT = "keyboard_height"
  }

  /** Pinned favorites (ordered list plus a legacy unordered set). */
  /** Names the user gave apps, keyed by app id ([ProfileItemIds.packageKey]). */
  object CustomAppNames {
    const val FILE = "custom_app_names"
  }

  object Favorites {
    const val FILE = "favorites"
    const val IDS_ORDERED = "favorite_ids_ordered"
    const val IDS = "favorite_ids"
    /** Ordered search-option ids shown in the query-time favorites bar. */
    const val SEARCH_OPTION_IDS = "search_option_ids_ordered"
  }

  /** User-defined search shortcuts, stored as a JSON array. */
  object SearchShortcuts {
    const val FILE = "search_shortcuts"
    const val SHORTCUTS = "shortcuts"
    /** True once the user has dragged the list. Until then the list is sorted by usage. */
    const val MANUAL_ORDER = "manual_order"
    /** Ids of shipped shortcuts the user removed, so they are not merged back in. */
    const val DISMISSED = "dismissed"
  }

  /** Quick-copy text snippets, stored as a JSON array. */
  object Snippets {
    const val FILE = "quick_copy"
    const val ITEMS = "items"
  }

  /** Recently used result ids, stored as a JSON array. */
  /**
   * Searches sent into other apps through search shortcuts; see [ShortcutSearchHistoryRepository].
   */
  object ShortcutSearchHistory {
    const val FILE = "shortcut_search_history"
    const val ENTRIES = "entries"
    const val ENABLED = "enabled"
  }

  object History {
    const val FILE = "history"
    const val IDS = "history_ids"
    /** Last-used millis keyed by the same ids as [IDS], so recents can mix with open tabs. */
    const val TIMES = "history_times"
    /** Ids put in recents by [RecentsSeeder] rather than by a launch, as a JSON array. */
    const val SEEDED_IDS = "seeded_ids"
    /**
     * Where the seeded ids came from: `defaults`, `usage`, or `none` for an install that had
     * history.
     */
    const val SEED_SOURCE = "seed_source"
    /** The user closed the "most used apps" pill above the recents row. */
    const val SEED_PILL_DISMISSED = "seed_pill_dismissed"
  }

  /** Last-used chat app per contact (keys are contact ids, so no fixed key names). */
  object ContactActions {
    const val FILE = "contact_chat_actions"
  }
}
