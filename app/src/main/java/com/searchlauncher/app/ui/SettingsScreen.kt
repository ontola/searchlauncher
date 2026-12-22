package com.searchlauncher.app.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.searchlauncher.app.R
import com.searchlauncher.app.SearchLauncherApp
import com.searchlauncher.app.data.DownloadIndexer
import com.searchlauncher.app.ui.browser.AdBlocker
import com.searchlauncher.app.ui.browser.BrowserStoragePanel
import com.searchlauncher.app.ui.components.FAVORITES_MAX_ROWS_AUTO
import com.searchlauncher.app.ui.components.FeedbackDialog
import com.searchlauncher.app.ui.components.PrivacyPolicyDialog
import com.searchlauncher.app.ui.components.loadPrivacyPolicyText
import com.searchlauncher.app.ui.components.shouldShowFavoritesIconSizeSetting
import com.searchlauncher.app.util.CustomActionHandler
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
  onBack: () -> Unit,
  initialHighlightSection: String? = null,
  onExportBackup: () -> Unit,
) {
  val context = LocalContext.current
  val listState = rememberLazyListState()
  var reorderingShortcuts by remember { mutableStateOf(false) }

  // Check if this app is the default launcher
  val isDefaultLauncher = remember {
    val intent = Intent(Intent.ACTION_MAIN)
    intent.addCategory(Intent.CATEGORY_HOME)
    val resolveInfo = context.packageManager.resolveActivity(intent, 0)
    resolveInfo?.activityInfo?.packageName == context.packageName
  }

  // Use LaunchedEffect to scroll to the requested section
  LaunchedEffect(initialHighlightSection) {
    if (initialHighlightSection != null) {
      // Index of each item{} block in the LazyColumn below. The Launcher card only exists when
      // this app isn't the default launcher, so items after it shift accordingly.
      val index =
        when (initialHighlightSection) {
          "wallpaper" -> 1
          "shortcuts" -> 2
          "snippets" -> 3
          "browser" -> 6
          "history" -> 7
          "privacy" -> if (isDefaultLauncher) 9 else 10
          else -> -1
        }
      if (index >= 0) {
        listState.animateScrollToItem(index)
      }
    }
  }

  LazyColumn(
    state = listState,
    userScrollEnabled = !reorderingShortcuts,
    modifier =
      Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp).contentMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    contentPadding = PaddingValues(bottom = 32.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(onClick = onBack) {
          Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = "SearchLauncher", style = MaterialTheme.typography.headlineLarge)
      }
    }

    item { WallpaperManagementCard() }
    item {
      CustomShortcutsCard(
        startExpanded = initialHighlightSection == "shortcuts",
        onReorderActive = { reorderingShortcuts = it },
      )
    }
    item { SnippetsCard() }

    item { ThemeSettingsCard() }

    item { DefaultSearchEngineCard() }
    item { GestureSettingsCard() }
    item { KeyboardSettingsCard() }

    item { BrowserSettingsCard() }

    item {
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(text = "Favorites bar", style = MaterialTheme.typography.titleMedium)

          val scope = rememberCoroutineScope()

          val historyLimit =
            remember { context.dataStore.data.map { it[PreferencesKeys.HISTORY_LIMIT] ?: -1 } }
              .collectAsState(initial = -1)

          val favoritesMaxRows =
            remember {
                context.dataStore.data.map {
                  it[PreferencesKeys.FAVORITES_MAX_ROWS] ?: FAVORITES_MAX_ROWS_AUTO
                }
              }
              .collectAsState(initial = FAVORITES_MAX_ROWS_AUTO)

          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Rows", style = MaterialTheme.typography.bodyMedium)
            Text(
              text =
                "Auto wraps when favorites overflow. A number always uses that many rows, filled with recents. 0 hides the bar.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              val rowModes =
                listOf(
                  "Auto" to FAVORITES_MAX_ROWS_AUTO,
                  "0" to 0,
                  "1" to 1,
                  "2" to 2,
                  "3" to 3,
                  "4" to 4,
                )
              rowModes.forEach { (label, value) ->
                val isSelected = favoritesMaxRows.value == value
                if (isSelected) {
                  Button(
                    onClick = { /* Already selected */},
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                  ) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                  }
                } else {
                  OutlinedButton(
                    onClick = {
                      scope.launch {
                        context.dataStore.edit { it[PreferencesKeys.FAVORITES_MAX_ROWS] = value }
                      }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                  ) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                  }
                }
              }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Show App History Icons", style = MaterialTheme.typography.bodyMedium)

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf("None", "Auto", "Fixed").forEach { mode ->
                val isSelected =
                  when (mode) {
                    "None" -> historyLimit.value == 0
                    "Auto" -> historyLimit.value == -1
                    "Fixed" -> historyLimit.value > 0
                    else -> false
                  }

                if (isSelected) {
                  Button(
                    onClick = { /* Already selected */},
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                  ) {
                    Text(mode, style = MaterialTheme.typography.labelMedium)
                  }
                } else {
                  OutlinedButton(
                    onClick = {
                      scope.launch {
                        val newValue =
                          when (mode) {
                            "None" -> 0
                            "Auto" -> -1
                            "Fixed" -> 5
                            else -> -1
                          }
                        context.dataStore.edit { it[PreferencesKeys.HISTORY_LIMIT] = newValue }
                      }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                  ) {
                    Text(mode, style = MaterialTheme.typography.labelMedium)
                  }
                }
              }
            }

            AnimatedVisibility(
              visible =
                shouldShowFavoritesIconSizeSetting(historyLimit.value, favoritesMaxRows.value)
            ) {
              val minIconSize =
                remember {
                    context.dataStore.data.map {
                      it[PreferencesKeys.MIN_ICON_SIZE]
                        ?: PreferencesKeys.getDefaultIconSize(context)
                    }
                  }
                  .collectAsState(initial = PreferencesKeys.getDefaultIconSize(context))

              val appIcon = remember {
                try {
                  context.packageManager.getApplicationIcon(context.packageName).toImageBitmap()
                } catch (e: Exception) {
                  null
                }
              }

              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "Icon Size: ${minIconSize.value}dp",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )

                  // Live Preview Icon (Matches FavoritesRow style)
                  Box(
                    modifier = Modifier.size(minIconSize.value.dp),
                    contentAlignment = Alignment.Center,
                  ) {
                    if (appIcon != null) {
                      Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier.size(minIconSize.value.dp * 0.8f),
                      )
                    } else {
                      // Fallback if icon can't be loaded
                      Icon(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(minIconSize.value.dp * 0.6f),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                      )
                    }
                  }
                }
                androidx.compose.material3.Slider(
                  value = minIconSize.value.toFloat(),
                  onValueChange = { value ->
                    scope.launch {
                      context.dataStore.edit {
                        it[PreferencesKeys.MIN_ICON_SIZE] = value.toInt().coerceIn(16, 64)
                      }
                    }
                  },
                  valueRange = 16f..64f,
                  steps = 15,
                  modifier = Modifier.fillMaxWidth(),
                )
                Text(
                  text =
                    when {
                      favoritesMaxRows.value > 0 -> "Larger icons mean fewer apps on each row."
                      historyLimit.value == -1 -> "Smaller icons allow more history items to fit."
                      else -> "Adjust the maximum size for your favorite and history icons."
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
              }
            }

            AnimatedVisibility(visible = historyLimit.value > 0) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(modifier = Modifier.height(8.dp))
                androidx.compose.material3.Slider(
                  value = historyLimit.value.toFloat(),
                  onValueChange = { value ->
                    scope.launch {
                      context.dataStore.edit {
                        it[PreferencesKeys.HISTORY_LIMIT] = value.toInt().coerceIn(1, 15)
                      }
                    }
                  },
                  valueRange = 1f..15f,
                  steps = 14,
                  modifier = Modifier.fillMaxWidth(),
                )
                Text(
                  text = "Icons will shrink if necessary to fit this many items.",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
              }
            }
          }
        }
      }
    }

    // Show launcher settings if not default launcher
    if (!isDefaultLauncher) {
      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(text = "Launcher", style = MaterialTheme.typography.titleMedium)
            Text(
              text = "Set SearchLauncher as your default home screen",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
              onClick = {
                val intent = Intent(Settings.ACTION_HOME_SETTINGS)
                context.startActivity(intent)
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Set as Default Launcher")
            }
          }
        }
      }
    }

    item {
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(text = "Permissions", style = MaterialTheme.typography.titleMedium)

          PermissionStatus(
            title = "Usage Access",
            description = "Fills recents with your most used apps on a fresh install.",
            granted = rememberPermissionState { hasUsageStatsPermission(context) }.value,
            onGrant = {
              val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
              context.startActivity(intent)
            },
          )

          PermissionStatus(
            title = "Read Contacts",
            description = "Required to search your contacts.",
            granted =
              rememberPermissionState {
                  ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                    PackageManager.PERMISSION_GRANTED
                }
                .value,
            onGrant = {
              val intent =
                Intent(
                  Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                  Uri.parse("package:${context.packageName}"),
                )
              context.startActivity(intent)
            },
          )

          PermissionStatus(
            title = "Calendar",
            description = "Search events in the next week.",
            granted =
              rememberPermissionState {
                  ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                    PackageManager.PERMISSION_GRANTED
                }
                .value,
            onGrant = {
              val intent =
                Intent(
                  Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                  Uri.parse("package:${context.packageName}"),
                )
              context.startActivity(intent)
            },
          )

          DownloadsFolderPermission()
        }
      }
    }

    item { PrivacyCard() }
    item { BackupRestoreCard(onExportBackup) }
    item { AboutCard() }
  }
}

