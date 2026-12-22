package com.searchlauncher.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.datastore.preferences.core.edit
import coil.compose.AsyncImage
import com.google.android.material.color.utilities.Hct
import com.searchlauncher.app.SearchLauncherApp
import com.searchlauncher.app.util.rethrowIfCancellation
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
@android.annotation.SuppressLint("FlowOperatorInvokedInComposition", "RestrictedApi")
fun ThemeSettingsCard() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val themeColor by
    remember {
        context.dataStore.data.map { it[PreferencesKeys.THEME_COLOR] ?: 0xFF5E6D4E.toInt() }
      }
      .collectAsState(initial = 0xFF5E6D4E.toInt())

  val themeSaturation by
    remember { context.dataStore.data.map { it[PreferencesKeys.THEME_SATURATION] ?: 50f } }
      .collectAsState(initial = 50f)
  val darkMode by
    remember { context.dataStore.data.map { it[PreferencesKeys.DARK_MODE] ?: 0 } }
      .collectAsState(initial = 0)
  val isOled by
    remember { context.dataStore.data.map { it[PreferencesKeys.OLED_MODE] ?: false } }
      .collectAsState(initial = false)

  val lastBackgroundUriString by
    remember { context.dataStore.data.map { it[PreferencesKeys.BACKGROUND_LAST_IMAGE_URI] } }
      .collectAsState(initial = null)

  val app = context.applicationContext as SearchLauncherApp
  val managedWallpapers by app.wallpaperRepository.wallpapers.collectAsState()

  val currentWallpaperUri =
    remember(lastBackgroundUriString, managedWallpapers) {
      val wallpapers: List<Uri> = managedWallpapers
      wallpapers.find { uri -> uri.toString() == lastBackgroundUriString }
        ?: wallpapers.firstOrNull()
    }

  var showColorPickerDialog by remember { mutableStateOf(false) }
  var showImageColorPickerDialog by remember { mutableStateOf(false) }

  val lockPortrait by
    remember { PortraitLock.flow(context) }.collectAsState(initial = PortraitLock.cached(context))

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(text = "Lock to portrait", style = MaterialTheme.typography.titleMedium)
          Text(
            text = "Keep the home screen in portrait even when auto-rotate is on.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = lockPortrait,
          onCheckedChange = { checked ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.LOCK_PORTRAIT] = checked
              }
              PortraitLock.updateCache(context, checked)
            }
          },
        )
      }

      HorizontalDivider()

      val lockWidgets by
        remember { context.dataStore.data.map { it[PreferencesKeys.LOCK_WIDGETS] ?: false } }
          .collectAsState(initial = false)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(text = "Lock widgets", style = MaterialTheme.typography.titleMedium)
          Text(
            text =
              "Keep widgets from being resized, moved, or deleted by a long press. Turn this off to edit them again.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = lockWidgets,
          onCheckedChange = { checked ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.LOCK_WIDGETS] = checked
              }
            }
          },
        )
      }

      HorizontalDivider()

      // OLED Toggle (only if dark mode is enabled or system is dark)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(text = "OLED Mode", style = MaterialTheme.typography.titleMedium)
          Text(
            text = "Use true black background in dark mode",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = isOled,
          onCheckedChange = { checked ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.OLED_MODE] = checked
              }
            }
          },
        )
      }

      HorizontalDivider()

      SearchBarOpacitySetting()

      HorizontalDivider()

      FrostedGlassSetting()

      HorizontalDivider()

      // Theme Color section
      Text(
        text = "Theme Color",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth(),
      )

      // Auto from wallpaper toggle
      val autoThemeFromWallpaper by
        remember {
            context.dataStore.data.map { it[PreferencesKeys.AUTO_THEME_FROM_WALLPAPER] ?: true }
          }
          .collectAsState(initial = true)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(text = "Auto from wallpaper", style = MaterialTheme.typography.bodyMedium)
          Text(
            text = "Tint the UI from the wallpaper currently behind the search bar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = autoThemeFromWallpaper,
          onCheckedChange = { checked ->
            scope.launch {
              context.dataStore.edit { preferences ->
                preferences[PreferencesKeys.AUTO_THEME_FROM_WALLPAPER] = checked
              }
            }
          },
        )
      }

      HorizontalDivider()

      AppIconsSetting()

      // Manual color picker (only show when auto is disabled)
      if (!autoThemeFromWallpaper) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Current color circle
          Box(
            modifier =
              Modifier.size(48.dp)
                .clip(CircleShape)
                .background(
                  Color(
                    Hct.from(
                        Hct.fromInt(themeColor).hue,
                        themeSaturation.toDouble(),
                        Hct.fromInt(themeColor).tone,
                      )
                      .toInt()
                  )
                )
                .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clickable { showColorPickerDialog = true }
          )

          // Pick from image button
          if (managedWallpapers.isNotEmpty()) {
            OutlinedButton(
              onClick = { showImageColorPickerDialog = true },
              modifier = Modifier.weight(1f),
            ) {
              Text("Pick from Image")
            }
          }
        }
      }

      HorizontalDivider()

      // Dark Mode section
      Text(
        text = "Dark Mode",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth(),
      )
      val modes = listOf("System", "Light", "Dark")
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        modes.forEachIndexed { index, mode ->
          OutlinedButton(
            onClick = {
              scope.launch {
                context.dataStore.edit { preferences ->
                  preferences[PreferencesKeys.DARK_MODE] = index
                }
              }
            },
            modifier = Modifier.weight(1f),
            colors =
              if (darkMode == index) {
                ButtonDefaults.outlinedButtonColors(
                  containerColor = MaterialTheme.colorScheme.secondaryContainer,
                  contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
              } else {
                ButtonDefaults.outlinedButtonColors()
              },
          ) {
            Text(mode)
          }
        }
      }
    }
  }

  // Color picker dialog with sliders
  if (showColorPickerDialog) {
    ColorPickerDialog(
      currentColor = themeColor,
      currentSaturation = themeSaturation,
      onDismiss = { showColorPickerDialog = false },
      onColorSelected = { color, saturation ->
        scope.launch {
          context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_COLOR] = color
            preferences[PreferencesKeys.THEME_SATURATION] = saturation
          }
        }
        showColorPickerDialog = false
      },
    )
  }

  // Fullscreen image color picker dialog
  currentWallpaperUri?.let { uri: Uri ->
    if (showImageColorPickerDialog) {
      ImageColorPickerDialog(
        imageUri = uri.toString(),
        onDismiss = { showImageColorPickerDialog = false },
        onColorSelected = { color, saturation ->
          scope.launch {
            context.dataStore.edit { preferences ->
              preferences[PreferencesKeys.THEME_COLOR] = color
              preferences[PreferencesKeys.THEME_SATURATION] = saturation
            }
          }
          showImageColorPickerDialog = false
        },
      )
    }
  }
}

