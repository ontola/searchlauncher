package com.searchlauncher.app.ui.browser

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.Image as GeckoImage

/**
 * The add-on buttons at the top of the ⋮ menu, each with its badge (#265, mockup 2A). Shows nothing
 * when no add-on has a button.
 */
@Composable
internal fun GeckoAddonButtonsRow(page: GeckoPage, onClick: (AddonAction) -> Unit) {
  val buttons = GeckoAddonActions.buttons(page.addonActions)
  if (buttons.isEmpty()) return
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 8.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    for (button in buttons) {
      val enabled = button.action.enabled != false
      // Not an IconButton: that clips to a circle, which cut off square icons.
      // The badge sits outside the clipped ripple area, or the rounded corner cuts it off.
      Box(Modifier.size(48.dp)) {
        Box(
          modifier =
            Modifier.matchParentSize()
              .clip(RoundedCornerShape(12.dp))
              .clickable(enabled = enabled, role = Role.Button) { onClick(button) }
              .semantics { contentDescription = button.name },
          contentAlignment = Alignment.Center,
        ) {
          AddonIcon(
            button.action.icon ?: button.extension.metaData.icon,
            28.dp,
            Modifier.alpha(if (enabled) 1f else 0.4f),
          )
        }
        val badge = button.action.badgeText?.takeUnless(String::isBlank)
        if (badge != null) {
          Text(
            badge,
            color =
              button.action.badgeTextColor?.let(::Color) ?: MaterialTheme.colorScheme.onPrimary,
            fontSize = 9.sp,
            lineHeight = 10.sp,
            maxLines = 1,
            modifier =
              Modifier.align(Alignment.TopEnd)
                .widthIn(max = 30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(
                  button.action.badgeBackgroundColor?.let(::Color)
                    ?: MaterialTheme.colorScheme.primary
                )
                .padding(horizontal = 3.dp, vertical = 1.dp),
          )
        }
      }
    }
  }
  HorizontalDivider()
}

@Composable
private fun AddonIcon(image: GeckoImage?, size: Dp, modifier: Modifier = Modifier) {
  val px = with(LocalDensity.current) { size.roundToPx() }
  val bitmap by
    produceState<ImageBitmap?>(null, image, px) {
      value =
        image?.let { source ->
          suspendCancellableCoroutine { continuation ->
            runCatching {
                source
                  .getBitmap(px)
                  .accept(
                    { continuation.resume(it?.asImageBitmap()) },
                    { continuation.resume(null) },
                  )
              }
              .onFailure { continuation.resume(null) }
          }
        }
    }
  val loaded = bitmap
  if (loaded != null) Image(loaded, contentDescription = null, modifier.size(size))
  else Icon(Icons.Default.Extension, contentDescription = null, modifier.size(size))
}

/** An add-on's popup in a sheet over this browser window, while the add-on has one open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GeckoAddonPopupSheet(activity: Activity) {
  val popup = GeckoAddonActions.popup?.takeIf { it.belongsTo(activity) } ?: return
  val extension = popup.extension
  ModalBottomSheet(
    onDismissRequest = GeckoAddonActions::closePopup,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    // The popup page owns its drags; the sheet closes with the button, back or a tap outside.
    sheetGesturesEnabled = false,
  ) {
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.7f)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        AddonIcon(extension.metaData.icon, 24.dp)
        Text(
          extension.metaData.name ?: "Add-on",
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        if (extension.metaData.optionsPageUrl != null) {
          IconButton(onClick = { GeckoAddonActions.openOptions(activity, extension) }) {
            Icon(Icons.Default.Settings, "${extension.metaData.name ?: "Add-on"} settings")
          }
        }
        IconButton(onClick = GeckoAddonActions::closePopup) { Icon(Icons.Default.Close, "Close") }
      }
      HorizontalDivider()
      Surface(Modifier.fillMaxWidth().weight(1f), color = Color.White) {
        key(popup) {
          AndroidView(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            factory = { context ->
              GeckoView(context).also {
                if (!com.searchlauncher.app.BuildConfig.GECKO_SURFACE_VIEW) {
                  it.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
                }
                it.setSession(popup.session)
                popup.shown = true
              }
            },
            onRelease = { view ->
              view.releaseSession()
              if (popup.session.isOpen) popup.session.close()
            },
          )
        }
      }
    }
  }
}
