package dev.deang.taskbarhandoff

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.widget.Toast
import org.json.JSONArray
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Executors

class HandoffBridgeService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Root daemon state
    @Volatile private var proc: Process? = null
    @Volatile private var writer: BufferedWriter? = null

    // Shizuku UserService state
    @Volatile private var shizukuBinder: IBinder? = null
    @Volatile private var shizukuArgs: Shizuku.UserServiceArgs? = null
    @Volatile private var shizukuBound = false
    @Volatile private var destroyed = false
    @Volatile private var backendLabel = ""

    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener {
        if (!destroyed && shizukuBinder == null && !shizukuBound && proc == null) {
            val granted = runCatching {
                Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
            if (granted) {
                main.post {
                    if (!destroyed && shizukuBinder == null && !shizukuBound && proc == null) {
                        startShizuku()
                    }
                }
            }
        }
    }

    @Volatile private var lastShortcutKey: String? = null
    @Volatile private var lastNonEmptyMs: Long = 0L
    @Volatile private var androidTasks: List<RemoteTaskInfo> = emptyList()
    @Volatile private var samsungTask: RemoteTaskInfo? = null
    @Volatile private var lastSamsungKey: String? = null
    private var samsungWatcher: SamsungContinuityWatcher? = null

    private val shizukuCallback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == ShizukuHandoffService.CB_ON_LINE) {
                data.enforceInterface(ShizukuHandoffService.CALLBACK_DESCRIPTOR)
                val line = data.readString().orEmpty()
                handleLine(line)
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private val shizukuConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (destroyed || io.isShutdown) return
            shizukuBinder = service
            if (service == null) return
            runCatching {
                io.execute {
                    val data = Parcel.obtain()
                    val reply = Parcel.obtain()
                    try {
                        data.writeInterfaceToken(ShizukuHandoffService.DESCRIPTOR)
                        data.writeStrongBinder(shizukuCallback)
                        service.transact(ShizukuHandoffService.TX_START, data, reply, 0)
                        reply.readException()
                    } catch (t: Throwable) {
                        handleLine("ERR Shizuku start failed: ${t.message}")
                    } finally {
                        data.recycle()
                        reply.recycle()
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shizukuBinder = null
            shizukuBound = false
            HandoffState.update {
                it.copy(running = false, status = "Shizuku service disconnected", tasks = emptyList())
            }
            main.post { TaskbarShortcut.update(this@HandoffBridgeService, null) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopBackend()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SAMSUNG_LAUNCH -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
                val cls = intent.getStringExtra(EXTRA_CLASS_NAME).orEmpty()
                val hasByte = intent.getBooleanExtra(EXTRA_HAS_BYTE, false)
                val byteVal = if (hasByte) intent.getIntExtra(EXTRA_BYTE_VAL, 0) else null
                if (pkg.isNotBlank() && cls.isNotBlank()) {
                    dispatchSamsungLaunch(pkg, cls, byteVal)
                    samsungTask = null
                    publishCombinedTasks()
                }
                return START_STICKY
            }
            ACTION_HANDOFF -> {
                val assocId = intent.getIntExtra(EXTRA_ASSOC_ID, -1)
                val taskId = intent.getIntExtra(EXTRA_TASK_ID, -1)
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
                val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L)
                if (assocId >= 0 && taskId >= 0) {
                    val run = { dispatchHandoff(assocId, taskId, pkg) }
                    if (delayMs > 0L) main.postDelayed(run, delayMs) else run()
                }
                return START_STICKY
            }
            else -> {
                if (proc == null && shizukuBinder == null && !shizukuBound) {
                    startBackend()
                }
                return START_STICKY
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener)
    }

    override fun onDestroy() {
        destroyed = true
        Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        stopBackend()
        io.shutdownNow()
        super.onDestroy()
    }

    private fun startBackend() {
        val shizukuReady = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        if (shizukuReady) {
            startShizuku()
        } else {
            if (samsungWatcher == null) {
                samsungWatcher = SamsungContinuityWatcher(
                    context = this,
                    onTaskChanged = { task ->
                        samsungTask = task
                        publishCombinedTasks()
                    },
                )
            }
            samsungWatcher?.start()
            startRootDaemon()
        }
    }

    private fun publishCombinedTasks() {
        val combined = buildList {
            addAll(androidTasks)
            samsungTask?.let { add(it) }
        }
        HandoffState.update {
            it.copy(
                running = true,
                status = "Connected via $backendLabel (${combined.size} remote task${if (combined.size == 1) "" else "s"})",
                tasks = combined,
            )
        }
        val active = HandoffState.state.value.activeTask
        val key = active?.let { "${it.source}|${it.packageName}|${it.label}|${it.handoffEnabled}" } ?: "NONE"
        if (key != lastShortcutKey) {
            lastShortcutKey = key
            main.post { TaskbarShortcut.update(this, active) }
        }
    }

    private fun startShizuku() {
        backendLabel = "Shizuku"
        HandoffState.update { it.copy(running = true, status = "Starting Shizuku service…") }
        runCatching {
            val args = Shizuku.UserServiceArgs(
                ComponentName(packageName, ShizukuHandoffService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("handoff")
                .debuggable(false)
                .version(1)
            shizukuArgs = args
            shizukuBound = true
            Shizuku.bindUserService(args, shizukuConn)
        }.onFailure { t ->
            shizukuBound = false
            shizukuArgs = null
            HandoffState.update { it.copy(running = false, status = "Shizuku bind failed: ${t.message}") }
            startRootDaemon()
        }
    }

    private fun startRootDaemon() {
        backendLabel = "Root"
        HandoffState.update { it.copy(running = true, status = "Starting root daemon…") }
        io.execute {
            try {
                val apk = applicationInfo.sourceDir
                val cmd = "CLASSPATH=$apk app_process /system/bin dev.deang.taskbarhandoff.HandoffDaemon"
                val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                proc = p
                writer = BufferedWriter(OutputStreamWriter(p.outputStream))
                val reader = BufferedReader(InputStreamReader(p.inputStream))
                while (true) {
                    val line = reader.readLine() ?: break
                    handleLine(line)
                }
                val code = runCatching { p.waitFor() }.getOrDefault(-1)
                proc = null
                writer = null
                val shizukuAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                val hint = if (shizukuAlive) "Grant Shizuku or Root" else "Daemon exited (code=$code)"
                HandoffState.update {
                    it.copy(running = false, status = hint, tasks = emptyList())
                }
                main.post { TaskbarShortcut.update(this, null) }
            } catch (t: Throwable) {
                proc = null
                writer = null
                val shizukuAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                val msg = if (shizukuAlive) "Grant Shizuku permission (no root needed)" else "Root/Shizuku unavailable: ${t.message}"
                HandoffState.update {
                    it.copy(running = false, status = msg)
                }
            }
        }
    }

    private fun handleLine(line: String) {
        when {
            line == "READY" -> {
                HandoffState.update { it.copy(running = true, status = "Listening on task_continuity ($backendLabel)") }
            }
            line.startsWith("TASKS ") -> {
                val list = parseTasks(line.removePrefix("TASKS "))
                val now = SystemClock.elapsedRealtime()
                if (list.isEmpty() && now - lastNonEmptyMs < 250L) {
                    // Ignore spurious empty broadcast from Samsung Secure Folder / Dual Messenger (user 150)
                    // arriving milliseconds after user 0's real task broadcast on the same CDM association.
                    return
                }
                if (list.isNotEmpty()) {
                    lastNonEmptyMs = now
                }
                androidTasks = list
                publishCombinedTasks()
            }
            line.startsWith("SAMSUNG ") -> {
                if (!SamsungContinuityWatcher.isEnabled(this)) {
                    if (lastSamsungKey != null) {
                        lastSamsungKey = null
                        samsungTask = null
                        publishCombinedTasks()
                    }
                    return
                }
                val task = SamsungContinuityWatcher.parseLine(this, line.removePrefix("SAMSUNG "))
                val key = task?.let { "${it.packageName}|${it.samsungClassName}|${it.deviceName}" }
                if (key != lastSamsungKey) {
                    lastSamsungKey = key
                    android.util.Log.i("TaskbarHandoff", "Samsung Continuity (Shizuku) -> ${task?.label ?: "cleared"} (${task?.packageName})")
                    samsungTask = task
                    publishCombinedTasks()
                }
            }
            line.startsWith("RESULT ") -> {
                val parts = line.split(" ")
                val res = parts.getOrNull(3)?.toIntOrNull() ?: -1
                val msg = if (res == 0) "Handoff succeeded!" else "Handoff result code=$res"
                HandoffState.update { it.copy(lastResult = msg) }
                if (res != 0) {
                    main.post { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                }
            }
            line.startsWith("ERR ") -> {
                val msg = line.removePrefix("ERR ")
                HandoffState.update { it.copy(status = "Error: $msg", lastResult = msg) }
            }
        }
    }

    private fun parseTasks(json: String): List<RemoteTaskInfo> = runCatching {
        val arr = JSONArray(json)
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    RemoteTaskInfo(
                        associationId = o.optInt("associationId"),
                        taskId = o.optInt("taskId"),
                        label = o.optString("label"),
                        packageName = o.optString("packageName"),
                        deviceName = o.optString("deviceName"),
                        handoffEnabled = o.optBoolean("handoffEnabled"),
                        foreground = o.optBoolean("foreground"),
                        lastUsedMs = o.optLong("lastUsedMs"),
                        iconBase64 = o.optString("iconBase64").takeIf { it.isNotEmpty() },
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun dispatchSamsungLaunch(pkg: String, cls: String, byteVal: Int?) {
        val sb = shizukuBinder
        if (sb != null && sb.isBinderAlive) {
            Thread {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(ShizukuHandoffService.DESCRIPTOR)
                    data.writeString(pkg)
                    data.writeString(cls)
                    data.writeInt(if (byteVal != null) 1 else 0)
                    if (byteVal != null) data.writeInt(byteVal)
                    sb.transact(ShizukuHandoffService.TX_SAMSUNG_LAUNCH, data, reply, 0)
                    reply.readException()
                } catch (t: Throwable) {
                    handleLine("ERR Samsung launch failed: ${t.message}")
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }.start()
            return
        }
        Thread {
            val extra = if (byteVal != null) " --ei handoffByteData $byteVal" else ""
            val cmd = "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n '$pkg/$cls' -f 0x10200000 --ez handoff true$extra"
            val ok = runCatching {
                val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                p.waitFor() == 0 && !out.contains("Error:")
            }.getOrDefault(false)
            handleLine(if (ok) "RESULT -1 -1 0" else "ERR Samsung handoff launch failed")
        }.start()
    }

    private fun dispatchHandoff(assocId: Int, taskId: Int, pkg: String) {
        android.util.Log.i("TaskbarHandoff", "dispatchHandoff: assoc=$assocId task=$taskId pkg=$pkg shizuku=${shizukuBinder != null} writer=${writer != null}")
        val sb = shizukuBinder
        if (sb != null && sb.isBinderAlive) {
            Thread {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(ShizukuHandoffService.DESCRIPTOR)
                    data.writeInt(assocId)
                    data.writeInt(taskId)
                    data.writeString(pkg)
                    sb.transact(ShizukuHandoffService.TX_HANDOFF, data, reply, 0)
                    reply.readException()
                } catch (t: Throwable) {
                    handleLine("ERR Shizuku handoff failed: ${t.message}")
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }.start()
            return
        }

        val w = writer ?: run {
            main.post { Toast.makeText(this, "Handoff listener not running", Toast.LENGTH_SHORT).show() }
            return
        }
        val cmd = if (pkg.isNotBlank()) "HANDOFF $assocId $taskId $pkg" else "HANDOFF $assocId $taskId"
        Thread {
            runCatching {
                synchronized(w) {
                    w.write(cmd)
                    w.newLine()
                    w.flush()
                }
            }
        }.start()
    }

    private fun stopBackend() {
        samsungWatcher?.stop()
        samsungTask = null
        lastSamsungKey = null
        androidTasks = emptyList()

        val sb = shizukuBinder
        if (sb != null && sb.isBinderAlive) {
            runCatching {
                val data = Parcel.obtain()
                try {
                    data.writeInterfaceToken(ShizukuHandoffService.DESCRIPTOR)
                    sb.transact(ShizukuHandoffService.TX_STOP, data, null, IBinder.FLAG_ONEWAY)
                } finally {
                    data.recycle()
                }
            }
        }
        shizukuArgs?.let { args ->
            runCatching { Shizuku.unbindUserService(args, shizukuConn, true) }
        }
        shizukuBinder = null
        shizukuArgs = null
        shizukuBound = false

        runCatching {
            writer?.let { w -> synchronized(w) { w.write("QUIT\n"); w.flush() } }
        }
        runCatching { proc?.destroy() }
        proc = null
        writer = null

        lastShortcutKey = null
        HandoffState.update { it.copy(running = false, status = "Stopped", tasks = emptyList()) }
        main.post { TaskbarShortcut.update(this, null) }
    }

    companion object {
        private const val ACTION_STOP = "dev.deang.taskbarhandoff.STOP"
        private const val ACTION_HANDOFF = "dev.deang.taskbarhandoff.HANDOFF"
        private const val ACTION_SAMSUNG_LAUNCH = "dev.deang.taskbarhandoff.SAMSUNG_LAUNCH"
        private const val EXTRA_ASSOC_ID = "assoc_id"
        private const val EXTRA_TASK_ID = "task_id"
        private const val EXTRA_PACKAGE_NAME = "package_name"
        private const val EXTRA_CLASS_NAME = "class_name"
        private const val EXTRA_HAS_BYTE = "has_byte"
        private const val EXTRA_BYTE_VAL = "byte_val"
        private const val EXTRA_DELAY_MS = "delay_ms"

        fun start(context: Context) {
            context.startService(Intent(context, HandoffBridgeService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, HandoffBridgeService::class.java).setAction(ACTION_STOP))
        }

        fun launchSamsungHandoff(context: Context, task: RemoteTaskInfo) {
            val cls = task.samsungClassName ?: return
            context.startService(
                Intent(context, HandoffBridgeService::class.java)
                    .setAction(ACTION_SAMSUNG_LAUNCH)
                    .putExtra(EXTRA_PACKAGE_NAME, task.packageName)
                    .putExtra(EXTRA_CLASS_NAME, cls)
                    .putExtra(EXTRA_HAS_BYTE, task.samsungHandoffByte != null)
                    .putExtra(EXTRA_BYTE_VAL, task.samsungHandoffByte?.toInt() ?: 0)
            )
        }

        fun requestHandoff(
            context: Context,
            associationId: Int,
            taskId: Int,
            packageName: String = "",
            delayMs: Long = 0L,
        ) {
            context.startService(
                Intent(context, HandoffBridgeService::class.java)
                    .setAction(ACTION_HANDOFF)
                    .putExtra(EXTRA_ASSOC_ID, associationId)
                    .putExtra(EXTRA_TASK_ID, taskId)
                    .putExtra(EXTRA_PACKAGE_NAME, packageName)
                    .putExtra(EXTRA_DELAY_MS, delayMs)
            )
        }
    }
}
