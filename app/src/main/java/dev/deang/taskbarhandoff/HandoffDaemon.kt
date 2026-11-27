package dev.deang.taskbarhandoff

import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Root helper run via:
 *   su -c "CLASSPATH=<apk> app_process /system/bin dev.deang.taskbarhandoff.HandoffDaemon"
 *
 * Used automatically as a fallback when Shizuku is not running or not granted.
 */
object HandoffDaemon {
    @JvmStatic
    fun main(args: Array<String>) {
        if (Looper.getMainLooper() == null) {
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
        }
        val client = TaskContinuityClient(::emit)
        if (!client.start()) return

        val reader = BufferedReader(InputStreamReader(System.`in`))
        while (true) {
            val line = reader.readLine() ?: break
            val parts = line.trim().split(" ")
            when (parts.firstOrNull()) {
                "QUIT" -> break
                "HANDOFF" -> {
                    val assocId = parts.getOrNull(1)?.toIntOrNull() ?: continue
                    val taskId = parts.getOrNull(2)?.toIntOrNull() ?: continue
                    val pkg = parts.getOrNull(3).orEmpty()
                    client.requestHandoff(assocId, taskId, pkg)
                }
            }
        }
        client.stop()
    }

    @Synchronized
    private fun emit(line: String) {
        println(line)
        System.out.flush()
    }
}