/**
 * Grants read access to the Downloads folder through the storage picker.
 *
 * A media permission is not enough here. On Android 13+ MediaStore only returns media the app was
 * granted plus files it downloaded itself, so PDFs, archives and documents saved by other apps are
 * invisible - the majority of most Downloads folders. A persisted tree grant covers all of them
 * without asking for All files access, which is far broader and restricted on Play.
 */
@Composable
private fun DownloadsFolderPermission() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var granted by remember {
    mutableStateOf(DownloadIndexer(context.applicationContext).grantedTreeUri() != null)
  }

  val picker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      if (!DownloadIndexer.rememberTree(context.applicationContext, uri)) {
        Toast.makeText(context, "Could not keep access to that folder", Toast.LENGTH_LONG).show()
        return@rememberLauncherForActivityResult
      }
      granted = true
      scope.launch {
        (context.applicationContext as SearchLauncherApp).searchRepository.refreshDownloads()
      }
    }

  PermissionStatus(
    title = "Downloads folder",
    description =
      "Search every file in Downloads. Uses the system folder picker, not All files access.",
    granted = granted,
    onGrant = { picker.launch(DownloadIndexer.initialPickerUri()) },
  )
}

@Composable
fun PermissionStatus(
  title: String,
  description: String? = null,
  granted: Boolean,
  onGrant: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(text = title, style = MaterialTheme.typography.bodyMedium)
      if (description != null) {
        Text(
          text = description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    if (granted) {
      Icon(
        imageVector = Icons.Default.Check,
        contentDescription = "Granted",
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp),
      )
    } else {
      Button(onClick = onGrant) { Text("Grant") }
    }
  }
}

