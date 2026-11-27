package dev.deang.taskbarhandoff

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon
import android.widget.Toast

/**
 * Manages the single pinned Taskbar shortcut (`handoff_slot`) whose bitmap icon and label
 * change live whenever a remote Handoff task appears or disappears.
 */
object TaskbarShortcut {
    const val SHORTCUT_ID = "handoff_slot"
    private const val PREFS = "taskbar_handoff_prefs"
    private const val KEY_BADGE_STYLE = "badge_style"
    private const val KEY_HIDE_APP_BADGE = "hide_app_badge"
    private var testCycle = 0

    fun isAppBadgeHidden(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDE_APP_BADGE, false)

    fun setAppBadgeHidden(context: Context, hidden: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_APP_BADGE, hidden)
            .apply()
        val pm = context.packageManager
        val normal = ComponentName(context.packageName, "${context.packageName}.LauncherNormal")
        val noBadge = ComponentName(context.packageName, "${context.packageName}.LauncherNoBadge")
        val enable = if (hidden) noBadge else normal
        val disable = if (hidden) normal else noBadge
        pm.setComponentEnabledSetting(
            enable,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        pm.setComponentEnabledSetting(
            disable,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        update(context, HandoffState.state.value.activeTask)
    }

    private fun activeLauncherComponent(context: Context): ComponentName =
        ComponentName(
            context.packageName,
            if (isAppBadgeHidden(context)) "${context.packageName}.LauncherNoBadge" else "${context.packageName}.LauncherNormal",
        )

    enum class BadgeStyle(val title: String) {
        NONE("None"),
        PHONE("Phone badge"),
        DOT("Green dot"),
    }

    fun getBadgeStyle(context: Context): BadgeStyle {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BADGE_STYLE, BadgeStyle.PHONE.name)
        return BadgeStyle.entries.firstOrNull { it.name == raw } ?: BadgeStyle.PHONE
    }

