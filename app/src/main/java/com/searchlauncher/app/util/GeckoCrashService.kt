package com.searchlauncher.app.util

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.searchlauncher.app.SearchLauncherApp
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.protocol.Message
import java.io.File
import org.json.JSONObject

/**
 * Where Gecko reports crashes of its own processes: the content process a page runs in, and the GPU
 * process that composites and scrolls every page.
 *
 * Without this nothing heard about them. A content crash still reached the page (it shows "Reload
 * to try again"), but a GPU process that died just left the page unable to draw or scroll: the
 * preview stayed up and the not-responding bar was all anyone saw. This records each crash where
 * the browser's own reports can find it ([lastCrash]) and, when crash reporting is on, sends it to
 * Sentry.
 *
 * Gecko insists that this runs in a process of its own (`:gecko_crash`), since the process that
 * crashed may be the main one. The minidump itself is not sent: it holds raw memory, pages
 * included. Only Gecko's crash annotations, which describe the crash, go along.
 */
class GeckoCrashService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_CRASHED) {
      val crash = runCatching { read(intent) }.getOrNull()
      if (crash != null) {
        runCatching { record(this, crash) }
        runCatching { report(crash) }
      }
      runCatching { intent.getStringExtra(EXTRA_MINIDUMP_PATH)?.let { File(it).delete() } }
      runCatching { intent.getStringExtra(EXTRA_EXTRAS_PATH)?.let { File(it).delete() } }
    }
    stopSelf(startId)
    return START_NOT_STICKY
  }

  private fun read(intent: Intent): GeckoChildCrash {
    val annotations =
      intent
        .getStringExtra(EXTRA_EXTRAS_PATH)
        ?.let { path -> File(path).takeIf { it.isFile && it.length() < MAX_EXTRAS_BYTES } }
        ?.let { parseAnnotations(it.readText()) }
        .orEmpty()
    return GeckoChildCrash(
      atMillis = System.currentTimeMillis(),
      processType = intent.getStringExtra(EXTRA_CRASH_PROCESS_TYPE) ?: "unknown",
      visibility = intent.getStringExtra(EXTRA_CRASH_PROCESS_VISIBILITY) ?: "unknown",
      remoteType = intent.getStringExtra(EXTRA_CRASH_REMOTE_TYPE),
      annotations = annotations,
    )
  }

  private fun report(crash: GeckoChildCrash) {
    val app = application as? SearchLauncherApp ?: return
    if (!app.isConsentGranted()) return
    app.ensureCrashReporter()
    if (!Sentry.isEnabled()) return
    val event =
      SentryEvent().apply {
        level = if (crash.visibility == "MAIN") SentryLevel.FATAL else SentryLevel.ERROR
        message = Message().apply { message = "Gecko ${crash.processType} process crashed" }
        setTag("gecko_crash_process", crash.processType)
        setTag("gecko_crash_visibility", crash.visibility)
        crash.remoteType?.let { setTag("gecko_crash_remote_type", it) }
        crash.annotations["MozCrashReason"]?.let { setTag("moz_crash_reason", it.take(200)) }
        crash.annotations.forEach { (key, value) -> setExtra("gecko_$key", value) }
        fingerprints = listOf("gecko-child-crash", crash.processType)
      }
    Sentry.captureEvent(event)
    Sentry.flush(5_000)
  }

  companion object {
    // GeckoRuntime's constants, repeated so this class does not depend on the Gecko engine: the
    // WebView build shares the manifest that declares it, and simply never starts it.
    const val ACTION_CRASHED = "org.mozilla.gecko.ACTION_CRASHED"
    const val EXTRA_MINIDUMP_PATH = "minidumpPath"
    const val EXTRA_EXTRAS_PATH = "extrasPath"
    const val EXTRA_CRASH_PROCESS_VISIBILITY = "processVisibility"
    const val EXTRA_CRASH_PROCESS_TYPE = "processType"
    const val EXTRA_CRASH_REMOTE_TYPE = "remoteType"

    private const val LOG_FILE = "gecko-child-crashes.log"
    private const val LOG_LINES = 20
    private const val MAX_EXTRAS_BYTES = 256 * 1024
    private const val ANNOTATION_LIMIT = 500

    /**
     * Gecko's annotations that say what went wrong, as opposed to the many that repeat the device
     * and build details Sentry already has.
     */
    internal val USEFUL_ANNOTATIONS =
      setOf(
        "MozCrashReason",
        "ProcessType",
        "RemoteType",
        "GraphicsCriticalError",
        "GraphicsStartupTest",
        "GPUProcessStatus",
        "GPUProcessLaunchCount",
        "AdapterDescription",
        "AdapterVendorID",
        "AdapterDeviceID",
        "AdapterDriverVersion",
        "IPCFatalErrorMsg",
        "IPCFatalErrorProtocol",
        "IPCMessageName",
        "ipc_channel_error",
        "OOMAllocationSize",
        "AvailablePhysicalMemory",
        "TotalPhysicalMemory",
        "SystemMemoryUsePercentage",
        "JSOutOfMemory",
        "StartupCrash",
        "UptimeTS",
        "Notes",
        "AsyncShutdownTimeout",
        "ShutdownProgress",
      )

    /** Reads Gecko's `.extra` file, a flat JSON object, keeping only [USEFUL_ANNOTATIONS]. */
    internal fun parseAnnotations(json: String): Map<String, String> {
      val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
      return buildMap {
        for (key in USEFUL_ANNOTATIONS) {
          val value = obj.opt(key)?.toString()?.trim().orEmpty()
          if (value.isNotEmpty()) put(key, value.take(ANNOTATION_LIMIT))
        }
      }
    }

    private fun logFile(context: Context) = File(context.filesDir, LOG_FILE)

    @Synchronized
    internal fun record(context: Context, crash: GeckoChildCrash) {
      val file = logFile(context)
      val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
      file.writeText((lines + crash.line()).takeLast(LOG_LINES).joinToString("\n") + "\n")
    }

    /**
     * The most recent Gecko child crash on this device, as "<seconds ago>s ago <type> ...", or
     * null. Read by the browser's hang report: a GPU crash just before a page stopped drawing is
     * the answer to why it stopped.
     */
    fun lastCrash(context: Context, now: Long = System.currentTimeMillis()): String? {
      val line =
        runCatching { logFile(context).readLines().lastOrNull { it.isNotBlank() } }.getOrNull()
          ?: return null
      val at = line.substringBefore(' ').toLongOrNull() ?: return line
      return "${(now - at) / 1000}s ago ${line.substringAfter(' ')}"
    }
  }
}

internal data class GeckoChildCrash(
  val atMillis: Long,
  val processType: String,
  val visibility: String,
  val remoteType: String?,
  val annotations: Map<String, String>,
) {
  fun line(): String =
    listOfNotNull(
        atMillis.toString(),
        processType,
        visibility,
        remoteType,
        annotations["MozCrashReason"]?.replace('\n', ' ')?.take(120),
      )
      .joinToString(" ")
}
