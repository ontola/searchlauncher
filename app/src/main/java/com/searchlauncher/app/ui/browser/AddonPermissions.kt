package com.searchlauncher.app.ui.browser

/**
 * Plain-language lines for an add-on's permission prompt, in the spirit of Firefox's own wording.
 * Permissions with nothing to tell the user (alarms, storage, internal ones) are left out.
 */
internal object AddonPermissions {
  private val DESCRIPTIONS =
    linkedMapOf(
      "<all_urls>" to "Read and change your data on all websites",
      "bookmarks" to "Read and change bookmarks",
      "browserSettings" to "Read and change browser settings",
      "browsingData" to "Clear recent browsing history, cookies and related data",
      "clipboardRead" to "Get data from the clipboard",
      "clipboardWrite" to "Put data on the clipboard",
      "declarativeNetRequest" to "Block content on any page",
      "downloads" to "Download files and read and change the browser's download history",
      "downloads.open" to "Open files downloaded to your phone",
      "geolocation" to "Access your location",
      "history" to "Access browsing history",
      "management" to "Monitor extension usage and manage themes",
      "nativeMessaging" to "Exchange messages with programs other than the browser",
      "notifications" to "Show you notifications",
      "privacy" to "Read and change privacy settings",
      "proxy" to "Control browser proxy settings",
      "sessions" to "Access recently closed tabs",
      "tabs" to "Access browser tabs",
      "topSites" to "Access browsing history",
      "webNavigation" to "Access browser activity during navigation",
    )

  fun describe(permissions: Array<String>, origins: Array<String>): List<String> {
    val lines = mutableListOf<String>()
    val allSites =
      origins.any { it == "<all_urls>" || it.startsWith("*://*/") || it.matches(ALL_HOSTS) }
    if (allSites) {
      lines += DESCRIPTIONS.getValue("<all_urls>")
    } else {
      val hosts =
        origins.mapNotNull { origin -> HOST.find(origin)?.groupValues?.get(1) }.distinct().sorted()
      when {
        hosts.size == 1 -> lines += "Read and change your data for ${hosts[0]}"
        hosts.size in 2..4 ->
          lines +=
            "Read and change your data on ${hosts.dropLast(1).joinToString(", ")} " +
              "and ${hosts.last()}"
        hosts.size > 4 -> lines += "Read and change your data on ${hosts.size} sites"
      }
    }
    for ((permission, text) in DESCRIPTIONS) {
      if (permission == "<all_urls>") continue
      if (permission in permissions && text !in lines) lines += text
    }
    return lines
  }

  private val ALL_HOSTS = Regex("""^(\*|https?)://\*/.*$""")
  private val HOST = Regex("""^[a-z*]+://(?:\*\.)?([^/]+)/""")
}
