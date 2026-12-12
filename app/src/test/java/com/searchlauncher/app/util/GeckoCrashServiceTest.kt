package com.searchlauncher.app.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GeckoCrashServiceTest {

  @Test
  fun keepsOnlyTheAnnotationsThatDescribeTheCrash() {
    val annotations =
      GeckoCrashService.parseAnnotations(
        """{"MozCrashReason":"MOZ_CRASH(GPU lost)","ProcessType":"gpu","BuildID":"2026","Vendor":"Mozilla","GraphicsCriticalError":"  ","Notes":"${"x".repeat(600)}"}"""
      )

    assertEquals("MOZ_CRASH(GPU lost)", annotations["MozCrashReason"])
    assertEquals("gpu", annotations["ProcessType"])
    assertFalse("BuildID" in annotations)
    assertFalse("GraphicsCriticalError" in annotations)
    assertEquals(500, annotations["Notes"]?.length)
  }

  @Test
  fun unreadableAnnotationsGiveNothing() {
    assertEquals(emptyMap<String, String>(), GeckoCrashService.parseAnnotations("not json"))
  }

  @Test
  fun lastCrashSaysHowLongAgoAndWhichProcess() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertNull(GeckoCrashService.lastCrash(context))

    repeat(25) { index ->
      GeckoCrashService.record(
        context,
        GeckoChildCrash(
          atMillis = 1_000L * index,
          processType = if (index == 24) "gpu" else "tab",
          visibility = "FOREGROUND_CHILD",
          remoteType = null,
          annotations = mapOf("MozCrashReason" to "MOZ_CRASH(lost\ndevice)"),
        ),
      )
    }

    assertEquals(
      "6s ago gpu FOREGROUND_CHILD MOZ_CRASH(lost device)",
      GeckoCrashService.lastCrash(context, now = 30_000L),
    )
    assertEquals(20, context.filesDir.resolve("gecko-child-crashes.log").readLines().size)
  }
}
