package dev.deang.taskbarhandoff

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Shared privileged client for Android 17's `task_continuity` (ITaskContinuityManager) system service.
 * Used by both [ShizukuHandoffService] (UID 2000 / shell via Shizuku) and [HandoffDaemon] (UID 0 via su).
 */
class TaskContinuityClient(private val emit: (String) -> Unit) {
    private var mgr: Any? = null
    private var mgrClass: Class<*>? = null
    private var listenerIface: Class<*>? = null
    private var listenerProxy: Any? = null
    private var callbackIface: Class<*>? = null
    private var requestMethod: Method? = null

    fun start(): Boolean {
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val rawBinder = sm.getMethod("getService", String::class.java).invoke(null, "task_continuity") as? IBinder
            if (rawBinder == null) {
                emit("ERR task_continuity service not found")
                return false
            }
            val stubClass = Class.forName("$PKG.ITaskContinuityManager\$Stub")
            val manager = stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, rawBinder)
            val remoteTaskClass = Class.forName("$PKG.RemoteTask")
            val creator = remoteTaskClass.getField("CREATOR").get(null) as Parcelable.Creator<*>

            val listenerBinder = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code == FIRST_CALL_TRANSACTION) {
                        data.enforceInterface(LISTENER_DESC)
                        val list = data.createTypedArrayList(creator).orEmpty()
                        emitTasks(list)
                        reply?.writeNoException()
                        return true
                    }
                    return super.onTransact(code, data, reply, flags)
                }
            }
            val lIface = Class.forName(LISTENER_DESC)
            val lProxy = Proxy.newProxyInstance(lIface.classLoader, arrayOf(lIface)) { _, method, _ ->
                if (method.name == "asBinder") listenerBinder else null
            }

            val mClass = Class.forName("$PKG.ITaskContinuityManager")
            mClass.getMethod("registerRemoteTaskListener", Int::class.javaPrimitiveType, lIface)
                .invoke(manager, 0, lProxy)

            val cbIface = Class.forName(CALLBACK_DESC)
            val reqMethod = mClass.getMethod(
                "requestHandoff",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                cbIface,
            )

            mgr = manager
            mgrClass = mClass
            listenerIface = lIface
            listenerProxy = lProxy
            callbackIface = cbIface
            requestMethod = reqMethod
            emit("READY")
            true
        } catch (t: Throwable) {
            emit("ERR ${t.cause?.javaClass?.simpleName ?: t.javaClass.simpleName}: ${t.cause?.message ?: t.message}")
            false
        }
    }

    fun requestHandoff(assocId: Int, taskId: Int, pkg: String) {
        val manager = mgr ?: return
        val cbIface = callbackIface ?: return
        val reqMethod = requestMethod ?: return

        // Workaround for Android 17 system_server bug:
        // HandoffActivityStarter.startIntents() treats START_TASK_TO_FRONT (2) as failure and retries
        // startActivityWithConfig() while holding TaskContinuityMessenger, causing an AB-BA deadlock
        // against TaskBroadcaster.onTaskStackChanged(). Clearing any existing recent task for the
        // target package guarantees START_SUCCESS (0) on the first call.
        if (pkg.isNotBlank() && removeExistingTasksForPackage(pkg)) {
            runCatching { Thread.sleep(500L) }
        }

        val cbBinder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == FIRST_CALL_TRANSACTION) {
                    data.enforceInterface(CALLBACK_DESC)
                    val a = data.readInt()
                    val t = data.readInt()
                    val res = data.readInt()
                    emit("RESULT $a $t $res")
                    reply?.writeNoException()
                    return true
                }
                return super.onTransact(code, data, reply, flags)
            }
        }
        val cbProxy = Proxy.newProxyInstance(cbIface.classLoader, arrayOf(cbIface)) { _, method, _ ->
            if (method.name == "asBinder") cbBinder else null
        }
        runCatching {
            reqMethod.invoke(manager, 0, assocId, taskId, cbProxy)
        }.onFailure { e ->
            emit("ERR requestHandoff failed: ${e.cause?.message ?: e.message}")
        }
    }

    fun stop() {
        val manager = mgr ?: return
        val mClass = mgrClass ?: return
        val lIface = listenerIface ?: return
        val lProxy = listenerProxy ?: return
        runCatching {
            mClass.getMethod("unregisterRemoteTaskListener", Int::class.javaPrimitiveType, lIface)
                .invoke(manager, 0, lProxy)
        }
        mgr = null
        listenerProxy = null
    }

    private fun emitTasks(tasks: List<Any>) {
        val arr = JSONArray()
        for (task in tasks) {
            val c = task.javaClass
            val assocId = runCatching { c.getMethod("getCompanionDeviceAssociationId").invoke(task) as Int }.getOrDefault(0)
            val taskId = runCatching { c.getMethod("getTaskId").invoke(task) as Int }.getOrDefault(0)
            val label = runCatching { c.getMethod("getLabel").invoke(task)?.toString() }.getOrNull().orEmpty()
            val pkg = runCatching { c.getMethod("getPackageName").invoke(task)?.toString() }.getOrNull().orEmpty()
            val dev = runCatching { c.getMethod("getAssociationDisplayName").invoke(task)?.toString() }.getOrNull().orEmpty()
            val enabled = runCatching { c.getMethod("isHandoffEnabled").invoke(task) as Boolean }.getOrDefault(false)
            val fg = runCatching { c.getMethod("isTaskInForeground").invoke(task) as Boolean }.getOrDefault(false)
            val lastMs = runCatching { c.getMethod("getLastUsedTimestampMillis").invoke(task) as Long }.getOrDefault(0L)
            val icon = runCatching { c.getMethod("getIcon").invoke(task) as? Icon }.getOrNull()
            val iconB64 = icon?.let(::encodeIcon)

            arr.put(JSONObject().apply {
                put("associationId", assocId)
                put("taskId", taskId)
                put("label", label.ifBlank { pkg.substringAfterLast('.') })
                put("packageName", pkg)
                put("deviceName", dev)
                put("handoffEnabled", enabled)
                put("foreground", fg)
                put("lastUsedMs", lastMs)
                if (iconB64 != null) put("iconBase64", iconB64)
            })
        }
        emit("TASKS $arr")
    }

    private fun encodeIcon(icon: Icon): String? = runCatching {
        when (icon.type) {
            Icon.TYPE_BITMAP, Icon.TYPE_ADAPTIVE_BITMAP -> {
                val bmp = Icon::class.java.getMethod("getBitmap").invoke(icon) as? Bitmap ?: return null
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
            Icon.TYPE_DATA -> {
                val bytes = Icon::class.java.getMethod("getDataBytes").invoke(icon) as? ByteArray ?: return null
                val off = Icon::class.java.getMethod("getDataOffset").invoke(icon) as Int
                val len = Icon::class.java.getMethod("getDataLength").invoke(icon) as Int
                Base64.encodeToString(bytes, off, len, Base64.NO_WRAP)
            }
            else -> null
        }
    }.getOrNull()

    private fun removeExistingTasksForPackage(pkg: String): Boolean = runCatching {
        val sm = Class.forName("android.os.ServiceManager")
        val raw = sm.getMethod("getService", String::class.java).invoke(null, "activity_task") as? IBinder ?: return false
        val stub = Class.forName("android.app.IActivityTaskManager\$Stub")
        val atm = stub.getMethod("asInterface", IBinder::class.java).invoke(null, raw)
        val atmClass = Class.forName("android.app.IActivityTaskManager")
        val slice = atmClass.getMethod(
            "getRecentTasks",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).invoke(atm, 50, 0, 0) ?: return false
        val list = slice.javaClass.getMethod("getList").invoke(slice) as? List<*> ?: return false
        val removeMethod = atmClass.getMethod("removeTask", Int::class.javaPrimitiveType)
        var removed = false
        for (item in list) {
            if (item == null) continue
            val c = item.javaClass
            val basePkg = runCatching {
                val baseAct = c.getField("baseActivity").get(item)
                baseAct?.javaClass?.getMethod("getPackageName")?.invoke(baseAct) as? String
            }.getOrNull()
            val intentPkg = runCatching {
                val baseIntent = c.getField("baseIntent").get(item) as? Intent
                baseIntent?.component?.packageName ?: baseIntent?.`package`
            }.getOrNull()
            if (basePkg == pkg || intentPkg == pkg) {
                val id = runCatching { c.getField("taskId").getInt(item) }.getOrDefault(-1)
                if (id >= 0) {
                    runCatching { removeMethod.invoke(atm, id) }
                    removed = true
                }
            }
        }
        removed
    }.getOrDefault(false)

    companion object {
        private const val PKG = "android.companion.datatransfer.continuity"
        private const val LISTENER_DESC = "$PKG.IRemoteTaskListener"
        private const val CALLBACK_DESC = "$PKG.IHandoffRequestCallback"

        /** Queries Samsung's HandoffProvider from the privileged shell/root process. */
        fun querySamsungCueViaShell(): String? = runCatching {
            val p = ProcessBuilder(
                "content", "call",
                "--uri", "content://com.samsung.android.mcfds.HandoffProvider",
                "--method", "getVisualCueInfo",
            ).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.takeIf { it.contains("packageName=") }
        }.getOrNull()

        /** Launches a Samsung Continuity Handoff activity (e.g. non-exported HandoffActivity) via shell/root. */
        fun launchSamsungHandoffViaShell(pkg: String, cls: String, handoffByte: Int?): Boolean = runCatching {
            val args = mutableListOf(
                "am", "start",
                "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.LAUNCHER",
                "-n", "$pkg/$cls",
                "-f", "0x10200000",
                "--ez", "handoff", "true",
            )
            if (handoffByte != null) {
                args.addAll(listOf("--ei", "handoffByteData", handoffByte.toString()))
            }
            val p = ProcessBuilder(args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor() == 0 && !out.contains("Error:")
        }.getOrDefault(false)
    }
}
