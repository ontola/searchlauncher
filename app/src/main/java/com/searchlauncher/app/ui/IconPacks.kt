package com.searchlauncher.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Third-party icon packs in the common ADW / Nova format (#211).
 *
 * A pack is an app that answers one of [THEME_ACTIONS] and ships an `appfilter.xml` (as
 * `res/xml/appfilter` or `assets/appfilter.xml`) mapping launcher components to drawable names. It
 * may also give a backdrop, mask, overlay and scale that launchers use to fit apps it does not
 * cover; [IconPack.fit] does that.
 */
object IconPacks {
  /** Intent actions icon packs register so launchers can find them. */
  val THEME_ACTIONS =
    listOf(
      "org.adw.launcher.THEMES",
      "org.adw.ActivityStarter.THEMES",
      "com.novalauncher.THEME",
      "com.teslacoilsw.launcher.THEME",
      "com.gau.go.launcherex.theme",
      "com.anddoes.launcher.THEME",
      "com.fede.launcher.THEME_ICONPACK",
    )

  data class Installed(val packageName: String, val label: String)

  /** Icon packs installed on the device, sorted by name. */
  fun installed(context: Context): List<Installed> {
    val pm = context.packageManager
    val seen = linkedMapOf<String, Installed>()
    for (action in THEME_ACTIONS) {
      val matches =
        runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }
          .getOrDefault(emptyList())
      for (info in matches) {
        val pkg = info.activityInfo?.packageName ?: continue
        if (pkg == context.packageName || pkg in seen) continue
        val label =
          runCatching { info.activityInfo.applicationInfo.loadLabel(pm).toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() } ?: pkg
        seen[pkg] = Installed(pkg, label)
      }
    }
    return seen.values.sortedBy { it.label.lowercase() }
  }

  private val loaded = LruCache<String, IconPack>(2)

  /** The parsed pack, or null when it is not installed or has no usable appfilter. */
  fun load(context: Context, packageName: String): IconPack? {
    synchronized(loaded) {
      loaded.get(packageName)?.let {
        return it
      }
    }
    val pack =
      runCatching {
          val res = context.packageManager.getResourcesForApplication(packageName)
          val filter = readAppFilter(res, packageName) ?: return null
          IconPack(packageName, res, filter)
        }
        .getOrNull() ?: return null
    synchronized(loaded) { loaded.put(packageName, pack) }
    return pack
  }

  private fun readAppFilter(res: Resources, packageName: String): AppFilter? {
    @android.annotation.SuppressLint("DiscouragedApi")
    val xmlId = res.getIdentifier("appfilter", "xml", packageName)
    if (xmlId != 0) {
      return runCatching { res.getXml(xmlId).use { AppFilter.parse(it) } }.getOrNull()
    }
    return runCatching {
        res.assets.open("appfilter.xml").use { stream ->
          val parser = XmlPullParserFactory.newInstance().newPullParser()
          parser.setInput(stream, null)
          AppFilter.parse(parser)
        }
      }
      .getOrNull()
  }
}

/** What an icon pack's appfilter.xml says. Pure data, so it can be tested without a pack. */
data class AppFilter(
  /** `package/class` (class fully qualified) to drawable name. */
  val components: Map<String, String>,
  val backs: List<String> = emptyList(),
  val mask: String? = null,
  val upon: String? = null,
  val scale: Float = 1f,
) {
  /** Drawable name per package, from the first component listed for it. */
  val byPackage: Map<String, String> by lazy {
    val out = HashMap<String, String>()
    for ((component, drawable) in components) {
      out.putIfAbsent(component.substringBefore('/'), drawable)
    }
    out
  }

  fun drawableFor(packageName: String, component: ComponentName?): String? {
    if (component != null) {
      components[component.packageName + "/" + component.className]?.let {
        return it
      }
    }
    return byPackage[packageName]
  }

  companion object {
    private val COMPONENT = Regex("""ComponentInfo\{([^/}]+)/([^}]+)\}""")

    fun parse(parser: XmlPullParser): AppFilter {
      val components = LinkedHashMap<String, String>()
      val backs = mutableListOf<String>()
      var mask: String? = null
      var upon: String? = null
      var scale = 1f
      var event = parser.eventType
      while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
          fun attr(name: String): String? =
            parser.getAttributeValue(null, name)?.takeIf { it.isNotBlank() }
          when (parser.name) {
            "item" -> {
              val component = attr("component")
              val drawable = attr("drawable")
              val match = component?.let { COMPONENT.find(it) }
              if (match != null && drawable != null) {
                val pkg = match.groupValues[1]
                var cls = match.groupValues[2]
                if (cls.startsWith('.')) cls = pkg + cls
                components.putIfAbsent("$pkg/$cls", drawable)
              }
            }
            "iconback" ->
              for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeName(i).startsWith("img")) {
                  parser.getAttributeValue(i)?.takeIf { it.isNotBlank() }?.let(backs::add)
                }
              }
            "iconmask" -> mask = attr("img1") ?: mask
            "iconupon" -> upon = attr("img1") ?: upon
            "scale" -> attr("factor")?.toFloatOrNull()?.takeIf { it > 0f }?.let { scale = it }
          }
        }
        event = parser.next()
      }
      return AppFilter(components, backs, mask, upon, scale)
    }
  }
}

