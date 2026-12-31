package com.searchlauncher.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.datastore.preferences.core.edit
import com.searchlauncher.app.data.Prefs
import com.searchlauncher.app.data.SearchIconGenerator
import com.searchlauncher.app.data.SearchOptions
import com.searchlauncher.app.data.SearchRepository
import com.searchlauncher.app.data.SearchResult
import com.searchlauncher.app.data.SearchShortcut
import com.searchlauncher.app.data.ShortcutLaunch
import com.searchlauncher.app.data.ShortcutSearchHistory
import com.searchlauncher.app.data.TREAT_FAVORITED_SITES_AS_APPS_DEFAULT
import com.searchlauncher.app.data.applyHistoryLimit
import com.searchlauncher.app.data.applySiteAppHistoryFilter
import com.searchlauncher.app.data.applySiteAppTabFilter
import com.searchlauncher.app.data.canPinToFavorites
import com.searchlauncher.app.data.collapsePinnedSites
import com.searchlauncher.app.data.favoriteKey
import com.searchlauncher.app.data.forApp
import com.searchlauncher.app.data.isDisplayedAsFavorite
import com.searchlauncher.app.data.keysAfterCollapsingSites
import com.searchlauncher.app.data.mergeRecentsByTime
import com.searchlauncher.app.ui.browser.BrowserActivity
import com.searchlauncher.app.ui.browser.BrowserTab
import com.searchlauncher.app.ui.browser.BrowserTabStore
import com.searchlauncher.app.ui.browser.BrowserTabSwipePreview
import com.searchlauncher.app.ui.browser.BrowserTabTasks
import com.searchlauncher.app.ui.browser.BrowserTabs
import com.searchlauncher.app.ui.browser.BrowserTabsButton
import com.searchlauncher.app.ui.browser.BrowserTabsOverviewLayer
import com.searchlauncher.app.ui.browser.BuiltInBrowser
import com.searchlauncher.app.ui.browser.TAB_CARD_WIDTH_FRACTION
import com.searchlauncher.app.ui.browser.TAB_STRIP_LABEL_HEIGHT
import com.searchlauncher.app.ui.browser.browserDestination
import com.searchlauncher.app.ui.browser.browserTabSwipe
import com.searchlauncher.app.ui.browser.indexOfTabShowing
import com.searchlauncher.app.ui.browser.openTabsAsRecents
import com.searchlauncher.app.ui.browser.rememberBrowserTabSwipeState
import com.searchlauncher.app.ui.components.BookmarkDialog
import com.searchlauncher.app.ui.components.ConsentDialog
import com.searchlauncher.app.ui.components.FAVORITES_MAX_ROWS_AUTO
import com.searchlauncher.app.ui.components.FavoritesRow
import com.searchlauncher.app.ui.components.FrostedRegion
import com.searchlauncher.app.ui.components.MostUsedAppsPill
import com.searchlauncher.app.ui.components.PrivacyPolicyDialog
import com.searchlauncher.app.ui.components.ResultMenuActions
import com.searchlauncher.app.ui.components.SearchChromeBar
import com.searchlauncher.app.ui.components.SearchResultItem
import com.searchlauncher.app.ui.components.SearchShortcutStrip
import com.searchlauncher.app.ui.components.ShortcutDialog
import com.searchlauncher.app.ui.components.ShortcutKey
import com.searchlauncher.app.ui.components.SnippetDialog
import com.searchlauncher.app.ui.components.WallpaperBackground
import com.searchlauncher.app.ui.components.builtInHomeKeyboardVisible
import com.searchlauncher.app.ui.components.favoritesMaxRowsForBar
import com.searchlauncher.app.ui.components.homeWidgetsEnabled
import com.searchlauncher.app.ui.components.loadPrivacyPolicyText
import com.searchlauncher.app.ui.components.openUsageAccessSettings
import com.searchlauncher.app.ui.components.revealResult
import com.searchlauncher.app.ui.onboarding.OnboardingManager
import com.searchlauncher.app.ui.onboarding.OnboardingStep
import com.searchlauncher.app.ui.onboarding.TutorialOverlay
import com.searchlauncher.app.ui.onboarding.nextOnboardingStep
import com.searchlauncher.app.ui.onboarding.resolveSeparateShade
import com.searchlauncher.app.ui.theme.SearchLauncherTheme
import com.searchlauncher.app.util.MathEvaluator
import com.searchlauncher.app.util.ScreenLockService
import com.searchlauncher.app.util.SystemUtils
import com.searchlauncher.app.util.traceAsyncSection
import com.searchlauncher.app.util.traceSection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(
  ExperimentalComposeUiApi::class,
  ExperimentalFoundationApi::class,
  androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)
