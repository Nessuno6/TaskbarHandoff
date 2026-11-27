package dev.deang.taskbarhandoff

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Transparent trampoline launched when tapping the pinned Taskbar Handoff shortcut.
 * If a remote Handoff task is available, requests Handoff immediately; otherwise opens MainActivity.
 */
class HandoffTrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        val state = HandoffState.state.value
        val active = state.activeTask
        android.util.Log.i("TaskbarHandoff", "Trampoline tap: running=${state.running}, active=${active?.label}/${active?.packageName}/${active?.source}")
        if (state.running && active != null) {
            Toast.makeText(this, "Handing off ${active.label}…", Toast.LENGTH_SHORT).show()
            if (active.source == TaskSource.SAMSUNG) {
                HandoffBridgeService.launchSamsungHandoff(this, active)
            } else {
                // Android 17 bug: HandoffActivityStarter.startIntents() treats START_TASK_TO_FRONT (2) as failure
                // and retries startActivityWithConfig() while holding TaskContinuityMessenger, deadlocking against
                // TaskBroadcaster.onTaskStackChanged(). Removing our existing task guarantees START_SUCCESS (0).
                if (active.packageName == packageName) {
                    MainActivity.finishIfRunning()
                }
                HandoffBridgeService.requestHandoff(
                    this,
                    active.associationId,
                    active.taskId,
                    packageName = active.packageName,
                    delayMs = 600L,
                )
            }
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
