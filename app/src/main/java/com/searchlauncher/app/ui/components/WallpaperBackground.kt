package com.searchlauncher.app.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.searchlauncher.app.data.WidgetData
import com.searchlauncher.app.data.WidgetRepository
import com.searchlauncher.app.ui.MainActivity
import com.searchlauncher.app.ui.PreferencesKeys
import com.searchlauncher.app.ui.WidgetHostViewFactory
import com.searchlauncher.app.ui.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Widgets are hosted by [MainActivity]'s [android.appwidget.AppWidgetHost]. The browser's
 * translucent search overlay is a different activity, so drawing them there produced "Widget
 * unavailable" cards for every bound id.
 */
internal fun homeWidgetsEnabled(context: android.content.Context): Boolean = context is MainActivity

/**
 * Long-press on a home widget opens resize / move / delete. That is the wrong outcome when the user
 * is only scrolling a widget whose top edge sits near their thumb, so Settings can lock the layout
 * and this returns false.
 */
internal fun widgetLayoutEditingEnabled(widgetsLocked: Boolean): Boolean = !widgetsLocked

/**
 * Page of the endlessly looping pager that shows [uriString], defaulting to the first image.
 *
 * The loop is centred on the middle of the index space so swiping backwards works from the start.
 */
private fun pageShowing(images: List<Uri>, uriString: String?): Int {
  val startIndex = Int.MAX_VALUE / 2
  val imageIndex = uriString?.let { images.indexOf(Uri.parse(it)) }?.takeIf { it >= 0 } ?: 0
  return startIndex - (startIndex % images.size) + imageIndex
}

/**
 * Page a sideways swipe gesture moves the wallpaper pager to, or null when it should stay put.
 *
 * With a single wallpaper every page shows the same image, so animating would just slide the
 * background onto an identical copy of itself.
 */
internal fun wallpaperSwipeTarget(currentPage: Int, delta: Int, imageCount: Int): Int? {
  if (delta == 0 || imageCount <= 1) return null
  return (currentPage.toLong() + delta).coerceIn(0L, Int.MAX_VALUE - 1L).toInt()
}

/**
 * Part of the wallpaper drawn as frosted glass: blurred, then covered with [tint]. [bounds] are in
 * the wallpaper's own coordinates.
 */
data class FrostedRegion(
  val bounds: Rect,
  val cornerRadiusPx: Float = 0f,
  val tint: Color = Color.Transparent,
)

/** How far frosted glass smears the photo behind it. */
internal val FROSTED_BLUR_RADIUS = 28.dp

/** The widget row starts [topPadding] below the wallpaper origin, before horizontal padding. */
internal fun Modifier.frostWidgets(
  frostedRegions: (() -> List<FrostedRegion>)?,
  topPadding: Dp,
): Modifier {
  if (frostedRegions == null || android.os.Build.VERSION.SDK_INT < 31) return this
  return drawWithCache {
    val offsetY = -topPadding.roundToPx().toFloat()
    val bounds = Rect(Offset.Zero, size)
    val mask = Path()
    for (region in frostedRegions()) {
      val local = region.bounds.translate(0f, offsetY)
      if (local.overlaps(bounds)) {
        mask.addRoundRect(RoundRect(local, CornerRadius(region.cornerRadiusPx)))
      }
    }
    if (mask.isEmpty) return@drawWithCache onDrawWithContent { drawContent() }

    // Record live AppWidgetHostViews once. Clip after blurring so the edges sample the full
    // widget, and exclude the sharp layer underneath even where the blurred pixels are translucent.
    val sharp = obtainGraphicsLayer()
    val blurred = obtainGraphicsLayer()
    val radius = FROSTED_BLUR_RADIUS.toPx()
    blurred.renderEffect = BlurEffect(radius, radius, TileMode.Decal)
    onDrawWithContent {
      sharp.record { this@onDrawWithContent.drawContent() }
      blurred.record { drawLayer(sharp) }
      clipPath(mask, ClipOp.Difference) { drawLayer(sharp) }
      clipPath(mask) { drawLayer(blurred) }
    }
  }
}

