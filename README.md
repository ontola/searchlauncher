# SearchLauncher

Android app that lets you search everything on your phone and on the web, and opens what you find in its own ad-blocking browser.

**Get it on [Google Play](https://play.google.com/store/apps/details?id=com.searchlauncher.app).** [GitHub Releases](https://github.com/ontola/searchlauncher/releases/latest) only has **app-release.apk**, the F-Droid build for legacy GitHub/F-Droid installs. It uses the system WebView instead of the Gecko browser engine, and its signing key differs from Play's.

**Website:** [searchlauncher.eu](https://searchlauncher.eu/) (source in [`website/`](website/))

[![Watch the 39 second demo](website/assets/promo-poster.jpg)](https://searchlauncher.eu/#demo)

## Features

- **Built-in home keyboard** - Home search opens with its own QWERTY keyboard, without waiting for the system keyboard animation. Includes numbers/symbols, hold-and-release symbols (hinted in the upper corner of each key; slide while holding to choose accents or alternatives), caps lock (hold Shift), and repeating backspace. Turn off **Settings → Keyboard → Use built-in keyboard** for your preferred keyboard, swipe typing, or other languages. Browser fields and dialogs use your system keyboard.
- **Search everything on your phone** - Apps, their shortcuts, device settings, downloads, upcoming calendar events, sorted smartly by usage.
- **Search everything on the web** - Youtube, google, bing, maps, spotify... Or add your own custom shortcuts!
- **Built-in ad-free browser** - Opens web results in-app, blocking ads and trackers by default. Browse privately in an isolated window. File uploads, picture-in-picture video, and hardware-keyboard shortcuts are included.
- **Tabs at your thumb** - Swipe the search bar sideways to switch tabs or tap the tab counter to see live previews. Swipe sideways from home to return to your last tab.
- **Bookmarks & history** - Save any page under a title you choose, then find it back from the search bar. Pages you visit are searchable too, and both show the site's icon.
- **Keyboard gestures** - With a query, swipe sideways to move the cursor or vertically to scroll results with momentum. With no query, swipe up for the app drawer, down for notifications (left side, or either side if your phone uses one tray), down on the right for quick settings when the phone has a separate tray, or sideways for wallpapers. Configure these in Settings → Keyboard.
- **Downloads** - View progress and history, install downloaded APKs, open files in another app, and delete files. Search for Downloads to open the page. Use Open a file to choose a file through Android, or Browse all downloads to open the system Downloads view. No broad storage permission is required.
- **Speed** - Cached search is available earlier at startup, while background indexing yields to typing.
- **Swipe Wallpapers** - Your background is an interactive picture album.
- **Smart input** - Recognizes phone numbers, emails, calculator queries, and web addresses.
- **App icons history & favorites** - Recently used & favorited apps are shown above the search bar. Optional themed (monochrome) icons match the theme; SearchLauncher's own icon can be themed by Android too.
- **Follows the wallpaper** - Theme color can track the wallpaper behind the search bar (on by default).
- **Widgets** - Add widgets through the search bar, resize them, and toggle visibility by tapping the background. Lock them in Settings (or from a long-press on the wallpaper) so scrolling no longer opens resize or delete.
- **Voice search** - Tap the mic to speak your query
- **Snippets** - Fast access to frequently used text snippets
- **Quick Access to notification bar & quick settings** - Swipe down on the home screen background to open notifications or quick settings.
- **Export & Import** - Backup your settings and wallpapers

## Screenshots

Choose a photo in SearchLauncher and adjust **Opacity** to let it show through the frosted glass behind the search bar, results and built-in keyboard.

<p>
  <img src="website/assets/01_home.webp" width="23%" alt="SearchLauncher home screen with a frosted glass search bar and keyboard" />
  <img src="website/assets/02_apps.webp" width="23%" alt="Searching for Maya shows a contact and search shortcuts" />
  <img src="website/assets/03_youtube.webp" width="23%" alt="YouTube shortcut: type y then a query from the home bar" />
  <img src="website/assets/04_calculator.webp" width="23%" alt="An equation with its calculated answer in search results" />
  <img src="website/assets/05_tab_search.webp" width="23%" alt="Amsterdam search results with an open Wikipedia tab" />
  <img src="website/assets/06_tabs.webp" width="23%" alt="Tab overview with live previews of open websites" />
  <img src="website/assets/07_widgets.webp" width="23%" alt="Analog clock widget above the frosted glass search bar" />
  <img src="website/assets/08_browser_menu.webp" width="23%" alt="Browser menu with tab controls and downloads" />
</p>

## Use as Launcher or as a Widget

- **Launcher** - Use it as your default homescreen
- **Widget** - Add the most powerful search bar to your existing launcher / homescreen

## Alternatives

SearchLauncher is not the right fit for everyone. Some honest alternatives:

- **[KISS Launcher](https://kisslauncher.com/)** - Open source, very light search launcher. Pick it if you mainly want to find apps, contacts and settings quickly and prefer your regular browser for the web. SearchLauncher adds web shortcuts, a built-in ad-blocking browser with tabs, widgets and its own keyboard, at the cost of a much larger app.
- **[Niagara Launcher](https://niagaralauncher.app/)** - Polished minimal launcher with an alphabetical app list and notifications inline, built for one-handed use. Good if you browse your apps rather than type. SearchLauncher is search-first and fully free, without a paid tier.
- **[Olauncher](https://github.com/tanujnotes/Olauncher)** - Open source, text-only launcher meant to reduce phone use. Choose it for a distraction-free home screen; SearchLauncher aims to get you to things faster, not to use the phone less.
- **[Lawnchair](https://lawnchair.app/)** - Open source launcher with a Pixel-style grid of icons and folders. Better if you want a classic home screen you can theme in detail. You can also keep it and add SearchLauncher as a search bar widget.
- **Your phone's own launcher with the Google search bar** - Nothing extra to install, and it searches the web with Google. SearchLauncher searches your phone and many sites from one bar, opens results without leaving the app, and blocks ads and trackers by default.

## Architecture

- **Kotlin** - 100% Kotlin codebase
- **Jetpack Compose** - Modern declarative UI
- **Material 3** - Latest Material Design components
- **AppSearch API** - For efficient content indexing and search
- **DataStore** - For preferences management

## Requirements

- Android 10 (API 29) or higher
- Permissions:
  - Usage stats (optional, for smart app sorting)
  - Contacts (optional, for contact search)
  - Calendar (optional, for events in the next week)
  - Individual files (optional, selected through Android’s file picker)

## Browser upgrade in 0.1.0

The integrated browser now uses GeckoView, the Firefox engine, with SurfaceView rendering.
Supported websites can be installed from **Browser menu → Install app** and launched from
favorites without the browser bar. Long-press the favorite to open in a normal tab or remove app
mode. Sites requesting standalone mode keep Android's system bars; fullscreen apps hide them.

Favorites, bookmarks and launcher settings stay in place when updating the production app.
WebView cookies, open-page sessions and website storage are not transferred to Gecko, so you may
need to sign in again. The separate SearchLauncher Gecko testing app remains a separate install;
use export/import to transfer its launcher data if needed.

Website notifications work while Gecko is running. Remote Web Push after the browser process
closes is not configured. Passkey support depends on the credential provider's browser policy;
per-site storage totals and private popup windows remain unsupported.

## Building

### Prerequisites

- JDK 17 (LTS, is recommended for Android development)
- Android SDK with API 37 (CI uses JDK 21; the app targets Java 17 bytecode)

### Build Instructions

```bash
git clone https://github.com/ontola/searchlauncher.git
cd searchlauncher
# Format code
./gradlew spotlessApply
# Install to connected device over ADB
./gradlew installDebug
# Run tests
./gradlew test
# Build an optimized test APK that can coexist with Google Play
./gradlew assembleGecko
# Install it as SearchLauncher (Debug Gecko), package com.searchlauncher.app.gecko
./gradlew installGecko
```

Debug builds always use separate application IDs and names containing **Debug**.
PR/main CI builds also produce a separate **Debug Preview** APK, never a production-package APK.
The optimized Gecko test build keeps its existing `.gecko` ID so it upgrades older experimental
installs without erasing their data. It uses the same Gecko engine as production.

For a production install that receives updates, use Google Play. Play builds include Google's
licence check (Play Console automatic protection), so a Play-signed APK will not run when
sideloaded. Do not use the legacy `app-release.apk`: its signing key differs from Google's Play key. The conflict also applies
when the old copy remains in a work profile, Xiaomi Second Space, or another Android user.
See [installation conflicts and recovery](DISTRIBUTION.md#installation-conflicts-and-recovery).

### Adding a search shortcut

Search shortcuts (`y cats` searches YouTube) are listed in
[`app/src/main/resources/search_shortcuts.json`](app/src/main/resources/search_shortcuts.json).
To add a site or app, add an entry there:

```json
{
  "id": "etsy",
  "aliases": ["et", "etsy"],
  "description": "Etsy Search",
  "shortLabel": "Etsy",
  "urlTemplate": "https://www.etsy.com/search?q=%s",
  "apps": ["com.etsy.android"],
  "color": "#F1641E",
  "onlyWhenInstalled": true
}
```

- `urlTemplate` gets the query in place of `%s`. Web addresses work best: they open in the app when it claims the link, and in the built-in browser otherwise.
- `apps` are the Android package names of the app. Its icon replaces the letter tile.
- `onlyWhenInstalled` keeps the shortcut hidden until one of those apps is installed, so regional and niche apps are welcome. Leave it out only for shortcuts everyone should get.
- `aliases` are the keys to try, shortest first. When the app is installed, the shortcut gets the first key nobody else uses and keeps it. End with one that only this shortcut lists, such as its name. Skip words that start ordinary queries, like `a` or `i`.

`./gradlew test` checks the file for duplicate ids, a missing last-resort key, missing `%s` and bad colours.

### Releasing

`versionCode` and `versionName` are plain literals in `app/build.gradle.kts` because F-Droid
parses them straight out of that file. Bump both, add a changelog under
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, then tag. See
[DISTRIBUTION.md](DISTRIBUTION.md).

## Known Limitations

- Content search within apps requires apps to implement AppSearch indexing
- Content search within third-party apps requires those apps to expose indexable data

## Website

The marketing site lives in [`website/`](website/) and deploys to
[searchlauncher.eu](https://searchlauncher.eu/) via
[`.github/workflows/deploy-website.yml`](.github/workflows/deploy-website.yml)
on pushes to `main` that touch `website/`.

Setup notes (Pages source + Openprovider DNS records): [`website/README.md`](website/README.md).

## License

This project is open source. See LICENSE file for details.
