package com.searchlauncher.app.ui

import android.content.ComponentName
import androidx.datastore.preferences.core.mutablePreferencesOf
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParserFactory

@RunWith(RobolectricTestRunner::class)
class IconPacksTest {

  private fun parse(xml: String): AppFilter {
    val parser = XmlPullParserFactory.newInstance().newPullParser()
    parser.setInput(StringReader(xml))
    return AppFilter.parse(parser)
  }

  private val sample =
    """
    <resources>
      <iconback img1="back_a" img2="back_b" />
      <iconmask img1="mask" />
      <iconupon img1="" />
      <scale factor="0.8" />
      <item component="ComponentInfo{com.example.mail/com.example.mail.Inbox}" drawable="mail" />
      <item component="ComponentInfo{com.example.mail/.Compose}" drawable="mail_compose" />
      <item component="ComponentInfo{com.example.maps/com.example.maps.Main}" drawable="maps" />
      <item component=":CALENDAR" drawable="calendar" />
      <item component="ComponentInfo{com.example.broken}" drawable="broken" />
    </resources>
    """
      .trimIndent()

  @Test
  fun parse_readsComponentsAndFitSettings() {
    val filter = parse(sample)
    assertEquals(
      mapOf(
        "com.example.mail/com.example.mail.Inbox" to "mail",
        "com.example.mail/com.example.mail.Compose" to "mail_compose",
        "com.example.maps/com.example.maps.Main" to "maps",
      ),
      filter.components,
    )
    assertEquals(listOf("back_a", "back_b"), filter.backs)
    assertEquals("mask", filter.mask)
    assertNull("an empty img1 means no overlay", filter.upon)
    assertEquals(0.8f, filter.scale, 0.0001f)
  }

  @Test
  fun drawableFor_prefersTheExactActivityThenFallsBackToThePackage() {
    val filter = parse(sample)
    assertEquals(
      "mail_compose",
      filter.drawableFor(
        "com.example.mail",
        ComponentName("com.example.mail", "com.example.mail.Compose"),
      ),
    )
    // A launcher activity the pack doesn't list still gets the pack's icon for that app.
    assertEquals(
      "mail",
      filter.drawableFor("com.example.mail", ComponentName("com.example.mail", "x.Other")),
    )
    assertEquals("maps", filter.drawableFor("com.example.maps", null))
    assertNull(filter.drawableFor("com.example.unknown", null))
  }

  @Test
  fun iconStyle_packWinsOverThemedAndOldThemedSettingStillWorks() {
    val themedOnly = mutablePreferencesOf(PreferencesKeys.THEMED_ICONS to true)
    assertEquals(IconStyle(themed = true), IconStyle.from(themedOnly))

    val both =
      mutablePreferencesOf(
        PreferencesKeys.THEMED_ICONS to true,
        PreferencesKeys.ICON_PACK to "com.example.pack",
        PreferencesKeys.ICON_PACK_FIT_OTHERS to false,
      )
    val style = IconStyle.from(both)
    assertEquals("com.example.pack", style.iconPack)
    assertFalse(style.themed)
    assertFalse(style.fitOthers)

    assertTrue(IconStyle.from(mutablePreferencesOf()).isDefault)
  }
}
