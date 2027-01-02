package com.searchlauncher.app.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FeedbackReportTest {

  @Test
  fun titleHoldsNoUserTextOrEmail() {
    val report =
      FeedbackReport.build(
        userMessage = "The keyboard covers the first result",
        contactEmail = " ada@example.com ",
        diagnostics = sample(),
      )

    assertEquals("Feedback (settings)", report!!.eventMessage)
    assertEquals("The keyboard covers the first result", report.fullText)
    assertEquals("ada@example.com", report.contactEmail)
    val summary = report.extras["device_summary"].orEmpty()
    assertTrue(summary.contains("device: Google Pixel 8 (google/shiba)"))
    assertTrue(summary.contains("android: 14 (API 34) patch 2026-09-01"))
    assertFalse(summary.contains("ada@example.com"))
    assertEquals("Pixel 8", report.tags["device_model"])
    assertEquals("14", report.tags["android_release"])
    assertEquals("128.0.6613.88", report.extras["webview"])
    assertEquals("0.0.44", report.extras["version_name"])
  }

  @Test
  fun emptyMessageUsesTheFallbackWhenGiven() {
    val report =
      FeedbackReport.build(
        "  ",
        null,
        sample(),
        fallbackMessage = "Page report",
        screen = "browser",
      )
    assertEquals("Feedback (browser)", report!!.eventMessage)
    assertEquals("Page report", report.fullText)
    assertNull(FeedbackReport.build("  ", null, sample(), fallbackMessage = null))
  }

  @Test
  fun blankMessageIsRejectedAndBlankEmailIsOmitted() {
    assertNull(FeedbackReport.build("   ", "ada@example.com", sample()))
    val report = FeedbackReport.build("Hello", "  ", sample())
    assertNull(report!!.contactEmail)
  }

  @Test
  fun longMessageIsKeptWhole() {
    val report = FeedbackReport.build("x".repeat(8000), null, sample())
    assertEquals("x".repeat(8000), report!!.fullText)
    assertEquals("Feedback (settings)", report.eventMessage)
  }

  @Test
  fun tagsMarkFeedback() {
    val report = FeedbackReport.build("Search is slow", null, sample(), screen = "browser")!!
    assertEquals("feedback", report.tags["soort"])
    assertEquals("android", report.tags["platform"])
    assertEquals("browser", report.tags["scherm"])
    assertEquals(sample().versionName, report.tags["versie"])
  }

  @Test
  fun collectReadsThisDevice() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val diagnostics = FeedbackDiagnostics.collect(context)

    assertTrue(diagnostics.versionName.isNotBlank())
    assertTrue(diagnostics.sdkInt >= 33)
    assertTrue(diagnostics.model.isNotBlank())
    assertTrue(diagnostics.format().contains("android:"))
    assertTrue(diagnostics.tags()["feedback"] == "user")
  }

  private fun sample() =
    FeedbackDiagnostics(
      versionName = "0.0.44",
      versionCode = 282,
      gitHash = "abc123",
      buildDate = "2026-09-21",
      debuggable = false,
      manufacturer = "Google",
      brand = "google",
      model = "Pixel 8",
      device = "shiba",
      androidRelease = "14",
      sdkInt = 34,
      securityPatch = "2026-09-01",
      abis = "arm64-v8a",
      locale = "en-US",
      screenWidthPx = 1080,
      screenHeightPx = 2400,
      densityDpi = 440,
      webViewVersion = "128.0.6613.88",
      installer = "com.android.vending",
      defaultLauncher = true,
      defaultBrowser = false,
      availMemoryMb = 2400,
      totalMemoryMb = 7600,
    )
}
