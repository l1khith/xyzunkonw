package com.splitsignal.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.splitsignal.core.domain.PlatformFileHandle

/**
 * Platform-specific media, directory picker, sharing, and voice-note bridge.
 */
expect class PlatformMediaBridge {
    val canPickDirectory: Boolean
    val canRecordAudio: Boolean

    fun pickDirectory(onPicked: (String?) -> Unit)

    fun openFile(filePath: String, mimeType: String, onResult: (String) -> Unit)

    suspend fun loadImageBitmap(filePath: String): ImageBitmap?

    fun shareFile(filePath: String, mimeType: String, onResult: (String) -> Unit)

    fun startVoiceRecording(): Boolean

    fun stopVoiceRecording(): PlatformFileHandle?

    fun currentRecordingAmplitude(): Float

    fun playAudioFile(filePath: String, onFinished: () -> Unit)

    fun stopAudioPlayback()
}

/**
 * Remembers a [PlatformMediaBridge] bound to the current Compose host.
 */
@Composable
expect fun rememberPlatformMediaBridge(): PlatformMediaBridge

/**
 * Formats an epoch millisecond timestamp into the device's local clock time (e.g. `"11:42 AM"`).
 */
expect fun formatLocalTime(timestampMs: Long): String

/**
 * Formats an epoch millisecond timestamp into a local day separator (e.g. `"Today"`, `"Yesterday"`, `"Nov 24"`).
 */
expect fun formatChatDaySeparator(timestampMs: Long): String
