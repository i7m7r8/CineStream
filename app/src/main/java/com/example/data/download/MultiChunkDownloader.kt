package com.example.data.download

import android.content.Context
import com.example.data.local.CineStreamDao
import com.example.data.local.DownloadEntity
import com.example.data.model.ChunkState
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Serializable
private data class SerializableChunk(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long
)

/**
 * Multi-Chunk Parallel HTTP Byte-Range Downloader.
 * Splits downloadable files into N concurrent threads (2..16), persists chunk offsets to Room
 * for reliable Pause/Resume, and tracks live aggregate speed in B/s.
 */
class MultiChunkDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val dao: CineStreamDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val downloadDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply {
        mkdirs()
    }

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val liveSpeeds = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val liveChunks = MutableStateFlow<Map<String, List<ChunkState>>>(emptyMap())

    val downloads: Flow<List<DownloadTaskUi>> = combine(
        dao.observeDownloads(),
        liveSpeeds,
        liveChunks
    ) { entities, speeds, chunkMap ->
        entities.map { entity ->
            val persistedChunks = parseChunks(entity.chunksJson)
            val activeChunks = chunkMap[entity.id] ?: persistedChunks
            val downloaded = if (chunkMap.containsKey(entity.id)) {
                activeChunks.sumOf { it.downloadedBytes }
            } else {
                entity.downloadedBytes
            }
            DownloadTaskUi(
                id = entity.id,
                title = entity.title,
                url = entity.url,
                filePath = entity.filePath,
                totalBytes = entity.totalBytes,
                downloadedBytes = downloaded,
                speedBytesPerSec = speeds[entity.id] ?: 0L,
                chunkCount = entity.chunkCount,
                chunks = activeChunks,
                status = runCatching { DownloadStatus.valueOf(entity.status) }.getOrDefault(DownloadStatus.QUEUED),
                errorMessage = entity.errorMessage,
                createdAt = entity.createdAt
            )
        }
    }

    fun startDownload(title: String, url: String, chunkCount: Int = 8): String {
        val safeName = title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(48).ifBlank { "video" }
        val ext = url.substringAfterLast('/', "").substringBefore('?').substringAfterLast('.', "mp4")
            .takeIf { it.length in 2..5 } ?: "mp4"
        val id = "dl_${url.hashCode().toUInt()}_${System.currentTimeMillis()}"
        val destFile = File(downloadDir, "${safeName}_${id.takeLast(5)}.$ext")

        scope.launch {
            val entity = DownloadEntity(
                id = id,
                title = title,
                url = url,
                filePath = destFile.absolutePath,
                totalBytes = 0L,
                downloadedBytes = 0L,
                chunkCount = chunkCount.coerceIn(2, 16),
                chunksJson = "[]",
                status = DownloadStatus.QUEUED.name
            )
            dao.upsertDownload(entity)
            launchDownloadJob(entity)
        }
        return id
    }

    fun resumeDownload(id: String) {
        if (activeJobs[id]?.isActive == true) return
        scope.launch {
            val entity = dao.getDownloadById(id) ?: return@launch
            launchDownloadJob(entity)
        }
    }

    fun pauseDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            val entity = dao.getDownloadById(id) ?: return@launch
            val currentChunks = liveChunks.value[id] ?: parseChunks(entity.chunksJson)
            val downloaded = currentChunks.sumOf { it.downloadedBytes }
            dao.upsertDownload(
                entity.copy(
                    downloadedBytes = downloaded,
                    chunksJson = encodeChunks(currentChunks),
                    status = DownloadStatus.PAUSED.name
                )
            )
            liveSpeeds.update { it - id }
            updateForegroundNotification()
        }
    }

    fun deleteDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            val entity = dao.getDownloadById(id)
            if (entity != null) {
                runCatching { File(entity.filePath).delete() }
            }
            dao.deleteDownload(id)
            liveSpeeds.update { it - id }
            liveChunks.update { it - id }
            updateForegroundNotification()
        }
    }

    private fun launchDownloadJob(initialEntity: DownloadEntity) {
        val job = scope.launch {
            var entity = initialEntity
            try {
                val file = File(entity.filePath)
                var chunks = parseChunks(entity.chunksJson)
                var totalBytes = entity.totalBytes

                if (chunks.isEmpty() || totalBytes <= 0L) {
                    val probe = probeServer(entity.url)
                    totalBytes = probe.contentLength
                    val effectiveChunks = if (probe.supportsRanges && totalBytes > 512 * 1024) {
                        entity.chunkCount.coerceIn(2, 16)
                    } else {
                        1
                    }
                    chunks = buildChunkPlan(totalBytes, effectiveChunks)
                    if (totalBytes > 0L) {
                        RandomAccessFile(file, "rw").use { it.setLength(totalBytes) }
                    }
                    entity = entity.copy(
                        totalBytes = totalBytes,
                        chunkCount = effectiveChunks,
                        chunksJson = encodeChunks(chunks),
                        status = DownloadStatus.DOWNLOADING.name,
                        errorMessage = null
                    )
                } else {
                    entity = entity.copy(status = DownloadStatus.DOWNLOADING.name, errorMessage = null)
                }

                dao.upsertDownload(entity)
                liveChunks.update { it + (entity.id to chunks) }
                updateForegroundNotification()

                val chunkProgressArray = chunks.map { AtomicLong(it.downloadedBytes) }
                val totalCounter = AtomicLong(chunks.sumOf { it.downloadedBytes })
                val lastWindowBytes = AtomicLong(totalCounter.get())
                val lastWindowTime = AtomicLong(System.currentTimeMillis())

                // Periodic speed + DB progress reporter
                val progressReporter = launch {
                    while (isActive) {
                        kotlinx.coroutines.delay(500)
                        val now = System.currentTimeMillis()
                        val currentTotal = totalCounter.get()
                        val dtMs = (now - lastWindowTime.get()).coerceAtLeast(1L)
                        val dBytes = (currentTotal - lastWindowBytes.get()).coerceAtLeast(0L)
                        val speed = (dBytes * 1000L) / dtMs
                        lastWindowBytes.set(currentTotal)
                        lastWindowTime.set(now)

                        val snapshot = chunks.mapIndexed { idx, c ->
                            c.copy(downloadedBytes = chunkProgressArray[idx].get())
                        }
                        liveSpeeds.update { it + (entity.id to speed) }
                        liveChunks.update { it + (entity.id to snapshot) }
                        dao.upsertDownload(
                            entity.copy(
                                downloadedBytes = currentTotal,
                                chunksJson = encodeChunks(snapshot),
                                status = DownloadStatus.DOWNLOADING.name
                            )
                        )
                        updateForegroundNotification()
                    }
                }

                try {
                    if (entity.totalBytes <= 0L) {
                        // Unknown length single stream fallback
                        downloadSingleUnknownLength(entity.url, file, totalCounter, chunkProgressArray[0])
                        val finalSize = file.length()
                        val finalChunks = listOf(ChunkState(0, 0L, (finalSize - 1).coerceAtLeast(0L), finalSize))
                        dao.upsertDownload(
                            entity.copy(
                                totalBytes = finalSize,
                                downloadedBytes = finalSize,
                                chunksJson = encodeChunks(finalChunks),
                                status = DownloadStatus.COMPLETED.name
                            )
                        )
                    } else {
                        coroutineScope {
                            chunks.mapIndexed { idx, chunk ->
                                async(Dispatchers.IO) {
                                    downloadChunk(
                                        url = entity.url,
                                        file = file,
                                        chunk = chunk,
                                        progressAtomic = chunkProgressArray[idx],
                                        totalAtomic = totalCounter
                                    )
                                }
                            }.awaitAll()
                        }

                        val completedChunks = chunks.mapIndexed { idx, c ->
                            c.copy(downloadedBytes = chunkProgressArray[idx].get())
                        }
                        val finalBytes = completedChunks.sumOf { it.downloadedBytes }
                        dao.upsertDownload(
                            entity.copy(
                                downloadedBytes = finalBytes,
                                chunksJson = encodeChunks(completedChunks),
                                status = DownloadStatus.COMPLETED.name
                            )
                        )
                    }
                } finally {
                    progressReporter.cancel()
                    liveSpeeds.update { it - entity.id }
                    liveChunks.update { it - entity.id }
                    updateForegroundNotification()
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Handled by pause/delete
            } catch (t: Throwable) {
                val currentChunks = liveChunks.value[entity.id] ?: parseChunks(entity.chunksJson)
                dao.upsertDownload(
                    entity.copy(
                        downloadedBytes = currentChunks.sumOf { it.downloadedBytes },
                        chunksJson = encodeChunks(currentChunks),
                        status = DownloadStatus.FAILED.name,
                        errorMessage = t.message ?: "Download failed"
                    )
                )
                liveSpeeds.update { it - entity.id }
                updateForegroundNotification()
            } finally {
                activeJobs.remove(entity.id)
            }
        }
        activeJobs[initialEntity.id] = job
    }

    private fun downloadChunk(
        url: String,
        file: File,
        chunk: ChunkState,
        progressAtomic: AtomicLong,
        totalAtomic: AtomicLong
    ) {
        val alreadyDone = progressAtomic.get()
        val resumeFrom = chunk.startByte + alreadyDone
        if (resumeFrom > chunk.endByte) return

        val req = Request.Builder()
            .url(url)
            .header("Range", "bytes=$resumeFrom-${chunk.endByte}")
            .get()
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                error("HTTP ${resp.code} on chunk ${chunk.index}")
            }
            val body = resp.body ?: error("Empty chunk body")
            val stream = body.byteStream()
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(resumeFrom)
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    raf.write(buf, 0, read)
                    progressAtomic.addAndGet(read.toLong())
                    totalAtomic.addAndGet(read.toLong())
                }
            }
        }
    }

    private fun downloadSingleUnknownLength(
        url: String,
        file: File,
        totalAtomic: AtomicLong,
        chunkAtomic: AtomicLong
    ) {
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val stream = resp.body?.byteStream() ?: error("Empty stream")
            file.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    chunkAtomic.addAndGet(read.toLong())
                    totalAtomic.addAndGet(read.toLong())
                }
            }
        }
    }

    private data class ProbeResult(val contentLength: Long, val supportsRanges: Boolean)

    private fun probeServer(url: String): ProbeResult {
        val headReq = Request.Builder().url(url).head().build()
        runCatching {
            okHttpClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val ranges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                    if (len > 0) return ProbeResult(len, ranges)
                }
            }
        }
        val rangeReq = Request.Builder().url(url).header("Range", "bytes=0-0").get().build()
        return runCatching {
            okHttpClient.newCall(rangeReq).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val total = contentRange?.substringAfterLast('/')?.toLongOrNull()
                    ?: resp.header("Content-Length")?.toLongOrNull()
                    ?: -1L
                ProbeResult(total, resp.code == 206)
            }
        }.getOrDefault(ProbeResult(-1L, false))
    }

    private fun buildChunkPlan(totalBytes: Long, count: Int): List<ChunkState> {
        if (totalBytes <= 0L || count <= 1) {
            return listOf(ChunkState(0, 0L, (totalBytes - 1L).coerceAtLeast(0L), 0L))
        }
        val chunkSize = totalBytes / count
        return (0 until count).map { idx ->
            val start = idx * chunkSize
            val end = if (idx == count - 1) totalBytes - 1L else (start + chunkSize - 1L)
            ChunkState(index = idx, startByte = start, endByte = end, downloadedBytes = 0L)
        }
    }

    private fun parseChunks(raw: String): List<ChunkState> {
        return runCatching {
            json.decodeFromString<List<SerializableChunk>>(raw).map {
                ChunkState(it.index, it.startByte, it.endByte, it.downloadedBytes)
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeChunks(chunks: List<ChunkState>): String {
        val serial = chunks.map { SerializableChunk(it.index, it.startByte, it.endByte, it.downloadedBytes) }
        return json.encodeToString(serial)
    }

    private fun updateForegroundNotification() {
        val activeCount = activeJobs.size
        if (activeCount == 0) {
            DownloadForegroundService.update(context, "Completed", 100, 0)
        } else {
            val firstId = activeJobs.keys.firstOrNull() ?: return
            val chunks = liveChunks.value[firstId]
            val total = chunks?.sumOf { it.totalBytes } ?: 1L
            val done = chunks?.sumOf { it.downloadedBytes } ?: 0L
            val pct = ((done * 100) / total.coerceAtLeast(1L)).toInt()
            DownloadForegroundService.update(context, "Downloading ($activeCount active)", pct, activeCount)
        }
    }
}
