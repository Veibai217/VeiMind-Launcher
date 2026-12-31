package io.github.veibai.vml.download

import java.io.File

enum class DownloadStatus { QUEUED, RUNNING, POST_PROCESSING, COMPLETED, FAILED, CANCELLED }

enum class DownloadKind { GAME_JAR, MOD, RUNTIME, UPDATE_APK }

data class DownloadTask(
    val id: String,
    val kind: DownloadKind,
    val title: String,
    val subtitle: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val bytesPerSecond: Long = 0L,
    val fraction: Float = 0f,
    val errorMessage: String? = null,
    val stageText: String = "",
    val finishedAt: Long = 0L
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING || status == DownloadStatus.POST_PROCESSING

    val statusLabel: String
        get() = when (status) {
            DownloadStatus.QUEUED -> "Queued"
            DownloadStatus.RUNNING -> "Running"
            DownloadStatus.POST_PROCESSING -> "Installing..."
            DownloadStatus.COMPLETED -> "Done"
            DownloadStatus.FAILED -> "Failed"
            DownloadStatus.CANCELLED -> "Cancelled"
        }
}

internal class DownloadSpec(
    val id: String,
    val kind: DownloadKind,
    val title: String,
    val subtitle: String,
    val urls: List<String>,
    val finalFile: File,
    val keepDownloadedFile: Boolean,
    val onPostProcess: suspend (File) -> Unit,
    val onMainComplete: ((File) -> Unit)? = null
)
