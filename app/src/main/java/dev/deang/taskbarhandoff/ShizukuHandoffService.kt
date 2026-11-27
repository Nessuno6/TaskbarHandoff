package dev.deang.taskbarhandoff

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.util.concurrent.Executors

/**
 * Shizuku UserService (runs inside Shizuku's UID 2000 `com.android.shell` process, no root required).
 * Uses raw Binder transactions so no AIDL code generation is needed.
 */
class ShizukuHandoffService : Binder() {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var callback: IBinder? = null
    @Volatile private var client: TaskContinuityClient? = null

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
            TX_STOP, SHIZUKU_DESTROY_TX -> {
                if (code == TX_STOP) data.enforceInterface(DESCRIPTOR)
                worker.execute {
                    client?.stop()
                    client = null
                    callback = null
                    if (code == SHIZUKU_DESTROY_TX) {
                        System.exit(0)
                    }
                }
                reply?.writeNoException()
                return true
            }
        }
        return super.onTransact(code, data, reply, flags)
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
    }
}