@Composable
fun SearchScreen(
  query: String,
  onQueryChange: (String) -> Unit,
  onDismiss: () -> Unit,
  onOpenSettings: () -> Unit,
  /** Opens settings with the custom search shortcuts card expanded. */
  onOpenShortcutSettings: () -> Unit = onOpenSettings,
  onOpenAppDrawer: () -> Unit,
  searchRepository: SearchRepository,
  focusTrigger: Long = 0L,
  showBackgroundImage: Boolean = false,
  folderImages: List<Uri> = emptyList(),
  lastImageUriString: String? = null,
  savedUriResolved: Boolean = true,
  onAddWidget: () -> Unit = {},
  isActive: Boolean = true,
  privateWebResults: Boolean = false,
  startVoiceSearchOnOpen: Boolean = false,
  fixedHint: String? = null,
  onOpenBrowserContext: (() -> Unit)? = null,
  /** Set when this screen is the search overlay of a browser tab's window; that tab's id. */
  browserTabId: Long? = null,
  chromeBarColor: Color? = null,
  /** Home screen only: drag the chrome bar sideways to pull the newest browser tab back in. */
  browserTabSwipeEnabled: Boolean = false,
  /** Moves only on a real home intent; [focusTrigger] also moves on any return of focus. */
  homeTrigger: Long = 0L,
  /**
   * Overlay-only inset tweak: the bar tracks the IME and sits a little over the nav bar. Home parks
   * at the reserved keyboard height instead, so favorites stay tappable while the OS keyboard
   * appears.
   */
  riseWithKeyboard: Boolean = false,
) {
  // Keep input delivery independent of the composition/layout triggered by the same key.
  val searchRequests = remember { MutableStateFlow(query) }
  SideEffect { searchRequests.value = query } // External edits, shortcut activation and clear.
  var fetchedSearchResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
  var keyboardSelectedIndex by remember { mutableIntStateOf(0) }
  var isLoading by remember { mutableStateOf(false) }
  var isFallbackMode by remember { mutableStateOf(false) }
  val context = LocalContext.current
  val inPip = (context as? PipCapable)?.inPictureInPicture == true
  val app = context.applicationContext as com.searchlauncher.app.SearchLauncherApp
  val scope = rememberCoroutineScope()
  val focusRequester = remember { FocusRequester() }
  val favoriteIds by app.favoritesRepository.favoriteIds.collectAsState()
  val searchOptionIds by app.favoritesRepository.searchOptionIds.collectAsState()
  val isIndexing by searchRepository.isIndexing.collectAsState(initial = false)
  val privateSpaceSnapshot by searchRepository.privateSpace.snapshot.collectAsState()

  val favorites by searchRepository.favorites.collectAsState()
  var showSnippetDialog by remember { mutableStateOf(false) }
  var snippetEditMode by remember { mutableStateOf(false) }
  var snippetItemToEdit by remember { mutableStateOf<SearchResult.Snippet?>(null) }
  var snippetInitialContent by remember { mutableStateOf("") }
  var showResetConfirmation by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
  var showConsentDialog by remember { mutableStateOf(!app.hasAskedForConsent()) }
  var showDefaultLauncherDialog by remember { mutableStateOf(false) }
  var showDefaultBrowserDialog by remember {
    val roles = context.getSystemService(android.app.role.RoleManager::class.java)
    mutableStateOf(
      !app.hasAskedForConsent() &&
        !app.hasAskedDefaultBrowser() &&
        roles?.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) == true &&
        !roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)
    )
  }
  var showPrivacyPolicy by remember { mutableStateOf(false) }
  // Offered, not merely defined: a shortcut whose app is gone is not a search option.
  val searchShortcuts by app.searchShortcutRepository.launchable.collectAsState()
  val iconGenerator = remember { SearchIconGenerator(context) }
  val configuredShortcuts by app.searchShortcutRepository.items.collectAsState()
  val activeShortcut =
    remember(query, configuredShortcuts) {
      var shortcut =
        configuredShortcuts.find { query.startsWith("${it.alias} ", ignoreCase = true) }
      if (shortcut == null) {
        shortcut =
          com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts.find {
            query.startsWith("${it.alias} ", ignoreCase = true) &&
              !app.searchShortcutRepository.isDismissed(it.id)
          }
      }
      shortcut
    }

  val emptyShortcutResult =
    remember(query, activeShortcut) {
      activeShortcut
        ?.takeIf {
          query.substringAfter(" ").isBlank() &&
            (it.urlTemplate.startsWith("https://") || it.urlTemplate.startsWith("http://"))
        }
        ?.let { shortcut ->
          SearchResult.Content(
            id = "shortcut_${shortcut.alias}",
            namespace = "search_shortcuts",
            title = "Search in ${shortcut.shortLabel ?: shortcut.description}",
            subtitle = "Type your query...",
            icon = iconGenerator.getShortcutIcon(shortcut),
            packageName = shortcut.packageName ?: "android",
            deepLink = shortcut.urlForQuery(""),
            rankingScore =
              com.searchlauncher.app.data.RankingScores.CUSTOM_SHORTCUT_WITH_SEARCH_TERM,
          )
        }
    }
  val searchResults =
    remember(fetchedSearchResults, emptyShortcutResult) {
      prioritizeActiveShortcut(fetchedSearchResults, emptyShortcutResult)
    }
  // Re-read after every launch so the bar reflects the count that tap just bumped.
  val usageRevision by searchRepository.usageRevision.collectAsState()
  val shortcutOrderManual by app.searchShortcutRepository.manualOrder.collectAsState()
  val searchOptionBar =
    remember(searchShortcuts, shortcutOrderManual, usageRevision) {
      SearchOptions.queryBar(searchShortcuts, shortcutOrderManual) {
        searchRepository.globalUsage(SearchOptions.NAMESPACE, it.id)
      }
    }
  // Each icon is a PackageManager call that loads the searched app's resources, which on a slow
  // phone is hundreds of milliseconds apiece. Done here in composition, for every shortcut, again
  // after every launch (usageRevision reorders the bar), it froze the launcher for long enough to
  // be killed (SEARCHLAUNCHER-M, -D). So the icons load once per shortcut list, off the main
  // thread, and the bar shows the letter tiles until they arrive.
  val searchOptionIcons by
    produceState<Map<String, Drawable?>>(emptyMap(), searchShortcuts, iconGenerator) {
      value =
        withContext(Dispatchers.IO) {
          searchShortcuts.associate { it.id to iconGenerator.getShortcutIcon(it, badged = true) }
        }
    }
  val searchOptionResults =
    remember(searchOptionBar, searchOptionIcons) {
      searchOptionBar
        .mapNotNull { entry -> (entry as? SearchOptions.QueryBarEntry.Option)?.shortcut }
        .associate { shortcut ->
          shortcut.id to
            shortcut.toSearchIntent(
              if (shortcut.id in searchOptionIcons) searchOptionIcons[shortcut.id]
              else iconGenerator.getLetterTile(shortcut)
            )
        }
    }
  val searchOptionFavoriteIds =
    remember(searchOptionIds) { searchOptionIds.map(SearchOptions::normalizeId).toSet() }
  var showShortcutDialog by remember { mutableStateOf(false) }
  var bookmarkDialogTarget by remember { mutableStateOf<BookmarkDialogTarget?>(null) }
  // Bumped whenever something a result was built from changes — a bookmark's title, a tab being
  // closed — so the visible list catches up without the user having to clear their query.
  var resultsRefreshTick by remember { mutableIntStateOf(0) }
  // A contact added in another app lands in the index after the user may already have typed its
  // name; re-run the query so it shows up without retyping.
  LaunchedEffect(searchRepository) {
    searchRepository.searchableContentChanged.collect { resultsRefreshTick++ }
  }
  var editingShortcut by remember {
    mutableStateOf<com.searchlauncher.app.data.SearchShortcut?>(null)
  }
  val listState = androidx.compose.foundation.lazy.rememberLazyListState()
  val resultFlingBehavior = ScrollableDefaults.flingBehavior()
  var resultViewportHeightPx by remember { mutableIntStateOf(0) }
  var resultLastRowHeightPx by remember(query) { mutableIntStateOf(0) }
  var resultTouchSequence by remember { mutableIntStateOf(0) }
  LaunchedEffect(listState, query) {
    snapshotFlow {
        Triple(
          listState.firstVisibleItemIndex,
          listState.firstVisibleItemScrollOffset,
          listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == listState.layoutInfo.totalItemsCount - 1 }
            ?.size,
        )
      }
      .collect { (_, _, lastHeight) ->
        if (lastHeight != null) resultLastRowHeightPx = lastHeight
        val nearest =
          listState.layoutInfo.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset) }
        if (nearest != null) keyboardSelectedIndex = nearest.index
      }
  }
  val rawHistoryItems by searchRepository.recentItems.collectAsState()
  val historyLimit by
    remember { context.dataStore.data.map { it[PreferencesKeys.HISTORY_LIMIT] ?: -1 } }
      .collectAsState(initial = -1)
  val treatFavoritedSitesAsApps by
    remember {
        context.dataStore.data.map {
          it[PreferencesKeys.TREAT_FAVORITED_SITES_AS_APPS] ?: TREAT_FAVORITED_SITES_AS_APPS_DEFAULT
        }
      }
      .collectAsState(initial = TREAT_FAVORITED_SITES_AS_APPS_DEFAULT)
  val builtInBrowser by
    remember { BuiltInBrowser.flow(context) }.collectAsState(initial = BuiltInBrowser.enabled)
  // Swiping to tabs and the tabs button need the built-in browser; with it off there are no tabs.
  val tabSwipeEnabled = browserTabSwipeEnabled && builtInBrowser
  // "Autocomplete suggestions" setting. Gates the network fetch of query suggestions while typing
  // a shortcut search (e.g. "g cats"). Stored under SEARCH_SHORTCUTS_ENABLED for historical
  // reasons.
  val suggestionsEnabled by
    remember {
        context.dataStore.data.map { it[PreferencesKeys.SEARCH_SHORTCUTS_ENABLED] ?: false }
      }
      .collectAsState(initial = false)
  val minIconSizeSetting by
    remember { MinIconSize.flow(context) }.collectAsState(initial = MinIconSize.cached(context))
  val favoritesMaxRows by
    remember {
        context.dataStore.data.map {
          it[PreferencesKeys.FAVORITES_MAX_ROWS] ?: FAVORITES_MAX_ROWS_AUTO
        }
      }
      .collectAsState(initial = FAVORITES_MAX_ROWS_AUTO)
  val autocorrectEnabled by
    remember { context.dataStore.data.map { it[PreferencesKeys.SEARCH_AUTOCORRECT] ?: false } }
      .collectAsState(initial = false)
  val builtInKeyboardEnabled by
    remember { HomeKeyboardPreference.flow(context) }
      .collectAsState(initial = HomeKeyboardPreference.cached(context))
  val keyboardGesturesEnabled by
    remember { context.dataStore.data.map { it[PreferencesKeys.KEYBOARD_GESTURES] ?: true } }
      .collectAsState(initial = true)
  val keyboardNumberRow by
    remember { KeyboardNumberRowPreference.flow(context) }
      .collectAsState(initial = KeyboardNumberRowPreference.cached(context))
  val keyboardAlwaysShown by
    remember { KeyboardAlwaysShownPreference.flow(context) }
      .collectAsState(initial = KeyboardAlwaysShownPreference.cached(context))
  val separateQuickSettingsPref by
    remember { context.dataStore.data.map { it[PreferencesKeys.SEPARATE_QUICK_SETTINGS] } }
      .collectAsState(initial = null)
  val phoneHasSeparateShade =
    resolveSeparateShade(separateQuickSettingsPref, Build.MANUFACTURER, Build.BRAND)
  val gestureBindings by
    remember(phoneHasSeparateShade) {
        context.dataStore.data.map { resolveGestureBindings(it, phoneHasSeparateShade) }
      }
      .collectAsState(
        initial =
          HomeGesture.entries.associateWith {
            GestureBinding(defaultGestureAction(it, phoneHasSeparateShade))
          }
      )
  // Onboarding teaches a swipe only while it still does what the hint says.
  val separateShade =
    gestureBindings[HomeGesture.SwipeDownRight]?.action == GestureAction.QuickSettings
  val teachNotificationsSwipe =
    gestureBindings[HomeGesture.SwipeDownLeft]?.action == GestureAction.Notifications ||
      gestureBindings[HomeGesture.SwipeDownRight]?.action == GestureAction.Notifications
  val teachAppDrawerSwipe = gestureBindings[HomeGesture.SwipeUp]?.action == GestureAction.AppDrawer
  val teachBackgroundSwipe = sidewaysSwipesPageWallpapers(gestureBindings)
  val useBuiltInKeyboard =
    builtInKeyboardEnabled && (!riseWithKeyboard || onOpenBrowserContext != null)
  // Home only: the browser's search overlay opens to type, so its keys always come up.
  val keyboardShowsOnTap = useBuiltInKeyboard && !keyboardAlwaysShown && !riseWithKeyboard
  // Set by a tap on the search bar; cleared by Back, the home button and coming back to home.
  var keyboardTapped by remember { mutableStateOf(false) }

  val defaultSearchEngineId by
    remember {
        context.dataStore.data.map { it[PreferencesKeys.DEFAULT_SEARCH_ENGINE] ?: "google" }
      }
      .collectAsState(initial = "google")

  // The web engines the search bar can hand a query to, resolved once and shared by the badge, its
  // menu and the Tab cycle below, so what the badge shows and what Enter does cannot drift apart.
  val searchEngines =
    remember(searchShortcuts) {
      (com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts + searchShortcuts)
        .filter { it.urlTemplate.startsWith("http") }
        .distinctBy { it.id }
    }
  /**
   * The engine Tab has walked to, if the user has walked to one. Null means the badge is simply
   * showing the default, and Enter belongs to the result list rather than to the badge.
   *
   * Saved, not merely remembered: resizing this window on a tablet recreates the activity, and a
   * query that has been aimed at an engine should still be aimed at it on the other side.
   */
  var selectedEngineId by rememberSaveable { mutableStateOf<String?>(null) }
  val searchEngine =
    remember(searchEngines, defaultSearchEngineId, selectedEngineId) {
      val wanted = selectedEngineId ?: defaultSearchEngineId
      searchEngines.firstOrNull { it.id == wanted }
        ?: searchEngines.firstOrNull { it.id == "google" }
        ?: searchEngines.first()
    }
  // A cleared query takes the badge's selection with it: the next query starts on the default.
  LaunchedEffect(query.isEmpty()) { if (query.isEmpty()) selectedEngineId = null }
  val searchFieldInteractionSource = remember { MutableInteractionSource() }
  /** Enter only belongs to the search field while the field has it; dialogs keep their own. */
  val searchFieldFocused by searchFieldInteractionSource.collectIsFocusedAsState()

  // Sync back to the boot cache so the next cold start renders at this size immediately.
  LaunchedEffect(minIconSizeSetting) { MinIconSize.updateCache(context, minIconSizeSetting) }

  val openTabRecents = openTabsAsRecents(context)
  val historyEntries by app.historyRepository.historyEntries.collectAsState()
  val showUsagePill by app.recentsSeeder.showUsagePill.collectAsState()
  val displayedFavorites =
    remember(favorites, treatFavoritedSitesAsApps) {
      collapsePinnedSites(favorites, treatFavoritedSitesAsApps)
    }
  LaunchedEffect(favoriteIds, favorites, treatFavoritedSitesAsApps) {
    if (!treatFavoritedSitesAsApps) return@LaunchedEffect
    val collapsed = keysAfterCollapsingSites(favoriteIds, favorites)
    if (collapsed != favoriteIds) app.favoritesRepository.updateOrder(collapsed)
  }
  val historyItems =
    remember(
      rawHistoryItems,
      favoriteIds,
      favorites,
      historyLimit,
      openTabRecents,
      historyEntries,
      treatFavoritedSitesAsApps,
    ) {
      if (historyLimit == 0) emptyList()
      else {
        val favoriteKeys = favoriteIds.toSet()
        val filteredApps =
          applySiteAppHistoryFilter(
            rawHistoryItems.filter { it.favoriteKey !in favoriteKeys },
            favorites,
            treatFavoritedSitesAsApps,
          )
        val merged =
          mergeRecentsByTime(
            filteredApps,
            historyEntries.associate { it.id to it.lastUsedMs },
            applySiteAppTabFilter(openTabRecents, favorites, treatFavoritedSitesAsApps),
          )
        applyHistoryLimit(merged.map { it.result }, historyLimit)
      }
    }

  val appearance = com.searchlauncher.app.ui.theme.rememberThemePreferences() ?: return
  val themeColor = appearance.color
  val themeSaturation = appearance.saturation
  val darkMode = appearance.darkMode
  val isOled = appearance.oled
  val searchBarOpacity by
    remember {
        context.dataStore.data.map {
          (it[PreferencesKeys.SEARCH_BAR_OPACITY] ?: PreferencesKeys.DEFAULT_SEARCH_BAR_OPACITY)
            .coerceIn(0f, 1f)
        }
      }
      .collectAsState(initial = PreferencesKeys.DEFAULT_SEARCH_BAR_OPACITY)
  // One slider for everything: below 100% the search bar, the results and the keys (with the
  // navigation bar under them) all let the wallpaper through on the home screen.
  val seeThroughKeys = searchBarOpacity < 1f && showBackgroundImage
  // Only a photo the launcher draws itself can be blurred or stretched; the system wallpaper sits
  // behind the window, out of reach.
  val frostedGlass = seeThroughKeys && folderImages.isNotEmpty()
  // Where the search bar and the built-in keys sit, so the wallpaper can frost exactly that much.
  // Kept in root coordinates next to the home screen's own origin: the tab swipe moves all three
  // together, so the difference stays put. Only read while drawing.
  var homeOriginInRoot by remember { mutableStateOf(Offset.Zero) }
  var homeSizePx by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
  var chromeBarBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
  var keyboardBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
  var resultsBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
  val showWidgetsSetting by
    remember { context.dataStore.data.map { it[PreferencesKeys.SHOW_WIDGETS] ?: true } }
      .collectAsState(initial = true)
  val widgetsLocked by
    remember { context.dataStore.data.map { it[PreferencesKeys.LOCK_WIDGETS] ?: false } }
      .collectAsState(initial = false)

  // Check if this app is the default launcher (needed by onboarding logic below)
  val isDefaultLauncher = remember {
    val intent = Intent(Intent.ACTION_MAIN)
    intent.addCategory(Intent.CATEGORY_HOME)
    val resolveInfo = context.packageManager.resolveActivity(intent, 0)
    resolveInfo?.activityInfo?.packageName == context.packageName
  }

  // Onboarding Logic
  val onboardingManager = remember { OnboardingManager(context) }

  val browserTabSwipe = rememberBrowserTabSwipeState()
  var keyboardWallpaperSwipe by remember { mutableIntStateOf(0) }
  var openingTab by remember { mutableStateOf(false) }
  /** The tab an overview card is growing into, opened once the growth lands. */
  var pendingOverviewTab by remember { mutableStateOf<BrowserTab?>(null) }

  val view = LocalView.current
  val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

  fun retractKeyboardForTab() {
    openingTab = true
    // Focus goes with it. Asking only the keyboard to leave was right when the browser was another
    // activity — the launcher was on its way to the background and the field's focus went with it.
    // Hosted, the launcher never leaves, and this window is set to show the IME whenever it is
    // resumed: a focused field is then all it takes for the keyboard to come straight back, which
    // is what happened when a result was picked from the in-tab search and the page opened with the
    // keyboard still up.
    focusManager.clearFocus()
    Ime.hide(view)
  }

  // Every browser tab is a window of its own, so that the system's app switcher lists tabs the way
  // it lists apps — see [BrowserTabTasks]. The launcher's part is the way in: the swipe below moves
  // the tab's preview across the screen, and its window opens onto that image with no transition of
  // its own, so the handover between the two tasks is not something the user has to see.
  //
  // The tabs were briefly hosted in this composition instead, which made the movement seamless but
  // put every page inside the launcher's own home task — the one task the app switcher never shows.
  // That is the trade this makes the other way.
  /**
   * Whether a tab's preview is on screen to any degree, part way in under a finger or fully across
   * with its window on the way. Derived so that a swipe, which moves the offset every frame, only
   * wakes anything watching this when the answer actually changes.
   */
  val browserShowing by remember { derivedStateOf { browserTabSwipe.offsetPx > 0.5f } }
  val homePreviewLayer = rememberGraphicsLayer()

  /**
   * Brings the browser across from the left, which is where the launcher keeps it and the direction
   * the swipe already pulls it in from. Driven by the swipe's own offset so that arriving by tap
   * and arriving by gesture are the same movement, and so that a tap landing mid-swipe carries on
   * from wherever the finger left it rather than restarting.
   */
  var wallpaperInMotion by remember { mutableStateOf(false) }
  var tabsOverviewOpen by remember { mutableStateOf(false) }
  var tabsOverviewRendered by remember { mutableStateOf(false) }
  val previewLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
  val previewLifecycleState by previewLifecycle.currentStateFlow.collectAsState()
  LaunchedEffect(
    isActive,
    query,
    browserShowing,
    openingTab,
    tabsOverviewOpen,
    previewLifecycleState,
    lastImageUriString,
    wallpaperInMotion,
  ) {
    if (
      tabSwipeEnabled &&
        isActive &&
        query.isEmpty() &&
        !browserShowing &&
        !openingTab &&
        !tabsOverviewOpen &&
        !wallpaperInMotion &&
        previewLifecycleState == androidx.lifecycle.Lifecycle.State.RESUMED
    ) {
      // A recorded GraphicsLayer still references its children's live layers. Copy it while
      // home is settled, before those children translate or a browser preview is inserted.
      // Capturing when the drag starts both stalls that frame and can bake the incoming tab
      // into the image that is later supposed to show only home.
      kotlinx.coroutines.delay(120)
      val image = homePreviewLayer.toImageBitmapOrNull()
      if (image != null) {
        currentCoroutineContext().ensureActive()
        com.searchlauncher.app.ui.browser.HomeSwipePreview.image = image
      }
    }
  }

  /**
   * Brings [tab] in from the left — the side the launcher keeps its tabs on, and the side the swipe
   * already pulls them in from — and opens its window onto the image at the end of the movement.
   *
   * The preview and the real page are the same picture in the same place, and the window opens
   * without a transition of its own, so the tab arrives by one continuous movement rather than by
   * the system's own animation for a new app coming in from the right.
   */
  fun slideBrowserIn(tab: BrowserTab?) {
    if (tab == null) return
    // The keyboard goes as the tab arrives, not once it has: this also sets openingTab, which is
    // what stops the request loop below from asking for it back mid-slide.
    retractKeyboardForTab()
    browserTabSwipe.tab = tab
    scope.launch {
      animate(
        initialValue = browserTabSwipe.offsetPx,
        targetValue = browserTabSwipe.viewportWidthPx.toFloat(),
        animationSpec =
          spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
      ) { value, _ ->
        browserTabSwipe.offsetPx = value
      }
      BrowserTabTasks.open(context, tab.id)
    }
  }

  /**
   * The overview's own card carries the movement here — it grows into the page — so the browser
   * only has to be ready underneath by the time it lands. Started when the card starts rather than
   * when it finishes, which is what left the bar arriving a beat after the screen it belongs to.
   */
  fun prepareBrowserForOverviewTab(index: Int) {
    retractKeyboardForTab()
    pendingOverviewTab = BrowserTabStore.tabs?.items?.getOrNull(index)
  }

  /** The card has landed on it; nothing left to animate. */
  fun revealBrowserFromOverview() {
    // Taken down rather than faded. Closing the strip normally animates it away, which is right
    // when it is being dismissed back to the home screen — but here the card has just become the
    // page, and animating the strip out on top of that page leaves its card labels sliding about
    // in the gap above the search bar, reading as some other window moving behind the new one.
    // The growth was the transition; there is nothing left for the strip to do but go.
    tabsOverviewRendered = false
    tabsOverviewOpen = false
    val tab = pendingOverviewTab ?: return
    pendingOverviewTab = null
    // The card has already grown into the page's place, so the preview simply stands where it
    // landed while the tab's own window opens onto it.
    browserTabSwipe.tab = tab
    browserTabSwipe.offsetPx = browserTabSwipe.viewportWidthPx.toFloat()
    BrowserTabTasks.open(context, tab.id)
  }

  /**
   * Sends the browser back where it came from: off to the left, with the home screen arriving from
   * the right. The mirror of [slideBrowserIn], and the reason both are written in terms of the same
   * offset — a gesture and a button press should leave by the same door.
   */
  fun openBrowserTab(index: Int) {
    tabsOverviewOpen = false
    slideBrowserIn(BrowserTabStore.tabs?.items?.getOrNull(index))
  }

  /** Opens [url] in the tab already showing it, or in a new tab of its own. */
  fun openInBrowser(url: String) {
    if (!builtInBrowser) {
      BuiltInBrowser.openExternally(context, url)
      onDismiss()
      return
    }
    // Only the launcher hosts a browser. Asked from the search overlay — its own translucent
    // activity, with no browser in it — this hands the page to the launcher instead, which used to
    // happen by starting the browser activity and is the last thing that would have brought the
    // task switch back.
    if (!browserTabSwipeEnabled) {
      // No chrome bar here to slide a preview across, so a window is opened outright — the one
      // belonging to the tab that asked, when there is one, so that searching from a blank new tab
      // fills in that tab instead of leaving it behind empty.
      context.startActivity(
        browserTabId?.let { BrowserActivity.createNavigateIntent(context, it, url) }
          ?: BrowserActivity.createIntent(context, url)
      )
      onDismiss()
      return
    }
    // A page already open is somewhere to go back to, not something to open a second copy of —
    // which is what tapping the same favourite twice used to do. Tabs are capped and evict the
    // oldest to make room, so the duplicates cost real tabs, and switching is what tapping an
    // open-tab result already does; a bookmark for the same page should not disagree with it.
    val openTab =
      BrowserTabStore.tabs?.items?.let { items -> indexOfTabShowing(items.map { it.url }, url) }
    if (openTab != null && openTab >= 0) {
      openBrowserTab(openTab)
      return
    }
    slideBrowserIn(
      BrowserTabStore.addBackgroundTab(browserDestination(url)) { evicted ->
        BrowserTabTasks.close(context, evicted.id)
      }
    )
  }

  // One description of what a result can do, built in a single place and handed to every list that
  // shows results. The favourites bar used to assemble its own much shorter menu, so the same app
  // offered a dozen actions in the results and two in the favourites bar; sharing this is what
  // keeps the two honest. [index] is only read for usage reporting, where -1 means "not from the
  // results list, so never the top hit".
  val menuActionsFor: (SearchResult, Int) -> ResultMenuActions = { result, index ->
    val webUrl = webUrlForResult(result, query, searchShortcuts)
    val openTab = result as? SearchResult.BrowserTab
    ResultMenuActions(
      onToggleFavorite =
        if (result.canPinToFavorites()) {
          {
            scope.launch {
              searchRepository.pinOrUnpinFavorite(result, treatFavoritedSitesAsApps)
              onQueryChange("")
              onboardingManager.markStepComplete(OnboardingStep.AddFavorite)
            }
          }
        } else null,
      onRemoveBookmark = {
        scope.launch {
          searchRepository.removeBookmark(result.id, result.namespace)
          // Refreshes the list rather than clearing the query: acting on one
          // result should not throw away what the user typed to find it.
          resultsRefreshTick++
        }
      },
      onEditBookmark =
        webUrl?.let { url ->
          { bookmarkDialogTarget = BookmarkDialogTarget(url, result.title, isEditMode = true) }
        },
      onAddBookmark =
        webUrl?.let { url ->
          {
            bookmarkDialogTarget =
              BookmarkDialogTarget(
                url = url,
                title = result.title,
                isEditMode = false,
                replacesHistoryId = result.id.takeIf { result.namespace == "web_bookmarks" },
              )
          }
        }
          ?: openTab?.let { tab ->
            {
              bookmarkDialogTarget =
                BookmarkDialogTarget(url = tab.url, title = tab.title, isEditMode = false)
            }
          },
      onCloseTab =
        openTab?.let { tab ->
          {
            BrowserTabTasks.close(context, tab.tabId)
            if (BrowserTabStore.close(tab.tabId)) closeBrowserWindow(context)
            resultsRefreshTick++
          }
        },
      onCloseAllTabs =
        openTab?.let {
          {
            BrowserTabStore.clear()
            BrowserTabTasks.closeAll(context)
            closeBrowserWindow(context)
            resultsRefreshTick++
          }
        },
      onCopyUrl = openTab?.let { tab -> { copyUrlToClipboard(context, tab.url) } },
      onClearSearchResults = { onQueryChange("") },
      onOpenTab =
        webUrl
          ?.takeIf { builtInBrowser }
          ?.let { url ->
            {
              openInBrowser(url)
              searchRepository.reportUsageAsync(result.namespace, result.id, query, index == 0)
              onDismiss()
            }
          },
      onOpenPrivate =
        webUrl
          ?.takeIf { builtInBrowser }
          ?.let { url ->
            {
              context.startActivity(BrowserActivity.createPrivateIntent(context, url))
              onDismiss()
            }
          },
      onContactChatAction = { contact, action ->
        if (searchRepository.launchContactChatAction(contact, action)) {
          searchRepository.reportUsageAsync(contact.namespace, contact.id, query, index == 0)
          onDismiss()
        } else {
          Toast.makeText(context, "Cannot open ${action.label}", Toast.LENGTH_SHORT).show()
        }
      },
      onEditSnippet =
        if (result is SearchResult.Snippet) {
          {
            snippetItemToEdit = result
            snippetEditMode = true
            showSnippetDialog = true
          }
        } else null,
      onEditShortcut =
        if (result is SearchResult.Shortcut) {
          {
            val shortcut = searchShortcuts.find { it.id == result.id }
            if (shortcut != null) {
              editingShortcut = shortcut
              showShortcutDialog = true
            }
          }
        } else if (result is SearchResult.SearchIntent) {
          {
            val shortcut = searchShortcuts.find { it.alias == result.trigger }
            if (shortcut != null) {
              editingShortcut = shortcut
              showShortcutDialog = true
            }
          }
        } else if (result is SearchResult.Content && result.namespace == "search_shortcuts") {
          ShortcutLaunch.shortcutForResultId(result.id, searchShortcuts)?.let { shortcut ->
            {
              editingShortcut = shortcut
              showShortcutDialog = true
            }
          }
        } else null,
      onDeleteShortcut =
        if (result is SearchResult.Shortcut) {
          {
            scope.launch {
              app.searchShortcutRepository.removeShortcut(result.id)
              Toast.makeText(context, "Shortcut removed", Toast.LENGTH_SHORT).show()
              resultsRefreshTick++
            }
          }
        } else if (result is SearchResult.SearchIntent) {
          {
            scope.launch {
              // Find the shortcut first to get its ID
              val shortcut = searchShortcuts.find { it.alias == result.trigger }
              if (shortcut != null) {
                app.searchShortcutRepository.removeShortcut(shortcut.id)
                Toast.makeText(context, "Shortcut removed", Toast.LENGTH_SHORT).show()
                resultsRefreshTick++
              }
            }
          }
        } else if (
          result is SearchResult.Content &&
            result.namespace == "search_shortcuts" &&
            ShortcutSearchHistory.parseResultId(result.id) == null
        ) {
          {
            scope.launch {
              val alias = result.id.removePrefix("shortcut_")
              val shortcut = searchShortcuts.find { it.alias == alias }
              if (shortcut != null) {
                app.searchShortcutRepository.removeShortcut(shortcut.id)
                Toast.makeText(context, "Shortcut removed", Toast.LENGTH_SHORT).show()
                resultsRefreshTick++
              }
            }
          }
        } else null,
      onForgetSearch =
        ShortcutSearchHistory.parseResultId(result.id)?.let { (shortcutId, term) ->
          {
            app.shortcutSearchHistory.remove(shortcutId, term)
            resultsRefreshTick++
          }
        },
      onCreateSnippet = {
        snippetEditMode = false
        snippetInitialContent = ""
        showSnippetDialog = true
      },
    )
  }
  val completedSteps by onboardingManager.completedSteps.collectAsState(initial = null)
  val resultLauncher =
    remember(context, searchRepository, scope, onQueryChange, onAddWidget, onboardingManager) {
      ResultLauncher(
        context = context,
        searchRepository = searchRepository,
        scope = scope,
        onQueryChange = onQueryChange,
        onBindWidgetIntent = { intent ->
          val activity = context as? MainActivity
          if (activity != null) {
            activity.handleWidgetIntent(intent)
            true
          } else {
            false
          }
        },
        onAddWidgetSearch = onAddWidget,
        onboardingManager = onboardingManager,
        // Tapping a result was the last way into the browser still going through an activity, which
        // is why it kept arriving from the right while the swipe came from the left.
        onOpenInBrowser = { url -> openInBrowser(url) },
        onOpenBrowserTab = { index -> openBrowserTab(index) },
        treatFavoritedSitesAsApps = { treatFavoritedSitesAsApps },
        favoriteResults = { searchRepository.favorites.value },
        useBuiltInBrowser = { builtInBrowser },
      )
    }

  /**
   * Runs the query on the badge's engine — the badge's own tap, and Enter once Tab has aimed it.
   */
  fun searchWithSelectedEngine() {
    openBrowser(context, searchEngine.urlForQuery(query), privateWebResults) { openInBrowser(it) }
    onDismiss()
  }

  /** Walks the badge [step] engines along, wrapping, and marks the badge as the Enter target. */
  fun cycleSelectedEngine(step: Int) {
    selectedEngineId = cycleSearchEngineId(searchEngines, searchEngine.id, step)
  }

  /**
   * Opens whatever the keyboard is currently on. Shared by Enter, the IME's Go key, and the
   * built-in keyboard's Go so those ways of committing a query cannot behave differently.
   *
   * Once Tab has aimed the engine badge, Go/Enter run the query on that engine instead.
   */
  fun submitSearch() {
    if (query.isNotEmpty() && selectedEngineId != null) {
      searchWithSelectedEngine()
      return
    }
    val topResult = searchResults.getOrNull(keyboardSelectedIndex) ?: searchResults.firstOrNull()
    if (topResult == null) return
    if (topResult is SearchResult.SearchIntent) {
      // Same rule as a tap: a search shortcut reached with a query that is not its own alias runs
      // that query on it, so scrolling to Google and pressing Enter searches instead of swapping
      // the query for "g ".
      if (searchIntentRunsQuery(topResult, query, isFallbackMode)) {
        val shortcut =
          app.searchShortcutRepository.items.value.find { it.alias == topResult.trigger }
        if (shortcut != null) {
          launchShortcutSearch(
            context = context,
            searchRepository = searchRepository,
            shortcut = shortcut,
            result = topResult,
            query = query,
            privateWebResults = privateWebResults,
            wasFirstResult = keyboardSelectedIndex == 0,
            openInBrowser = { openInBrowser(it) },
            onDismiss = onDismiss,
          )
        } else {
          // Should not happen if data integrity is good, but fallback:
          onQueryChange(topResult.trigger + " ")
        }
      } else {
        // The query names the shortcut itself (its alias or title): expand it into a sub-search.
        onQueryChange(topResult.trigger + " ")
      }
    } else {
      launchResultPreferringPrivateBrowser(
        context = context,
        result = topResult,
        query = query,
        searchShortcuts = searchShortcuts,
        privateWebResults = privateWebResults,
        resultLauncher = resultLauncher,
        wasFirstResult = keyboardSelectedIndex == 0,
      )
      onDismiss()
    }
  }

  val shortcutHost = context as? KeyShortcutHost
  val searchShortcutHandler = rememberUpdatedState { event: android.view.KeyEvent ->
    when {
      KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_ESCAPE) -> {
        if (query.isNotEmpty()) onQueryChange("") else onDismiss()
        true
      }
      KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_L, ctrl = true) ||
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_K, ctrl = true) ||
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_F, ctrl = true) -> {
        focusRequester.requestFocus()
        true
      }
      // Enter is only ours while this window and the search field hold focus. Taken here, on
      // the PreIme path, so a hardware keyboard and the on-screen Go key cannot commit a query
      // differently — including when Tab has aimed the engine badge.
      (searchFieldFocused || (view.hasWindowFocus() && view.hasFocus())) &&
        (KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_ENTER) ||
          KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)) -> {
        submitSearch()
        true
      }
      // Tab walks the engine badge along the same list its long-press menu offers, so a query can
      // be aimed at YouTube or Wikipedia without going back to the alias prefix.
      (searchFieldFocused || (view.hasWindowFocus() && view.hasFocus())) &&
        query.isNotEmpty() &&
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_TAB, shift = true) -> {
        cycleSelectedEngine(-1)
        true
      }
      (searchFieldFocused || (view.hasWindowFocus() && view.hasFocus())) &&
        query.isNotEmpty() &&
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_TAB) -> {
        cycleSelectedEngine(1)
        true
      }
      searchResults.isNotEmpty() &&
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_DPAD_UP) -> {
        // reverseLayout: index 0 sits next to the search bar, higher indices are above it.
        keyboardSelectedIndex = (keyboardSelectedIndex + 1).coerceAtMost(searchResults.lastIndex)
        scope.launch { listState.revealResult(keyboardSelectedIndex) }
        true
      }
      searchResults.isNotEmpty() &&
        KeyShortcuts.matches(event, android.view.KeyEvent.KEYCODE_DPAD_DOWN) -> {
        keyboardSelectedIndex = (keyboardSelectedIndex - 1).coerceAtLeast(0)
        scope.launch { listState.revealResult(keyboardSelectedIndex) }
        true
      }
      else -> false
    }
  }
  DisposableEffect(shortcutHost) {
    shortcutHost?.keyShortcutHandler = { searchShortcutHandler.value(it) }
    onDispose { shortcutHost?.keyShortcutHandler = null }
  }

  // Determine current step using derivedStateOf so that intermediate state changes
  // (e.g. completedSteps updating async from DataStore) only trigger recomposition
  // when the actual computed step changes — avoids brief flashes of wrong steps.
  val currentOnboardingStep by
    remember(
      query,
      folderImages,
      isActive,
      separateShade,
      teachNotificationsSwipe,
      teachAppDrawerSwipe,
      teachBackgroundSwipe,
    ) {
      derivedStateOf {
        if (!isActive) return@derivedStateOf null
        val steps = completedSteps ?: return@derivedStateOf null
        nextOnboardingStep(
          completed = steps,
          queryIsEmpty = query.isEmpty(),
          hasMultipleWallpapers = folderImages.size > 1,
          hasSearchResults = searchResults.isNotEmpty(),
          favoritesCount = favorites.size,
          separateShade = separateShade,
          teachNotifications = teachNotificationsSwipe,
          teachAppDrawer = teachAppDrawerSwipe,
          teachBackground = teachBackgroundSwipe,
        )
      }
    }

  // Effect to mark steps complete based on state
  LaunchedEffect(query, completedSteps) {
    val steps = completedSteps ?: return@LaunchedEffect
    if (
      !steps.contains(OnboardingStep.SearchYoutube) &&
        query.trimStart().startsWith("y ", ignoreCase = true)
    ) {
      onboardingManager.markStepComplete(OnboardingStep.SearchYoutube)
    }

    if (
      !steps.contains(OnboardingStep.SearchGoogle) &&
        query.trimStart().startsWith("g ", ignoreCase = true)
    ) {
      onboardingManager.markStepComplete(OnboardingStep.SearchGoogle)
    }

    if (
      !steps.contains(OnboardingStep.SetTimer) &&
        Regex(
            """^\d+\s*(h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)(\s+.+)?$""",
            RegexOption.IGNORE_CASE,
          )
          .matches(query.trim())
    ) {
      onboardingManager.markStepComplete(OnboardingStep.SetTimer)
    }
  }

  // Auto-complete steps based on existing state
  LaunchedEffect(favorites, completedSteps) {
    val steps = completedSteps ?: return@LaunchedEffect
    if (favorites.isNotEmpty() && !steps.contains(OnboardingStep.AddFavorite)) {
      onboardingManager.markStepComplete(OnboardingStep.AddFavorite)
    }
    if (favorites.size >= 2 && !steps.contains(OnboardingStep.ReorderFavorites)) {
      onboardingManager.markStepComplete(OnboardingStep.ReorderFavorites)
    }
  }

  var showScreenLockPrompt by remember { mutableStateOf(false) }

  fun performHomeGesture(gesture: HomeGesture) {
    val binding = gestureBindings[gesture] ?: return
    val action =
      effectiveGestureAction(
        binding.action,
        teachingNotifications = currentOnboardingStep == OnboardingStep.SwipeNotifications,
      )
    when (action) {
      GestureAction.Nothing -> Unit
      GestureAction.Notifications -> {
        scope.launch { onboardingManager.markStepComplete(OnboardingStep.SwipeNotifications) }
        SystemUtils.expandNotifications(context)
      }
      GestureAction.QuickSettings -> {
        scope.launch { onboardingManager.markStepComplete(OnboardingStep.SwipeQuickSettings) }
        SystemUtils.expandQuickSettings(context)
      }
      GestureAction.AppDrawer -> {
        scope.launch { onboardingManager.markStepComplete(OnboardingStep.SwipeAppDrawer) }
        onOpenAppDrawer()
      }
      GestureAction.NextWallpaper -> keyboardWallpaperSwipe++
      GestureAction.PreviousWallpaper -> keyboardWallpaperSwipe--
      GestureAction.OpenApp -> {
        val intent =
          binding.appPackage?.let { context.packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
          Toast.makeText(context, "That app is no longer installed", Toast.LENGTH_SHORT).show()
        } else {
          context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
      }
      GestureAction.LockScreen -> {
        // Turned off in system settings since it was chosen, or not turned on yet: explain again.
        if (!ScreenLockService.lock()) showScreenLockPrompt = true
      }
    }
  }

  if (showScreenLockPrompt) {
    ScreenLockDisclosureDialog(onDismiss = { showScreenLockPrompt = false })
  }

  LaunchedEffect(query) {
    keyboardSelectedIndex = 0
    if (searchResults.isNotEmpty()) {
      listState.scrollToItem(0)
    }
  }

  val displayQuery =
    if (activeShortcut != null) {
      query.substring("${activeShortcut.alias} ".length)
    } else {
      query
    }

  var textFieldValue by remember {
    mutableStateOf(
      androidx.compose.ui.text.input.TextFieldValue(
        text = displayQuery,
        selection = androidx.compose.ui.text.TextRange(displayQuery.length),
      )
    )
  }

  // Same frame as the query change. copy() would keep the IME composition, which still describes
  // the previous text, so the box can keep those characters after the query itself is gone.
  if (textFieldValue.text != displayQuery) {
    textFieldValue = textFieldValue.applyExternalText(displayQuery)
  }

  fun updateSearchField(newValue: androidx.compose.ui.text.input.TextFieldValue) {
    traceSection("SL:SearchScreen.updateQuery") {
      textFieldValue = newValue
      val request =
        if (activeShortcut != null) "${activeShortcut.alias} ${newValue.text}" else newValue.text
      searchRequests.value = request
      onQueryChange(request)
    }
  }

  // The keys that start a shortcut, drawn beside the rows that search inside an app: the
  // shortcut's own row, and the app's row when someone types its name.
  val shortcutKeyTiles =
    remember(searchShortcuts) {
      searchShortcuts.associate { it.alias to iconGenerator.getLetterTile(it) }
    }
  fun shortcutKeyFor(result: SearchResult): ShortcutKey? {
    val shortcut =
      when {
        result is SearchResult.SearchIntent && result.namespace == "search_shortcuts" ->
          searchShortcuts.find { it.alias == result.trigger }
        result is SearchResult.App && !result.isPrivate ->
          searchShortcuts.forApp(result.packageName)
        else -> null
      } ?: return null
    // A query the shortcut row fell back on is what to search for, so it carries over, just as
    // tapping the row searches it. A query that found the row by name, or found the app, is only
    // the app's name, and the search starts from scratch.
    val carried =
      query.trim().takeIf {
        result is SearchResult.SearchIntent &&
          !it.equals(shortcut.alias, ignoreCase = true) &&
          !result.title.contains(it, ignoreCase = true)
      } ?: ""
    return ShortcutKey(shortcut.alias, shortcutKeyTiles[shortcut.alias]) {
      searchRepository.reportUsageAsync(SearchOptions.NAMESPACE, shortcut.id)
      onQueryChange("${shortcut.alias} $carried")
    }
  }

  val keyboardShortcutHints =
    remember(searchShortcuts) {
      searchShortcuts
        .filter { it.alias.length == 1 && it.alias[0].isLetter() }
        .associate {
          it.alias[0].lowercaseChar() to
            com.searchlauncher.app.ui.components.KeyboardShortcutHint(
              label = it.shortLabel ?: it.description,
              icon =
                iconGenerator
                  .getColoredSearchIcon(it.color ?: 0xFF808080, it.alias)
                  ?.toImageBitmap(),
            )
        }
    }

  val pendingSpaceShortcut =
    if (activeShortcut == null) {
      pendingKeyboardShortcut(textFieldValue, searchShortcuts)
    } else null
  val spacePillBounds = remember { mutableMapOf<Int, Rect>() }
  var pressedSpaceHalf by remember { mutableIntStateOf(0) }
  var searchPillBounds by remember { mutableStateOf<Rect?>(null) }
  var rootPillBounds by remember { mutableStateOf<Rect?>(null) }
  var flyingShortcut by remember {
    mutableStateOf<com.searchlauncher.app.data.SearchShortcut?>(null)
  }
  var flightSource by remember { mutableStateOf<Rect?>(null) }
  val pillFlight = remember(flyingShortcut) { Animatable(0f) }
  LaunchedEffect(flyingShortcut, searchPillBounds, activeShortcut) {
    if (flyingShortcut == null) return@LaunchedEffect
    if (activeShortcut?.alias != flyingShortcut?.alias) {
      flyingShortcut = null
      return@LaunchedEffect
    }
    if (searchPillBounds != null) {
      pillFlight.snapTo(0f)
      pillFlight.animateTo(1f, tween(180))
      flyingShortcut = null
    }
  }

  // Focus the field as soon as it exists, even before this window has focus. The IME can only
  // actually appear once the window is focused, but an editor that is already focused when that
  // happens is what the system needs to start the keyboard on the same frame — waiting for
  // window focus first, then requesting, is a frame (or several) too late.
  //
  // Ask once the window can take it, then wait. Calling show again after the IME has accepted
  // the request restarts its appearance animation, which is what made the keys land late and
  // the bar hop as the inset rewound.
  val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
  val shouldShowKeyboard =
    rememberUpdatedState(isActive && !openingTab && !browserShowing && !inPip)
  LaunchedEffect(isActive, focusTrigger, browserShowing, openingTab, inPip, useBuiltInKeyboard) {
    if ((!riseWithKeyboard && browserTabId == null) || onOpenBrowserContext != null) {
      (context as? android.app.Activity)?.window?.let {
        Ime.applyHomeWindowMode(it, useBuiltInKeyboard)
      }
    }
    if (!shouldShowKeyboard.value) {
      Ime.hide(view)
      return@LaunchedEffect
    }
    if (useBuiltInKeyboard) {
      // Keys that wait for a tap leave the field unfocused until then, or its cursor blinks in a
      // bar with nothing to type with ([builtInKeysPutAway] below keeps it that way).
      if (!keyboardShowsOnTap || keyboardTapped) runCatching { focusRequester.requestFocus() }
      Ime.hide(view)
      return@LaunchedEffect
    }
    runCatching { focusRequester.requestFocus() }
    snapshotFlow { windowInfo.isWindowFocused }
      .collect { focused ->
        if (!focused || !shouldShowKeyboard.value) return@collect
        var shows = 0
        var attempts = 0
        while (windowInfo.isWindowFocused && shouldShowKeyboard.value) {
          runCatching { focusRequester.requestFocus() }
          if (Ime.isVisible(view)) break
          // One ask, then one retry after a few frames if the editor was not ready. More than
          // that restarts the IME animation and the bar hops.
          if (shows == 0 || (shows == 1 && attempts == 8)) {
            Ime.show(view)
            shows++
          }
          attempts++
          if (attempts > 200) break
          if (shows < 2 && attempts < 8) withFrameNanos {} else kotlinx.coroutines.delay(50)
        }
      }
  }

  // Tapping the field when it is already focused produces no focus change, so nothing would
  // re-open a dismissed keyboard; show it explicitly on every press.
  LaunchedEffect(searchFieldInteractionSource, useBuiltInKeyboard, keyboardShowsOnTap) {
    searchFieldInteractionSource.interactions.collect { interaction ->
      if (interaction is androidx.compose.foundation.interaction.PressInteraction.Release) {
        if (keyboardShowsOnTap && keyboardTapped) {
          // A second tap on the bar puts the keys away again and lets go of the field.
          keyboardTapped = false
          focusManager.clearFocus()
        } else {
          focusRequester.requestFocus()
          if (!useBuiltInKeyboard) Ime.show(view) else keyboardTapped = true
        }
      }
    }
  }

  // The built-in keys put away (Back, a tap on empty home) take the field's focus with them, like
  // the system keys do further down.
  val builtInKeysPutAway = keyboardShowsOnTap && !keyboardTapped
  LaunchedEffect(builtInKeysPutAway) { if (builtInKeysPutAway) focusManager.clearFocus() }

  // Query-independent fallback actions should never hold up the first matching result.
  var fallbackSearchShortcuts by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
  LaunchedEffect(searchEngines, isIndexing, resultsRefreshTick) {
    fallbackSearchShortcuts = searchRepository.getSearchShortcuts(FALLBACK_SEARCH_SHORTCUT_LIMIT)
  }

  LaunchedEffect(
    searchRequests,
    suggestionsEnabled,
    isIndexing,
    resultsRefreshTick,
    privateSpaceSnapshot,
    fallbackSearchShortcuts,
  ) {
    withContext(Dispatchers.Default) {
      searchRequests.collectLatest { query ->
        traceAsyncSection("SL:SearchScreen.queryEffect") {
          searchRepository.noteInteractiveSearch(query)
          if (query.isEmpty()) {
            withContext(Dispatchers.Main.immediate) {
              if (searchRequests.value == query) {
                fetchedSearchResults = emptyList()
                isFallbackMode = false
              }
            }
          } else {
            searchRepository
              .searchAppUpdates(
                query,
                limit = LIVE_SEARCH_RESULT_LIMIT,
                includeSuggestions = suggestionsEnabled,
                includeSearchShortcuts = true,
              )
              .catch { emit(emptyList()) }
              .collect { results ->
                withContext(Dispatchers.Main.immediate) publish@{
                  currentCoroutineContext().ensureActive()
                  if (searchRequests.value != query) return@publish

                  // Always append search shortcuts to the end of the results
                  // Keep this small in the live typing path; richer actions can load after
                  // selection.
                  val shortcuts =
                    fallbackSearchShortcuts.take(
                      if (results.isEmpty()) FALLBACK_SEARCH_SHORTCUT_LIMIT
                      else LIVE_SEARCH_SHORTCUT_LIMIT
                    )
                  currentCoroutineContext().ensureActive()

                  val baseResults =
                    traceSection("SL:SearchScreen.mergeResults") {
                      val downloadAction = createDownloadsResult(context, query)
                      val defaultActions = listOf(createSnippetFallbackResult(context, query))
                      val resultKeys = results.map { it.stableListKey }.toSet()
                      val fallbackResults =
                        (shortcuts + defaultActions).filter {
                          !resultKeys.contains(it.stableListKey)
                        }
                      (listOfNotNull(downloadAction) + results + fallbackResults).distinctBy {
                        it.stableListKey
                      }
                    }
                  isFallbackMode = results.isEmpty()

                  // Keep the old snapshot searchable during indexing; only show an indexing
                  // row when there are no results.
                  val resultsWithIndexing =
                    if (isIndexing && baseResults.isEmpty()) {
                      listOf(SearchResult.IndexingIndicator()) + baseResults
                    } else {
                      baseResults
                    }

                  // Do not mistake a dashed phone number for a subtraction and hide its contact.
                  if (
                    MathEvaluator.isExpression(query) && !MathEvaluator.looksLikePhoneNumber(query)
                  ) {
                    val eval = MathEvaluator.evaluate(query)
                    if (eval != null) {
                      // Round to avoid long decimals if possible, or show as is
                      val formattedResult =
                        if (eval % 1.0 == 0.0) eval.toLong().toString() else eval.toString()
                      val calcResult =
                        SearchResult.Content(
                          id = "calculator_result",
                          namespace = "calculator",
                          title = formattedResult,
                          subtitle = "Calculation result (Tap to copy)",
                          icon =
                            searchRepository.getColoredSearchIcon(
                              themeColor.toLong() and 0xFFFFFFFFL,
                              "=",
                            ),
                          packageName = "android",
                          deepLink = "calculator://copy?text=$formattedResult",
                        )
                      fetchedSearchResults =
                        if (MathEvaluator.isUnambiguouslyArithmetic(query)) {
                          // An explicit sum must not drag in contacts sharing its digits.
                          listOf(calcResult)
                        } else {
                          (listOf(calcResult) + resultsWithIndexing).distinctBy { it.stableListKey }
                        }
                    } else {
                      fetchedSearchResults = resultsWithIndexing
                    }
                  } else {
                    fetchedSearchResults = resultsWithIndexing
                  }
                }
              }
          }
        }
      }
    }
  }

  // Hint Logic
  val snippetItems by app.snippetsRepository.items.collectAsState()

  // Show default launcher dialog on first run if not already the default
  LaunchedEffect(Unit) {
    if (!isDefaultLauncher && !app.hasAskedDefaultLauncher()) {
      showDefaultLauncherDialog = true
    }
  }

  // Check if contacts permission is granted
  val hasContactsPermission = remember {
    context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
      android.content.pm.PackageManager.PERMISSION_GRANTED
  }

  val hintManager =
    remember(
      folderImages,
      snippetItems,
      isDefaultLauncher,
      hasContactsPermission,
      searchShortcuts,
      separateShade,
    ) {
      val shortcutHints =
        searchShortcuts.map { "Type '${it.alias} ' to ${it.description.lowercase()}" }
      HintManager(
        isWallpaperFolderSet = { folderImages.isNotEmpty() },
        isSnippetsSet = { snippetItems.isNotEmpty() },
        isDefaultLauncher = { isDefaultLauncher },
        isContactsAccessGranted = { hasContactsPermission },
        hasSeparateShade = { separateShade },
        shortcutHints = shortcutHints,
      )
    }
  var currentHint by remember { mutableStateOf("Search apps and content…") }

  LaunchedEffect(hintManager, fixedHint) {
    if (fixedHint != null) currentHint = fixedHint
    else hintManager.getHintsFlow().collect { hint -> currentHint = hint }
  }

  // Use SharedPreferences for synchronous read to avoid initial jump
  val sharedPrefs = remember {
    context.getSharedPreferences(Prefs.Window.FILE, Context.MODE_PRIVATE)
  }
  val density = LocalDensity.current
  val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
  val imeHeightPx = WindowInsets.ime.getBottom(density)

  /**
   * Ceiling on what we are willing to believe a keyboard measures.
   *
   * The height is remembered so the wallpaper can keep its crop while a tab opens and the keys
   * retract. A bogus reading could get in there and stick, so anything larger than half the window
   * is ignored when saving. Some IME windows span nearly the whole screen while only their lower
   * part is keys, and a reading taken from one of those left the home screen squeezed into the top
   * quarter with a black band beneath it until the IME settled and overwrote it.
   *
   * Sized from the screen, not [androidx.compose.ui.platform.WindowInfo.containerSize]: that
   * shrinks when the IME is up.
   */
  val maxPlausibleKeyboardPx = (screenHeightPx * Ime.MAX_HEIGHT_FRACTION).toInt()

  // Read synchronously for initial value. Do not clamp against a zero max on the first frame
  // (container size is often still 0), or a real stored height is thrown away and the bar jumps.
  var storedKeyboardHeight by remember {
    mutableStateOf(sharedPrefs.getInt(Prefs.Window.KEYBOARD_HEIGHT, 0))
  }

  val isMultiWindow = (context as? android.app.Activity)?.isInMultiWindowMode == true

  /**
   * Set the moment a tab is tapped in the overview, which is when the launcher stops holding space
   * for a keyboard it is dismissing. Until then the home screen reserves that height whether the
   * IME is up or not, so releasing it is what lets the chrome bar travel down with the keys rather
   * than sitting in mid-air until the browser finally takes over.
   */
  LaunchedEffect(imeHeightPx) {
    if (
      imeHeightPx >= Ime.MIN_PLAUSIBLE_HEIGHT_PX &&
        imeHeightPx <= maxPlausibleKeyboardPx &&
        !isMultiWindow
    ) {
      // Wait for animation to settle (debounce)
      kotlinx.coroutines.delay(300)
      // If we are still active (didn't get cancelled by new value), save it
      storedKeyboardHeight = imeHeightPx
      sharedPrefs.edit().putInt(Prefs.Window.KEYBOARD_HEIGHT, imeHeightPx).apply()
    }
  }

  // Whether the user put the system keys away while on home. Parking the bar at the reserved
  // height suits the moment of arriving (the keys are on their way); after a dismissal it left the
  // bar floating mid-screen over nothing. Only a hide seen while resumed counts, after the keys
  // were up: the keys leaving with the launcher, or not having arrived yet, keeps the bar parked.
  val imeTargetUp = WindowInsets.imeAnimationTarget.getBottom(density) > 0
  val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
  var imeSeenUp by remember { mutableStateOf(false) }
  var systemKeyboardDismissed by remember { mutableStateOf(false) }
  LaunchedEffect(imeTargetUp) {
    if (imeTargetUp) {
      imeSeenUp = true
      systemKeyboardDismissed = false
    } else if (
      imeSeenUp && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    ) {
      systemKeyboardDismissed = true
      // The field goes with the keys. Left focused, its cursor kept blinking in a bar nobody was
      // typing in, and the IME stayed bound to it: the next tap brought the keys back to a field
      // that, as far as the system knew, had never let go, and they would not leave again. A tap
      // on the bar focuses it afresh and asks for the keys (see the press handler above).
      focusManager.clearFocus()
      Ime.hide(view)
    }
  }
  androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
    imeSeenUp = imeTargetUp
    systemKeyboardDismissed = false
  }
  LaunchedEffect(homeTrigger) { systemKeyboardDismissed = false }

  val reservedKeyboardHeightPx = Ime.reservedHeightPx(storedKeyboardHeight, screenHeightPx)
  val imeForLayoutPx = Ime.insetForLayoutPx(imeHeightPx, storedKeyboardHeight, screenHeightPx)

  // Home parks chrome at the reserved IME height so favorites stay tappable while the OS keyboard
  // animates in. Overlay search still rides the live inset; [imeForLayoutPx] strips full-screen
  // IME windows that would otherwise shove the bar off the top.
  val navigationBarBottomPx = WindowInsets.navigationBars.getBottom(density)
  val builtInKeyboardVisible =
    builtInHomeKeyboardVisible(
      useBuiltInKeyboard = useBuiltInKeyboard,
      openingOverviewTab = openingTab && tabsOverviewRendered,
      inPip = inPip,
      showOnTap = keyboardShowsOnTap,
      tapped = keyboardTapped,
    )
  val builtInKeyboardHeight =
    com.searchlauncher.app.ui.components.builtInHomeKeyboardHeight(
      LocalConfiguration.current.screenHeightDp,
      keyboardNumberRow,
    )
  // Animate only the browser overlay's entrance. Home keeps its keyboard laid out immediately.
  // Translate the already measured keyboard and chrome together; avoid remeasuring search rows
  // on every animation frame.
  val keyboardEntrance = remember { Animatable(if (riseWithKeyboard) 0f else 1f) }
  LaunchedEffect(builtInKeyboardVisible, riseWithKeyboard) {
    if (riseWithKeyboard && builtInKeyboardVisible) {
      keyboardEntrance.animateTo(
        1f,
        tween(140, easing = androidx.compose.animation.core.FastOutSlowInEasing),
      )
    } else keyboardEntrance.snapTo(if (riseWithKeyboard) 0f else 1f)
  }
  val keyboardEntranceOffset =
    Modifier.graphicsLayer {
      translationY =
        if (riseWithKeyboard && builtInKeyboardVisible)
          (1f - keyboardEntrance.value) * builtInKeyboardHeight.toPx()
        else 0f
    }
  // With "Always show keyboard" off the keys slide in and out on home. Like the entrance above,
  // the layout changes once and the keys and chrome are translated; while hiding, the keys stay
  // laid out until they are off screen.
  val keyboardReveal = remember { Animatable(if (builtInKeyboardVisible) 1f else 0f) }
  LaunchedEffect(builtInKeyboardVisible, keyboardShowsOnTap) {
    val target = if (builtInKeyboardVisible) 1f else 0f
    if (keyboardShowsOnTap) {
      keyboardReveal.animateTo(
        target,
        tween(180, easing = androidx.compose.animation.core.FastOutSlowInEasing),
      )
    } else keyboardReveal.snapTo(target)
  }
  val keyboardHiding by remember { derivedStateOf { keyboardReveal.value > 0f } }
  val keyboardLaidOut = builtInKeyboardVisible || (keyboardShowsOnTap && keyboardHiding)
  val keyboardRevealOffset =
    Modifier.graphicsLayer {
      translationY =
        // Only while the keys are laid out: at rest without them, the chrome already sits low.
        if (keyboardShowsOnTap && keyboardLaidOut)
          (1f - keyboardReveal.value) * builtInKeyboardHeight.toPx()
        else 0f
    }
  val bottomPadding =
    with(density) {
      when {
        useBuiltInKeyboard ->
          navigationBarBottomPx.toDp() + if (keyboardLaidOut) builtInKeyboardHeight else 0.dp
        else ->
          Ime.systemKeyboardChromeInsetPx(
              riseWithKeyboard = riseWithKeyboard,
              isMultiWindow = isMultiWindow,
              openingTab = openingTab,
              imeForLayoutPx = imeForLayoutPx,
              reservedPx = reservedKeyboardHeightPx,
              navigationBarBottomPx = navigationBarBottomPx,
              overlayNavOverlapPx = BROWSER_CHROME_BAR_OFFSET.roundToPx(),
              keyboardDismissed = systemKeyboardDismissed,
            )
            .toDp()
      }
    }

  /**
   * What the wallpaper reserves at the bottom, which is not what overlay chrome reserves.
   *
   * The picture cannot follow the live IME: the same padding changing under it resizes the image,
   * which is the wallpaper sliding as the keyboard pops up. Home therefore keeps the stored
   * keyboard height whether the IME is up or not. Overlay search has no wallpaper, so it shares the
   * chrome inset.
   */
  // Frosted glass mirrors the photo at the top of the keys, so it ends exactly there. Measured
  // rather than added up, and only an actual change of that edge recomposes.
  val frostedPhotoBottomPadding by remember {
    derivedStateOf {
      val keys = keyboardBoundsInRoot
      if (keys == Rect.Zero || homeSizePx.height == 0) null
      else (homeOriginInRoot.y + homeSizePx.height - keys.top).coerceAtLeast(0f)
    }
  }
  val wallpaperBottomPadding =
    when {
      // Hidden-until-tapped keys: the picture fills the screen and never moves as they come and
      // go; the keys frost it instead.
      keyboardShowsOnTap -> 0.dp
      frostedGlass && builtInKeyboardVisible && frostedPhotoBottomPadding != null ->
        with(density) { frostedPhotoBottomPadding!!.toDp() }
      useBuiltInKeyboard -> builtInKeyboardHeight + with(density) { navigationBarBottomPx.toDp() }
      riseWithKeyboard || isMultiWindow -> bottomPadding
      // Keys put away: the picture fills the screen again in one step, behind the keys that are
      // still sliding out, rather than leaving a black band where they were.
      systemKeyboardDismissed -> with(density) { navigationBarBottomPx.toDp() }
      else -> with(density) { reservedKeyboardHeightPx.toDp() }
    }

  var chromeBarHeightPx by remember { mutableIntStateOf(0) }
  var favoritesRowHeightPx by remember { mutableIntStateOf(0) }
  var bottomDockHeightPx by remember { mutableIntStateOf(0) }
  val showingSearchOptions = query.isNotBlank()
  val favoritesTransition = updateTransition(showingSearchOptions, label = "favoritesMode")
  // Measurement callbacks run during each size-animation frame. Keep intermediate values
  // outside snapshot state so the entire screen and wallpaper don't recompose for every pixel.
  val pendingDockMeasurements = remember { intArrayOf(-1, -1, -1) }
  fun publishDockMeasurement(index: Int, height: Int) {
    pendingDockMeasurements[index] = height
    if (
      !favoritesTransition.isRunning &&
        favoritesTransition.currentState == favoritesTransition.targetState
    ) {
      when (index) {
        0 -> bottomDockHeightPx = height
        1 -> favoritesRowHeightPx = height
        2 -> resultViewportHeightPx = height
      }
    }
  }
  LaunchedEffect(
    favoritesTransition.currentState,
    favoritesTransition.targetState,
    favoritesTransition.isRunning,
  ) {
    if (
      !favoritesTransition.isRunning &&
        favoritesTransition.currentState == favoritesTransition.targetState
    ) {
      pendingDockMeasurements[0].takeIf { it >= 0 }?.let { bottomDockHeightPx = it }
      pendingDockMeasurements[1].takeIf { it >= 0 }?.let { favoritesRowHeightPx = it }
      pendingDockMeasurements[2].takeIf { it >= 0 }?.let { resultViewportHeightPx = it }
    }
  }
  val favoritesRowVisible =
    if (showingSearchOptions) {
      true
    } else {
      favorites.isNotEmpty() || historyItems.isNotEmpty()
    }
  /** Everything pinned to the bottom of the home screen: the favorites row and the chrome bar. */
  val bottomSectionHeightPx =
    bottomDockHeightPx.takeIf { it > 0 }
      ?: (chromeBarHeightPx + if (favoritesRowVisible) favoritesRowHeightPx else 0)
  // Tabs overview, opened by the tab counter in the chrome bar, as in the browser.
  // The tabs are the browser's own live objects, so closing one here closes it there too.
  var overviewTabs by remember { mutableStateOf<BrowserTabs?>(null) }
  // Live: the store holds its tab list in Compose state, so opening or closing a tab in the
  // browser updates this counter without the launcher being touched.
  val openTabCount = BrowserTabStore.tabs?.items?.size ?: 0
  val tabsOverviewProgress by
    animateFloatAsState(
      targetValue = if (tabsOverviewOpen) 1f else 0f,
      animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 380f),
      label = "tabsOverview",
      finishedListener = { settled -> if (settled == 0f) tabsOverviewRendered = false },
    )

  fun openTabsOverview() {
    // Opens even with nothing to show — the strip has an empty state, and a tap that silently
    // does nothing reads as broken rather than as "no tabs".
    overviewTabs = BrowserTabStore.tabs?.takeIf { it.items.isNotEmpty() }
    tabsOverviewRendered = true
    tabsOverviewOpen = true
  }

  /**
   * Run at the moment a tab is committed to — the tap in the overview, the lift at the end of a
   * swipe — rather than when the animation that follows it lands. Both are handing the screen over
   * to the browser, and from the instant that is decided the keyboard is on its way out; it should
   * be leaving during the animation rather than snapping away once the browser is already up.
   */
  /**
   * [returnHome] when the tabs went because the user threw the last one away, rather than because
   * they asked for all of them to go.
   *
   * Close all is a deliberate bulk action, and leaving the strip up on its empty state confirms it
   * happened instead of dropping the user onto the home screen wondering whether the tap
   * registered. Flicking the last card away is the opposite: it is a gesture for getting rid of
   * something, and what it left behind was a placeholder low on the screen under a near-opaque
   * scrim, which reads as an empty screen rather than as an answer.
   */
  fun forgetAllTabs(returnHome: Boolean = false) {
    BrowserTabStore.clear()
    // Every tab's window goes with its tab, so no card is left in the app switcher promising a
    // page that nothing can bring back.
    BrowserTabTasks.closeAll(context)
    closeBrowserWindow(context)
    overviewTabs = null
    if (!returnHome) return
    tabsOverviewOpen = false
    // The strip can be raised from either side; if it was raised from the browser then the browser
    // is still holding the screen and has to be shown out.
    browserTabSwipe.reset()
  }

  fun closeBrowserTab(index: Int) {
    val stored = overviewTabs ?: return
    // The last tab going away means there is no browser left to return to.
    if (stored.items.size == 1) {
      forgetAllTabs(returnHome = true)
      return
    }
    val closing = stored.items.getOrNull(index)
    stored.close(index)
    closing?.let { BrowserTabTasks.close(context, it.id) }
  }

  // Back on home clears the search while keeping the built-in keyboard ready for another query.
  // Gated on isActive so Settings (an overlay on this still-composed screen) can handle Back.
  // With "Always show keyboard" off, the same Back also puts the keys away again.
  BackHandler(enabled = isActive && builtInKeyboardVisible && !tabsOverviewOpen) {
    onQueryChange("")
    keyboardTapped = false
  }

  // The overlay is its own activity: back has to finish it, not merely hide the keyboard. The
  // activity also intercepts BACK before the IME (see SearchActivity); this covers the case where
  // the keys are already gone.
  BackHandler(enabled = tabsOverviewOpen || riseWithKeyboard) {
    if (tabsOverviewOpen) tabsOverviewOpen = false else onDismiss()
  }

  // Pressing home while already on the launcher never stops the activity, so the lifecycle reset
  // below cannot catch it. The launcher bumps this instead whenever a home intent arrives, and
  // "take me home" has to mean a clean home screen, tab strip included.
  LaunchedEffect(focusTrigger) {
    if (focusTrigger != 0L) {
      tabsOverviewOpen = false
      // Arriving home rests without keys, unless it brings a query to finish ("widgets ", or a
      // search restored on return).
      keyboardTapped = query.isNotEmpty()
      openingTab = false
      // Including the browser, now that it is a screen of this composition rather than another
      // task the system would have switched away from. Without this, home left the page up and
      // merely raised the launcher's own bar and keyboard over the top of it.
    }
  }
  // The preview is deliberately left covering the screen while the browser starts, so it has to be
  // cleared before the launcher is shown again. ON_STOP can arrive while the system still uses
  // this window as the outgoing task surface: resetting there exposes home under a fading browser.
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer =
      androidx.lifecycle.LifecycleEventObserver { _, event ->
        if (
          event == androidx.lifecycle.Lifecycle.Event.ON_START ||
            event == androidx.lifecycle.Lifecycle.Event.ON_RESUME
        ) {
          // Clears whatever a swipe left parked: a tab opened at the end of one leaves its preview
          // standing a full screen across so that its window has something to arrive onto, and this
          // is where that is taken down before the launcher returns to the front.
          browserTabSwipe.reset()
          // A tab's card can be dismissed in the app switcher while the launcher is away, which is
          // the user closing that tab; the surviving windows are the honest account of which tabs
          // are left.
          BrowserTabTasks.forgetDismissedTabs(context)
          // Leaving the launcher ends the overview with it, so coming back later never lands on a
          // tab strip describing whatever the browser was doing minutes ago.
          tabsOverviewOpen = false
          // The tab either opened or it did not; either way the home screen is a home screen again
          // and goes back to holding space for its keyboard.
          openingTab = false
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  SearchLauncherTheme(
    themeColor = themeColor,
    darkThemeMode = darkMode,
    chroma = themeSaturation,
    isOled = isOled,
    manageSystemBars = chromeBarColor == null,
    browserSiteColor = chromeBarColor,
  ) {
    val searchColors = MaterialTheme.colorScheme
    SideEffect {
      if (browserTabSwipeEnabled && isActive) {
        com.searchlauncher.app.ui.browser.HomeSwipePreview.navigationBarColor = searchColors.surface
      }
    }
    if (chromeBarColor != null && !view.isInEditMode) {
      androidx.compose.runtime.SideEffect {
        val window = (view.context as android.app.Activity).window
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
        val light = chromeBarColor.luminance() > 0.179f
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = searchColors.surface.luminance() > 0.179f
      }
    }
    // Ramped rather than applied outright, so the dim arrives together with the window blur behind
    // it instead of snapping on a frame before it.
    val backdropDim = remember { Animatable(if (chromeBarColor != null) 0f else 1f) }
    LaunchedEffect(chromeBarColor != null) {
      if (chromeBarColor != null) backdropDim.animateTo(1f, tween(durationMillis = 250))
    }

    Box(
      modifier =
        Modifier.fillMaxSize()
          .onGloballyPositioned { rootPillBounds = it.boundsInRoot() }
          .drawWithContent {
            // Freeze the last complete home frame before any swipe or overview transforms it.
            if (
              tabSwipeEnabled &&
                query.isEmpty() &&
                !browserShowing &&
                !openingTab &&
                !tabsOverviewRendered &&
                isActive
            ) {
              homePreviewLayer.record { this@drawWithContent.drawContent() }
              drawLayer(homePreviewLayer)
            } else drawContent()
          }
          .then(
            // As a browser overlay, dim the page behind so the search UI reads as a layer above
            // it even when the page shares its exact color. Drawn rather than composed so the
            // ramp costs a redraw instead of recomposing this whole screen every frame.
            if (chromeBarColor != null) {
              Modifier.drawBehind {
                drawRect(
                  androidx.compose.ui.graphics.Color.Black,
                  alpha = 0.35f * backdropDim.value,
                )
              }
            } else {
              Modifier
            }
          )
    ) {
      var isListening by remember { mutableStateOf(false) }
      // Held on the built-in keyboard's empty Go key: words appear as they are recognised.
      var voiceHold by remember { mutableStateOf(false) }
      val voiceLevel = remember { mutableFloatStateOf(0f) }
      // The keyboard's hold-to-speak asks for the microphone mid-gesture, so after the grant it
      // waits for the next hold instead of listening on its own.
      var listenAfterGrant by remember { mutableStateOf(true) }
      val speechRecognizer: android.speech.SpeechRecognizer = remember {
        SpeechRecognizer.createSpeechRecognizer(context)
      }

      fun startListening() {
        try {
          val intent =
            Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
              putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
              )
              putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
          voiceLevel.floatValue = 0f
          speechRecognizer.startListening(intent)
          isListening = true
        } catch (e: Exception) {
          Toast.makeText(context, "Voice search error", Toast.LENGTH_SHORT).show()
          isListening = false
        }
      }

      val permissionLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(
          androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { isGranted ->
          if (isGranted) {
            if (listenAfterGrant) startListening()
            else Toast.makeText(context, "Hold the key to speak", Toast.LENGTH_SHORT).show()
          } else {
            Toast.makeText(context, "Permission needed for voice search", Toast.LENGTH_SHORT).show()
          }
        }

      fun hasMicrophone() =
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
          android.content.pm.PackageManager.PERMISSION_GRANTED

      val startOrStopVoiceSearch: () -> Unit = {
        if (isListening) {
          speechRecognizer.stopListening()
          isListening = false
        } else if (hasMicrophone()) {
          startListening()
        } else {
          listenAfterGrant = true
          permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
      }

      val startVoiceHold: () -> Unit = {
        if (hasMicrophone()) {
          if (isListening) speechRecognizer.cancel()
          voiceHold = true
          startListening()
        } else {
          listenAfterGrant = false
          permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
      }

      val stopVoiceHold: () -> Unit = {
        if (voiceHold) {
          voiceHold = false
          // Stop, not cancel: the recogniser still delivers what was said before the release.
          if (isListening) speechRecognizer.stopListening()
          isListening = false
        }
      }

      var voiceSearchStartedOnOpen by remember { mutableStateOf(false) }
      LaunchedEffect(startVoiceSearchOnOpen) {
        if (startVoiceSearchOnOpen && !voiceSearchStartedOnOpen) {
          voiceSearchStartedOnOpen = true
          startOrStopVoiceSearch()
        }
      }

      DisposableEffect(Unit) {
        val listener: android.speech.RecognitionListener =
          object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
              // Roughly -2 (silence) to 10 dB (loud); smoothed so the key's ring does not flicker.
              val target = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
              voiceLevel.floatValue = voiceLevel.floatValue * 0.6f + target * 0.4f
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
              isListening = false
            }

            override fun onError(error: Int) {
              isListening = false
            }

            override fun onResults(results: Bundle?) {
              val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
              if (!matches.isNullOrEmpty()) {
                onQueryChange(matches[0])
              }
              isListening = false
            }

            override fun onPartialResults(partialResults: Bundle?) {
              if (!voiceHold) return
              val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
              partial?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { onQueryChange(it) }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
          }
        speechRecognizer.setRecognitionListener(listener)
        onDispose { speechRecognizer.destroy() }
      }

      var currentWallpaperUri by remember { mutableStateOf<Uri?>(null) }
      var showBackgroundMenu by remember { mutableStateOf(false) }
      var menuOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

      val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris
          ->
          if (uris.isNotEmpty()) {
            scope.launch {
              var lastAddedUri: Uri? = null
              uris.forEach { uri ->
                val added = app.wallpaperRepository.addWallpaper(uri)
                if (added != null) lastAddedUri = added
              }
              lastAddedUri?.let { newUri ->
                context.dataStore.edit { prefs ->
                  prefs[PreferencesKeys.BACKGROUND_LAST_IMAGE_URI] = newUri.toString()
                }
              }
            }
          }
        }

      // The wallpaper, widgets, results and chrome bar all ride the tab swipe together, so the
      // launcher leaves as one screen rather than as a hole opening around a floating preview.
      val homeSwipeOffset = Modifier.graphicsLayer { translationX = browserTabSwipe.offsetPx }

      val keyboardFrostTint = searchColors.surface.copy(alpha = searchBarOpacity)
      val currentKeyboardVisible by rememberUpdatedState(keyboardLaidOut)
      val currentKeyboardFrostTint by rememberUpdatedState(keyboardFrostTint)
      val currentResultsShown by rememberUpdatedState(searchResults.isNotEmpty())
      // SearchChromeBar's corner radius.
      val chromeBarCornerPx = with(density) { 16.dp.toPx() }
      val frostedRegions: () -> List<FrostedRegion> = remember {
        {
          val origin = homeOriginInRoot
          buildList {
            if (chromeBarBoundsInRoot != Rect.Zero) {
              add(FrostedRegion(chromeBarBoundsInRoot.translate(-origin), chromeBarCornerPx))
            }
            if (currentResultsShown && resultsBoundsInRoot != Rect.Zero) {
              add(FrostedRegion(resultsBoundsInRoot.translate(-origin), chromeBarCornerPx))
            }
            if (currentKeyboardVisible && keyboardBoundsInRoot != Rect.Zero) {
              val keys = keyboardBoundsInRoot.translate(-origin)
              // Down to the screen edge, so the navigation bar under the keys is glass too.
              add(
                FrostedRegion(
                  keys.copy(bottom = keys.bottom + 10_000f),
                  tint = currentKeyboardFrostTint,
                )
              )
            }
          }
        }
      }

      if (!inPip) {
        Box(
          modifier =
            Modifier.fillMaxSize().then(homeSwipeOffset).onGloballyPositioned {
              homeOriginInRoot = it.boundsInRoot().topLeft
              homeSizePx = it.size
            }
        ) {
          WallpaperBackground(
            frostedRegions = if (frostedGlass) frostedRegions else null,
            showBackgroundImage = showBackgroundImage,
            bottomPadding = wallpaperBottomPadding,
            chromeBottomPadding = bottomPadding,
            bottomSectionHeight = with(density) { bottomSectionHeightPx.toDp() } + 16.dp,
            folderImages = folderImages,
            lastImageUriString = lastImageUriString,
            savedUriResolved = savedUriResolved,
            homeTrigger = homeTrigger,
            modifier = Modifier.fillMaxSize(),
            onLongPress = { offset ->
              menuOffset = offset
              showBackgroundMenu = true
              scope.launch {
                onboardingManager.markStepComplete(OnboardingStep.LongPressBackground)
              }
            },
            hideKeysOnTap = {
              if (keyboardShowsOnTap && keyboardTapped) {
                keyboardTapped = false
                true
              } else false
            },
            onTap = {
              onDismiss()
              // Tapping background also swipes? No, just dismiss.
              // But if we want to complete "Swipe Background", we need to detect the swipe in
              // WallpaperBackground
            },
            onPageChanged = { uri ->
              currentWallpaperUri = uri
              scope.launch { onboardingManager.markStepComplete(OnboardingStep.SwipeBackground) }
            },
            keyboardSwipeRequest = keyboardWallpaperSwipe,
            onScrollInProgressChanged = { wallpaperInMotion = it },
            onGesture = ::performHomeGesture,
            pagerFollowsSwipes = teachBackgroundSwipe,
            // The overlay (over a web page or another app) closes on a tap. Listening for a double
            // tap there held every closing tap back by the double-tap timeout, and the keys going
            // first meant a second tap; both read as the overlay lagging behind the finger.
            doubleTapEnabled =
              !riseWithKeyboard &&
                gestureBindings[HomeGesture.DoubleTap]?.action?.let { it != GestureAction.Nothing }
                  ?: false,
            tapPutsAwayKeysFirst = !riseWithKeyboard,
          )

          TutorialOverlay(
            currentStep = currentOnboardingStep,
            bottomPadding = bottomPadding,
            separateShade = separateShade,
            onSkip = { scope.launch { onboardingManager.skipAll() } },
          )

          if (showDefaultLauncherDialog) {
            AlertDialog(
              onDismissRequest = {
                app.setAskedDefaultLauncher()
                showDefaultLauncherDialog = false
              },
              title = { Text("Set as Default Launcher?") },
              text = { Text("Would you like to use SearchLauncher as your home screen?") },
              confirmButton = {
                Button(
                  onClick = {
                    app.setAskedDefaultLauncher()
                    showDefaultLauncherDialog = false
                    val intent = Intent(android.provider.Settings.ACTION_HOME_SETTINGS)
                    context.startActivity(intent)
                  }
                ) {
                  Text("Yes")
                }
              },
              dismissButton = {
                TextButton(
                  onClick = {
                    app.setAskedDefaultLauncher()
                    showDefaultLauncherDialog = false
                  }
                ) {
                  Text("Not now")
                }
              },
            )
          } else if (showDefaultBrowserDialog) {
            AlertDialog(
              onDismissRequest = {
                app.setAskedDefaultBrowser()
                showDefaultBrowserDialog = false
              },
              title = { Text("Open links in SearchLauncher") },
              text = {
                Text(
                  "Set SearchLauncher as your default browser to open links from other apps " +
                    "in your tabs. Find those tabs again from your home screen search."
                )
              },
              confirmButton = {
                Button(
                  onClick = {
                    app.setAskedDefaultBrowser()
                    showDefaultBrowserDialog = false
                    com.searchlauncher.app.util.CustomActionHandler.handleAction(
                      context,
                      Intent("com.searchlauncher.action.SET_DEFAULT_BROWSER"),
                    )
                  }
                ) {
                  Text("Set as default browser")
                }
              },
              dismissButton = {
                TextButton(
                  onClick = {
                    app.setAskedDefaultBrowser()
                    showDefaultBrowserDialog = false
                  }
                ) {
                  Text("Not now")
                }
              },
            )
          } else if (showConsentDialog) {
            ConsentDialog(
              onChoicesSaved = { allowAutocompleteSuggestions, allowCrashReporting ->
                app.setConsent(allowCrashReporting)
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.SEARCH_SHORTCUTS_ENABLED] =
                      allowAutocompleteSuggestions
                  }
                }
                showConsentDialog = false
              },
              onViewPrivacyPolicy = { showPrivacyPolicy = true },
            )
          }

          if (showPrivacyPolicy) {
            PrivacyPolicyDialog(
              onDismiss = { showPrivacyPolicy = false },
              policyText = loadPrivacyPolicyText(context),
            )
          }
        }
      }

      if (tabSwipeEnabled) {
        // Measured here rather than inside the preview, which is only composed while the browser is
        // not. The browser's position is one screen minus this, so a placeholder width put it at
        // roughly zero — covering everything in the page's own colour for the few frames before the
        // real width arrived, which is the black flash at the start of the swipe. This box is
        // composed either way, so the width is known before anything needs it.
        Box(
          modifier =
            Modifier.fillMaxSize().onSizeChanged {
              browserTabSwipe.viewportWidthPx = it.width.coerceAtLeast(1)
              browserTabSwipe.viewportHeightPx = it.height.coerceAtLeast(1)
            }
        )
        // The tab's page as it was last left, sliding in under the finger. The real page arrives
        // in a window of its own the moment the movement lands on it — see [slideBrowserIn] — so
        // this is the whole of the browser the launcher ever draws, and no WebView is built here.
        BrowserTabSwipePreview(
          state = browserTabSwipe,
          chromeHeight = with(density) { chromeBarHeightPx.toDp() },
        )
      }

      // Above the wallpaper but below the chrome bar, which keeps working while the strip is up —
      // exactly how the overview sits in the browser.
      if (tabsOverviewRendered) {
        // Null once every tab is gone, which the strip renders as its empty state.
        val tabs = overviewTabs
        // Cards are sized for the browser's content area, not the launcher's, so a preview here
        // is the same shape as the one the tab will open into.
        val statusBarTopPx = WindowInsets.statusBars.getTop(density)
        val browserChromePx =
          WindowInsets.navigationBars.getBottom(density) +
            chromeBarHeightPx +
            with(density) { 12.dp.roundToPx() }
        val bottomInset = bottomPadding + with(density) { bottomSectionHeightPx.toDp() } + 12.dp
        BrowserTabsOverviewLayer(
          tabs = tabs?.items.orEmpty(),
          activeIndex = tabs?.activeIndex ?: 0,
          progress = { tabsOverviewProgress },
          // Not quite opaque: the wallpaper stays faintly visible, so the overview reads as a
          // layer over the home screen rather than as another app.
          scrimColor = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
          contentColor = MaterialTheme.colorScheme.onBackground,
          cardWidth =
            with(density) { (browserTabSwipe.viewportWidthPx * TAB_CARD_WIDTH_FRACTION).toDp() },
          previewAspectRatio =
            browserTabSwipe.viewportWidthPx.toFloat() /
              (browserTabSwipe.viewportHeightPx - statusBarTopPx - browserChromePx).coerceAtLeast(
                1
              ),
          // The launcher's bar sits above the keyboard reserve, leaving the strip less room than
          // it has in the browser.
          maxPreviewHeight =
            with(density) { browserTabSwipe.viewportHeightPx.toDp() } -
              bottomInset -
              with(density) { statusBarTopPx.toDp() } -
              TAB_STRIP_LABEL_HEIGHT,
          bottomInset = bottomInset,
          // The rect the browser will draw the page into, not the launcher's own layout: the card
          // is growing towards the browser, so it should arrive already the right shape.
          expandTarget =
            Rect(
              left = 0f,
              top = statusBarTopPx.toFloat(),
              right = browserTabSwipe.viewportWidthPx.toFloat(),
              bottom = (browserTabSwipe.viewportHeightPx - browserChromePx).toFloat(),
            ),
          onDismiss = { tabsOverviewOpen = false },
          onSelectStart = ::prepareBrowserForOverviewTab,
          onSelect = { revealBrowserFromOverview() },
          onCloseTab = ::closeBrowserTab,
          onCloseAll = ::forgetAllTabs,
        )
      }

      if (showBackgroundMenu) {
        DropdownMenu(
          expanded = showBackgroundMenu,
          onDismissRequest = { showBackgroundMenu = false },
          offset =
            androidx.compose.ui.unit.DpOffset(
              x = with(LocalDensity.current) { menuOffset.x.toDp() },
              y = with(LocalDensity.current) { menuOffset.y.toDp() },
            ),
        ) {
          DropdownMenuItem(
            text = { Text("Add Wallpapers") },
            onClick = {
              showBackgroundMenu = false
              launcher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
          )
          if (currentWallpaperUri != null) {
            DropdownMenuItem(
              text = { Text("Remove Current Wallpaper") },
              onClick = {
                showBackgroundMenu = false
                currentWallpaperUri?.let { uri ->
                  scope.launch { app.wallpaperRepository.removeWallpaper(uri) }
                }
              },
              leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            )
          }
          if (homeWidgetsEnabled(context)) {
            DropdownMenuItem(
              text = { Text("Add Widget") },
              onClick = {
                showBackgroundMenu = false
                onAddWidget()
              },
              // Not the plain Add the wallpaper entry uses — two identical plus icons in one menu
              // would say nothing about which is which.
              leadingIcon = { Icon(Icons.Default.Widgets, contentDescription = null) },
            )
            DropdownMenuItem(
              text = { Text(if (widgetsLocked) "Unlock Widgets" else "Lock Widgets") },
              onClick = {
                showBackgroundMenu = false
                val newState = !widgetsLocked
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.LOCK_WIDGETS] = newState
                  }
                }
              },
              leadingIcon = {
                Icon(
                  if (widgetsLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                  contentDescription = null,
                )
              },
            )
          }
          val widgets by app.widgetRepository.widgets.collectAsState(initial = emptyList())
          if (homeWidgetsEnabled(context) && showWidgetsSetting && widgets.isNotEmpty()) {
            DropdownMenuItem(
              text = { Text("Clear Widgets") },
              onClick = {
                showBackgroundMenu = false
                val idsToClear = widgets.map { it.id } // Copy list of IDs
                scope.launch {
                  // Remove from Repo
                  app.widgetRepository.clearAllWidgets()

                  // Remove from Host
                  val activity = context as? com.searchlauncher.app.ui.MainActivity
                  activity?.let { act ->
                    idsToClear.forEach { id -> act.appWidgetHost.deleteAppWidgetId(id) }
                  }
                  Toast.makeText(context, "Widgets cleared", Toast.LENGTH_SHORT).show()
                }
              },
              leadingIcon = { Icon(imageVector = Icons.Default.Delete, contentDescription = null) },
            )
          }
        }
      }

      if (!inPip && !(openingTab && tabsOverviewRendered)) {
        Column(
          modifier =
            Modifier.fillMaxSize()
              .then(homeSwipeOffset)
              .then(keyboardEntranceOffset)
              .then(keyboardRevealOffset)
              .then(
                if (useBuiltInKeyboard) {
                  Modifier.navigationBarsPadding()
                    .padding(bottom = if (keyboardLaidOut) builtInKeyboardHeight else 0.dp)
                } else Modifier.padding(bottom = bottomPadding)
              )
              .statusBarsPadding()
              .padding(top = 16.dp, bottom = 12.dp),
          verticalArrangement = Arrangement.Bottom,
        ) {
          // Keep the empty list measured so the first query is an insertion too.
          // An unplaced empty panel neither paints nor intercepts wallpaper gestures.
          run {
            val resultsColor = MaterialTheme.colorScheme.surface
            val resultsContentColor = MaterialTheme.colorScheme.onSurface
            val resultsColorScheme = MaterialTheme.colorScheme
            MaterialTheme(colorScheme = resultsColorScheme) {
              Surface(
                modifier =
                  Modifier.fillMaxWidth()
                    .contentMaxWidth()
                    .weight(1f)
                    .layout { measurable, constraints ->
                      val placeable = measurable.measure(constraints)
                      layout(placeable.width, placeable.height) {
                        if (searchResults.isNotEmpty()) placeable.place(0, 0)
                      }
                    }
                    .padding(horizontal = 16.dp)
                    .onGloballyPositioned { resultsBoundsInRoot = it.boundsInRoot() }
                    .clickable(
                      indication = null,
                      interactionSource = remember { MutableInteractionSource() },
                    ) {},
                shape = RoundedCornerShape(16.dp),
                // Frosted glass: the same see-through tint as the search bar, over the blurred
                // photo that the wallpaper draws behind this panel.
                color =
                  if (seeThroughKeys)
                    MaterialTheme.colorScheme
                      .surfaceColorAtElevation(2.dp)
                      .copy(alpha = searchBarOpacity)
                  else resultsColor,
                contentColor = resultsContentColor,
                tonalElevation = if (chromeBarColor != null || seeThroughKeys) 0.dp else 2.dp,
                shadowElevation = if (chromeBarColor != null) 8.dp else 0.dp,
              ) {
                if (isLoading) {
                  Box(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center,
                  ) {
                    CircularProgressIndicator()
                  }
                } else {
                  LazyColumn(
                    modifier =
                      Modifier.fillMaxSize()
                        // Match the highlight's 4.dp side inset and keep animated rows out
                        // of the bottom gutter. Content padding alone does not clip placement.
                        .padding(bottom = 4.dp)
                        .clipToBounds()
                        .onSizeChanged { publishDockMeasurement(2, it.height) }
                        .pointerInput(Unit) {
                          awaitEachGesture {
                            awaitFirstDown(
                              requireUnconsumed = false,
                              pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                            )
                            resultTouchSequence++
                          }
                        },
                    state = listState,
                    reverseLayout = true,
                    contentPadding =
                      PaddingValues(
                        bottom = 0.dp,
                        top =
                          with(density) {
                            val lastHeight =
                              resultLastRowHeightPx.takeIf { it > 0 } ?: 64.dp.roundToPx()
                            (resultViewportHeightPx - lastHeight)
                              .coerceAtLeast(8.dp.roundToPx())
                              .toDp()
                          },
                      ),
                  ) {
                    itemsIndexed(searchResults, key = { _, item -> item.stableListKey }) {
                      index,
                      result ->
                      SearchResultItem(
                        // Stable identity lets Compose move surviving rows rather than replay
                        // their entrance on each query. Placement animation excludes scroll deltas.
                        modifier =
                          Modifier.drawWithContent {
                              if (index == 0)
                                traceSection("SL:SearchScreen.drawFirstResult") { drawContent() }
                              else drawContent()
                            }
                            .zIndex(if (index == keyboardSelectedIndex) 1f else 0f)
                            .then(
                              if (index == keyboardSelectedIndex)
                                Modifier.background(
                                  when {
                                    chromeBarColor != null -> resultsColor
                                    // The row's own veil marks it; a background here would be
                                    // a solid frame in see-through results.
                                    seeThroughKeys -> Color.Transparent
                                    else -> MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
                                  }
                                )
                              else Modifier
                            )
                            .animateItem(
                              // The actionable first match must be readable on its first frame.
                              // Keep the quick stagger for the remaining rows.
                              fadeInSpec =
                                if (index == 0) null
                                else
                                  tween(
                                    durationMillis = 100,
                                    delayMillis = (index * 12).coerceAtMost(48),
                                  ),
                              placementSpec = tween(durationMillis = 140),
                              // No fade-out. LazyColumn draws a fading row from a cached layer
                              // on top of the list, and while typing fast that layer could stay
                              // at full opacity, leaving the previous query's rows drawn over the
                              // new ones. A row that no longer matches should vanish at once.
                              fadeOutSpec = null,
                            ),
                        result = result,
                        highlighted = index == keyboardSelectedIndex,
                        seeThrough = seeThroughKeys,
                        isFavorite =
                          isDisplayedAsFavorite(
                            result,
                            favorites,
                            favoriteIds,
                            treatFavoritedSitesAsApps,
                          ),
                        actions = menuActionsFor(result, index),
                        shortcutKey = shortcutKeyFor(result),
                        onClick = {
                          if (result is SearchResult.SearchIntent) {
                            // Shared with Enter, so tapping and pressing Enter on a shortcut agree.
                            if (searchIntentRunsQuery(result, query, isFallbackMode)) {
                              // Perform Search
                              val shortcut =
                                app.searchShortcutRepository.items.value
                                  .filterIsInstance<com.searchlauncher.app.data.SearchShortcut>()
                                  .find { it.alias == result.trigger }

                              if (shortcut != null) {
                                launchShortcutSearch(
                                  context = context,
                                  searchRepository = searchRepository,
                                  shortcut = shortcut,
                                  result = result,
                                  query = query,
                                  privateWebResults = privateWebResults,
                                  wasFirstResult = index == 0,
                                  openInBrowser = { openInBrowser(it) },
                                  onDismiss = onDismiss,
                                )
                              }
                            } else {
                              // Enter sub-search mode (append trigger)
                              onQueryChange(result.trigger + " ")
                            }
                          } else {
                            if (
                              result is SearchResult.Content &&
                                result.deepLink?.startsWith(
                                  "intent:#Intent;action=com.searchlauncher.action.CREATE_SNIPPET"
                                ) == true
                            ) {
                              snippetEditMode = false
                              snippetInitialContent =
                                Regex("S\\.content=([^;]*)")
                                  .find(result.deepLink)
                                  ?.groupValues
                                  ?.get(1)
                                  ?.let { Uri.decode(it) } ?: ""
                              showSnippetDialog = true
                            } else {
                              launchResultPreferringPrivateBrowser(
                                context = context,
                                result = result,
                                query = query,
                                searchShortcuts = searchShortcuts,
                                privateWebResults = privateWebResults,
                                resultLauncher = resultLauncher,
                                wasFirstResult = index == 0,
                              )
                              val keepSearchOpen =
                                result is SearchResult.Content &&
                                  (result.deepLink ==
                                    "intent:#Intent;action=com.searchlauncher.action.APPEND_SPACE;end" ||
                                    result.deepLink ==
                                      "intent:#Intent;action=com.searchlauncher.action.ADD_WIDGET;end")
                              if (keepSearchOpen) {
                                // Do nothing (keep search open)
                              } else {
                                onDismiss()
                              }
                            }
                          }
                        },
                      )
                    }
                  }
                }
              }
            }

            Spacer(modifier = Modifier.height(4.dp))
          }

          // Measure favorites and chrome together so widgets clear multi-row favorites.
          Column(
            modifier =
              Modifier.contentMaxWidth().onSizeChanged { publishDockMeasurement(0, it.height) }
          ) {
            if (showingSearchOptions || favorites.isNotEmpty() || historyItems.isNotEmpty()) {
              Column(
                modifier =
                  Modifier.contentMaxWidth().onSizeChanged { publishDockMeasurement(1, it.height) }
              ) {
                favoritesTransition.AnimatedContent(
                  contentAlignment = Alignment.BottomCenter,
                  transitionSpec = {
                    val direction = if (targetState) 1 else -1
                    ((fadeIn(tween(140)) +
                        slideInVertically(tween(140)) {
                          direction * with(density) { 6.dp.roundToPx() }
                        }) togetherWith
                        (fadeOut(tween(90)) +
                          slideOutVertically(tween(90)) {
                            -direction * with(density) { 6.dp.roundToPx() }
                          }))
                      .using(SizeTransform { _, _ -> tween(160) })
                  },
                ) { showOptions ->
                  if (showOptions) {
                    SearchShortcutStrip(
                      entries = searchOptionBar,
                      results = searchOptionResults,
                      minIconSizeSetting = minIconSizeSetting,
                      onLaunch = { result ->
                        val intent = result as? SearchResult.SearchIntent
                        val shortcut =
                          searchShortcuts.find { it.id == result.id || it.alias == intent?.trigger }
                        val term = SearchOptions.searchTerm(query, searchShortcuts)
                        if (shortcut != null && intent != null && term.isNotBlank()) {
                          launchShortcutSearch(
                            context = context,
                            searchRepository = searchRepository,
                            shortcut = shortcut,
                            result = intent,
                            query = term,
                            privateWebResults = privateWebResults,
                            wasFirstResult = false,
                            openInBrowser = { openInBrowser(it) },
                            onDismiss = onDismiss,
                          )
                        } else if (intent != null) {
                          searchRepository.reportUsageAsync(intent.namespace, intent.id)
                          onQueryChange(intent.trigger + " ")
                        }
                      },
                      onOpenSettings = onOpenShortcutSettings,
                      // The same menu the results list offers, so long-pressing an option here and
                      // long-pressing it in the results are the same gesture with the same answer.
                      // Only pinning differs: in this row "favourite" means the search-options bar,
                      // not the app favourites, and it must not clear the query it is searching.
                      menuActions = { result ->
                        menuActionsFor(result, -1)
                          .copy(
                            onToggleFavorite = {
                              app.favoritesRepository.toggleSearchOption(result)
                            }
                          )
                      },
                      isItemFavorite = { result ->
                        SearchOptions.normalizeId(result.id) in searchOptionFavoriteIds
                      },
                    )
                  } else if (favoritesMaxRows != 0) {
                    // Rows set to 0 hides the favorites bar on home altogether.
                    Column {
                      if (showUsagePill && historyLimit != 0) {
                        MostUsedAppsPill(
                          onClick = { openUsageAccessSettings(context) },
                          onDismiss = { app.recentsSeeder.dismissUsagePill() },
                        )
                      }
                      FavoritesRow(
                        favorites = displayedFavorites,
                        history = historyItems,
                        historyLimit = historyLimit,
                        minIconSizeSetting = minIconSizeSetting,
                        maxRows = favoritesMaxRowsForBar(false, favoritesMaxRows),
                        onLaunch = { result ->
                          if (result is SearchResult.SearchIntent) {
                            searchRepository.reportUsageAsync(result.namespace, result.id)
                            onQueryChange(result.trigger + " ")
                          } else {
                            resultLauncher.launch(result, reportUsage = true)
                            onDismiss()
                          }
                        },
                        onToggleFavorite = { result ->
                          scope.launch {
                            searchRepository.pinOrUnpinFavorite(result, treatFavoritedSitesAsApps)
                            onboardingManager.markStepComplete(OnboardingStep.AddFavorite)
                          }
                        },
                        isItemFavorite = { result ->
                          isDisplayedAsFavorite(
                            result,
                            favorites,
                            favoriteIds,
                            treatFavoritedSitesAsApps,
                          )
                        },
                        onReorder = { newOrder ->
                          app.favoritesRepository.updateOrder(newOrder)
                          scope.launch {
                            onboardingManager.markStepComplete(OnboardingStep.ReorderFavorites)
                          }
                        },
                        onCapacityChanged = { limit ->
                          searchRepository.updateObservedHistoryLimit(limit)
                        },
                        // The same menu the results list offers, so long-pressing an app here and
                        // long-pressing it in the results are the same gesture with the same
                        // answer.
                        menuActions = { result -> menuActionsFor(result, -1) },
                      )
                    }
                  }
                }
                Spacer(modifier = Modifier.height(2.dp))
              }
            }

            SearchChromeBar(
              isIndexing = isIndexing,
              onBarBoundsInRoot = { chromeBarBoundsInRoot = it },
              modifier =
                Modifier.onSizeChanged { chromeBarHeightPx = it.height }
                  .browserTabSwipe(
                    state = browserTabSwipe,
                    enabled = tabSwipeEnabled,
                    tabsOverviewOpen = tabsOverviewOpen,
                    // The same swipe up as anywhere else on the home screen; the tab counter in the
                    // bar opens the tabs overview.
                    onSwipeUp = { performHomeGesture(HomeGesture.SwipeUp) },
                    onCloseTabsOverview = { tabsOverviewOpen = false },
                    onCommitLastTab = ::retractKeyboardForTab,
                    // The preview has finished travelling and is standing where the page belongs;
                    // the tab's own window opens onto it without a transition of its own.
                    onOpenLastTab = { BrowserTabTasks.openNewestTab(context) },
                  ),
              // Tonal elevation only tints the exact surface color, so the tint is applied here
              // before the alpha; the user's opacity only reaches the background, never the text.
              // As a browser overlay the bar stays solid: a page behind it would be unreadable.
              color =
                MaterialTheme.colorScheme
                  .surfaceColorAtElevation(3.dp)
                  .copy(alpha = if (chromeBarColor != null) 1f else searchBarOpacity),
              tonalElevation = 0.dp,
              contentColor = MaterialTheme.colorScheme.onSurface,
              // As a browser overlay the bar floats over the page, which may be the exact same
              // color — a shadow keeps it readable as its own layer.
              shadowElevation = if (chromeBarColor != null) 8.dp else 0.dp,
            ) {
              if (activeShortcut != null) {
                ShortcutSearchPill(
                  activeShortcut,
                  Modifier.padding(end = 8.dp)
                    .onGloballyPositioned { searchPillBounds = it.boundsInRoot() }
                    .graphicsLayer { alpha = if (flyingShortcut != null) 0f else 1f },
                )
              }

              androidx.compose.ui.platform.InterceptPlatformTextInput(
                interceptor = { request, next ->
                  if (useBuiltInKeyboard) kotlinx.coroutines.awaitCancellation()
                  else next.startInputMethod(request)
                }
              ) {
                BasicTextField(
                  value = textFieldValue,
                  onValueChange = ::updateSearchField,
                  singleLine = true,
                  modifier =
                    Modifier.weight(1f)
                      .focusRequester(focusRequester)
                      .onFocusChanged { state ->
                        if (state.isFocused && shouldShowKeyboard.value && !useBuiltInKeyboard) {
                          Ime.show(view)
                        }
                      }
                      .onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        when {
                          KeyShortcuts.matches(native, android.view.KeyEvent.KEYCODE_ENTER) ||
                            KeyShortcuts.matches(
                              native,
                              android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
                            ) -> {
                            submitSearch()
                            true
                          }
                          query.isNotEmpty() &&
                            KeyShortcuts.matches(
                              native,
                              android.view.KeyEvent.KEYCODE_TAB,
                              shift = true,
                            ) -> {
                            cycleSelectedEngine(-1)
                            true
                          }
                          query.isNotEmpty() &&
                            KeyShortcuts.matches(native, android.view.KeyEvent.KEYCODE_TAB) -> {
                            cycleSelectedEngine(1)
                            true
                          }
                          else -> false
                        }
                      }
                      .onKeyEvent { event ->
                        if (
                          event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DEL &&
                            displayQuery.isEmpty() &&
                            activeShortcut != null
                        ) {
                          onQueryChange("")
                          true
                        } else {
                          false
                        }
                      },
                  textStyle =
                    LocalTextStyle.current.copy(
                      fontSize = 16.sp,
                      color = LocalContentColor.current,
                    ),
                  // Autocorrect off keeps the query literal: package names, commands and URL
                  // fragments
                  // are not dictionary words, and a silent rewrite is harder to notice than a typo.
                  keyboardOptions =
                    KeyboardOptions(
                      imeAction = ImeAction.Go,
                      autoCorrectEnabled = autocorrectEnabled,
                    ),
                  keyboardActions = KeyboardActions(onGo = { submitSearch() }),
                  cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                  interactionSource = searchFieldInteractionSource,
                  decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                      if (displayQuery.isEmpty() && activeShortcut == null) {
                        if (isListening) {
                          Text(
                            text = "Listening...",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                          )
                        } else {
                          AnimatedContent(
                            targetState = currentHint,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "HintAnimation",
                          ) { targetHint ->
                            Text(
                              text = targetHint,
                              color = LocalContentColor.current.copy(alpha = 0.72f),
                              fontSize = 16.sp,
                              maxLines = 1,
                              overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                          }
                        }
                      }
                      innerTextField()
                    }
                  },
                )
              }

              if (query.isNotEmpty()) {
                IconButton(
                  onClick = { onQueryChange("") },
                  modifier = Modifier.size(32.dp).padding(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = LocalContentColor.current,
                  )
                }
              } else {
                // First, because it is the one that comes and goes: only once the browser has tabs
                // to
                // show. Unlike in the browser, where there is always at least one, a launcher that
                // has
                // never opened a page has nothing to count. Sitting between the other two, it
                // shoved
                // the mic sideways the moment a tab appeared, so the two buttons that are always
                // there
                // never settled anywhere. Leading the row, it grows away from them instead.
                if (tabSwipeEnabled && openTabCount > 0) {
                  BrowserTabsButton(
                    tabCount = openTabCount,
                    onClick = {
                      if (tabsOverviewOpen) tabsOverviewOpen = false else openTabsOverview()
                    },
                  )
                }

                IconButton(
                  onClick = startOrStopVoiceSearch,
                  modifier = Modifier.size(32.dp).padding(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Voice Search",
                    tint =
                      if (isListening) MaterialTheme.colorScheme.primary
                      else LocalContentColor.current,
                  )
                }

                if (onOpenBrowserContext != null) {
                  IconButton(
                    onClick = onOpenBrowserContext,
                    modifier = Modifier.size(32.dp).padding(4.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Default.MoreVert,
                      contentDescription = "Browser menu",
                      tint = LocalContentColor.current,
                    )
                  }
                } else {
                  IconButton(
                    onClick = {
                      scope.launch {
                        onboardingManager.markStepComplete(OnboardingStep.OpenSettings)
                      }
                      onOpenSettings()
                    },
                    modifier = Modifier.size(32.dp).padding(4.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Default.Settings,
                      contentDescription = "Settings",
                      tint = LocalContentColor.current,
                    )
                  }
                }
              }
            }
          }
        }
      }
      // Edge-to-edge windows otherwise reveal the wallpaper beneath the OS navigation controls.
      com.searchlauncher.app.ui.browser.SwipeNavigationBar(
        modifier = Modifier.align(Alignment.BottomCenter),
        manageWindow = browserTabSwipeEnabled && isActive,
      ) {
        // Frosted glass draws this strip in the wallpaper, as part of the keyboard's glass.
        val resting =
          when {
            frostedGlass -> searchColors.surface.copy(alpha = 0f)
            seeThroughKeys -> searchColors.surface.copy(alpha = searchBarOpacity)
            else -> searchColors.surface
          }
        val destination = browserTabSwipe.tab?.let { Color(it.frameColorArgb) } ?: resting
        androidx.compose.ui.graphics.lerp(
          resting,
          destination,
          (browserTabSwipe.offsetPx / browserTabSwipe.viewportWidthPx.coerceAtLeast(1)).coerceIn(
            0f,
            1f,
          ),
        )
      }
      if (keyboardLaidOut) {
        MaterialTheme(colorScheme = searchColors) {
          com.searchlauncher.app.ui.components.HomeSearchKeyboard(
            modifier =
              Modifier.align(Alignment.BottomCenter)
                .then(homeSwipeOffset)
                .then(keyboardEntranceOffset)
                .navigationBarsPadding()
                .fillMaxWidth()
                .height(builtInKeyboardHeight)
                // The keys slide out of their own box, so they go under the line above the
                // system's navigation buttons rather than over the buttons.
                .then(if (keyboardShowsOnTap) Modifier.clipToBounds() else Modifier)
                .then(keyboardRevealOffset)
                .onGloballyPositioned { keyboardBoundsInRoot = it.boundsInRoot() },
            // Frosted glass draws the keyboard's tint in the wallpaper, under the navigation bar
            // too, so the keyboard itself stays clear.
            keyOpacity = if (seeThroughKeys) searchBarOpacity else 1f,
            backgroundColor =
              when {
                frostedGlass -> Color.Transparent
                seeThroughKeys -> searchColors.surface.copy(alpha = searchBarOpacity)
                else -> null
              },
            numberRow = keyboardNumberRow,
            onText = {
              if (
                it == " " &&
                  pendingSpaceShortcut != null &&
                  spacePillBounds[pressedSpaceHalf] != null
              ) {
                flightSource = spacePillBounds[pressedSpaceHalf]
                searchPillBounds = null
                flyingShortcut = pendingSpaceShortcut
              }
              updateSearchField(textFieldValue.insertKeyboardText(it))
            },
            onBackspace = {
              if (displayQuery.isEmpty() && activeShortcut != null) onQueryChange("")
              else updateSearchField(textFieldValue.deleteKeyboardText())
            },
            onGo = ::submitSearch,
            // Nothing typed means Go has nothing to open: it becomes hold-to-speak. It stays so
            // while held, though the words that come in fill the query.
            voiceInput =
              if (query.isEmpty() || voiceHold)
                com.searchlauncher.app.ui.components.KeyboardVoiceInput(
                  listening = voiceHold && isListening,
                  level = { voiceLevel.floatValue },
                  onStart = startVoiceHold,
                  onStop = stopVoiceHold,
                )
              else null,
            onHomeSwipe =
              if (keyboardGesturesEnabled && query.isEmpty() && onOpenBrowserContext == null) {
                { swipe ->
                  performHomeGesture(
                    when (swipe) {
                      com.searchlauncher.app.ui.components.KeyboardHomeSwipe.Up ->
                        HomeGesture.SwipeUp
                      com.searchlauncher.app.ui.components.KeyboardHomeSwipe.DownLeft ->
                        HomeGesture.SwipeDownLeft
                      com.searchlauncher.app.ui.components.KeyboardHomeSwipe.DownRight ->
                        HomeGesture.SwipeDownRight
                      com.searchlauncher.app.ui.components.KeyboardHomeSwipe.Left ->
                        HomeGesture.SwipeLeft
                      com.searchlauncher.app.ui.components.KeyboardHomeSwipe.Right ->
                        HomeGesture.SwipeRight
                    }
                  )
                }
              } else null,
            gesturesEnabled = keyboardGesturesEnabled && query.isNotEmpty(),
            onMoveCursor = { textFieldValue = textFieldValue.moveKeyboardCursor(it) },
            cancelMomentumKey = resultTouchSequence,
            onKeyboardTouch = {
              // Stop a direct-touch fling before keyboard deltas can move the same list.
              scope.launch(start = CoroutineStart.UNDISPATCHED) { listState.stopScroll() }
            },
            onResultSwipeStart = { selectedEngineId = null },
            onResultFling = { velocity ->
              // Participate in the list scroll mutex, so a new touch cancels this fling natively.
              listState.scroll { with(resultFlingBehavior) { performFling(velocity) } }
            },
            onScrollResults = { pixels -> listState.dispatchRawDelta(pixels) },
            shortcutHints = if (query.isEmpty()) keyboardShortcutHints else emptyMap(),
            spaceShortcutLabel = pendingSpaceShortcut?.let { it.shortLabel ?: it.description },
            onSpaceShortcutPressed = { pressedSpaceHalf = it },
            spaceShortcutContent =
              pendingSpaceShortcut?.let { shortcut ->
                { half ->
                  ShortcutSearchPill(
                    shortcut,
                    Modifier.onGloballyPositioned { spacePillBounds[half] = it.boundsInRoot() },
                  )
                }
              },
            goTarget = {
              val selectedSearchResult =
                searchResults.getOrNull(keyboardSelectedIndex) ?: searchResults.firstOrNull()
              var selectedResultIcon by
                remember(
                  selectedSearchResult?.id,
                  selectedSearchResult?.namespace,
                  selectedSearchResult?.icon,
                ) {
                  mutableStateOf(selectedSearchResult?.icon)
                }
              LaunchedEffect(selectedSearchResult, useBuiltInKeyboard) {
                if (useBuiltInKeyboard && selectedResultIcon == null) {
                  selectedSearchResult?.let { selectedResultIcon = searchRepository.loadIcon(it) }
                }
              }

              com.searchlauncher.app.ui.components.KeyboardGoTarget(
                icon =
                  rememberThemedIconBitmap(
                    selectedResultIcon,
                    (selectedSearchResult as? SearchResult.App)?.packageName,
                    (selectedSearchResult as? SearchResult.App)?.componentName,
                  ),
                description =
                  selectedSearchResult?.let { "Go: ${it.title}" } ?: "Go: open search result",
              )
            },
          )
        }
      }
      flyingShortcut?.let { shortcut ->
        val source = flightSource
        val target = searchPillBounds ?: source
        val origin = rootPillBounds
        if (source != null && target != null && origin != null) {
          ShortcutSearchPill(
            shortcut,
            Modifier.graphicsLayer {
              val progress = pillFlight.value
              translationX = source.left + (target.left - source.left) * progress - origin.left
              translationY = source.top + (target.top - source.top) * progress - origin.top
            },
          )
        }
      }
    }
  }

  bookmarkDialogTarget?.let { target ->
    BookmarkDialog(
      initialTitle = target.title,
      url = target.url,
      isEditMode = target.isEditMode,
      onDismiss = { bookmarkDialogTarget = null },
      onConfirm = { title ->
        bookmarkDialogTarget = null
        scope.launch {
          val saved = searchRepository.saveBookmark(target.url, title)
          if (saved) {
            target.replacesHistoryId?.let { searchRepository.removeBookmark(it, "web_bookmarks") }
            resultsRefreshTick++
          }
          Toast.makeText(
              context,
              if (saved) "Bookmark saved" else "Could not save bookmark",
              Toast.LENGTH_SHORT,
            )
            .show()
        }
      },
    )
  }

  if (showSnippetDialog) {
    SnippetDialog(
      initialAlias =
        if (snippetEditMode && snippetItemToEdit != null) snippetItemToEdit!!.alias else "",
      initialContent =
        if (snippetEditMode && snippetItemToEdit != null) snippetItemToEdit!!.content
        else snippetInitialContent,
      isEditMode = snippetEditMode,
      onDismiss = { showSnippetDialog = false },
      onConfirm = { alias, content ->
        val previousAlias = snippetItemToEdit?.alias.takeIf { snippetEditMode }
        scope.launch(Dispatchers.IO) {
          app.searchRepository.saveSnippet(alias, content, previousAlias)
        }
        showSnippetDialog = false
      },
    )
  }

  if (showShortcutDialog) {
    ShortcutDialog(
      shortcut = editingShortcut,
      existingAliases =
        searchShortcuts.map { it.alias } +
          com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts.map { it.alias },
      onDismiss = { showShortcutDialog = false },
      onSave = { newShortcut ->
        scope.launch {
          if (editingShortcut != null) {
            app.searchShortcutRepository.updateShortcut(newShortcut)
          } else {
            app.searchShortcutRepository.addShortcut(newShortcut)
          }
          showShortcutDialog = false
          app.searchRepository.indexCustomShortcuts()
        }
      },
    )
  }

  if (showResetConfirmation != null) {
    AlertDialog(
      onDismissRequest = { showResetConfirmation = null },
      title = { Text("Are you sure?") },
      text = { Text(showResetConfirmation?.first ?: "") },
      confirmButton = {
        TextButton(
          onClick = {
            showResetConfirmation?.second?.invoke()
            showResetConfirmation = null
          }
        ) {
          Text("Confirm", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = { TextButton(onClick = { showResetConfirmation = null }) { Text("Cancel") } },
    )
  }
}

internal fun Drawable.toImageBitmap(): ImageBitmap? {
  try {
    val bitmap =
      if (this is BitmapDrawable) {
        if (this.bitmap != null && !this.bitmap.isRecycled) {
          this.bitmap
        } else {
          null
        }
      } else {
        // Enforce a minimum reasonable size if intrinsic dimensions are missing
        val validWidth = intrinsicWidth.takeIf { it > 0 } ?: 192
        val validHeight = intrinsicHeight.takeIf { it > 0 } ?: 192

        // Ensure we don't end up with a tiny 1x1 bitmap if dimensions were missing
        val width = validWidth
        val height = validHeight

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Use a defensive copy of the drawable to avoid modifying the shared instance from cache
        val drawableToDraw = constantState?.newDrawable()?.mutate() ?: this

        val oldBounds = if (drawableToDraw === this) bounds else null

        drawableToDraw.setBounds(0, 0, canvas.width, canvas.height)
        drawableToDraw.draw(canvas)

        if (oldBounds != null) {
          drawableToDraw.bounds = oldBounds
        }

        bitmap
      }
    return bitmap?.asImageBitmap()
  } catch (e: Exception) {
    return null
  }
}

private val SearchResult.stableListKey: String
  get() = "$namespace/$id"

/** A bookmark being created or re-titled from a search result. */
/**
 * Tells a running browser to close, after its tabs have been dropped from the shared store. A
 * browser activity holds its own reference to that list, so without this it would carry on showing
 * tabs that no longer exist anywhere else. Harmless when no browser is running.
 */
private fun closeBrowserWindow(context: Context) {
  context.sendBroadcast(
    Intent(BrowserActivity.ACTION_CLOSE_BROWSER).setPackage(context.packageName)
  )
}

private fun copyUrlToClipboard(context: Context, url: String) {
  SystemUtils.copyUrlToClipboard(context, url, label = "Page URL")
}

/**
 * The id of the engine [step] places along from [currentId] in [engines], wrapping at both ends so
 * Tab keeps going round the list rather than stopping at YouTube.
 *
 * Null when there is nothing to walk, which leaves the badge on the default.
 */
internal fun cycleSearchEngineId(
  engines: List<SearchShortcut>,
  currentId: String,
  step: Int,
): String? {
  if (engines.isEmpty()) return null
  val here = engines.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
  val size = engines.size
  return engines[((here + step) % size + size) % size].id
}

/**
 * Whether committing [result] (a tap, Enter, or the IME's Go) should run [query] on that search
 * shortcut rather than expand it into a sub-search.
 *
 * It expands only when the query names the shortcut itself: its alias ("g") or part of its title
 * ("goo" for Google). Any other query, such as "atomic.place" with Google scrolled into view, is
 * what the user wants searched. With no other matches ([fallbackMode]) every query is searched.
 */
internal fun searchIntentRunsQuery(
  result: SearchResult.SearchIntent,
  query: String,
  fallbackMode: Boolean,
): Boolean {
  val trimmed = query.trim()
  if (trimmed.isEmpty()) return false
  if (fallbackMode) return true
  return !result.trigger.equals(trimmed, ignoreCase = true) &&
    !result.title.contains(trimmed, ignoreCase = true)
}

/**
 * Opens [url]. A private page gets its own browser activity; an ordinary one goes to
 * [openInBrowser], the browser the launcher hosts itself, so it does not become a task of its own.
 */
private fun openBrowser(
  context: Context,
  url: String,
  private: Boolean,
  openInBrowser: (String) -> Unit,
) {
  if (private) {
    context.startActivity(BrowserActivity.createPrivateIntent(context, url))
  } else {
    openInBrowser(url)
  }
}

private fun launchShortcutSearch(
  context: Context,
  searchRepository: SearchRepository,
  shortcut: SearchShortcut,
  result: SearchResult.SearchIntent,
  query: String,
  privateWebResults: Boolean,
  wasFirstResult: Boolean,
  openInBrowser: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  try {
    val url = shortcut.urlForQuery(query)
    // Web templates are loaded in the in-app browser so they keep working with no extra app.
    // When an installed app can handle the URL (YouTube, Maps, …), prefer it —
    // private browsing stays in the private browser, since the app would not be private.
    val openedInApp =
      !privateWebResults &&
        shortcut.opensInApp &&
        run {
          val appIntent =
            ShortcutLaunch.preferredAppIntent(
              context.packageManager,
              url,
              shortcut.packageName,
              query,
              otherApps = shortcut.iconPackages,
            )
          // Neither the shortcut's own app nor one it is known to search inside: hand the URL to
          // whatever app the user has set to open it, and only fall back to the browser after that.
          listOfNotNull(appIntent, ShortcutLaunch.defaultAppIntent(url)).any { intent ->
            try {
              context.startActivity(intent)
              true
            } catch (_: Exception) {
              false
            }
          }
        }
    if (!openedInApp) {
      // Not every shortcut template is a web URL — market:, spotify: and geo: ones name an app,
      // and the WebView can only answer those with ERR_UNKNOWN_URL_SCHEME.
      if (url.startsWith("http://") || url.startsWith("https://")) {
        openBrowser(context, url, privateWebResults, openInBrowser)
      } else {
        context.startActivity(
          Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
      }
    }
    if (!privateWebResults) {
      searchRepository.reportUsageAsync(result.namespace, result.id, query, wasFirstResult)
      rememberShortcutSearch(context, shortcut, query)
    }
    onDismiss()
  } catch (e: Exception) {
    Toast.makeText(context, "Cannot open: ${result.title}", Toast.LENGTH_SHORT).show()
  }
}

private fun launchResultPreferringPrivateBrowser(
  context: Context,
  result: SearchResult,
  query: String,
  searchShortcuts: List<SearchShortcut>,
  privateWebResults: Boolean,
  resultLauncher: ResultLauncher,
  wasFirstResult: Boolean,
) {
  val privateUrl = if (privateWebResults) webUrlForResult(result, query, searchShortcuts) else null
  if (privateUrl != null) {
    context.startActivity(BrowserActivity.createPrivateIntent(context, privateUrl))
  } else {
    resultLauncher.launch(result, query = query, wasFirstResult = wasFirstResult)
    if (!privateWebResults) {
      ShortcutSearchHistory.searchFor(result, query, searchShortcuts)?.let { (shortcut, term) ->
        rememberShortcutSearch(context, shortcut, term)
      }
    }
  }
}

/**
 * Keeps [term] so typing part of it later offers the same search in the same app. Only shortcuts
 * that fill a search into their template are remembered; the widget picker and fixed links are not
 * searches.
 */
private fun rememberShortcutSearch(context: Context, shortcut: SearchShortcut, term: String) {
  if (!shortcut.urlTemplate.contains("%s")) return
  (context.applicationContext as? com.searchlauncher.app.SearchLauncherApp)
    ?.shortcutSearchHistoryOrNull
    ?.record(shortcut.id, term)
}

private data class BookmarkDialogTarget(
  val url: String,
  val title: String,
  val isEditMode: Boolean,
  /** History entry this bookmark replaces, removed on save so the page isn't listed twice. */
  val replacesHistoryId: String? = null,
)

/**
 * How much deeper the launcher's bottom padding is than the browser chrome's, so that the search
 * overlay comes up on exactly the bar it replaces rather than 8dp above it.
 */
private val BROWSER_CHROME_BAR_OFFSET = 8.dp

private fun webUrlForResult(
  result: SearchResult,
  query: String,
  searchShortcuts: List<com.searchlauncher.app.data.SearchShortcut>,
): String? {
  if (result is SearchResult.Content) {
    return result.deepLink?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
  }

  if (
    result !is SearchResult.SearchIntent ||
      query.isBlank() ||
      result.trigger.equals(query.trim(), ignoreCase = true)
  ) {
    return null
  }

  val shortcut = searchShortcuts.find { it.alias == result.trigger } ?: return null
  // Same as above: only web URLs belong in the private browser; app schemes go to the app.
  return shortcut.urlForQuery(query).takeIf {
    it.startsWith("https://") || it.startsWith("http://")
  }
}

internal fun createDownloadsResult(context: Context, query: String): SearchResult.Content? {
  val term = query.trim().lowercase()
  if (term.isEmpty() || !("downloads".startsWith(term) || term == "files")) return null
  return SearchResult.Content(
    id = "open_downloads",
    namespace = "default_actions",
    title = "Downloads",
    subtitle = "View progress, open files and manage downloads",
    icon = context.getDrawable(android.R.drawable.stat_sys_download_done),
    packageName = context.packageName,
    deepLink = "intent:#Intent;action=com.searchlauncher.action.OPEN_DOWNLOADS;end",
  )
}

private fun createSnippetFallbackResult(context: Context, query: String): SearchResult.Content {
  val encodedContent = Uri.encode(query.trim())
  return SearchResult.Content(
    id = "add_snippet_from_query",
    namespace = "default_actions",
    title = "Add snippet",
    subtitle = "Save \"${query.trim()}\" as a snippet",
    icon = context.getDrawable(android.R.drawable.ic_menu_edit),
    packageName = "com.searchlauncher.app",
    deepLink =
      "intent:#Intent;action=com.searchlauncher.action.CREATE_SNIPPET;S.content=$encodedContent;end",
  )
}

private const val LIVE_SEARCH_RESULT_LIMIT = 16
private const val LIVE_SEARCH_SHORTCUT_LIMIT = 6
private const val FALLBACK_SEARCH_SHORTCUT_LIMIT = 100

// FavoritesRow extracted to components/FavoritesRow.kt

// SnippetDialog extracted to components/SnippetDialog.kt

@Composable
private fun ShortcutSearchPill(
  shortcut: com.searchlauncher.app.data.SearchShortcut,
  modifier: Modifier = Modifier,
) {
  val fallback =
    com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts.find { it.alias == shortcut.alias }
  val label =
    (shortcut.shortLabel ?: fallback?.shortLabel ?: shortcut.description)
      .replace("Search ", "", ignoreCase = true)
      .replace("Ask ", "", ignoreCase = true)
      .trim()
  Surface(
    modifier = modifier,
    color = Color(shortcut.color ?: 0xFF808080),
    shape = RoundedCornerShape(16.dp),
  ) {
    Text(
      label,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      color = Color.White,
      fontSize = 14.sp,
      fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
      maxLines = 1,
    )
  }
}

/** The active empty search action is UI state, independent of index/network completion. */
internal fun prioritizeActiveShortcut(
  results: List<SearchResult>,
  active: SearchResult.Content?,
): List<SearchResult> =
  if (active == null) results
  else listOf(active) + results.filterNot { it.id == active.id && it.namespace == active.namespace }