@Composable
@android.annotation.SuppressLint("RestrictedApi")
private fun ColorPickerDialog(
  currentColor: Int,
  currentSaturation: Float,
  onDismiss: () -> Unit,
  onColorSelected: (Int, Float) -> Unit,
) {
  val hct = remember(currentColor) { Hct.fromInt(currentColor) }
  var hue by remember(currentColor) { mutableStateOf(hct.hue.toFloat()) }
  var saturation by remember(currentSaturation) { mutableStateOf(currentSaturation) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pick a Color") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Hue", style = MaterialTheme.typography.titleSmall)
        Box(contentAlignment = Alignment.Center) {
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape)
                .background(
                  brush =
                    Brush.horizontalGradient(
                      colors =
                        listOf(
                          Color.Red,
                          Color.Yellow,
                          Color.Green,
                          Color.Cyan,
                          Color.Blue,
                          Color.Magenta,
                          Color.Red,
                        )
                    )
                )
          )
          Slider(
            value = hue,
            onValueChange = { hue = it },
            valueRange = 0f..360f,
            colors =
              SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
              ),
          )
        }

        Text("Saturation", style = MaterialTheme.typography.titleSmall)
        Slider(value = saturation, onValueChange = { saturation = it }, valueRange = 0f..100f)

        // Palette Preview
        Row(
          modifier = Modifier.fillMaxWidth().height(48.dp).clip(MaterialTheme.shapes.medium),
          horizontalArrangement = Arrangement.Center,
        ) {
          val tones = listOf(10.0, 40.0, 90.0) // Darkest, Primary, Lightest
          tones.forEach { tone ->
            val colorInt = Hct.from(hue.toDouble(), saturation.toDouble(), tone).toInt()
            Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(colorInt)))
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          val newColor = Hct.from(hue.toDouble(), 48.0, 40.0).toInt()
          onColorSelected(newColor, saturation)
        }
      ) {
        Text("Apply")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
@android.annotation.SuppressLint("RestrictedApi")
private fun ImageColorPickerDialog(
  imageUri: String,
  onDismiss: () -> Unit,
  onColorSelected: (Int, Float) -> Unit,
) {
  val context = LocalContext.current
  var imageBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
  var imageSize by remember { mutableStateOf<Size?>(null) }

  LaunchedEffect(imageUri) {
    withContext(Dispatchers.IO) {
      try {
        val uri = android.net.Uri.parse(imageUri)
        val bitmap = decodeSampledColorPickerBitmap(context, uri)
        withContext(Dispatchers.Main) { imageBitmap = bitmap }
      } catch (e: Exception) {
        e.rethrowIfCancellation()
        // Silently fail
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose { imageBitmap?.let { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() } }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
      AsyncImage(
        model = android.net.Uri.parse(imageUri),
        contentDescription = "Pick color from image",
        contentScale = ContentScale.Fit,
        modifier =
          Modifier.fillMaxSize()
            .pointerInput(imageBitmap) {
              if (imageBitmap == null) return@pointerInput

              detectTapGestures { offset ->
                imageSize?.let { size ->
                  imageBitmap?.let { bitmap ->
                    val x =
                      (offset.x / size.width * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                    val y =
                      (offset.y / size.height * bitmap.height)
                        .toInt()
                        .coerceIn(0, bitmap.height - 1)

                    val pixelColor = bitmap.getPixel(x, y)
                    val hct = Hct.fromInt(pixelColor)

                    val newColor = Hct.from(hct.hue, hct.chroma.coerceIn(0.0, 100.0), 40.0).toInt()
                    val saturationPercent =
                      (hct.chroma / 100.0 * 100.0).toFloat().coerceIn(0f, 100f)

                    onColorSelected(newColor, saturationPercent)
                  }
                }
              }
            }
            .onGloballyPositioned { coordinates -> imageSize = coordinates.size.toSize() },
      )

      // Close button
      IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
        Icon(
          Icons.Default.Close,
          contentDescription = "Close",
          tint = Color.White,
          modifier = Modifier.size(32.dp),
        )
      }

      // Instruction text
      Text(
        text = "Tap anywhere on the image to pick a color",
        color = Color.White,
        style = MaterialTheme.typography.bodyLarge,
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .padding(32.dp)
            .background(Color.Black.copy(alpha = 0.7f), MaterialTheme.shapes.medium)
            .padding(16.dp),
      )
    }
  }
}

private fun decodeSampledColorPickerBitmap(
  context: android.content.Context,
  uri: android.net.Uri,
): Bitmap? {
  val maxDimension =
    maxOf(
      context.resources.displayMetrics.widthPixels,
      context.resources.displayMetrics.heightPixels,
    )
  val bounds =
    BitmapFactory.Options().apply {
      inJustDecodeBounds = true
      context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, this)
      }
    }
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

  val options =
    BitmapFactory.Options().apply {
      inSampleSize = calculateColorPickerSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
  return context.contentResolver.openInputStream(uri)?.use {
    BitmapFactory.decodeStream(it, null, options)
  }
}

private fun calculateColorPickerSampleSize(width: Int, height: Int, maxDimension: Int): Int {
  var inSampleSize = 1
  while (maxOf(width, height) / inSampleSize > maxDimension) {
    inSampleSize *= 2
  }
  return inSampleSize
}

/**
 * Stretches a chosen wallpaper photo under the keyboard and blurs it behind the search bar and the
 * keyboard. Only a photo picked in the launcher can be blurred; the system wallpaper is drawn by
 * the system behind the window.
 */
@Composable
private fun FrostedGlassSetting() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val enabled by
    remember { context.dataStore.data.map { it[PreferencesKeys.FROSTED_GLASS] ?: false } }
      .collectAsState(initial = false)
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(text = "Frosted glass", style = MaterialTheme.typography.titleMedium)
      Text(
        text =
          "The keyboard follows the opacity above. With a photo picked in SearchLauncher, the " +
            "photo also fills the screen behind the keys and shows blurred behind the bar and keys.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = enabled,
      onCheckedChange = { checked ->
        scope.launch { context.dataStore.edit { it[PreferencesKeys.FROSTED_GLASS] = checked } }
      },
    )
  }
}

/**
 * How see-through the search bar's background is on the home screen. Only the background fades:
 * hint, query and icons stay fully opaque, so the bar stays readable on any wallpaper.
 */
@Composable
private fun SearchBarOpacitySetting() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val stored by
    remember {
        context.dataStore.data.map {
          (it[PreferencesKeys.SEARCH_BAR_OPACITY] ?: 1f).coerceIn(0f, 1f)
        }
      }
      .collectAsState(initial = 1f)
  // Follows the finger while dragging; written to disk once, when the drag ends.
  var dragging by remember { mutableStateOf<Float?>(null) }
  val value = dragging ?: stored

  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = "Search bar opacity", style = MaterialTheme.typography.titleMedium)
      Text(
        text = "${(value * 100).roundToInt()}%",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    Text(
      text = "How much of the wallpaper shows through the search bar. Text and icons stay solid.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Slider(
      value = value,
      onValueChange = { dragging = it },
      onValueChangeFinished = {
        val chosen = dragging ?: return@Slider
        scope.launch {
          context.dataStore.edit { it[PreferencesKeys.SEARCH_BAR_OPACITY] = chosen }
          dragging = null
        }
      },
      valueRange = 0f..1f,
      steps = 19,
    )
  }
}
