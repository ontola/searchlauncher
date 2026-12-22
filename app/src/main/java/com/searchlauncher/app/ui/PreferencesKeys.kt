package com.searchlauncher.app.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val android.content.Context.dataStore: DataStore<Preferences> by
  preferencesDataStore(name = "settings")

object PreferencesKeys {
  val THEME_COLOR = intPreferencesKey("theme_color")
  val THEME_SATURATION = floatPreferencesKey("theme_saturation")
  val DARK_MODE = intPreferencesKey("dark_mode")
  val OLED_MODE = booleanPreferencesKey("oled_mode")

  /**
   * Opacity of the search bar's background on the home screen, from 0 (only the text and icons
   * float over the wallpaper) to 1 (solid, the default). Text and icons always stay fully opaque.
   * The bar stays solid as a browser overlay, where a page behind it would make it unreadable.
   */
  val SEARCH_BAR_OPACITY = floatPreferencesKey("search_bar_opacity")

  /**
   * Frosted glass: a chosen wallpaper photo fills the whole screen, also behind the built-in
   * keyboard, and shows blurred behind the search bar and the keyboard. [SEARCH_BAR_OPACITY] then
   * sets how much of it shows through both. Off by default: the photo covers only the area above
   * the keyboard.
   */
  val FROSTED_GLASS = booleanPreferencesKey("frosted_glass")
  val BACKGROUND_LAST_IMAGE_URI = stringPreferencesKey("background_last_image_uri")
  val SHOW_WIDGETS = booleanPreferencesKey("show_widgets")

  /**
   * When true, long-pressing a home-screen widget does not open resize, move, or delete. Off by
   * default so a new install can still arrange widgets; turn it on once the layout is settled.
   */
  val LOCK_WIDGETS = booleanPreferencesKey("lock_widgets")
  val IS_FIRST_RUN = booleanPreferencesKey("is_first_run")
  val STORE_WEB_HISTORY = booleanPreferencesKey("store_web_history")
  /**
   * When true (the default), a pinned bookmark is a site app: one icon, and tapping it resumes a
   * tab already open on that host instead of opening the start URL again.
   */
  val TREAT_FAVORITED_SITES_AS_APPS = booleanPreferencesKey("treat_favorited_sites_as_apps")
  /**
   * When true (the default), web pages open in the launcher's own browser. When false they open in
   * the user's browser app, and tabs, swipe-to-tab and open-tab search go away with it.
   */
  val BUILT_IN_BROWSER = booleanPreferencesKey("built_in_browser")
  val BROWSER_SHOW_FAVORITES = booleanPreferencesKey("browser_show_favorites")
  /**
   * Whether new browser tabs request the desktop version of sites. Off by default. See
   * [com.searchlauncher.app.ui.browser.DesktopSites].
   */
  val BROWSER_DESKTOP_SITES = booleanPreferencesKey("browser_desktop_sites")
  val HISTORY_LIMIT = intPreferencesKey("history_limit")
  val MIN_ICON_SIZE = intPreferencesKey("min_icon_size")
  /**
   * How many rows the favorites bar may wrap onto. `-1` is Auto (grow as needed, up to four);
   * `1`–`4` cap growth at that many rows. See
   * [com.searchlauncher.app.ui.components.FAVORITES_MAX_ROWS_AUTO].
   */
  val FAVORITES_MAX_ROWS = intPreferencesKey("favorites_max_rows")
  val AUTO_THEME_FROM_WALLPAPER = booleanPreferencesKey("auto_theme_from_wallpaper")
  val THEMED_ICONS = booleanPreferencesKey("themed_icons")

  /**
   * Package name of the third-party icon pack used for app icons, or absent for none. When set it
   * wins over [THEMED_ICONS]. See [com.searchlauncher.app.ui.IconPacks].
   */
  val ICON_PACK = stringPreferencesKey("icon_pack")

  /**
   * With an icon pack on: give apps the pack has no icon for the pack's backdrop, mask and scale,
   * when the pack provides them. On by default.
   */
  val ICON_PACK_FIT_OTHERS = booleanPreferencesKey("icon_pack_fit_others")
  val SEARCH_SHORTCUTS_ENABLED = booleanPreferencesKey("search_shortcuts_enabled")

  /** Built-in home search keyboard; other editors continue using the system keyboard. */
  val KEYBOARD_GESTURES = booleanPreferencesKey("keyboard_gestures")
  val BUILT_IN_KEYBOARD = booleanPreferencesKey("built_in_keyboard")

  /**
   * True (default): the built-in keyboard is always up on home. False: home rests with the search
   * bar at the bottom and the keys rise when the bar is tapped.
   */
  val KEYBOARD_ALWAYS_SHOWN = booleanPreferencesKey("keyboard_always_shown")

  /** Adds a row of digits above the built-in keyboard's letters. Off by default. */
  val KEYBOARD_NUMBER_ROW = booleanPreferencesKey("keyboard_number_row")

  /**
   * When true, the home screen stays in portrait even if the device has auto-rotate on. Off by
   * default so the launcher follows the system orientation like any other activity.
   */
  val LOCK_PORTRAIT = booleanPreferencesKey("lock_portrait")

  /**
   * Whether the keyboard may autocorrect what is typed into the search bar. Off by default: a query
   * is usually a name, a command or a URL fragment, and having it silently rewritten into a
   * dictionary word is worse than a typo the user can see.
   */
  val SEARCH_AUTOCORRECT = booleanPreferencesKey("search_autocorrect")

  /** Id of the [com.searchlauncher.app.data.SearchShortcut] used by the global search button. */
  val DEFAULT_SEARCH_ENGINE = stringPreferencesKey("default_search_engine")

  val AD_BLOCK_ENABLED = booleanPreferencesKey("ad_block_enabled")

  /**
   * Set once the opening offer of the optional permissions has been made, whatever the answer was.
   * Declining is an answer, so the offer is not repeated on every launch that finds them missing.
   */
  val ONBOARDING_PERMISSIONS_ASKED = booleanPreferencesKey("onboarding_permissions_asked")

  /**
   * When true, swipe-down on the right of the home screen or keyboard opens Quick Settings, and
   * swipe-down on the left opens notifications. When false, both sides open notifications. Unset
   * follows the manufacturer: Pixel-style skins default to two trays, Samsung to one.
   */
  val SEPARATE_QUICK_SETTINGS = booleanPreferencesKey("separate_quick_settings")

  fun getDefaultIconSize(context: android.content.Context): Int {
    val config = context.resources.configuration
    return if (config.smallestScreenWidthDp >= 600) 48 else 44
  }
}
