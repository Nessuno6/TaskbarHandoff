package dev.deang.taskbarhandoff

import android.app.HandoffActivityData
import android.app.HandoffActivityDataRequestInfo
import android.app.HandoffActivityParams
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.deang.taskbarhandoff.oneui.OneUi
import dev.deang.taskbarhandoff.oneui.OneUiBottomEdgeVeil
import dev.deang.taskbarhandoff.oneui.OneUiCapsuleButton
import dev.deang.taskbarhandoff.oneui.OneUiCardGroup
import dev.deang.taskbarhandoff.oneui.OneUiChip
import dev.deang.taskbarhandoff.oneui.OneUiDimens
import dev.deang.taskbarhandoff.oneui.OneUiFloatingTabPill
import dev.deang.taskbarhandoff.oneui.OneUiListRow
import dev.deang.taskbarhandoff.oneui.OneUiSectionLabel
import dev.deang.taskbarhandoff.oneui.OneUiShapes
import dev.deang.taskbarhandoff.oneui.OneUiSwitch
import dev.deang.taskbarhandoff.oneui.OneUiTheme
import dev.deang.taskbarhandoff.oneui.OneUiTopEdgeVeil
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var handoffAdvertise by mutableStateOf(true)
    private var noteText by mutableStateOf("Hello from ${android.os.Build.MODEL}!")
    private var counter by mutableIntStateOf(1)
    private var fallbackUrl by mutableStateOf("https://developer.android.com")
    private var receivedBanner by mutableStateOf<String?>(null)
    private var shizukuAvailable by mutableStateOf(false)
    private var shizukuGranted by mutableStateOf(false)
    private var batteryUnrestricted by mutableStateOf(false)
    private var batteryPromptedThisSession = false
    private var availableUpdate by mutableStateOf<ReleaseInfo?>(null)
    private var updateStatus by mutableStateOf<String?>(null)
    private var selectedTab by mutableIntStateOf(0)

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_SHIZUKU) {
            refreshShizukuState()
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                HandoffBridgeService.start(this)
            }
        }
    }

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { refreshShizukuState() }
    }

    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread { refreshShizukuState() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        activeInstance = java.lang.ref.WeakReference(this)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        refreshShizukuState()
        refreshBatteryState()
        applyIncomingHandoff(intent)
        applyHandoffFlag(handoffAdvertise)
        AppUpdater.checkForUpdate(this) { release, _ ->
            runOnUiThread { availableUpdate = release }
        }
        if (!batteryUnrestricted && receivedBanner == null && !batteryPromptedThisSession) {
            batteryPromptedThisSession = true
            requestBatteryUnrestricted()
        }

        setContent {
            OneUiTheme {
                MainScreen()
            }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshShizukuState()
        refreshBatteryState()
    }

    private fun refreshBatteryState() {
        batteryUnrestricted = runCatching {
            getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        }.getOrDefault(false)
    }

    private fun requestBatteryUnrestricted() {
        val uri = Uri.parse("package:$packageName")
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri)
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        runCatching { startActivity(direct) }
            .onFailure { runCatching { startActivity(fallback) } }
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
            receivedBanner = "Received via Handoff${if (!from.isNullOrBlank()) " from $from" else ""}"
            selectedTab = 1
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
        val c = OneUi.colors
        val bridge by HandoffState.state.collectAsState()
        val hazeState = remember { HazeState() }
        val listState = rememberLazyListState()

        BoxWithConstraints(Modifier.fillMaxSize().background(c.background)) {
            val isTablet = maxWidth >= 600.dp
            val contentMaxWidth = if (isTablet) 680.dp else maxWidth
            val heroHeight = (maxHeight * OneUiDimens.HeroFraction).coerceIn(148.dp, 240.dp)
            val heroPx = with(LocalDensity.current) { heroHeight.toPx() }
            val collapse by remember {
                derivedStateOf {
                    if (listState.firstVisibleItemIndex > 0) 1f
                    else (listState.firstVisibleItemScrollOffset / (heroPx - 48f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                }
            }
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val bottomClear = OneUiDimens.BottomNavHeight + OneUiDimens.BottomNavOffset + 28.dp

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().hazeSource(hazeState),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(
                    start = OneUiDimens.PageMargin,
                    end = OneUiDimens.PageMargin,
                    bottom = navBottom + bottomClear,
                ),
            ) {
                // One UI 9 Collapsible Hero Header
                item(key = "hero") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(heroHeight),
                    ) {
                        Column(
                            Modifier
                                .align(Alignment.Center)
                                .graphicsLayer {
                                    val s = 1f - 0.35f * collapse
                                    scaleX = s; scaleY = s
                                    alpha = (1f - collapse * 1.5f).coerceIn(0f, 1f)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "Taskbar Handoff",
                                style = OneUi.type.hero,
                                color = c.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (bridge.running) bridge.status else "v${AppUpdater.currentVersion(this@MainActivity)} · Ready",
                                style = OneUi.type.heroSubtitle,
                                color = if (bridge.running) c.accent else c.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // Update banner (only when newer release exists on GitHub)
                availableUpdate?.let { rel ->
                    item(key = "update-banner") {
                        Box(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth().padding(bottom = 12.dp)) {
                            OneUiCardGroup {
                                OneUiListRow(
                                    title = "Update available (${rel.tag})",
                                    summary = updateStatus ?: "Tap Install to download from GitHub",
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_connections),
                                    showDivider = false,
                                    trailing = {
                                        OneUiCapsuleButton("Install", primary = true) {
                                            AppUpdater.downloadAndInstall(this@MainActivity, rel) { msg ->
                                                runOnUiThread { updateStatus = msg }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // Incoming Handoff received banner
                receivedBanner?.let { banner ->
                    item(key = "received-banner") {
                        Box(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth().padding(bottom = 12.dp)) {
                            OneUiCardGroup {
                                OneUiListRow(
                                    title = banner,
                                    value = "Note & counter synced from peer",
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_connected_devices),
                                    showDivider = false,
                                )
                            }
                        }
                    }
                }

                if (selectedTab == 0) {
                    // TAB 0: BRIDGE & SETTINGS
                    item(key = "section-bridge") {
                        Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                            OneUiSectionLabel("Bridge")
                            OneUiCardGroup {
                                OneUiListRow(
                                    title = "Handoff listener",
                                    value = if (bridge.running) bridge.status else null,
                                    summary = if (!bridge.running) {
                                        when {
                                            shizukuGranted -> "Shizuku ready (no root needed)"
                                            shizukuAvailable -> "Shizuku detected — grant permission or use Root"
                                            else -> "Uses Root when Shizuku is not running"
                                        }
                                    } else null,
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_connected_devices),
                                    showDivider = true,
                                    trailing = {
                                        OneUiSwitch(
                                            checked = bridge.running,
                                            onCheckedChange = { on ->
                                                if (on) {
                                                    HandoffBridgeService.start(this@MainActivity)
                                                    if (!batteryUnrestricted) requestBatteryUnrestricted()
                                                } else {
                                                    HandoffBridgeService.stop(this@MainActivity)
                                                }
                                            },
                                        )
                                    },
                                )
                                if (shizukuAvailable && !shizukuGranted) {
                                    OneUiListRow(
                                        title = "Grant Shizuku permission",
                                        summary = "Run without root via Shizuku",
                                        leadingIcon = painterResource(R.drawable.oui_ic_category_connections),
                                        showDivider = true,
                                        onClick = { Shizuku.requestPermission(REQ_SHIZUKU) },
                                    )
                                }
                                OneUiListRow(
                                    title = if (batteryUnrestricted) "Battery usage" else "Unrestricted battery",
                                    value = if (batteryUnrestricted) "Unrestricted" else null,
                                    summary = if (!batteryUnrestricted) "Prevent One UI from stopping the Handoff listener" else null,
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_battery_performance),
                                    showDivider = true,
                                    onClick = if (!batteryUnrestricted) ({ requestBatteryUnrestricted() }) else null,
                                    trailing = if (!batteryUnrestricted) {
                                        {
                                            OneUiCapsuleButton("Allow", primary = true) {
                                                requestBatteryUnrestricted()
                                            }
                                        }
                                    } else null,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OneUiCapsuleButton("Pin to Taskbar", primary = true) {
                                        TaskbarShortcut.pin(this@MainActivity)
                                    }
                                    OneUiCapsuleButton("Test icon swap") {
                                        val next = TaskbarShortcut.testCycleIcon(this@MainActivity)
                                        Toast.makeText(this@MainActivity, "Taskbar icon → $next", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }

                    // Live Remote Tasks
                    if (bridge.tasks.isNotEmpty()) {
                        item(key = "section-tasks") {
                            Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                                OneUiSectionLabel("Active on nearby devices")
                                OneUiCardGroup {
                                    bridge.tasks.forEachIndexed { idx, task ->
                                        OneUiListRow(
                                            title = task.label,
                                            summary = "${task.deviceName} · ${if (task.source == TaskSource.SAMSUNG) "Samsung Continuity" else "Android 17 Handoff"}",
                                            leadingIcon = if (task.iconBitmap == null) painterResource(R.drawable.oui_list_ic_tablet) else null,
                                            tintLeadingIcon = true,
                                            showDivider = idx < bridge.tasks.lastIndex,
                                            trailing = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    task.iconBitmap?.let { bmp ->
                                                        Image(
                                                            bitmap = bmp.asImageBitmap(),
                                                            contentDescription = task.label,
                                                            modifier = Modifier
                                                                .size(32.dp)
                                                                .clip(RoundedCornerShape(8.dp)),
                                                        )
                                                        Spacer(Modifier.width(10.dp))
                                                    }
                                                    OneUiCapsuleButton("Open", primary = true) {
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
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Appearance & Sources
                    item(key = "section-appearance") {
                        var badgeStyle by remember { mutableStateOf(TaskbarShortcut.getBadgeStyle(this@MainActivity)) }
                        var phoneCorner by remember { mutableStateOf(TaskbarShortcut.isAppBadgeHidden(this@MainActivity)) }
                        var samsungEnabled by remember { mutableStateOf(SamsungContinuityWatcher.isEnabled(this@MainActivity)) }

                        Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                            OneUiSectionLabel("Taskbar appearance & sources")
                            OneUiCardGroup {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
                                    Text("Top-right badge overlay", style = OneUi.type.listPrimary, color = c.onSurface)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TaskbarShortcut.BadgeStyle.entries.forEach { style ->
                                            OneUiChip(
                                                text = style.title,
                                                selected = badgeStyle == style,
                                                onClick = {
                                                    badgeStyle = style
                                                    TaskbarShortcut.setBadgeStyle(this@MainActivity, style)
                                                },
                                            )
                                        }
                                    }
                                }
                                OneUiListRow(
                                    title = "Phone icon in corner badge",
                                    summary = "Windows 11 blue phone badge in One UI's corner slot (re-pin once)",
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_display),
                                    showDivider = true,
                                    trailing = {
                                        OneUiSwitch(checked = phoneCorner, onCheckedChange = {
                                            phoneCorner = it
                                            TaskbarShortcut.setAppBadgeHidden(this@MainActivity, it)
                                        })
                                    },
                                )
                                OneUiListRow(
                                    title = "Samsung Continue apps",
                                    summary = "Intercept Samsung Notes & Samsung Internet into the same slot",
                                    leadingIcon = painterResource(R.drawable.oui_list_ic_tablet),
                                    tintLeadingIcon = true,
                                    showDivider = false,
                                    trailing = {
                                        OneUiSwitch(checked = samsungEnabled, onCheckedChange = {
                                            samsungEnabled = it
                                            SamsungContinuityWatcher.setEnabled(this@MainActivity, it)
                                        })
                                    },
                                )
                            }
                        }
                    }

                    // About & Updates
                    item(key = "section-about") {
                        Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                            OneUiSectionLabel("About")
                            OneUiCardGroup {
                                OneUiListRow(
                                    title = "Check for updates",
                                    summary = updateStatus ?: "Version ${AppUpdater.currentVersion(this@MainActivity)} · GitHub Releases",
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_connections),
                                    showDivider = false,
                                    onClick = {
                                        updateStatus = "Checking GitHub…"
                                        AppUpdater.checkForUpdate(this@MainActivity) { rel, err ->
                                            runOnUiThread {
                                                availableUpdate = rel
                                                updateStatus = when {
                                                    rel != null -> "Found ${rel.tag}"
                                                    err != null -> err
                                                    else -> "Up to date (v${AppUpdater.currentVersion(this@MainActivity)})"
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                } else {
                    // TAB 1: ANDROID 17 HANDOFF TEST PAD
                    item(key = "section-testpad") {
                        Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                            OneUiSectionLabel("Android 17 Handoff Test Pad")
                            OneUiCardGroup {
                                OneUiListRow(
                                    title = "Advertise Handoff",
                                    summary = "Calls setHandoffEnabled(true) on this screen",
                                    leadingIcon = painterResource(R.drawable.oui_ic_category_connected_devices),
                                    showDivider = true,
                                    trailing = {
                                        OneUiSwitch(checked = handoffAdvertise, onCheckedChange = { applyHandoffFlag(it) })
                                    },
                                )
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    val tfColors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = c.accent,
                                        unfocusedBorderColor = c.divider,
                                        focusedTextColor = c.onSurface,
                                        unfocusedTextColor = c.onSurface,
                                        focusedLabelColor = c.accent,
                                        unfocusedLabelColor = c.onSurfaceVariant,
                                    )
                                    OutlinedTextField(
                                        value = noteText,
                                        onValueChange = { noteText = it },
                                        label = { Text("Note to hand off") },
                                        shape = OneUiShapes.TileSmall,
                                        colors = tfColors,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = "Counter: $counter",
                                            style = OneUi.type.listPrimary.copy(fontWeight = FontWeight.SemiBold),
                                            color = c.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OneUiCapsuleButton("+1", primary = true) { counter++ }
                                        OneUiCapsuleButton("Reset") {
                                            counter = 0
                                            receivedBanner = null
                                        }
                                    }
                                    OutlinedTextField(
                                        value = fallbackUrl,
                                        onValueChange = { fallbackUrl = it },
                                        label = { Text("Fallback URL (if app not installed on peer)") },
                                        shape = OneUiShapes.TileSmall,
                                        colors = tfColors,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // One UI 9 Progressive Edge Veils (Top + Bottom)
            OneUiTopEdgeVeil(hazeState, Modifier.align(Alignment.TopCenter))
            OneUiBottomEdgeVeil(hazeState, Modifier.align(Alignment.BottomCenter))

            // Collapsed Compact Title in top bar once hero collapses
            val compactAlpha = ((collapse - 0.65f) / 0.35f).coerceIn(0f, 1f)
            if (compactAlpha > 0f) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .height(OneUiDimens.ToolbarHeight)
                        .padding(horizontal = 20.dp)
                        .graphicsLayer { alpha = compactAlpha },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text("Taskbar Handoff", style = OneUi.type.toolbarTitle, color = c.onSurface)
                }
            }

            // One UI 9 Floating Glass Bottom Capsule Nav
            OneUiFloatingTabPill(
                tabs = listOf("Bridge", "Test Pad"),
                selectedIndex = selectedTab,
                hazeState = hazeState,
                onSelect = { selectedTab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = OneUiDimens.BottomNavOffset),
            )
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
