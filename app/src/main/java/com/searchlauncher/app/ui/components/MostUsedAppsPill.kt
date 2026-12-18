package com.searchlauncher.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/**
 * One-line pill above the recents row of a fresh install: "Show your most used apps here". Tapping
 * it opens Android's Usage Access screen; the ✕ hides it for good.
 */
@Composable
fun MostUsedAppsPill(onClick: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier = modifier.fillMaxWidth().padding(bottom = 6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text =
            buildAnnotatedString {
              append("Show your ")
              withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                append("most used apps")
              }
              append(" here")
            },
          style = MaterialTheme.typography.bodyMedium,
          modifier =
            Modifier.clip(RoundedCornerShape(16.dp))
              .clickable(role = Role.Button, onClick = onClick)
              .padding(start = 14.dp, top = 7.dp, bottom = 7.dp, end = 4.dp),
        )
        Icon(
          imageVector = Icons.Default.Close,
          contentDescription = "Dismiss",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier =
            Modifier.padding(end = 6.dp)
              .clip(CircleShape)
              .clickable(role = Role.Button, onClick = onDismiss)
              .padding(4.dp)
              .size(16.dp),
        )
      }
    }
  }
}

/** Opens the Usage Access screen, on this app's own entry where the device supports that. */
fun openUsageAccessSettings(context: Context) {
  val direct =
    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}"))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  try {
    context.startActivity(direct)
  } catch (_: ActivityNotFoundException) {
    try {
      context.startActivity(
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
    } catch (_: ActivityNotFoundException) {}
  }
}
