package dev.deang.taskbarhandoff

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TaskSource {
    ANDROID_HANDOFF,
    SAMSUNG,
}

data class RemoteTaskInfo(
    val associationId: Int,
    val taskId: Int,
    val label: String,
    val packageName: String,
    val deviceName: String,
    val handoffEnabled: Boolean,
    val foreground: Boolean,
    val lastUsedMs: Long,
    val iconBase64: String?,
    val source: TaskSource = TaskSource.ANDROID_HANDOFF,
    val samsungClassName: String? = null,
    val samsungHandoffByte: Byte? = null,
) {
    val iconBitmap: Bitmap? by lazy {
        iconBase64?.takeIf { it.isNotEmpty() }?.let { b64 ->
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }
}

data class BridgeUiState(
    val running: Boolean = false,
    val status: String = "Stopped",
    val tasks: List<RemoteTaskInfo> = emptyList(),
    val lastResult: String? = null,
) {
    /** Only show a task in the pinned Taskbar slot while it is actively in the foreground on the peer. */
    val activeTask: RemoteTaskInfo?
        get() = tasks
            .filter { it.handoffEnabled && it.foreground }
            .maxByOrNull { it.lastUsedMs }
}

object HandoffState {
    private val _state = MutableStateFlow(BridgeUiState())
    val state: StateFlow<BridgeUiState> = _state.asStateFlow()

    fun update(transform: (BridgeUiState) -> BridgeUiState) {
        _state.value = transform(_state.value)
    }
}