@Composable
private fun SnippetsCard() {
  val context = LocalContext.current
  val app = context.applicationContext as SearchLauncherApp
  val snippetItems = app.snippetsRepository.items.collectAsState()
  val scope = rememberCoroutineScope()

  var showDialog by remember { mutableStateOf(false) }
  var editingItem by remember { mutableStateOf<com.searchlauncher.app.data.SnippetItem?>(null) }
  var isExpanded by remember { mutableStateOf(false) }

  ExpandableSettingsCard(
    title = "Snippets",
    subtitle = "Quick access to frequently used text snippets",
    isExpanded = isExpanded,
    onToggle = { isExpanded = !isExpanded },
    addButton = {
      Button(
        onClick = {
          editingItem = null
          showDialog = true
        }
      ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Add")
      }
    },
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      if (snippetItems.value.isNotEmpty()) {
        snippetItems.value.forEach { item ->
          Card(
            modifier =
              Modifier.fillMaxWidth().clickable {
                editingItem = item
                showDialog = true
              },
            colors =
              CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
              ),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.alias,
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = item.content.take(50) + if (item.content.length > 50) "..." else "",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              IconButton(
                onClick = {
                  scope.launch(Dispatchers.IO) { app.searchRepository.deleteSnippet(item.alias) }
                }
              ) {
                Icon(
                  imageVector = Icons.Default.Close,
                  contentDescription = "Delete",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      } else {
        Text(
          text = "No snippets added yet.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      }
    }
  }

  if (showDialog) {
    com.searchlauncher.app.ui.components.SnippetDialog(
      initialAlias = editingItem?.alias ?: "",
      initialContent = editingItem?.content ?: "",
      isEditMode = editingItem != null,
      onDismiss = { showDialog = false },
      onConfirm = { alias, content ->
        val previousAlias = editingItem?.alias
        scope.launch(Dispatchers.IO) {
          app.searchRepository.saveSnippet(alias, content, previousAlias)
        }
        showDialog = false
      },
    )
  }
}

@Composable
private fun DefaultSearchEngineCard() {
  val context = LocalContext.current
  val app = context.applicationContext as SearchLauncherApp
  val scope = rememberCoroutineScope()
  val customShortcuts by app.searchShortcutRepository.launchable.collectAsState()
  // Any web-based search shortcut can act as the engine behind the search bar's globe button.
  val engines =
    remember(customShortcuts) {
      (com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts + customShortcuts)
        .filter { it.urlTemplate.startsWith("http") }
        .distinctBy { it.id }
    }
  val selectedEngineId by
    remember {
        context.dataStore.data.map { it[PreferencesKeys.DEFAULT_SEARCH_ENGINE] ?: "google" }
      }
      .collectAsState(initial = "google")
  val selectedEngine = engines.firstOrNull { it.id == selectedEngineId } ?: engines.firstOrNull()
  var menuExpanded by remember { mutableStateOf(false) }

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(text = "Search", style = MaterialTheme.typography.titleMedium)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "Default search engine", style = MaterialTheme.typography.bodyMedium)
          Text(
            text = "Used by the globe button when typing a query",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Box {
          OutlinedButton(onClick = { menuExpanded = true }) {
            Text(selectedEngine?.shortLabel ?: selectedEngine?.description ?: "Google")
          }
          DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            engines.forEach { engine ->
              DropdownMenuItem(
                text = { Text(engine.shortLabel ?: engine.description) },
                onClick = {
                  menuExpanded = false
                  scope.launch {
                    context.dataStore.edit { preferences ->
                      preferences[PreferencesKeys.DEFAULT_SEARCH_ENGINE] = engine.id
                    }
                  }
                },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun KeyboardSettingsCard() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val builtInKeyboardEnabled by
    remember { HomeKeyboardPreference.flow(context) }
      .collectAsState(initial = HomeKeyboardPreference.cached(context))
  val numberRowEnabled by
    remember { KeyboardNumberRowPreference.flow(context) }
      .collectAsState(initial = KeyboardNumberRowPreference.cached(context))
  val alwaysShown by
    remember { KeyboardAlwaysShownPreference.flow(context) }
      .collectAsState(initial = KeyboardAlwaysShownPreference.cached(context))
  val autocorrectEnabled by
    remember { context.dataStore.data.map { it[PreferencesKeys.SEARCH_AUTOCORRECT] ?: false } }
      .collectAsState(initial = false)

  val gesturesEnabled by
    remember { context.dataStore.data.map { it[PreferencesKeys.KEYBOARD_GESTURES] ?: true } }
      .collectAsState(initial = true)
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text("Keyboard", style = MaterialTheme.typography.titleMedium)
      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Use built-in keyboard", style = MaterialTheme.typography.bodyMedium)
          Text(
            "Home search only. Turn off to use your own keyboard. The built-in keyboard supports " +
              "QWERTY and accented letters; use your own for swipe typing or other languages.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = builtInKeyboardEnabled,
          onCheckedChange = { enabled ->
            scope.launch { HomeKeyboardPreference.set(context, enabled) }
          },
        )
      }

      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Always show keyboard", style = MaterialTheme.typography.bodyMedium)
          Text(
            "Turn off to keep home clear: the search bar sits at the bottom over your full " +
              "wallpaper, and the keyboard appears when you tap it. Back hides it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
          checked = alwaysShown,
          enabled = builtInKeyboardEnabled,
          onCheckedChange = { enabled ->
            scope.launch { KeyboardAlwaysShownPreference.set(context, enabled) }
          },
        )
      }

      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Enable keyboard gestures", style = MaterialTheme.typography.bodyMedium)
          Text(
            "Swipe sideways to move the cursor. Swipe vertically to scroll results with momentum. Tap a result or press Go to open it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
          checked = gesturesEnabled,
          enabled = builtInKeyboardEnabled,
          onCheckedChange = { enabled ->
            scope.launch {
              context.dataStore.edit { it[PreferencesKeys.KEYBOARD_GESTURES] = enabled }
            }
          },
        )
      }

      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Show number row", style = MaterialTheme.typography.bodyMedium)
          Text(
            "Adds a row of digits above the letters. The keyboard gets a little taller.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
          checked = numberRowEnabled,
          enabled = builtInKeyboardEnabled,
          onCheckedChange = { enabled ->
            scope.launch { KeyboardNumberRowPreference.set(context, enabled) }
          },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "System keyboard autocorrect", style = MaterialTheme.typography.bodyMedium)
          Text(
            text =
              "Let the keyboard correct what you type in the search bar. Off keeps queries " +
                "literal, which suits app names and URLs. Some keyboards still show suggestions " +
                "above the keys; those only apply when tapped.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
          checked = autocorrectEnabled,
          onCheckedChange = { enabled ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.SEARCH_AUTOCORRECT] = enabled
              }
            }
          },
        )
      }
    }
  }
}

