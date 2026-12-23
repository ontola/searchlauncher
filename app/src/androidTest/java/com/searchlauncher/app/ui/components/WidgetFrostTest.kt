package com.searchlauncher.app.ui.components

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 31)
class WidgetFrostTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun onlyCoveredPartOfLiveViewBlursAndClearingResultsRestoresIt() {
    val searching = mutableStateOf(true)
    compose.setContent {
      val region =
        with(LocalDensity.current) {
          FrostedRegion(Rect(0f, 124.dp.toPx(), 200.dp.toPx(), 224.dp.toPx()))
        }
      Box(
        Modifier.size(200.dp)
          .testTag("widgets")
          .background(Color.Black)
          .frostWidgets({ if (searching.value) listOf(region) else emptyList() }, 24.dp)
      ) {
        AndroidView(
          factory = { View(it).apply { setBackgroundColor(android.graphics.Color.WHITE) } },
          modifier = Modifier.align(Alignment.Center).size(12.dp, 200.dp),
        )
      }
    }
    val row = compose.onNodeWithTag("widgets")
    val pixels = row.captureToImage().toPixelMap()
    val x = pixels.width / 2
    val y = pixels.height * 3 / 4
    assertTrue(pixels[x, pixels.height / 4].red > 0.95f)
    assertTrue(pixels[x, y].red < 0.7f)
    assertTrue(pixels[x + pixels.width / 12, y].red > 0.03f)
    compose.runOnIdle { searching.value = false }
    assertTrue(row.captureToImage().toPixelMap()[x, y].red > 0.95f)
  }
}