    fun setBadgeStyle(context: Context, style: BadgeStyle) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BADGE_STYLE, style.name)
            .apply()
        update(context, HandoffState.state.value.activeTask)
    }

    private fun shortcutIntent(context: Context): Intent =
        Intent(context, HandoffTrampolineActivity::class.java)
            .setAction("dev.deang.taskbarhandoff.ACTION_TRIGGER_HANDOFF")

    fun pin(context: Context) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        if (!sm.isRequestPinShortcutSupported) {
            Toast.makeText(context, "Launcher does not support pinned shortcuts", Toast.LENGTH_SHORT).show()
            return
        }
        val active = HandoffState.state.value.activeTask
        val info = buildShortcut(context, active)
        // Also register as a dynamic shortcut so updateShortcuts works consistently.
        runCatching { sm.pushDynamicShortcut(info) }
        sm.requestPinShortcut(info, null)
    }

    fun update(context: Context, task: RemoteTaskInfo?) {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        val info = buildShortcut(context, task)
        runCatching { sm.pushDynamicShortcut(info) }
        runCatching { sm.updateShortcuts(listOf(info)) }
    }

    /** Cycles between 3 distinct test bitmaps so you can immediately verify One UI Taskbar refresh. */
    fun testCycleIcon(context: Context): String {
        val presets = listOf(
            Triple("Chrome", Color.parseColor("#0F9D58"), "C"),
            Triple("Notes", Color.parseColor("#F4B400"), "N"),
            Triple("Handoff", Color.parseColor("#1A73E8"), "H"),
        )
        val (label, bg, letter) = presets[testCycle % presets.size]
        testCycle++
        val bmp = renderBadgeIcon(
            remoteIcon = null,
            fullBleed = false,
            label = label,
            fallbackBg = bg,
            fallbackLetter = letter,
            badgeStyle = if (label != "Handoff") getBadgeStyle(context) else BadgeStyle.NONE,
        )
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return label
        val info = ShortcutInfo.Builder(context, SHORTCUT_ID)
            .setActivity(activeLauncherComponent(context))
            .setShortLabel(label)
            .setLongLabel("$label (Handoff test)")
            .setIcon(Icon.createWithAdaptiveBitmap(bmp))
            .setIntent(shortcutIntent(context))
            .build()
        runCatching { sm.pushDynamicShortcut(info) }
        runCatching { sm.updateShortcuts(listOf(info)) }
        return label
    }

    private fun buildShortcut(context: Context, task: RemoteTaskInfo?): ShortcutInfo {
        val label = task?.label?.takeIf { it.isNotBlank() }?.take(18) ?: "Handoff"
        val longLabel = if (task != null && task.deviceName.isNotBlank()) "$label · ${task.deviceName}" else label
        val style = getBadgeStyle(context)
        val bmp = if (task != null) {
            val localAdaptive = loadLocalAppIcon(context, task.packageName)
            renderBadgeIcon(
                remoteIcon = localAdaptive ?: task.iconBitmap,
                fullBleed = localAdaptive != null,
                label = label,
                fallbackBg = Color.parseColor("#1A73E8"),
                fallbackLetter = label.firstOrNull()?.uppercase() ?: "H",
                badgeStyle = style,
            )
        } else {
            renderBadgeIcon(
                remoteIcon = null,
                fullBleed = false,
                label = "Handoff",
                fallbackBg = Color.parseColor("#455A64"),
                fallbackLetter = "H",
                badgeStyle = BadgeStyle.NONE,
            )
        }
        return ShortcutInfo.Builder(context, SHORTCUT_ID)
            .setActivity(activeLauncherComponent(context))
            .setShortLabel(label)
            .setLongLabel(longLabel)
            .setIcon(Icon.createWithAdaptiveBitmap(bmp))
            .setIntent(shortcutIntent(context))
            .build()
    }

    /** Renders a 216x216 adaptive-icon-safe bitmap (centered inside the 66% safe zone). */
    private fun renderBadgeIcon(
        remoteIcon: Bitmap?,
        fullBleed: Boolean = false,
        label: String,
        fallbackBg: Int,
        fallbackLetter: String,
        badgeStyle: BadgeStyle,
    ): Bitmap {
        val size = 216
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Background fill
        paint.color = if (remoteIcon != null) Color.WHITE else fallbackBg
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        if (remoteIcon != null) {
            val pad = if (fullBleed) 0 else (size * 0.20f).toInt()
            val dst = Rect(pad, pad, size - pad, size - pad)
            canvas.drawBitmap(remoteIcon, null, dst, paint)
        } else {
            paint.color = Color.WHITE
            paint.textSize = 78f
            paint.textAlign = Paint.Align.CENTER
            paint.isFakeBoldText = true
            val fm = paint.fontMetrics
            val y = size / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(fallbackLetter, size / 2f, y, paint)
        }

        when (badgeStyle) {
            BadgeStyle.NONE -> Unit
            BadgeStyle.DOT -> {
                val cx = size * 0.72f
                val cy = size * 0.28f
                paint.color = Color.WHITE
                canvas.drawCircle(cx, cy, 18f, paint)
                paint.color = Color.parseColor("#00C853")
                canvas.drawCircle(cx, cy, 13f, paint)
            }
            BadgeStyle.PHONE -> {
                // Sleek Continuity-style phone badge in top-right (avoids One UI's bottom-right corner badge)
                val cx = size * 0.70f
                val cy = size * 0.29f
                paint.color = Color.WHITE
                canvas.drawCircle(cx, cy, 28f, paint)
                paint.color = Color.parseColor("#202124")
                canvas.drawCircle(cx, cy, 24f, paint)
                // Phone body outline
                paint.color = Color.WHITE
                val body = RectF(cx - 8.5f, cy - 13.5f, cx + 8.5f, cy + 13.5f)
                canvas.drawRoundRect(body, 3.2f, 3.2f, paint)
                // Screen cutout
                paint.color = Color.parseColor("#202124")
                val screen = RectF(cx - 6f, cy - 9.5f, cx + 6f, cy + 8.5f)
                canvas.drawRoundRect(screen, 1.4f, 1.4f, paint)
                // Bottom home indicator dot
                paint.color = Color.WHITE
                canvas.drawCircle(cx, cy + 11f, 1.3f, paint)
            }
        }
        return bmp
    }

    private fun loadLocalAppIcon(context: Context, packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        return runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val size = 216
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (drawable is AdaptiveIconDrawable) {
                drawable.background?.let { bg ->
                    bg.setBounds(0, 0, size, size)
                    bg.draw(canvas)
                }
                drawable.foreground?.let { fg ->
                    fg.setBounds(0, 0, size, size)
                    fg.draw(canvas)
                }
            } else {
                val pad = (size * 0.18f).toInt()
                drawable.setBounds(pad, pad, size - pad, size - pad)
                drawable.draw(canvas)
            }
            bmp
        }.getOrNull()
    }
}
