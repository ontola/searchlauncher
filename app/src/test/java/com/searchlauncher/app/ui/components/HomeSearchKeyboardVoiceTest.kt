package com.searchlauncher.app.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With nothing typed, Go becomes hold-to-speak: a hold listens, a tap must not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeSearchKeyboardVoiceTest {
  @get:Rule val compose = createComposeRule()

  private val events = mutableListOf<String>()
  private var went = 0

  private fun setKeyboard() {
    compose.setContent {
      MaterialTheme {
        HomeSearchKeyboard(
          {},
          {},
          { went++ },
          Modifier.requiredWidth(400.dp).height(243.dp),
          voiceInput =
            KeyboardVoiceInput(
              listening = false,
              level = { 0f },
              onStart = { events += "start" },
              onStop = { events += "stop" },
            ),
        )
      }
    }
  }

  @Test
  fun holdingListensUntilRelease() {
    setKeyboard()
    compose.mainClock.autoAdvance = false
    val key = compose.onNodeWithContentDescription("Hold to speak")
    key.performTouchInput { down(center) }
    compose.mainClock.advanceTimeBy(VOICE_HOLD_MILLIS + 100)
    compose.runOnIdle { assertEquals(listOf("start"), events) }
    key.performTouchInput { up() }
    compose.mainClock.advanceTimeBy(50)
    compose.runOnIdle {
      assertEquals(listOf("start", "stop"), events)
      assertEquals(0, went)
    }
  }

  @Test
  fun aShortTapDoesNotListenOrGo() {
    setKeyboard()
    compose.onNodeWithContentDescription("Hold to speak").performTouchInput {
      down(center)
      up()
    }
    compose.waitForIdle()
    compose.runOnIdle {
      assertEquals(emptyList<String>(), events)
      assertEquals(0, went)
    }
  }
}