/** Mirrors [isDefaultLauncher]'s resolution check, but for the http(s)/BROWSABLE role. */
private fun isDefaultBrowser(context: Context): Boolean {
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
  val resolveInfo = context.packageManager.resolveActivity(intent, 0)
  return resolveInfo?.activityInfo?.packageName == context.packageName
}

@Composable
private fun BrowserSettingsCard() {
  var showStorage by remember { mutableStateOf(false) }
  if (showStorage) BrowserStoragePanel(onDismiss = { showStorage = false })
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val isDefaultBrowser = rememberPermissionState { isDefaultBrowser(context) }
  val storeWebHistory =
    remember { context.dataStore.data.map { it[PreferencesKeys.STORE_WEB_HISTORY] ?: true } }
      .collectAsState(initial = true)
  val treatFavoritedSitesAsApps =
    remember {
        context.dataStore.data.map {
          it[PreferencesKeys.TREAT_FAVORITED_SITES_AS_APPS]
            ?: com.searchlauncher.app.data.TREAT_FAVORITED_SITES_AS_APPS_DEFAULT
        }
      }
      .collectAsState(initial = com.searchlauncher.app.data.TREAT_FAVORITED_SITES_AS_APPS_DEFAULT)
  val adBlockEnabled =
    remember { context.dataStore.data.map { it[PreferencesKeys.AD_BLOCK_ENABLED] ?: true } }
      .collectAsState(initial = true)
  val desktopSites =
    remember { com.searchlauncher.app.ui.browser.DesktopSites.flow(context) }
      .collectAsState(initial = com.searchlauncher.app.ui.browser.DesktopSites.enabled)
  val builtInBrowser =
    remember { com.searchlauncher.app.ui.browser.BuiltInBrowser.flow(context) }
      .collectAsState(initial = com.searchlauncher.app.ui.browser.BuiltInBrowser.enabled)
  var showClearHistoryConfirm by remember { mutableStateOf(false) }
  var blockedDomainCount by remember { mutableStateOf(AdBlocker.domainCount) }
  var isUpdatingFilters by remember { mutableStateOf(false) }

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(text = "Browser", style = MaterialTheme.typography.titleMedium)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "Use built-in browser", style = MaterialTheme.typography.bodyMedium)
          Text(
            text =
              if (builtInBrowser.value) {
                "Recommended. Pages open as tabs you can swipe to and find in search"
              } else {
                "Links open in your default browser app"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = builtInBrowser.value,
          onCheckedChange = { enabled ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.BUILT_IN_BROWSER] = enabled
              }
            }
          },
        )
      }

      // Everything below configures the built-in browser itself, so it goes away with it. Removing
      // web history stays: pages saved earlier are still in search.
      AnimatedVisibility(visible = builtInBrowser.value) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          OutlinedButton(onClick = { showStorage = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Website storage")
          }
          Text(
            "See storage used by each domain and clear website data",
            style = MaterialTheme.typography.bodySmall,
          )

          com.searchlauncher.app.ui.browser.BrowserEngine.AddonsSettings()

          if (isDefaultBrowser.value) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Text(
                "SearchLauncher is your default browser",
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "Open links in SearchLauncher's browser instead of another app",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Button(
                // Reuses the exact action the "Set Default Browser" search result triggers, so both
                // entry points stay in sync.
                onClick = {
                  CustomActionHandler.handleAction(
                    context,
                    Intent("com.searchlauncher.action.SET_DEFAULT_BROWSER"),
                  )
                },
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("Set as Default Browser")
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Always request desktop sites",
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                text =
                  if (desktopSites.value) {
                    "New tabs load the desktop version. Switch a tab back from its menu"
                  } else {
                    "New tabs load the mobile version. Switch a tab from its menu"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = desktopSites.value,
              onCheckedChange = { enabled ->
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.BROWSER_DESKTOP_SITES] = enabled
                  }
                }
              },
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Block ads and trackers", style = MaterialTheme.typography.bodyMedium)
              Text(
                text =
                  when {
                    !adBlockEnabled.value -> "Ads and trackers load normally"
                    blockedDomainCount > 0 -> "Blocking $blockedDomainCount known domains"
                    else -> "Filter list downloads the first time you browse"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = adBlockEnabled.value,
              onCheckedChange = { enabled ->
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.AD_BLOCK_ENABLED] = enabled
                  }
                  if (enabled) {
                    AdBlocker.ensureLoaded(context)
                    blockedDomainCount = AdBlocker.domainCount
                  }
                }
              },
            )
          }

          AnimatedVisibility(visible = adBlockEnabled.value) {
            OutlinedButton(
              onClick = {
                scope.launch {
                  isUpdatingFilters = true
                  val result = AdBlocker.update(context)
                  isUpdatingFilters = false
                  blockedDomainCount = AdBlocker.domainCount
                  android.widget.Toast.makeText(
                      context,
                      result.fold(
                        onSuccess = { count -> "Filter list updated: $count domains" },
                        onFailure = { "Could not update filter list" },
                      ),
                      android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
                }
              },
              enabled = !isUpdatingFilters,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(if (isUpdatingFilters) "Updating filter list…" else "Update filter list")
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Store Web History", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Keep visited pages locally so they appear in launcher search",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = storeWebHistory.value,
              onCheckedChange = { enabled ->
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.STORE_WEB_HISTORY] = enabled
                  }
                }
              },
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Treat favorited sites as apps",
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                text =
                  "One icon per site. Tapping a pinned bookmark reopens that site's tab instead of creating another.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = treatFavoritedSitesAsApps.value,
              onCheckedChange = { enabled ->
                scope.launch {
                  context.dataStore.edit { preferences ->
                    preferences[PreferencesKeys.TREAT_FAVORITED_SITES_AS_APPS] = enabled
                  }
                }
              },
            )
          }
        }
      }

      OutlinedButton(
        onClick = { showClearHistoryConfirm = true },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Remove all web history", color = MaterialTheme.colorScheme.error)
      }
      if (showClearHistoryConfirm) {
        AlertDialog(
          onDismissRequest = { showClearHistoryConfirm = false },
          title = { Text("Remove all web history?") },
          text = { Text("All pages saved from browsing will be removed from launcher search.") },
          confirmButton = {
            TextButton(
              onClick = {
                showClearHistoryConfirm = false
                scope.launch {
                  (context.applicationContext as SearchLauncherApp)
                    .searchRepository
                    .clearWebHistory()
                  android.widget.Toast.makeText(
                      context,
                      "Web history removed",
                      android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
                }
              }
            ) {
              Text("Remove", color = MaterialTheme.colorScheme.error)
            }
          },
          dismissButton = {
            TextButton(onClick = { showClearHistoryConfirm = false }) { Text("Cancel") }
          },
        )
      }
    }
  }
}