@Composable
internal fun WallpaperPager(
  folderImages: List<Uri>,
  lastImageUriString: String?,
  contentModifier: Modifier,
  onPageChanged: (Uri) -> Unit,
  keyboardSwipeRequest: Int,
  pagerState: PagerState =
    rememberPagerState(
      initialPage = remember { pageShowing(folderImages, lastImageUriString) },
      pageCount = { Int.MAX_VALUE },
    ),
  onScrollInProgressChanged: (Boolean) -> Unit = {},
  userSwipeEnabled: Boolean = true,
  frostedRegions: (() -> List<FrostedRegion>)? = null,
) {
  val context = LocalContext.current
  val reportScrolling by androidx.compose.runtime.rememberUpdatedState(onScrollInProgressChanged)
  LaunchedEffect(pagerState) {
    try {
      snapshotFlow { pagerState.isScrollInProgress }.collect { reportScrolling(it) }
    } finally {
      reportScrolling(false)
    }
  }
  var previousKeyboardSwipe by remember { mutableIntStateOf(keyboardSwipeRequest) }
  LaunchedEffect(keyboardSwipeRequest) {
    val delta = keyboardSwipeRequest - previousKeyboardSwipe
    previousKeyboardSwipe = keyboardSwipeRequest
    wallpaperSwipeTarget(pagerState.currentPage, delta, folderImages.size)?.let {
      pagerState.animateScrollToPage(it)
    }
  }

  // Follow the saved URI when something else changes it, such as adding a wallpaper in settings.
  LaunchedEffect(folderImages, lastImageUriString) {
    val targetPage = pageShowing(folderImages, lastImageUriString)
    // Already showing the wanted image: the saved URI is rewritten whenever a page settles, and
    // that must not yank the pager back to the canonical page.
    if (
      !pagerState.isScrollInProgress &&
        pagerState.currentPage % folderImages.size != targetPage % folderImages.size
    ) {
      pagerState.scrollToPage(targetPage)
    }
  }

  val currentOnPageChanged by androidx.compose.runtime.rememberUpdatedState(onPageChanged)

  // currentPage switches at the halfway point, while the wallpaper is still moving. Publishing
  // it then starts theme extraction and schedules a full-screen home-preview capture during the
  // animation's tail. Only publish a settled selection; also ignore saved-URI echoes during a drag.
  LaunchedEffect(pagerState, folderImages) {
    snapshotFlow { if (pagerState.isScrollInProgress) null else pagerState.settledPage }
      .filterNotNull()
      .distinctUntilChanged()
      .collect { page ->
        val currentUri = folderImages[page % folderImages.size]
        currentOnPageChanged(currentUri)

        // Compare against current storage, not the URI captured when this collector started.
        // Returning to that initial wallpaper must also update the theme's source URI (#138).
        persistWallpaperSelection(context.dataStore, currentUri.toString())
      }
  }

  HorizontalPager(
    state = pagerState,
    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
    userScrollEnabled = userSwipeEnabled && folderImages.size > 1,
  ) { page ->
    // Clipped: a blurred reflection spreads past its own edges and would show beside the next
    // picture while it is still off screen.
    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
      AsyncImage(
        model = folderImages[page % folderImages.size],
        contentDescription = null,
        // Cover only the reserved upper area, rather than letterboxing or cropping to the whole
        // screen.
        contentScale = ContentScale.Crop,
        modifier = contentModifier,
      )
      if (frostedRegions != null) {
        // Under the keys the photo carries on as its own reflection, blurred, so the whole picture
        // stays visible above the keyboard and the glass below still matches it.
        val blurPx =
          with(androidx.compose.ui.platform.LocalDensity.current) { FROSTED_BLUR_RADIUS.toPx() }
        AsyncImage(
          model = folderImages[page % folderImages.size],
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier =
            contentModifier.graphicsLayer {
              scaleY = -1f
              transformOrigin = TransformOrigin(0.5f, 1f)
              // RenderEffect blur needs Android 12; older phones get a sharp reflection.
              renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
              // A blur draws past its layer's edges, and Clamp fills that margin with the edge
              // color. Unclipped, that margin landed back over the photo as a flat band above the
              // keys once flipped.
              clip = true
            },
        )
        // A blurred copy of the same picture, shown only where the regions are. The regions stand
        // still on screen while a page slides, so they are moved back by how far this page is from
        // the middle of the pager. Read at draw time: the bar and keys move without recomposing.
        Box(
          modifier =
            Modifier.fillMaxSize().clipToBounds().drawWithContent {
              val regions = frostedRegions()
              if (regions.isEmpty()) return@drawWithContent
              val pageShiftPx =
                ((page - pagerState.currentPage) - pagerState.currentPageOffsetFraction) *
                  size.width
              val path = Path()
              regions.forEach { region ->
                path.addRoundRect(
                  RoundRect(
                    region.bounds.translate(-pageShiftPx, 0f),
                    CornerRadius(region.cornerRadiusPx),
                  )
                )
              }
              clipPath(path) {
                this@drawWithContent.drawContent()
                regions.forEach { region ->
                  if (region.tint.alpha > 0f) {
                    drawRect(
                      region.tint,
                      topLeft = region.bounds.translate(-pageShiftPx, 0f).topLeft,
                      size = region.bounds.size,
                    )
                  }
                }
              }
            }
        ) {
          AsyncImage(
            model = folderImages[page % folderImages.size],
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // RenderEffect blur needs Android 12. Older phones get the sharp photo under the tint.
            modifier = contentModifier.blur(FROSTED_BLUR_RADIUS),
          )
        }
      }
    }
  }
}

