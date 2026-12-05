package dev.deang.taskbarhandoff

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Intercepts Samsung Continuity ("Continue apps on other devices", e.g. Samsung Notes & Samsung Internet).
 *
 * Samsung's `com.samsung.android.mcfds.HandoffProvider` rejects `getVisualCueInfo` from any package
 * other than `com.sec.android.app.launcher`, so instead of polling `content call`, this streams
 * `HoneySpace.RecentscreenViewModel` (`HandOffData = HandOffItem(...)` / `HandOffData = null`) via
 * a single persistent `logcat` process (0% idle CPU, instant updates, works via Root or Shizuku).
 */
class SamsungContinuityWatcher(
    private val context: Context,
    private val onTaskChanged: (RemoteTaskInfo?) -> Unit,
) {
    @Volatile private var running = false
    @Volatile private var proc: Process? = null
    @Volatile private var lastKey: String? = null

    fun start() {
        if (running) return
        running = true
        Thread(::runLoop, "SamsungContinuityLogcat").start()
    }

    fun stop() {
        running = false
        runCatching { proc?.destroy() }
        proc = null
        if (lastKey != null) {
            lastKey = null
            onTaskChanged(null)
        }
    }

    private fun runLoop() {
        try {
            // Tail only new lines (-T 1) for HoneySpace.RecentscreenViewModel
            val p = ProcessBuilder(
                "su", "-c",
                "logcat -T 1 -v brief -s HoneySpace.RecentscreenViewModel:I",
            ).redirectErrorStream(true).start()
            proc = p
            val reader = BufferedReader(InputStreamReader(p.inputStream))
            while (running) {
                val line = reader.readLine() ?: break
                if (!isEnabled(context)) {
                    if (lastKey != null) {
                        lastKey = null
                        onTaskChanged(null)
                    }
                    continue
                }
                if (!line.contains("HandOffData =")) continue
                val task = parseLine(context, line)
                val key = task?.let { "${it.packageName}|${it.samsungClassName}|${it.deviceName}" }
                if (key != lastKey) {
                    lastKey = key
                    Log.i("TaskbarHandoff", "Samsung Continuity -> ${task?.label ?: "cleared"} (${task?.packageName})")
                    onTaskChanged(task)
                }
            }
        } catch (t: Throwable) {
            Log.w("TaskbarHandoff", "SamsungContinuityWatcher stopped: ${t.message}")
        } finally {
            proc = null
        }
    }

    companion object {
        private const val PREFS = "taskbar_handoff_prefs"
        private const val KEY_SAMSUNG_ENABLED = "samsung_continuity_enabled"

        fun parseLine(context: Context, line: String): RemoteTaskInfo? {
            if (line.contains("HandOffData = null")) return null
            val cmp = Regex("""cmp=([^\s})]+)""").find(line)?.groupValues?.getOrNull(1) ?: return null
            val slash = cmp.indexOf('/')
            if (slash <= 0 || slash >= cmp.length - 1) return null
            val pkg = cmp.substring(0, slash)
            val rawCls = cmp.substring(slash + 1)
            val cls = if (rawCls.startsWith(".")) "$pkg$rawCls" else rawCls
            val label = Regex("""label=([^,)]+)""").find(line)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching {
                    val ai = context.packageManager.getApplicationInfo(pkg, 0)
                    context.packageManager.getApplicationLabel(ai).toString()
                }.getOrElse { pkg.substringAfterLast('.') }
            val sender = Regex("""sender=([^,)]+)""").find(line)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Samsung device"

            return RemoteTaskInfo(
                associationId = -1,
                taskId = -1,
                label = label,
                packageName = pkg,
                deviceName = sender,
                handoffEnabled = true,
                foreground = true,
                lastUsedMs = SystemClock.elapsedRealtime(),
                iconBase64 = null,
                source = TaskSource.SAMSUNG,
                samsungClassName = cls,
                samsungHandoffByte = null,
            )
        }

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_SAMSUNG_ENABLED, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SAMSUNG_ENABLED, enabled)
                .apply()
        }
    }
}
