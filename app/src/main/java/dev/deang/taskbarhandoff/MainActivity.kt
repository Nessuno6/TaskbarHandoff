package dev.deang.taskbarhandoff

import android.app.HandoffActivityData
import android.app.HandoffActivityDataRequestInfo
import android.app.HandoffActivityParams
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.widget.Toast
import rikka.shizuku.Shizuku
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private var handoffAdvertise by mutableStateOf(true)
    private var noteText by mutableStateOf("Hello from ${android.os.Build.MODEL}!")
    private var counter by mutableIntStateOf(1)
    private var fallbackUrl by mutableStateOf("https://developer.android.com")
    private var receivedBanner by mutableStateOf<String?>(null)
    private var shizukuAvailable by mutableStateOf(false)
    private var shizukuGranted by mutableStateOf(false)
    private var availableUpdate by mutableStateOf<ReleaseInfo?>(null)
    private var updateStatus by mutableStateOf<String?>(null)

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_SHIZUKU) {
            refreshShizukuState()
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                HandoffBridgeService.start(this)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = java.lang.ref.WeakReference(this)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        refreshShizukuState()
        applyIncomingHandoff(intent)
        applyHandoffFlag(handoffAdvertise)
        AppUpdater.checkForUpdate(this) { release, _ ->
            runOnUiThread { availableUpdate = release }
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainScreen()
                }
            }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshShizukuState()
    }

    private fun refreshShizukuState() {
        shizukuAvailable = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        shizukuGranted = shizukuAvailable && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIncomingHandoff(intent)
    }

    private fun applyIncomingHandoff(intent: Intent?) {
        val extras = intent?.extras ?: return
        val note = extras.getString(KEY_NOTE)
        val count = extras.getInt(KEY_COUNTER, -1)
        val from = extras.getString(KEY_FROM)
        if (note != null || count >= 0) {
            if (note != null) noteText = note
            if (count >= 0) counter = count
            receivedBanner = "Received via Handoff${if (!from.isNullOrBlank()) " from $from" else ""}!"
        }
    }

    private fun applyHandoffFlag(enabled: Boolean) {
        handoffAdvertise = enabled
        val params = HandoffActivityParams.Builder()
            .setAllowHandoffWithoutPackageInstalled(true)
            .build()
        setHandoffEnabled(enabled, params)
    }

    override fun onHandoffActivityDataRequested(info: HandoffActivityDataRequestInfo): HandoffActivityData {
        val extras = PersistableBundle().apply {
            putString(KEY_NOTE, noteText)
            putInt(KEY_COUNTER, counter)
            putString(KEY_FROM, android.os.Build.MODEL)
        }
        val builder = HandoffActivityData.Builder(componentName).setExtras(extras)
        fallbackUrl.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
            builder.setFallbackUri(Uri.parse(it))
        }
        return builder.build()
    }

    @Composable
    private fun MainScreen() {
        val bridge by HandoffState.state.collectAsState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Taskbar Handoff", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("v${AppUpdater.currentVersion(this@MainActivity)}", style = MaterialTheme.typography.bodySmall)
            }

            availableUpdate?.let { rel ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Update available: ${rel.tag}", fontWeight = FontWeight.SemiBold)
                            updateStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        Button(onClick = {
                            AppUpdater.downloadAndInstall(this@MainActivity, rel) { msg ->
                                runOnUiThread { updateStatus = msg }
                            }
                        }) {
                            Text("Install")
                        }
                    }
                }
            }

            receivedBanner?.let { banner ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFD7F8E3))) {
                    Text(
                        text = banner,
                        modifier = Modifier.padding(12.dp),
                        color = Color(0xFF0A5C2B),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Card 1: One UI Taskbar Handoff Bridge (Shizuku or Root)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Taskbar Shortcut Bridge (Shizuku / Root)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Status: ${bridge.status}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Shizuku: " + when {
                            shizukuGranted -> "Ready (no root needed)"
                            shizukuAvailable -> "Running — tap Grant Shizuku"
                            else -> "Not running (will use Root)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    bridge.lastResult?.let {
                        Text("Last action: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (bridge.running) HandoffBridgeService.stop(this@MainActivity)
                            else HandoffBridgeService.start(this@MainActivity)
                        }) {
                            Text(if (bridge.running) "Stop Listener" else "Start Listener")
                        }
                        if (shizukuAvailable && !shizukuGranted) {
                            OutlinedButton(onClick = { Shizuku.requestPermission(REQ_SHIZUKU) }) {
                                Text("Grant Shizuku")
                            }
                        }
                        OutlinedButton(onClick = { TaskbarShortcut.pin(this@MainActivity) }) {
                            Text("Pin to Taskbar")
                        }
                    }
                    var badgeStyle by androidx.compose.runtime.remember {
                        mutableStateOf(TaskbarShortcut.getBadgeStyle(this@MainActivity))
                    }
                    Text("Taskbar Badge Style", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TaskbarShortcut.BadgeStyle.entries.forEach { style ->
                            val selected = badgeStyle == style
                            if (selected) {
                                Button(onClick = {
                                    badgeStyle = style
                                    TaskbarShortcut.setBadgeStyle(this@MainActivity, style)
                                }) {
                                    Text(style.title)
                                }
                            } else {
                                OutlinedButton(onClick = {
                                    badgeStyle = style
                                    TaskbarShortcut.setBadgeStyle(this@MainActivity, style)
                                }) {
                                    Text(style.title)
                                }
                            }
                        }
                    }

                    var hideAppBadge by androidx.compose.runtime.remember {
                        mutableStateOf(TaskbarShortcut.isAppBadgeHidden(this@MainActivity))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hide Corner App Badge", fontWeight = FontWeight.Medium)
                            Text("Removes the blue icon in the bottom-right corner (re-pin once if cached)", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = hideAppBadge, onCheckedChange = {
                            hideAppBadge = it
                            TaskbarShortcut.setAppBadgeHidden(this@MainActivity, it)
                        })
                    }

                    var samsungEnabled by androidx.compose.runtime.remember {
                        mutableStateOf(SamsungContinuityWatcher.isEnabled(this@MainActivity))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Samsung Continue Apps", fontWeight = FontWeight.Medium)
                            Text("Intercept Samsung Notes / Internet via HandoffProvider", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = samsungEnabled, onCheckedChange = {
                            samsungEnabled = it
                            SamsungContinuityWatcher.setEnabled(this@MainActivity, it)
                        })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val next = TaskbarShortcut.testCycleIcon(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Updated Taskbar icon → $next", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Test Icon Swap")
                        }
                        OutlinedButton(onClick = {
                            updateStatus = "Checking GitHub…"
                            AppUpdater.checkForUpdate(this@MainActivity) { rel, err ->
                                runOnUiThread {
                                    availableUpdate = rel
                                    updateStatus = when {
                                        rel != null -> "Found ${rel.tag}"
                                        err != null -> err
                                        else -> "Up to date (v${AppUpdater.currentVersion(this@MainActivity)})"
                                    }
                                    Toast.makeText(this@MainActivity, updateStatus, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) {
                            Text("Check Updates")
                        }
                    }

                    if (bridge.tasks.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Live Remote Tasks", style = MaterialTheme.typography.labelLarge)
                        bridge.tasks.forEach { task ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                task.iconBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = task.label,
                                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(task.label, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${task.deviceName} · ${if (task.handoffEnabled) "Handoff ready" else "No handoff"}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Button(onClick = {
                                    if (task.source == TaskSource.SAMSUNG) {
                                        HandoffBridgeService.launchSamsungHandoff(this@MainActivity, task)
                                    } else {
                                        if (task.packageName == packageName) finishAndRemoveTask()
                                        HandoffBridgeService.requestHandoff(
                                            this@MainActivity,
                                            task.associationId,
                                            task.taskId,
                                            packageName = task.packageName,
                                            delayMs = 600L,
                                        )
                                    }
                                }) {
                                    Text("Open")
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: Android 17 Handoff Test Pad (sender & receiver)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Handoff Test Pad (Android 17 API)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Advertise Handoff", fontWeight = FontWeight.Medium)
                            Text("Calls setHandoffEnabled(true) on this screen", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = handoffAdvertise, onCheckedChange = { applyHandoffFlag(it) })
                    }
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note to hand off") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Counter: $counter", style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { counter++ }) { Text("+1") }
                        OutlinedButton(onClick = { counter = 0; receivedBanner = null }) { Text("Reset") }
                    }
                    OutlinedTextField(
                        value = fallbackUrl,
                        onValueChange = { fallbackUrl = it },
                        label = { Text("Fallback URL (if app not installed on peer)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    companion object {
        private const val REQ_SHIZUKU = 1001
        private const val KEY_NOTE = "handoff_note"
        private const val KEY_COUNTER = "handoff_counter"
        private const val KEY_FROM = "handoff_from"
        @Volatile private var activeInstance: java.lang.ref.WeakReference<MainActivity>? = null

        fun finishIfRunning() {
            activeInstance?.get()?.let { act ->
                if (!act.isFinishing && !act.isDestroyed) {
                    act.finishAndRemoveTask()
                }
            }
        }
    }
}