/**
 * A shortcut's coloured letter tile, the same one [SearchIconGenerator] draws for the search
 * results and the favourites bar. A shortcut with no colour of its own falls back to the plain tile
 * the favourites bar uses for a missing icon, so every row keeps the same leading width.
 */
@Composable
private fun ShortcutIcon(
  shortcut: com.searchlauncher.app.data.SearchShortcut,
  iconGenerator: com.searchlauncher.app.data.SearchIconGenerator,
  modifier: Modifier = Modifier,
) {
  val size = 40.dp
  val icon =
    remember(shortcut.color, shortcut.alias) {
      iconGenerator.getColoredSearchIcon(shortcut.color, shortcut.alias)?.toImageBitmap()
    }

  Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
    if (icon != null) {
      Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
      Box(
        modifier =
          Modifier.size(size)
            .background(
              MaterialTheme.colorScheme.surfaceVariant,
              // The radius SearchIconGenerator draws, so the two tiles sit flush with each other.
              shape = RoundedCornerShape(8.dp),
            ),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = shortcut.alias.firstOrNull()?.uppercase() ?: "?",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun CustomShortcutsCard(
  startExpanded: Boolean = false,
  onReorderActive: (Boolean) -> Unit = {},
) {
  val context = LocalContext.current
  val app = context.applicationContext as SearchLauncherApp
  val shortcuts by app.searchShortcutRepository.items.collectAsState()
  val manualOrder by app.searchShortcutRepository.manualOrder.collectAsState()
  val usageRevision by app.searchRepository.usageRevision.collectAsState()
  val scope = rememberCoroutineScope()
  // The same generator the search results and the favourites bar use, so a shortcut is the same
  // coloured letter wherever the user meets it.
  val iconGenerator = remember { com.searchlauncher.app.data.SearchIconGenerator(context) }
  val haptic = LocalHapticFeedback.current
  val spacingPx = with(LocalDensity.current) { 8.dp.toPx() }

  var showDialog by remember { mutableStateOf(false) }
  var editingShortcut by remember {
    mutableStateOf<com.searchlauncher.app.data.SearchShortcut?>(null)
  }
  var isExpanded by remember { mutableStateOf(startExpanded) }
  var rowHeights by remember { mutableStateOf(mapOf<String, Int>()) }
  var dragging by remember { mutableStateOf(false) }
  var origin by remember { mutableStateOf(emptyList<com.searchlauncher.app.data.SearchShortcut>()) }
  var visualIds by remember { mutableStateOf(emptyList<String>()) }
  var dragIndex by remember { mutableIntStateOf(-1) }
  var dragOffset by remember { mutableFloatStateOf(0f) }
  var stepPx by remember { mutableFloatStateOf(0f) }
  var pendingIds by remember { mutableStateOf<List<String>?>(null) }

  val ordered =
    remember(shortcuts, manualOrder, usageRevision) {
      com.searchlauncher.app.data.SearchOptions.displayOrder(shortcuts, manualOrder) { shortcut ->
        app.searchRepository.globalUsage(
          com.searchlauncher.app.data.SearchOptions.NAMESPACE,
          shortcut.id,
        )
      }
    }
  val latestOrdered = rememberUpdatedState(ordered)
  val latestSpacing = rememberUpdatedState(spacingPx)
  val latestReorderActive = rememberUpdatedState(onReorderActive)
  SideEffect {
    val pending = pendingIds
    if (pending != null && !dragging && ordered.map { it.id } == pending) {
      pendingIds = null
    }
  }
  val shown =
    when {
      dragging -> origin
      pendingIds != null ->
        pendingIds!!.mapNotNull { id ->
          ordered.find { it.id == id } ?: shortcuts.find { it.id == id }
        }
      else -> ordered
    }
  val draggedId = if (dragging) visualIds.getOrNull(dragIndex) else null

  ExpandableSettingsCard(
    title = "Custom Shortcuts",
    subtitle = "Keywords for search (e.g., 'y' for YouTube)",
    isExpanded = isExpanded,
    onToggle = { isExpanded = !isExpanded },
    addButton = {
      Button(
        onClick = {
          editingShortcut = null
          showDialog = true
        }
      ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Add")
      }
    },
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      TextButton(
        onClick = { scope.launch { app.searchShortcutRepository.resetToDefaults() } },
        modifier = Modifier.align(Alignment.End),
      ) {
        Text("Reset Defaults")
      }

      Text(
        text =
          if (manualOrder) {
            "Custom order. Hold a handle and drag to rearrange."
          } else {
            "Most used first. Hold a handle and drag to set your own order."
          },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (shown.isNotEmpty()) {
        // Settings lists every shortcut, including ones with no app to open — hiding those would
        // leave the user unable to edit or delete them. They say so instead.
        val launchable by app.searchShortcutRepository.launchable.collectAsState()
        shown.forEachIndexed { layoutIndex, shortcut ->
          key(shortcut.id) {
            val isAvailable = launchable.any { it.id == shortcut.id }
            val visualIndex = if (dragging) visualIds.indexOf(shortcut.id) else layoutIndex
            val translation =
              if (!dragging || stepPx <= 0f || visualIndex < 0) 0f
              else
                (visualIndex - layoutIndex) * stepPx +
                  if (shortcut.id == draggedId) dragOffset else 0f
            Card(
              modifier =
                Modifier.fillMaxWidth()
                  .zIndex(if (shortcut.id == draggedId) 1f else 0f)
                  .offset { IntOffset(0, translation.roundToInt()) }
                  .onSizeChanged { size ->
                    if (rowHeights[shortcut.id] != size.height) {
                      rowHeights = rowHeights + (shortcut.id to size.height)
                    }
                  },
              elevation =
                CardDefaults.cardElevation(
                  defaultElevation = if (shortcut.id == draggedId) 8.dp else 0.dp
                ),
              colors =
                CardDefaults.cardColors(
                  containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
            ) {
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier =
                    Modifier.size(40.dp).pointerInput(shortcut.id) {
                      detectDragGesturesAfterLongPress(
                        onDragStart = {
                          val start = latestOrdered.value
                          val index = start.indexOfFirst { it.id == shortcut.id }
                          val height = rowHeights[shortcut.id] ?: 0
                          if (dragging || index < 0 || height <= 0)
                            return@detectDragGesturesAfterLongPress
                          origin = start
                          visualIds = start.map { it.id }
                          dragIndex = index
                          dragOffset = 0f
                          stepPx = height + latestSpacing.value
                          dragging = true
                          latestReorderActive.value(true)
                          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDrag = { change, amount ->
                          change.consume()
                          if (!dragging || stepPx <= 0f) return@detectDragGesturesAfterLongPress
                          val (next, leftover) =
                            com.searchlauncher.app.data.SearchOptions.advanceDrag(
                              dragIndex,
                              visualIds.size,
                              dragOffset + amount.y,
                              stepPx,
                            )
                          if (next != dragIndex) {
                            val moved = visualIds.toMutableList()
                            moved.add(next, moved.removeAt(dragIndex))
                            visualIds = moved
                            dragIndex = next
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                          }
                          dragOffset = leftover
                        },
                        onDragEnd = {
                          val ids = visualIds
                          val changed = dragging && ids != origin.map { it.id }
                          if (changed) {
                            val byId = origin.associateBy { it.id }
                            pendingIds = ids
                            app.searchShortcutRepository.reorder(ids.mapNotNull(byId::get))
                          }
                          dragging = false
                          dragIndex = -1
                          dragOffset = 0f
                          latestReorderActive.value(false)
                        },
                        onDragCancel = {
                          dragging = false
                          dragIndex = -1
                          dragOffset = 0f
                          latestReorderActive.value(false)
                        },
                      )
                    },
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = "Reorder",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(
                  modifier =
                    Modifier.weight(1f).clickable(enabled = !dragging) {
                      editingShortcut = shortcut
                      showDialog = true
                    },
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  ShortcutIcon(
                    shortcut = shortcut,
                    iconGenerator = iconGenerator,
                    modifier = Modifier.padding(end = 12.dp),
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = shortcut.description,
                      style = MaterialTheme.typography.bodyLarge,
                      fontWeight = FontWeight.Bold,
                    )
                    Text(
                      text = "Alias: ${shortcut.alias}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isAvailable) {
                      Text(
                        text = "App not installed — hidden from search",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                      )
                    }
                  }
                }
                IconButton(
                  onClick = {
                    scope.launch { app.searchShortcutRepository.removeShortcut(shortcut.id) }
                  },
                  enabled = !dragging,
                ) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }
      } else {
        Text(
          text = "No custom shortcuts yet.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      }
    }
  }

  if (showDialog) {
    com.searchlauncher.app.ui.components.ShortcutDialog(
      shortcut = editingShortcut,
      existingAliases =
        shortcuts.map { it.alias } +
          com.searchlauncher.app.data.DefaultShortcuts.searchShortcuts.map { it.alias },
      onDismiss = { showDialog = false },
      onSave = { newShortcut ->
        scope.launch {
          if (editingShortcut != null) {
            app.searchShortcutRepository.updateShortcut(newShortcut)
          } else {
            app.searchShortcutRepository.addShortcut(newShortcut)
          }
          showDialog = false
          app.searchRepository.indexCustomShortcuts()
        }
      },
    )
  }
}

@Composable
private fun ExpandableSettingsCard(
  title: String,
  subtitle: String,
  isExpanded: Boolean,
  onToggle: () -> Unit,
  addButton: @Composable () -> Unit,
  content: @Composable () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f).clickable(onClick = onToggle),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector =
              if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        addButton()
      }

      AnimatedVisibility(
        visible = isExpanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
      ) {
        content()
      }
    }
  }
}

@Composable
private fun WallpaperManagementCard() {
  val context = LocalContext.current
  val app = context.applicationContext as SearchLauncherApp
  val wallpapers by app.wallpaperRepository.wallpapers.collectAsState()
  val scope = rememberCoroutineScope()

  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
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

  var isExpanded by remember { mutableStateOf(false) }

  ExpandableSettingsCard(
    title = "Wallpapers",
    subtitle = "Manage your launcher background collection",
    isExpanded = isExpanded,
    onToggle = { isExpanded = !isExpanded },
    addButton = {
      Button(
        onClick = {
          launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
      ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Add")
      }
    },
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      if (wallpapers.isNotEmpty()) {
        wallpapers.chunked(3).forEach { rowWallpapers: List<Uri> ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            rowWallpapers.forEach { wallpaperUri: Uri ->
              Box(
                modifier =
                  Modifier.weight(1f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
              ) {
                AsyncImage(
                  model = wallpaperUri,
                  contentDescription = null,
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxSize(),
                )

                IconButton(
                  onClick = {
                    scope.launch { app.wallpaperRepository.removeWallpaper(wallpaperUri) }
                  },
                  modifier =
                    Modifier.align(Alignment.TopEnd)
                      .padding(4.dp)
                      .size(24.dp)
                      .background(
                        androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f),
                        RoundedCornerShape(12.dp),
                      ),
                ) {
                  Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove",
                    tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
            }
            repeat(3 - rowWallpapers.size) { Spacer(modifier = Modifier.weight(1f)) }
          }
        }
      } else {
        Text(
          text = "No custom wallpapers added. The system wallpaper shows through.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = 8.dp),
        )
      }
    }
  }
}

@Composable
private fun PrivacyCard() {
  val context = LocalContext.current
  val app = context.applicationContext as SearchLauncherApp
  val scope = rememberCoroutineScope()
  var showPrivacyPolicy by remember { mutableStateOf(false) }

  val autocompleteSuggestionsEnabled =
    remember {
        context.dataStore.data.map { it[PreferencesKeys.SEARCH_SHORTCUTS_ENABLED] ?: false }
      }
      .collectAsState(initial = false)

  var crashReportingEnabled by remember { mutableStateOf(app.isConsentGranted()) }
  val rememberSearches by app.shortcutSearchHistory.enabled.collectAsState()
  val rememberedSearches by app.shortcutSearchHistory.entries.collectAsState()

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(text = "Privacy", style = MaterialTheme.typography.titleMedium)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "Autocomplete suggestions", style = MaterialTheme.typography.bodyMedium)
          Text(
            text =
              "Fetch query suggestions from third-party services while typing shortcut searches",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
          checked = autocompleteSuggestionsEnabled.value,
          onCheckedChange = { enabled ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.SEARCH_SHORTCUTS_ENABLED] = enabled
              }
            }
          },
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "Remember in-app searches", style = MaterialTheme.typography.bodyMedium)
          Text(
            text =
              "Searches you send to apps through search shortcuts show up again when you type " +
                "part of them. Kept only on this device; turning this off forgets them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
          checked = rememberSearches,
          onCheckedChange = { app.shortcutSearchHistory.setEnabled(it) },
        )
      }
      if (rememberedSearches.isNotEmpty()) {
        val count = rememberedSearches.size
        TextButton(
          onClick = { app.shortcutSearchHistory.clear() },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Clear $count remembered ${if (count == 1) "search" else "searches"}")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "Crash reporting", style = MaterialTheme.typography.bodyMedium)
          Text(
            text = "Send anonymous error logs to Sentry to help us fix bugs",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
          checked = crashReportingEnabled,
          onCheckedChange = { enabled ->
            app.setConsent(enabled)
            crashReportingEnabled = enabled
          },
        )
      }

      TextButton(onClick = { showPrivacyPolicy = true }, modifier = Modifier.fillMaxWidth()) {
        Text("View Privacy Policy")
      }
    }
  }

  if (showPrivacyPolicy) {
    val policyText = remember { loadPrivacyPolicyText(context) }
    PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false }, policyText = policyText)
  }
}