class IconPack
internal constructor(val packageName: String, private val res: Resources, val filter: AppFilter) {
  private val drawables = LruCache<String, Drawable>(64)

  val canFit: Boolean
    get() = filter.backs.isNotEmpty() || filter.mask != null || filter.upon != null

  /** Whether the pack has an icon for this app. Looks the name up without decoding the image. */
  @android.annotation.SuppressLint("DiscouragedApi")
  fun covers(packageName: String, component: ComponentName?): Boolean =
    filter.drawableFor(packageName, component)?.let {
      res.getIdentifier(it, "drawable", this.packageName) != 0
    } ?: false

  /** The pack's own icon for this app, or null when the pack has none. */
  fun iconFor(packageName: String, component: ComponentName?): Drawable? =
    filter.drawableFor(packageName, component)?.let(::drawable)

  /**
   * [original] fitted to the pack's style: drawn at the pack's scale on one of its backdrops, cut
   * by its mask and covered by its overlay. Null when the pack gives none of those.
   */
  fun fit(original: Drawable, packageName: String): Drawable? {
    if (!canFit) return null
    val back =
      filter.backs
        .takeIf { it.isNotEmpty() }
        ?.let { it[Math.floorMod(packageName.hashCode(), it.size)] }
        ?.let(::drawable)
    val mask = filter.mask?.let(::drawable)
    val upon = filter.upon?.let(::drawable)
    if (back == null && mask == null && upon == null) return null

    val size = FIT_SIZE_PX
    val icon = createBitmap(size, size)
    Canvas(icon).apply {
      val inset = ((1f - filter.scale.coerceIn(0.1f, 1f)) * size / 2f).toInt()
      val copy = original.constantState?.newDrawable()?.mutate() ?: original
      copy.setBounds(inset, inset, size - inset, size - inset)
      copy.draw(this)
      if (mask != null) {
        val maskBitmap = createBitmap(size, size)
        mask.setBounds(0, 0, size, size)
        mask.draw(Canvas(maskBitmap))
        drawBitmap(
          maskBitmap,
          0f,
          0f,
          Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) },
        )
        maskBitmap.recycle()
      }
    }

    val out = createBitmap(size, size)
    Canvas(out).apply {
      back?.setBounds(0, 0, size, size)
      back?.draw(this)
      drawBitmap(icon, 0f, 0f, null)
      upon?.setBounds(0, 0, size, size)
      upon?.draw(this)
    }
    icon.recycle()
    return BitmapDrawable(res, out)
  }

  @android.annotation.SuppressLint("DiscouragedApi")
  private fun drawable(name: String): Drawable? {
    synchronized(drawables) {
      drawables.get(name)?.let {
        return it
      }
    }
    val id = res.getIdentifier(name, "drawable", packageName)
    if (id == 0) return null
    val drawable =
      runCatching { res.getDrawable(id, null) }
        .getOrNull()
        ?.let { it.constantState?.newDrawable(res) ?: it } ?: return null
    synchronized(drawables) { drawables.put(name, drawable) }
    return drawable.constantState?.newDrawable(res)?.mutate() ?: drawable
  }

  private companion object {
    const val FIT_SIZE_PX = 192
  }
}

/** How app icons are drawn: as shipped, themed, or from an icon pack. */
data class IconStyle(
  val themed: Boolean = false,
  val iconPack: String? = null,
  val fitOthers: Boolean = true,
) {
  val isDefault: Boolean
    get() = !themed && iconPack == null

  companion object {
    fun from(prefs: androidx.datastore.preferences.core.Preferences): IconStyle {
      val pack = prefs[PreferencesKeys.ICON_PACK]?.takeIf { it.isNotBlank() }
      return IconStyle(
        themed = pack == null && (prefs[PreferencesKeys.THEMED_ICONS] ?: false),
        iconPack = pack,
        fitOthers = prefs[PreferencesKeys.ICON_PACK_FIT_OTHERS] ?: true,
      )
    }
  }
}

/**
 * The drawable to show for an app under [style], or null to keep [drawable] as it is. Runs on the
 * IO dispatcher: it may hit PackageManager and the pack's resources.
 */
suspend fun restyleIcon(
  context: Context,
  style: IconStyle,
  drawable: Drawable?,
  packageName: String?,
  component: ComponentName?,
  themeBackground: Int,
  themeForeground: Int,
): Drawable? {
  if (style.isDefault) return null
  return withContext(Dispatchers.IO) {
    val packName = style.iconPack
    if (packName == null) {
      val source = ThemedIcons.resolveThemeable(context, drawable, packageName)
      return@withContext ThemedIcons.apply(source, themeBackground, themeForeground)
    }
    if (packageName.isNullOrBlank() || '/' in packageName) return@withContext null
    val pack = IconPacks.load(context, packName) ?: return@withContext null
    pack.iconFor(packageName, component)
      ?: if (style.fitOthers && drawable != null) pack.fit(drawable, packageName) else null
  }
}

/** Launchable apps on the device, as `(package, component)`. */
fun launchableApps(context: Context): List<ComponentName> {
  val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
  return runCatching { context.packageManager.queryIntentActivities(intent, 0) }
    .getOrDefault(emptyList())
    .mapNotNull { info -> info.activityInfo?.let { ComponentName(it.packageName, it.name) } }
    .filter { it.packageName != context.packageName }
}
