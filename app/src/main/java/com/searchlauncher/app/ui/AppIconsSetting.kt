package com.searchlauncher.app.ui

import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One choice in the App icons sheet. [iconPack] is null for System and Themed. */
private data class IconChoice(
  val id: String,
  val name: String,
  val description: String,
  val style: IconStyle,
)

private const val PREVIEW_COUNT = 4

/**
 * The "App icons" row in Appearance (#211). It replaces the old Themed icons switch: tapping it
 * opens a sheet to pick System, Themed or any icon pack installed on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppIconsSetting() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val style = rememberIconStyle()
  var sheetOpen by remember { mutableStateOf(false) }

  val packs by
    produceState(emptyList<IconPacks.Installed>(), sheetOpen) {
      value = withContext(Dispatchers.IO) { IconPacks.installed(context) }
    }
  val apps by
    produceState(emptyList<ComponentName>()) {
      value = withContext(Dispatchers.IO) { launchableApps(context) }
    }

  val choices = buildList {
    add(IconChoice("system", "System icons", "As each app ships them", IconStyle()))
    add(
      IconChoice(
        "themed",
        "Themed",
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
          "Tinted to match the theme, where the app supports it"
        else "Needs Android 13 or newer",
        IconStyle(themed = true),
      )
    )
    for (pack in packs) {
      add(
        IconChoice(
          pack.packageName,
          pack.label,
          "Icon pack",
          IconStyle(iconPack = pack.packageName, fitOthers = style.fitOthers),
        )
      )
    }
  }
  val selectedId = style.iconPack ?: if (style.themed) "themed" else "system"
  val currentPackLabel = packs.firstOrNull { it.packageName == style.iconPack }?.label

  val coverage by
    produceState<Map<String, Int>>(emptyMap(), packs, apps) {
      value =
        withContext(Dispatchers.IO) {
          packs.associate { pack ->
            val loaded = IconPacks.load(context, pack.packageName)
            pack.packageName to
              (loaded?.let { p -> apps.count { p.covers(it.packageName, it) } } ?: 0)
          }
        }
    }

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = "Choose app icons") { sheetOpen = true }
        .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(text = "App icons", style = MaterialTheme.typography.bodyMedium)
      val summary =
        when {
          style.iconPack != null -> {
            val name = currentPackLabel ?: "Icon pack"
            val covered = coverage[style.iconPack]
            if (covered != null && apps.isNotEmpty())
              "$name · $covered of ${apps.size} apps covered"
            else name
          }
          style.themed -> "Themed"
          else -> "System icons"
        }
      Text(
        text = summary,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Icon(
      Icons.AutoMirrored.Filled.KeyboardArrowRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }

  if (!sheetOpen) return

  ModalBottomSheet(
    onDismissRequest = { sheetOpen = false },
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
        "App icons",
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 8.dp),
      )
      Text(
        if (packs.isEmpty())
          "No icon packs installed. Install one from the Play Store or F-Droid and it shows up here."
        else "Icon packs installed on this phone. Get more from the Play Store or F-Droid.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      )

      for (choice in choices) {
        val selected = choice.id == selectedId
        val description =
          coverage[choice.style.iconPack]
            ?.takeIf { apps.isNotEmpty() }
            ?.let { "${choice.description} · covers $it of ${apps.size} apps" }
            ?: choice.description
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(16.dp))
              .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = { scope.launch { saveIconStyle(context, choice.style) } },
              )
              .padding(horizontal = 4.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          RadioButton(selected = selected, onClick = null)
          Column(modifier = Modifier.weight(1f)) {
            Text(choice.name, style = MaterialTheme.typography.bodyLarge)
            Text(
              description,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconPreview(choice.style, apps)
        }
      }

      HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text("Fit other apps to the pack", style = MaterialTheme.typography.bodyLarge)
          Text(
            "Apps the pack doesn't cover get its shape and backdrop, when the pack provides them",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = style.fitOthers,
          enabled = style.iconPack != null,
          onCheckedChange = { checked ->
            scope.launch {
              context.dataStore.edit { it[PreferencesKeys.ICON_PACK_FIT_OTHERS] = checked }
            }
          },
        )
      }
      Spacer(Modifier.height(24.dp))
    }
  }
}

/** A few of the user's apps drawn in [style], so each choice shows what it looks like. */
@Composable
private fun IconPreview(style: IconStyle, apps: List<ComponentName>) {
  val context = LocalContext.current
  val background = MaterialTheme.colorScheme.primary.toArgb()
  val foreground = MaterialTheme.colorScheme.onPrimary.toArgb()
  val icons by
    produceState(emptyList<ImageBitmap>(), style, apps, background, foreground) {
      value =
        withContext(Dispatchers.IO) {
          previewApps(context, style, apps).mapNotNull { app ->
            val plain = runCatching { context.packageManager.getActivityIcon(app) }.getOrNull()
            val styled =
              restyleIcon(context, style, plain, app.packageName, app, background, foreground)
            (styled ?: plain)?.toImageBitmap()
          }
        }
    }
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    for (icon in icons) {
      Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
    }
  }
}

/**
 * For a pack, apps it covers (so the preview shows the pack's own art); otherwise the first few.
 */
private fun previewApps(
  context: Context,
  style: IconStyle,
  apps: List<ComponentName>,
): List<ComponentName> {
  val sorted = apps.sortedBy { it.packageName }
  val pack = style.iconPack?.let { IconPacks.load(context, it) }
  val pool = if (pack != null) sorted.filter { pack.covers(it.packageName, it) } else sorted
  return pool.distinctBy { it.packageName }.take(PREVIEW_COUNT)
}

internal suspend fun saveIconStyle(context: Context, style: IconStyle) {
  context.dataStore.edit { prefs ->
    if (style.iconPack != null) prefs[PreferencesKeys.ICON_PACK] = style.iconPack
    else prefs.remove(PreferencesKeys.ICON_PACK)
    prefs[PreferencesKeys.THEMED_ICONS] = style.themed
  }
}