@Composable
fun WallpaperBackground(
  showBackgroundImage: Boolean,
  bottomPadding: Dp,
  modifier: Modifier = Modifier,
  folderImages: List<Uri> = emptyList(),
  lastImageUriString: String? = null,
  onLongPress: (Offset) -> Unit = {},
  /** Puts away keys that are up and returns true, so the tap does nothing else. */
  hideKeysOnTap: () -> Boolean = { false },
  onTap: () -> Unit = {},
  onPageChanged: (Uri) -> Unit = {},
  keyboardSwipeRequest: Int = 0,
  onScrollInProgressChanged: (Boolean) -> Unit = {},
  /** A swipe on the background, once per gesture. See [com.searchlauncher.app.ui.HomeGesture]. */
  onGesture: (com.searchlauncher.app.ui.HomeGesture) -> Unit = {},
  /**
   * When true the wallpaper pager follows the finger sideways. When false sideways swipes are
   * reported through [onGesture] instead, because the user gave them another action.
   */
  pagerFollowsSwipes: Boolean = true,
  /**
   * Report a double tap on the background through [onGesture]. Only on when the user gave it an
   * action: listening for a second tap holds every single tap back until the double-tap timeout.
   */
  doubleTapEnabled: Boolean = false,
  /**
   * Whether a tap beside the system keys only puts them away. True on home, where the tap would
   * otherwise toggle the widgets behind the keys. The search overlay passes false: there a tap
   * beside the field means "close", and making it hide the keys first left the field standing over
   * the page until a second tap.
   */
  tapPutsAwayKeysFirst: Boolean = true,
  savedUriResolved: Boolean = true,
  /**
   * Measured favorites bar plus search chrome. Extra favorites rows grow this; a one-row guess left
   * widgets sitting under a taller bar.
   */
  bottomSectionHeight: Dp = WIDGET_BOTTOM_SECTION_FALLBACK,
  /**
   * IME / nav inset the chrome bar actually sits on. Widgets have to use this, not the wallpaper's
   * stored keyboard height, or they slide under the live favorites bar.
   */
  chromeBottomPadding: Dp = bottomPadding,
  /** Moves on every home intent, which always lands on a home screen that is not editing. */
  homeTrigger: Long = 0L,
  /** Where the wallpaper shows as frosted glass, or null when frosted glass is off. */
  frostedRegions: (() -> List<FrostedRegion>)? = null,
) {
  val context = LocalContext.current
  // The browser overlay is a different activity and has no AppWidgetHost. Drawing widgets there
  // produced an error card for every bound id; they belong on the home screen only.
  val widgetsEnabled = homeWidgetsEnabled(context)

  val contentModifier = Modifier.fillMaxSize().padding(bottom = bottomPadding)

  // Visibility toggle for widgets
  val showWidgetsFlow =
    remember(context) {
      context.dataStore.data
        .map { preferences -> preferences[PreferencesKeys.SHOW_WIDGETS] ?: true }
        .distinctUntilChanged()
    }
  val showWidgets by showWidgetsFlow.collectAsState(initial = true)

  val widgetsLockedFlow =
    remember(context) {
      context.dataStore.data
        .map { preferences -> preferences[PreferencesKeys.LOCK_WIDGETS] ?: false }
        .distinctUntilChanged()
    }
  val widgetsLocked by widgetsLockedFlow.collectAsState(initial = false)

  // Hoisted above the background's gestures because a tap means different things depending on
  // whether a widget is being edited.
  var activeWidgetId by remember { mutableIntStateOf(-1) }

  LaunchedEffect(widgetsLocked) {
    if (widgetsLocked && activeWidgetId != -1) {
      activeWidgetId = -1
    }
  }

  // Edit mode belongs to the moment the user entered it. Coming back to the launcher, whether by
  // unlocking the phone (the screen turning off stops the activity) or returning from another app,
  // or pressing home while already here, must never show a widget still waiting to be arranged.
  LaunchedEffect(homeTrigger) { activeWidgetId = -1 }
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) { activeWidgetId = -1 }

  val currentOnGesture by androidx.compose.runtime.rememberUpdatedState(onGesture)
  val bottomSafeZone = rememberBottomSwipeSafeZone()
  val hostView = androidx.compose.ui.platform.LocalView.current
  val currentHideKeysOnTap by androidx.compose.runtime.rememberUpdatedState(hideKeysOnTap)
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .then(bottomSafeZone.modifier)
        .pointerInput(bottomSafeZone) {
          // One action per gesture: an "open an app" or wallpaper action firing on every drag
          // event would launch twice or skip several backgrounds.
          var fired = false
          var nearBottomEdge = false
          detectDragGestures(
            onDragStart = { start ->
              fired = false
              // The drag starts after the touch slop, already a little above where the finger
              // went down, so widen the zone by that much.
              nearBottomEdge = bottomSafeZone.contains(start, slackPx = viewConfiguration.touchSlop)
            }
          ) { change, dragAmount ->
            if (fired) return@detectDragGestures
            val gesture =
              when {
                dragAmount.y > 20 && dragAmount.y > kotlin.math.abs(dragAmount.x) ->
                  com.searchlauncher.app.ui.downSwipeGesture(
                    change.position.x / size.width.coerceAtLeast(1)
                  )
                dragAmount.y < -20 && -dragAmount.y > kotlin.math.abs(dragAmount.x) ->
                  com.searchlauncher.app.ui.HomeGesture.SwipeUp
                dragAmount.x < -20 -> com.searchlauncher.app.ui.HomeGesture.SwipeLeft
                dragAmount.x > 20 -> com.searchlauncher.app.ui.HomeGesture.SwipeRight
                else -> null
              }
            if (gesture != null) {
              fired = true
              // Near the bottom edge a swipe up may be the system's home gesture.
              if (gesture != com.searchlauncher.app.ui.HomeGesture.SwipeUp || !nearBottomEdge) {
                currentOnGesture(gesture)
              }
            }
          }
        }
        .pointerInput(doubleTapEnabled, tapPutsAwayKeysFirst) {
          detectTapGestures(
            onDoubleTap =
              if (doubleTapEnabled) {
                { currentOnGesture(com.searchlauncher.app.ui.HomeGesture.DoubleTap) }
              } else null,
            onTap = {
              if (tapPutsAwayKeysFirst && com.searchlauncher.app.ui.Ime.isVisible(hostView)) {
                // A tap beside the system keys puts them away first, as it does in most apps.
                // Toggling the widgets in the same tap would change the screen behind them too.
                com.searchlauncher.app.ui.Ime.hide(hostView)
              } else if (currentHideKeysOnTap()) {
                // The built-in keys, put away the same way.
              } else if (activeWidgetId != -1) {
                // Tapping away from a widget being edited means "done". It leaves the editor and
                // stops there: hiding the widgets in the same gesture would take away the thing
                // that was just being arranged. A second tap then toggles them as it always does.
                activeWidgetId = -1
              } else {
                if (widgetsEnabled) {
                  val newState = !showWidgets
                  val scope = CoroutineScope(Dispatchers.IO)
                  scope.launch {
                    context.dataStore.edit { preferences ->
                      preferences[PreferencesKeys.SHOW_WIDGETS] = newState
                    }
                  }
                }
                onTap()
              }
            },
            onLongPress = { offset -> onLongPress(offset) },
          )
        }
  ) {
    // Held back until the saved wallpaper is known: starting the pager before then showed the
    // first image and then jumped to the saved one, which read as the background flickering
    // between two pictures during start-up.
    if (showBackgroundImage && folderImages.isNotEmpty() && savedUriResolved) {
      WallpaperPager(
        folderImages = folderImages,
        lastImageUriString = lastImageUriString,
        contentModifier = contentModifier,
        onPageChanged = onPageChanged,
        keyboardSwipeRequest = keyboardSwipeRequest,
        onScrollInProgressChanged = onScrollInProgressChanged,
        userSwipeEnabled = pagerFollowsSwipes,
        frostedRegions = frostedRegions,
      )
    } else {
      // No custom images: the theme window is transparent with FLAG_SHOW_WALLPAPER, so the
      // system wallpaper shows through without the app reading storage or photos.
      Box(modifier = contentModifier.background(androidx.compose.ui.graphics.Color.Transparent))
    }

    // Widget Layer

    val app = context.applicationContext as com.searchlauncher.app.SearchLauncherApp
    val widgets by app.widgetRepository.widgets.collectAsState(initial = emptyList())

    var resizeHeight by remember { mutableStateOf(400f) }

    val scope = rememberCoroutineScope()

    // The widget column scrolls, so a pull down over it reaches us as overscroll rather than as the
    // background's drag. It has to pick the same side the background would: this used to open
    // notifications wherever it started, which took the right-hand Quick Settings swipe away as
    // soon as a widget was added. One action per touch, like the background's drag.
    val widgetPull = remember { WidgetPullTracker() }
    val nestedScrollConnection = remember {
      object : NestedScrollConnection {
        override fun onPostScroll(
          consumed: Offset,
          available: Offset,
          source: NestedScrollSource,
        ): Offset {
          if (source == NestedScrollSource.UserInput) {
            widgetPull.onOverscroll(available.y)?.let { currentOnGesture(it) }
          }
          return super.onPostScroll(consumed, available, source)
        }
      }
    }
    val widgetColumnScroll = rememberScrollState()
    val widgetColumnAtTop by remember { derivedStateOf { widgetColumnScroll.value == 0 } }

    if (widgetsEnabled && widgets.isNotEmpty()) {
      AnimatedVisibility(visible = showWidgets, enter = fadeIn(), exit = fadeOut()) {
        val isAnyWidgetActive = activeWidgetId != -1
        if (isAnyWidgetActive) {
          BackHandler { activeWidgetId = -1 }
        }

        Box(
          modifier =
            Modifier.fillMaxSize().pointerInput(Unit) {
              // Only watches where each touch starts; the scroll and the widgets still get it.
              awaitEachGesture {
                val down =
                  awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                widgetPull.onDown(down.position.x / size.width.coerceAtLeast(1))
              }
            }
        ) {
          if (isAnyWidgetActive) {
            Box(
              modifier =
                Modifier.fillMaxSize()
                  .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f))
                  .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                  ) {
                    activeWidgetId = -1
                  }
                  .zIndex(1f) // Backdrop above list? No, sibling of Column below?
            )
          }

          BoxWithConstraints(modifier = Modifier.fillMaxSize().zIndex(2f)) {
            val columnSpacing = 8.dp
            val topPadding = 24.dp
            val listBottomPadding =
              widgetsListBottomPadding(chromeBottomPadding, bottomSectionHeight)
            // As many columns as fit at the maximum width, so a phone keeps its single column and
            // a tablet stops stretching one widget across the whole display.
            val columnCount =
              ((maxWidth + columnSpacing) / (WIDGET_COLUMN_MAX_WIDTH + columnSpacing))
                .toInt()
                .coerceAtLeast(1)
            val widgetListHeight = (maxHeight - topPadding - listBottomPadding).coerceAtLeast(0.dp)
            val widgetColumns =
              remember(widgets, columnCount, widgetListHeight) {
                packWidgetsIntoColumns(widgets, columnCount, widgetListHeight)
              }

            Row(
              modifier =
                Modifier.padding(top = topPadding)
                  .fillMaxWidth()
                  .height(widgetListHeight)
                  .frostWidgets(frostedRegions, topPadding)
                  .padding(start = 16.dp, end = 16.dp)
                  .clipToBounds(),
              horizontalArrangement = Arrangement.spacedBy(columnSpacing),
            ) {
              widgetColumns.forEachIndexed { columnIndex, columnWidgets ->
                Column(
                  modifier =
                    Modifier.weight(1f)
                      .fillMaxHeight()
                      .then(
                        // Only the last column can hold more than it has room for, so it is the
                        // only one that needs to scroll.
                        if (columnIndex == widgetColumns.lastIndex) {
                          Modifier.nestedScroll(nestedScrollConnection)
                            .verticalScroll(widgetColumnScroll)
                        } else {
                          Modifier
                        }
                      ),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  columnWidgets.forEach { widget ->
                    androidx.compose.runtime.key(widget.id) {
                      class WidgetContainerView(context: android.content.Context) :
                        android.widget.FrameLayout(context) {
                        init {
                          clipChildren = false
                          clipToPadding = false
                        }

                        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                          super.onSizeChanged(w, h, oldw, oldh)
                          val activity = context as? MainActivity ?: return
                          WidgetHostViewFactory.reportContainerSize(
                            this,
                            activity.appWidgetManager,
                            w,
                            h,
                          )
                        }

                        private var onLongPressListener: (() -> Unit)? = null
                        private val gestureDetector =
                          android.view.GestureDetector(
                            context,
                            object : android.view.GestureDetector.SimpleOnGestureListener() {
                              override fun onLongPress(e: android.view.MotionEvent) {
                                val listener = onLongPressListener ?: return
                                listener()
                                // Cancel child touches by sending ACTION_CANCEL
                                val cancelEvent =
                                  android.view.MotionEvent.obtain(
                                    e.downTime,
                                    e.eventTime,
                                    android.view.MotionEvent.ACTION_CANCEL,
                                    e.x,
                                    e.y,
                                    0,
                                  )
                                (0 until childCount).forEach { i ->
                                  getChildAt(i).dispatchTouchEvent(cancelEvent)
                                }
                                cancelEvent.recycle()
                              }
                            },
                          )

                        fun setOnLongPressAction(action: (() -> Unit)?) {
                          onLongPressListener = action
                        }

                        /**
                         * Called with the screen side when a pull down starts on this widget and
                         * nothing under the finger can scroll up. Null while pulls must reach the
                         * widget (editing, or the column scrolled down and able to scroll back).
                         */
                        var onPullDown: ((Float) -> Unit)? = null
                        private val touchSlop =
                          android.view.ViewConfiguration.get(context).scaledTouchSlop
                        private var downX = 0f
                        private var downY = 0f
                        private var downRawX = 0f
                        private var pullBlocked = false
                        private var pulling = false

                        override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                          gestureDetector.onTouchEvent(ev)
                          when (ev.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                              downX = ev.x
                              downY = ev.y
                              downRawX = ev.rawX
                              pulling = false
                              // A list inside the widget that can still scroll up owns the pull.
                              pullBlocked = canScrollUpAt(this, ev.x.toInt(), ev.y.toInt())
                            }
                            android.view.MotionEvent.ACTION_MOVE -> {
                              val pull = onPullDown
                              val dy = ev.y - downY
                              val dx = kotlin.math.abs(ev.x - downX)
                              if (
                                pull != null &&
                                  !pullBlocked &&
                                  ev.pointerCount == 1 &&
                                  dy > touchSlop &&
                                  dy > dx * 2
                              ) {
                                // Taking the touch sends the widget a cancel, so the press it
                                // started does not turn into a click.
                                pulling = true
                                pull(downRawX / resources.displayMetrics.widthPixels)
                                return true
                              }
                            }
                          }
                          return super.onInterceptTouchEvent(ev)
                        }

                        override fun onTouchEvent(event: android.view.MotionEvent): Boolean =
                          pulling || super.onTouchEvent(event)

                        override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
                          gestureDetector.onTouchEvent(ev)
                          return super.dispatchTouchEvent(ev)
                        }
                      }

                      val isResizing = activeWidgetId == widget.id
                      val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                      val maxWidgetHeight =
                        configuration.screenHeightDp.dp - listBottomPadding - 40.dp

                      val heightModifier =
                        if (isResizing) {
                          Modifier.height(resizeHeight.dp.coerceAtMost(maxWidgetHeight))
                        } else if (widget.height != null) {
                          Modifier.height(widget.height.dp.coerceAtMost(maxWidgetHeight))
                        } else {
                          Modifier.heightIn(max = maxWidgetHeight).wrapContentHeight()
                        }

                      // If active, lift up. If not active but something else is, fade out.
                      val zIndex = if (isResizing) 10f else 0f
                      val alpha = if (activeWidgetId != -1 && !isResizing) 0.3f else 1f

                      Box(
                        modifier =
                          Modifier.fillMaxWidth().then(heightModifier).zIndex(zIndex).alpha(alpha)
                      ) {
                        // Drag Logic for Resize
                        val density = androidx.compose.ui.platform.LocalDensity.current

                        val androidViewModifier =
                          if (isResizing || widget.height != null) {
                            Modifier.fillMaxSize()
                          } else {
                            Modifier.fillMaxWidth()
                          }

                        val activity = context as? MainActivity
                        // Asked once per id: a widget that cannot be drawn now will not start
                        // working
                        // while the launcher is open, and the answer costs a binder call.
                        val canRender =
                          remember(widget.id, activity) {
                            activity != null &&
                              WidgetHostViewFactory.canRender(activity.appWidgetManager, widget.id)
                          }

                        if (!canRender) {
                          MissingWidget(
                            onReplace = { activity?.requestWidgetReplacement(widget) },
                            onRemove = {
                              scope.launch {
                                app.widgetRepository.removeWidgetId(widget.id)
                                activity?.appWidgetHost?.deleteAppWidgetId(widget.id)
                                if (activeWidgetId == widget.id) activeWidgetId = -1
                              }
                            },
                            modifier = Modifier.fillMaxWidth(),
                          )
                        } else {
                          val startWidgetEdit: (() -> Unit)? =
                            if (widgetLayoutEditingEnabled(widgetsLocked)) {
                              {
                                activeWidgetId = widget.id
                                resizeHeight = widget.height?.toFloat() ?: 400f
                              }
                            } else {
                              null
                            }
                          val inScrollingColumn = columnIndex == widgetColumns.lastIndex
                          val pullDownOnWidget: ((Float) -> Unit)? =
                            if (activeWidgetId == -1 && (!inScrollingColumn || widgetColumnAtTop)) {
                              { xFraction ->
                                currentOnGesture(
                                  com.searchlauncher.app.ui.downSwipeGesture(xFraction)
                                )
                              }
                            } else {
                              null
                            }
                          AndroidView(
                            factory = { ctx ->
                              val container = WidgetContainerView(ctx)
                              container.setOnLongPressAction(startWidgetEdit)
                              container.onPullDown = pullDownOnWidget

                              val activity = ctx as? MainActivity
                              if (activity != null) {
                                val widgetView =
                                  WidgetHostViewFactory.createWidgetView(
                                    ctx,
                                    widget.id,
                                    activity.appWidgetHost,
                                    activity.appWidgetManager,
                                  )
                                container.addView(widgetView)
                              }
                              container
                            },
                            update = { container ->
                              container.setOnLongPressAction(startWidgetEdit)
                              container.onPullDown = pullDownOnWidget
                            },
                            modifier = androidViewModifier,
                          )
                        }

                        // Edit Overlay (Border + Handles + Toolbar)
                        if (
                          activeWidgetId == widget.id && widgetLayoutEditingEnabled(widgetsLocked)
                        ) {
                          // Border
                          Box(
                            modifier =
                              Modifier.fillMaxSize()
                                .background(Color.Transparent)
                                .border(
                                  width = 2.dp,
                                  color = MaterialTheme.colorScheme.primary,
                                  shape = RoundedCornerShape(16.dp),
                                )
                          )

                          // Resize Handle (Bottom)
                          Box(
                            modifier =
                              Modifier.align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp)
                                .size(40.dp, 24.dp)
                                .background(
                                  color = MaterialTheme.colorScheme.primary,
                                  shape = RoundedCornerShape(12.dp),
                                )
                                .pointerInput(Unit) {
                                  detectDragGestures(
                                    onDragEnd = {
                                      scope.launch {
                                        app.widgetRepository.updateWidgetHeight(
                                          widget.id,
                                          resizeHeight.toInt(),
                                        )
                                      }
                                    }
                                  ) { change, dragAmount ->
                                    change.consume()
                                    val newHeight = resizeHeight + (dragAmount.y / density.density)
                                    resizeHeight = newHeight.coerceIn(50f, maxWidgetHeight.value)
                                  }
                                },
                            contentAlignment = Alignment.Center,
                          ) {
                            Icon(
                              imageVector = Icons.Default.ArrowDownward,
                              contentDescription = "Resize",
                              tint = MaterialTheme.colorScheme.onPrimary,
                              modifier = Modifier.size(16.dp),
                            )
                          }

                          // Toolbar (Top Right). Move up and down reorder the whole list, which
                          // is what decides both the order within a column and which column a
                          // widget lands in, so the position here is the one in `widgets` rather
                          // than in the column being drawn.
                          val orderIndex = widgets.indexOfFirst { it.id == widget.id }
                          WidgetEditToolbar(
                            showMoveUp = orderIndex > 0,
                            showMoveDown = orderIndex < widgets.size - 1,
                            onMoveUp = {
                              scope.launch { app.widgetRepository.moveWidgetUp(widget.id) }
                            },
                            onMoveDown = {
                              scope.launch { app.widgetRepository.moveWidgetDown(widget.id) }
                            },
                            onDelete = {
                              scope.launch {
                                app.widgetRepository.removeWidgetId(widget.id)
                                (context as? MainActivity)
                                  ?.appWidgetHost
                                  ?.deleteAppWidgetId(widget.id)
                                activeWidgetId = -1
                              }
                            },
                            onDone = { activeWidgetId = -1 },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

/**
 * Turns overscroll of the widget column into one downward swipe per touch, on the side where the
 * touch started.
 */
internal class WidgetPullTracker(private val thresholdPx: Float = 150f) {
  private var startFraction = 0f
  private var pulled = 0f
  private var fired = false

  fun onDown(xFraction: Float) {
    startFraction = xFraction
    pulled = 0f
    fired = false
  }

  /** Returns the gesture to run once [thresholdPx] of downward overscroll has built up. */
  fun onOverscroll(dy: Float): com.searchlauncher.app.ui.HomeGesture? {
    if (fired) return null
    if (dy <= 0f) {
      pulled = 0f
      return null
    }
    pulled += dy
    if (pulled < thresholdPx) return null
    fired = true
    return com.searchlauncher.app.ui.downSwipeGesture(startFraction)
  }
}

/** Whether a view under ([x], [y]) in [parent]'s coordinates can still scroll its content up. */
private fun canScrollUpAt(parent: android.view.ViewGroup, x: Int, y: Int): Boolean {
  for (i in parent.childCount - 1 downTo 0) {
    val child = parent.getChildAt(i)
    if (child.visibility != android.view.View.VISIBLE) continue
    val localX = x + parent.scrollX - child.left
    val localY = y + parent.scrollY - child.top
    if (localX < 0 || localY < 0 || localX >= child.width || localY >= child.height) continue
    if (child.canScrollVertically(-1)) return true
    if (child is android.view.ViewGroup && canScrollUpAt(child, localX, localY)) return true
  }
  return false
}

/**
 * Stands in for a widget the host cannot draw, most often one whose id came back from a backup and
 * no longer belongs to anything.
 *
 * It exists because an empty view still claims the widget's space and leaves no clue how to
 * recover. New backups retain the provider, so tapping the card can reconnect it directly; older
 * backups fall back to the widget picker. Removal remains available when the provider app is
 * actually gone.
 */
@Composable
private fun MissingWidget(
  onReplace: () -> Unit,
  onRemove: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .padding(horizontal = 16.dp)
        .clickable(onClick = onReplace)
        .background(
          MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
          RoundedCornerShape(16.dp),
        )
        .padding(16.dp)
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Default.BrokenImage,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          text = "Widget unavailable",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      Text(
        text =
          "Its binding could not be restored automatically. Replace it to reconnect the same " +
            "widget or choose another one.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      TextButton(onClick = onReplace, contentPadding = PaddingValues(0.dp)) {
        Text(text = "Replace", color = MaterialTheme.colorScheme.onErrorContainer)
      }
      TextButton(onClick = onRemove, contentPadding = PaddingValues(0.dp)) {
        Text(text = "Remove", color = MaterialTheme.colorScheme.onErrorContainer)
      }
    }
  }
}

/**
 * Widest a widget column is allowed to get.
 *
 * A single column stretched across a tablet makes every widget the width of the display, which is
 * neither what the widget was designed for nor a good use of the room. Past this width the screen
 * gets another column instead.
 */
private val WIDGET_COLUMN_MAX_WIDTH = 420.dp

/** Height assumed for a widget that has never been resized, matching the default it is given. */
private val WIDGET_DEFAULT_HEIGHT = WidgetRepository.DEFAULT_WIDGET_HEIGHT_DP.dp

/**
 * Gap between the widget list and the favorites / chrome block, matching the chrome column's own
 * bottom padding.
 */
internal val WIDGET_BOTTOM_SECTION_GAP = 12.dp

/**
 * Used until the favorites bar and chrome have been measured, and as a floor so a missing
 * measurement does not drop widgets onto the search bar.
 */
internal val WIDGET_BOTTOM_SECTION_FALLBACK = 80.dp

/**
 * How far the widget list sits above the bottom of the home screen.
 *
 * [keyboardInset] is the IME / nav inset the chrome bar sits on. [bottomSection] is the measured
 * favorites bar plus search chrome — extra rows grow it, which is why a hardcoded 80.dp left the
 * bottom of a widget behind a two-row favorites bar.
 */
internal fun widgetsListBottomPadding(
  keyboardInset: Dp,
  bottomSection: Dp,
  gap: Dp = WIDGET_BOTTOM_SECTION_GAP,
  minReserve: Dp = WIDGET_BOTTOM_SECTION_FALLBACK,
): Dp = keyboardInset + (bottomSection + gap).coerceAtLeast(minReserve)

/**
 * Fills each column before moving to the next, so widgets keep the order they were added in and
 * only spill sideways once a column is full.
 *
 * Anything still left over stays in the last column, which is the one that scrolls: better to have
 * one column longer than the screen than to silently drop a widget the user added.
 */
internal fun packWidgetsIntoColumns(
  widgets: List<WidgetData>,
  columnCount: Int,
  columnHeight: Dp,
  spacing: Dp = 4.dp,
): List<List<WidgetData>> {
  if (columnCount <= 1 || widgets.isEmpty()) return listOf(widgets)

  val columns = mutableListOf<MutableList<WidgetData>>(mutableListOf())
  var used = 0.dp
  for (widget in widgets) {
    val height = widget.height?.dp ?: WIDGET_DEFAULT_HEIGHT
    val needed = if (columns.last().isEmpty()) height else height + spacing
    // Move on only while there are columns left to move to; the last one takes the remainder.
    if (used + needed > columnHeight && columns.size < columnCount && columns.last().isNotEmpty()) {
      columns.add(mutableListOf())
      used = 0.dp
    }
    columns.last().add(widget)
    used += if (columns.last().size == 1) height else height + spacing
  }
  return columns
}

internal suspend fun persistWallpaperSelection(
  store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
  uri: String,
) {
  store.edit { prefs ->
    if (prefs[PreferencesKeys.BACKGROUND_LAST_IMAGE_URI] != uri) {
      prefs[PreferencesKeys.BACKGROUND_LAST_IMAGE_URI] = uri
    }
  }
}
