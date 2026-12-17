package com.example.data.model

enum class ExtensionKind(val displayName: String) {
    STREMIO("Stremio Addon"),
    NUVIO("Nuvio Plugin"),
    CLOUDSTREAM("CloudStream Ext")
}

data class InstalledExtension(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val kind: ExtensionKind,
    val sourceUrl: String,
    val isEnabled: Boolean,
    val capabilities: List<String>,
    val types: List<String>,
    val configJson: String = "",
    val isBuiltIn: Boolean = false
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

data class ChunkState(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long
) {
    val totalBytes: Long get() = (endByte - startByte + 1).coerceAtLeast(1L)
    val progress: Float get() = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

data class DownloadTaskUi(
    val id: String,
    val title: String,
    val url: String,
    val filePath: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val speedBytesPerSec: Long,
    val chunkCount: Int,
    val chunks: List<ChunkState>,
    val status: DownloadStatus,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class TorrentSessionState(
    val id: String,
    val title: String,
    val infoHash: String,
    val statusText: String,
    val isReadyToStream: Boolean,
    val streamUrl: String?,
    val progressPercent: Float,
    val downloadRateBytesPerSec: Long,
    val uploadRateBytesPerSec: Long,
    val peersCount: Int,
    val seedsCount: Int,
    val fileName: String?,
    val fileSizeBytes: Long,
    val sequentialMode: Boolean = true,
    val errorMessage: String? = null
)
