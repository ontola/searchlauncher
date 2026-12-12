package com.searchlauncher.app.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class AddonPermissionsTest {
  @Test
  fun allSitesIsOneLineAndInternalPermissionsAreLeftOut() {
    assertEquals(
      listOf("Read and change your data on all websites", "Access browser tabs"),
      AddonPermissions.describe(
        arrayOf("storage", "alarms", "tabs"),
        arrayOf("<all_urls>", "*://*.example.com/*"),
      ),
    )
  }

  @Test
  fun namedSitesAreListed() {
    assertEquals(
      listOf("Read and change your data for github.com"),
      AddonPermissions.describe(emptyArray(), arrayOf("https://github.com/*", "*://*.github.com/*")),
    )
    assertEquals(
      listOf("Read and change your data on a.com, b.com and c.com"),
      AddonPermissions.describe(
        emptyArray(),
        arrayOf("https://c.com/*", "https://a.com/*", "https://b.com/*"),
      ),
    )
  }

  @Test
  fun nothingToSayGivesAnEmptyList() {
    assertEquals(emptyList<String>(), AddonPermissions.describe(arrayOf("storage"), emptyArray()))
  }
}