@Composable
private fun BackupRestoreCard(onExportBackup: () -> Unit) {
  val context = LocalContext.current
  val activity = context as? MainActivity

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(text = "Backup & Restore", style = MaterialTheme.typography.titleMedium)
      Text(
        text =
          "Export settings, snippets, shortcuts, favorites, browser bookmarks, widgets and optional backgrounds to a .searchlauncher file",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onExportBackup, modifier = Modifier.weight(1f)) { Text("Export") }

        OutlinedButton(onClick = { activity?.importBackup() }, modifier = Modifier.weight(1f)) {
          Text("Import")
        }
      }
    }
  }
}

fun hasUsageStatsPermission(context: Context): Boolean {
  return try {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        @Suppress("DEPRECATION")
        appOps.unsafeCheckOpNoThrow(
          AppOpsManager.OPSTR_GET_USAGE_STATS,
          android.os.Process.myUid(),
          context.packageName,
        )
      } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(
          AppOpsManager.OPSTR_GET_USAGE_STATS,
          android.os.Process.myUid(),
          context.packageName,
        )
      }
    mode == AppOpsManager.MODE_ALLOWED
  } catch (e: Exception) {
    false
  }
}

@Composable
fun rememberPermissionState(check: () -> Boolean): State<Boolean> {
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  val state = remember { mutableStateOf(check()) }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        state.value = check()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  return state
}

@Composable
private fun AboutCard() {
  val context = LocalContext.current
  var showFeedback by remember { mutableStateOf(false) }
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = "Made with love by Ontola",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text(
        text =
          "${com.searchlauncher.app.BuildConfig.VERSION_NAME} · ${com.searchlauncher.app.BuildConfig.GIT_HASH} · ${com.searchlauncher.app.BuildConfig.BUILD_DATE}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
      )

      OutlinedButton(onClick = { showFeedback = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Send feedback")
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
          onClick = {
            openUrl(context, "https://play.google.com/store/apps/details?id=com.searchlauncher.app")
          },
          modifier = Modifier.weight(1f),
        ) {
          Text("Play Store")
        }
        OutlinedButton(
          onClick = { openUrl(context, "https://github.com/ontola/searchlauncher") },
          modifier = Modifier.weight(1f),
        ) {
          Text("Source code")
        }
      }

      TextButton(onClick = { openUrl(context, "https://searchlauncher.eu/") }) {
        Text("searchlauncher.eu")
      }
    }
  }

  if (showFeedback) {
    FeedbackDialog(onDismiss = { showFeedback = false })
  }
}

private fun openUrl(context: Context, url: String) {
  context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}
