package com.searchlauncher.app.ui.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mozilla.geckoview.WebExtension

/**
 * Settings › Browser › Add-ons: what is installed, turn each on or off, remove it, and a way to
 * find more on addons.mozilla.org. The list only loads Gecko when it is opened.
 */
@Composable
internal fun GeckoAddonsSettings() {
  val context = LocalContext.current
  var open by remember { mutableStateOf(false) }

  OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Add-ons") }
  Text(
    "Install Firefox add-ons such as uBlock Origin or Dark Reader from addons.mozilla.org",
    style = MaterialTheme.typography.bodySmall,
  )

  if (!open) return

  var addons by remember { mutableStateOf<List<WebExtension>?>(null) }
  var removing by remember { mutableStateOf<WebExtension?>(null) }
  val revision = GeckoAddons.revision
  LaunchedEffect(revision) {
    GeckoAddons.list(context).accept({ addons = it.orEmpty() }, { addons = emptyList() })
  }

  AlertDialog(
    onDismissRequest = { open = false },
    title = { Text("Add-ons") },
    text = {
      Column(
        modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        val list = addons
        when {
          list == null -> Text("Loading…")
          list.isEmpty() ->
            Text(
              "No add-ons yet. Tap Find add-ons, pick one and tap Add to Firefox. Add-ons " +
                "that have a button show it at the top of the browser's menu."
            )
          else ->
            for (addon in list) {
              AddonRow(
                addon,
                onToggle = { GeckoAddons.setEnabled(context, addon, it) },
                onRemove = { removing = addon },
              )
            }
        }
        Text(
          "Add-ons don't run in private tabs.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          open = false
          openInBrowser(context, GeckoAddons.STORE_URL)
        }
      ) {
        Text("Find add-ons")
      }
    },
    dismissButton = { TextButton(onClick = { open = false }) { Text("Close") } },
  )

  removing?.let { addon ->
    AlertDialog(
      onDismissRequest = { removing = null },
      title = { Text("Remove ${addon.metaData.name ?: "add-on"}?") },
      text = { Text("Its settings and data are removed too.") },
      confirmButton = {
        TextButton(
          onClick = {
            GeckoAddons.uninstall(context, addon)
            removing = null
          }
        ) {
          Text("Remove")
        }
      },
      dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun AddonRow(addon: WebExtension, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
  val meta = addon.metaData
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
      Text(
        meta.name ?: addon.id,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        listOfNotNull(meta.version, meta.creatorName).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    if (meta.enabled && meta.optionsPageUrl != null) {
      val context = LocalContext.current
      IconButton(onClick = { GeckoAddonActions.openOptions(context, addon) }) {
        Icon(Icons.Default.Settings, contentDescription = "${meta.name ?: "Add-on"} settings")
      }
    }
    Switch(checked = meta.enabled, onCheckedChange = onToggle)
    IconButton(onClick = onRemove) {
      Icon(Icons.Default.Delete, contentDescription = "Remove ${meta.name ?: "add-on"}")
    }
  }
}

private fun openInBrowser(context: Context, url: String) {
  context.startActivity(
    Intent(Intent.ACTION_VIEW, Uri.parse(url))
      .setClass(context, BrowserActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  )
}
