package dev.deang.taskbarhandoff

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors

/**
 * Shizuku UserService (runs inside Shizuku's UID 2000 `com.android.shell` process, no root required).
 * Uses raw Binder transactions so no AIDL code generation is needed.
 */
class ShizukuHandoffService : Binder() {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var callback: IBinder? = null
    @Volatile private var client: TaskContinuityClient? = null
    @Volatile private var samsungRunning = false
    @Volatile private var samsungLogcatProc: Process? = null

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            TX_START -> {
                data.enforceInterface(DESCRIPTOR)
                val cb = data.readStrongBinder()
                callback = cb
                worker.execute {
                    client?.stop()
                    val c = TaskContinuityClient(::emitLine)
                    client = c
                    c.start()
                    startSamsungLogcat()
                }
                reply?.writeNoException()
                return true
            }
            TX_HANDOFF -> {
                data.enforceInterface(DESCRIPTOR)
                val assocId = data.readInt()
                val taskId = data.readInt()
                val pkg = data.readString().orEmpty()
                worker.execute {
                    client?.requestHandoff(assocId, taskId, pkg)
                }
                reply?.writeNoException()
                return true
            }
            TX_SAMSUNG_CUE -> {
                data.enforceInterface(DESCRIPTOR)
                val out = TaskContinuityClient.querySamsungCueViaShell()
                reply?.writeNoException()
                reply?.writeString(out)
                return true
            }
            TX_SAMSUNG_LAUNCH -> {
                data.enforceInterface(DESCRIPTOR)
                val pkg = data.readString().orEmpty()
                val cls = data.readString().orEmpty()
                val hasByte = data.readInt() != 0
                val byteVal = if (hasByte) data.readInt() else null
                worker.execute {
                    val ok = TaskContinuityClient.launchSamsungHandoffViaShell(pkg, cls, byteVal)
                    emitLine(if (ok) "RESULT -1 -1 0" else "ERR Samsung handoff launch failed")
                }
                reply?.writeNoException()
                return true
            }
            TX_STOP, SHIZUKU_DESTROY_TX, SHIZUKU_DESTROY_TX_V13 -> {
                if (code == TX_STOP) data.enforceInterface(DESCRIPTOR)
                worker.execute {
                    stopSamsungLogcat()
                    client?.stop()
                    client = null
                    callback = null
                    if (code == SHIZUKU_DESTROY_TX || code == SHIZUKU_DESTROY_TX_V13) {
                        System.exit(0)
                    }
                }
                reply?.writeNoException()
                return true
            }
        }
        return super.onTransact(code, data, reply, flags)
    }

    private fun startSamsungLogcat() {
        stopSamsungLogcat()
        samsungRunning = true
        Thread({
            try {
                val p = ProcessBuilder(
                    "logcat", "-T", "1", "-v", "brief", "-s", "HoneySpace.RecentscreenViewModel:I",
                ).redirectErrorStream(true).start()
                samsungLogcatProc = p
                val reader = BufferedReader(InputStreamReader(p.inputStream))
                while (samsungRunning) {
                    val line = reader.readLine() ?: break
                    if (line.contains("HandOffData =")) {
                        emitLine("SAMSUNG $line")
                    }
                }
            } catch (_: Throwable) {
                // Ignore when stopped or logcat unavailable
            } finally {
                samsungLogcatProc = null
            }
        }, "ShizukuSamsungLogcat").start()
    }

    private fun stopSamsungLogcat() {
        samsungRunning = false
        runCatching { samsungLogcatProc?.destroy() }
        samsungLogcatProc = null
    }

    @Synchronized
    private fun emitLine(line: String) {
        val cb = callback ?: return
        val p = Parcel.obtain()
        try {
            p.writeInterfaceToken(CALLBACK_DESCRIPTOR)
            p.writeString(line)
            cb.transact(CB_ON_LINE, p, null, FLAG_ONEWAY)
        } catch (_: Throwable) {
            // App process may have died
        } finally {
            p.recycle()
        }
    }

    companion object {
        const val DESCRIPTOR = "dev.deang.taskbarhandoff.IShizukuHandoffService"
        const val CALLBACK_DESCRIPTOR = "dev.deang.taskbarhandoff.IShizukuHandoffCallback"
        const val TX_START = FIRST_CALL_TRANSACTION
        const val TX_HANDOFF = FIRST_CALL_TRANSACTION + 1
        const val TX_STOP = FIRST_CALL_TRANSACTION + 2
        const val TX_SAMSUNG_CUE = FIRST_CALL_TRANSACTION + 3
        const val TX_SAMSUNG_LAUNCH = FIRST_CALL_TRANSACTION + 4
        const val CB_ON_LINE = FIRST_CALL_TRANSACTION
        private const val SHIZUKU_DESTROY_TX = 16777114
        private const val SHIZUKU_DESTROY_TX_V13 = 16777115
    }
}
