package com.example.data.torrent

import android.content.Context
import android.util.Log
import com.example.data.model.TorrentSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Direct P2P Sequential Torrent Streaming Engine powered by libtorrent4j + an embedded
 * 127.0.0.1 HTTP/1.1 Byte-Range Proxy Server.
 *
 * Streams video directly to ExoPlayer or LibVLC as sequential pieces arrive without waiting
 * for full download completion.
 */
class TorrentStreamEngine(context: Context) {

    private val tag = "TorrentStreamEngine"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val torrentCacheDir = File(context.cacheDir, "torrent_streams").apply { mkdirs() }

    private var sessionManager: SessionManager? = null
    private var proxyServer: LoopbackRangeServer? = null

    private val activeHandles = ConcurrentHashMap<String, ActiveTorrentContext>()
    private val _sessions = MutableStateFlow<Map<String, TorrentSessionState>>(emptyMap())
    val sessions: StateFlow<Map<String, TorrentSessionState>> = _sessions.asStateFlow()

    private var monitorJob: Job? = null

    private data class ActiveTorrentContext(
        val sessionId: String,
        val title: String,
        val infoHash: String,
        val handle: TorrentHandle,
        val torrentInfo: TorrentInfo,
        val targetFileIndex: Int,
        val targetFile: File,
        val fileOffsetInTorrent: Long,
        val fileSize: Long,
        val pieceLength: Int,
        val firstPiece: Int,
        val lastPiece: Int,
        val bufferThresholdBytes: Long
    )

    @Synchronized
    private fun ensureStarted() {
        if (proxyServer == null) {
            proxyServer = LoopbackRangeServer { sessionId ->
                activeHandles[sessionId]
            }.also { it.start() }
        }
        if (sessionManager == null) {
            runCatching {
                SessionManager().apply {
                    start()
                }.also { sessionManager = it }
            }.onFailure { err ->
                Log.e(tag, "Failed to start libtorrent4j SessionManager", err)
            }
        }
        if (monitorJob == null || monitorJob?.isActive != true) {
            monitorJob = scope.launch {
                while (isActive) {
                    refreshSessionStates()
                    delay(750)
                }
            }
        }
    }

    fun startSequentialStream(
        sessionId: String,
        title: String,
        magnetUri: String,
        preferredFileIdx: Int? = null,
        bufferThresholdMb: Int = 24
    ) {
        updateSession(
            TorrentSessionState(
                id = sessionId,
                title = title,
                infoHash = extractInfoHash(magnetUri) ?: sessionId,
                statusText = "Connecting to DHT & trackers...",
                isReadyToStream = false,
                streamUrl = null,
                progressPercent = 0f,
                downloadRateBytesPerSec = 0L,
                uploadRateBytesPerSec = 0L,
                peersCount = 0,
                seedsCount = 0,
                fileName = null,
                fileSizeBytes = 0L,
                sequentialMode = true
            )
        )

        scope.launch {
            ensureStarted()
            val sm = sessionManager
            val proxy = proxyServer
            if (sm == null || proxy == null) {
                updateSessionError(sessionId, title, "Native torrent engine unavailable on this ABI")
                return@launch
            }

            try {
                val saveDir = File(torrentCacheDir, sessionId).apply { mkdirs() }
                updateStatus(sessionId, "Fetching torrent metadata from peers...")

                val metadataBytes = sm.fetchMagnet(magnetUri, 30, saveDir)
                if (metadataBytes == null || metadataBytes.isEmpty()) {
                    updateSessionError(sessionId, title, "Timed out fetching torrent metadata (no active peers)")
                    return@launch
                }

                val torrentInfo = TorrentInfo.bdecode(metadataBytes)
                val files = torrentInfo.files()
                val numFiles = torrentInfo.numFiles()
                if (numFiles <= 0) {
                    updateSessionError(sessionId, title, "Torrent contains no files")
                    return@launch
                }

                // Choose requested fileIdx or largest video file
                val targetIndex = if (preferredFileIdx != null && preferredFileIdx in 0 until numFiles) {
                    preferredFileIdx
                } else {
                    findBestVideoFileIndex(torrentInfo)
                }

                val relativePath = files.filePath(targetIndex)
                val fileSize = files.fileSize(targetIndex)
                val fileOffset = files.fileOffset(targetIndex)
                val targetFile = File(saveDir, relativePath)

                // Start download & configure sequential streaming priorities
                sm.download(torrentInfo, saveDir)
                val handle = sm.find(torrentInfo.infoHash())
                if (handle == null) {
                    updateSessionError(sessionId, title, "Could not attach torrent handle")
                    return@launch
                }

                handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)

                // Ignore non-target files so bandwidth focuses strictly on the video
                val filePriorities = Array(numFiles) { idx ->
                    if (idx == targetIndex) Priority.DEFAULT else Priority.IGNORE
                }
                handle.prioritizeFiles(filePriorities)

                val pieceLength = torrentInfo.pieceLength().coerceAtLeast(16384)
                val firstPiece = (fileOffset / pieceLength).toInt()
                val lastPiece = ((fileOffset + fileSize - 1).coerceAtLeast(fileOffset) / pieceLength).toInt()

                // Boost head & tail pieces for instant MOOV/MKV container header parsing
                val headBoostCount = 6.coerceAtMost((lastPiece - firstPiece + 1).coerceAtLeast(1))
                for (p in firstPiece until (firstPiece + headBoostCount)) {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, 50)
                }
                if (lastPiece > firstPiece + headBoostCount) {
                    handle.piecePriority(lastPiece, Priority.TOP_PRIORITY)
                    handle.piecePriority(lastPiece - 1, Priority.TOP_PRIORITY)
                }

                val bufferThresholdBytes = (bufferThresholdMb.toLong().coerceIn(4L, 64L)) * 1024L * 1024L
                val infoHashHex = torrentInfo.infoHash().toHex()
                val ctx = ActiveTorrentContext(
                    sessionId = sessionId,
                    title = title,
                    infoHash = infoHashHex,
                    handle = handle,
                    torrentInfo = torrentInfo,
                    targetFileIndex = targetIndex,
                    targetFile = targetFile,
                    fileOffsetInTorrent = fileOffset,
                    fileSize = fileSize,
                    pieceLength = pieceLength,
                    firstPiece = firstPiece,
                    lastPiece = lastPiece,
                    bufferThresholdBytes = bufferThresholdBytes.coerceAtMost((fileSize / 10L).coerceAtLeast(2 * 1024 * 1024L))
                )
                activeHandles[sessionId] = ctx

                val encodedName = java.net.URLEncoder.encode(targetFile.name, "UTF-8").replace("+", "%20")
                val localStreamUrl = "http://127.0.0.1:${proxy.port}/stream/$sessionId/$encodedName"

                updateSession(
                    TorrentSessionState(
                        id = sessionId,
                        title = title,
                        infoHash = infoHashHex,
                        statusText = "Buffering initial sequential pieces...",
                        isReadyToStream = false,
                        streamUrl = localStreamUrl,
                        progressPercent = 0f,
                        downloadRateBytesPerSec = 0L,
                        uploadRateBytesPerSec = 0L,
                        peersCount = 0,
                        seedsCount = 0,
                        fileName = targetFile.name,
                        fileSizeBytes = fileSize,
                        sequentialMode = true
                    )
                )
            } catch (t: Throwable) {
                Log.e(tag, "Error starting torrent stream", t)
                updateSessionError(sessionId, title, t.message ?: "Torrent initialization failed")
            }
        }
    }

    fun stopSession(sessionId: String) {
        val ctx = activeHandles.remove(sessionId)
        if (ctx != null) {
            runCatching { sessionManager?.remove(ctx.handle) }
        }
        _sessions.update { it - sessionId }
    }

    fun clearCache() {
        activeHandles.keys.toList().forEach { stopSession(it) }
        runCatching {
            torrentCacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    fun getCacheSizeBytes(): Long {
        return torrentCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun refreshSessionStates() {
        activeHandles.forEach { (id, ctx) ->
            runCatching {
                val status = ctx.handle.status()
                val progress = (status.progress() * 100f).coerceIn(0f, 100f)
                val firstPieceReady = ctx.handle.havePiece(ctx.firstPiece)
                val secondPieceReady = ctx.firstPiece + 1 > ctx.lastPiece || ctx.handle.havePiece(ctx.firstPiece + 1)
                val bytesDone = status.totalWantedDone()
                val ready = (firstPieceReady && secondPieceReady && ctx.targetFile.exists()) ||
                    (bytesDone >= 1024L * 1024L && ctx.targetFile.exists())

                val statusLabel = when {
                    ready -> "Streaming Sequential P2P"
                    status.numPeers() == 0 -> "Searching swarm peers..."
                    else -> "Buffering head pieces (${bytesDone / 1024} KB)..."
                }

                val existing = _sessions.value[id]
                updateSession(
                    TorrentSessionState(
                        id = id,
                        title = ctx.title,
                        infoHash = ctx.infoHash,
                        statusText = statusLabel,
                        isReadyToStream = ready,
                        streamUrl = existing?.streamUrl,
                        progressPercent = progress,
                        downloadRateBytesPerSec = status.downloadPayloadRate().toLong(),
                        uploadRateBytesPerSec = status.uploadPayloadRate().toLong(),
                        peersCount = status.numPeers(),
                        seedsCount = status.numSeeds(),
                        fileName = ctx.targetFile.name,
                        fileSizeBytes = ctx.fileSize,
                        sequentialMode = true
                    )
                )
            }
        }
    }

    private fun findBestVideoFileIndex(ti: TorrentInfo): Int {
        val files = ti.files()
        val videoExts = setOf("mp4", "mkv", "avi", "webm", "mov", "m4v", "ts")
        var bestVideoIdx = -1
        var bestVideoSize = -1L
        var largestIdx = 0
        var largestSize = -1L

        for (i in 0 until ti.numFiles()) {
            val size = files.fileSize(i)
            val ext = files.filePath(i).substringAfterLast('.', "").lowercase()
            if (size > largestSize) {
                largestSize = size
                largestIdx = i
            }
            if (ext in videoExts && size > bestVideoSize) {
                bestVideoSize = size
                bestVideoIdx = i
            }
        }
        return if (bestVideoIdx >= 0) bestVideoIdx else largestIdx
    }

    private fun extractInfoHash(magnet: String): String? {
        val match = Regex("urn:btih:([a-zA-Z0-9]+)", RegexOption.IGNORE_CASE).find(magnet)
        return match?.groupValues?.getOrNull(1)
    }

    private fun updateSession(state: TorrentSessionState) {
        _sessions.update { it + (state.id to state) }
    }

    private fun updateStatus(id: String, statusText: String) {
        _sessions.update { map ->
            val current = map[id] ?: return@update map
            map + (id to current.copy(statusText = statusText))
        }
    }

    private fun updateSessionError(id: String, title: String, msg: String) {
        updateSession(
            TorrentSessionState(
                id = id,
                title = title,
                infoHash = id,
                statusText = "Error: $msg",
                isReadyToStream = false,
                streamUrl = null,
                progressPercent = 0f,
                downloadRateBytesPerSec = 0L,
                uploadRateBytesPerSec = 0L,
                peersCount = 0,
                seedsCount = 0,
                fileName = null,
                fileSizeBytes = 0L,
                errorMessage = msg
            )
        )
    }

    /**
     * Embedded HTTP/1.1 Range Proxy Server on 127.0.0.1.
     * Prioritizes requested torrent pieces on-demand when ExoPlayer or LibVLC seeks!
     */
    private class LoopbackRangeServer(
        private val lookupContext: (String) -> ActiveTorrentContext?
    ) {
        private var serverSocket: ServerSocket? = null
        private val executor = Executors.newCachedThreadPool()
        @Volatile
        private var running = false

        val port: Int
            get() = serverSocket?.localPort ?: 0

        fun start() {
            if (running) return
            serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
            running = true
            executor.execute {
                while (running) {
                    try {
                        val socket = serverSocket?.accept() ?: break
                        executor.execute { handleClient(socket) }
                    } catch (_: Throwable) {
                        if (!running) break
                    }
                }
            }
        }

        private fun handleClient(socket: Socket) {
            socket.use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawPath = parts[1]

                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(":").trim()
                    }
                }

                // Expected path: /stream/{sessionId}/{fileName}
                val segments = rawPath.trimStart('/').split("/")
                if (segments.size < 2 || segments[0] != "stream") {
                    sendSimpleResponse(client, "404 Not Found")
                    return
                }
                val sessionId = URLDecoder.decode(segments[1], "UTF-8")
                val ctx = lookupContext(sessionId)
                if (ctx == null || ctx.fileSize <= 0L) {
                    sendSimpleResponse(client, "404 Not Found")
                    return
                }

                val totalSize = ctx.fileSize
                var startByte = 0L
                var endByte = totalSize - 1L
                var isPartial = false

                if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=")) {
                    isPartial = true
                    val spec = rangeHeader.removePrefix("bytes=").substringBefore(",")
                    val bounds = spec.split("-")
                    startByte = bounds.getOrNull(0)?.toLongOrNull() ?: 0L
                    endByte = bounds.getOrNull(1)?.toLongOrNull() ?: (totalSize - 1L)
                }

                if (startByte < 0L) startByte = 0L
                if (endByte >= totalSize) endByte = totalSize - 1L
                if (startByte > endByte) {
                    sendSimpleResponse(client, "416 Range Not Satisfiable")
                    return
                }

                val contentLength = endByte - startByte + 1L
                val mimeType = when (ctx.targetFile.extension.lowercase()) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "avi" -> "video/x-msvideo"
                    else -> "video/mp4"
                }

                val out = BufferedOutputStream(client.getOutputStream())
                val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                val headers = buildString {
                    append("$statusLine\r\n")
                    append("Content-Type: $mimeType\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: $contentLength\r\n")
                    if (isPartial) {
                        append("Content-Range: bytes $startByte-$endByte/$totalSize\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray(Charsets.US_ASCII))
                out.flush()

                if (method == "HEAD") return

                // Wait briefly for target file to appear on disk
                var waitMs = 0
                while (!ctx.targetFile.exists() && waitMs < 15000 && running) {
                    Thread.sleep(150)
                    waitMs += 150
                }
                if (!ctx.targetFile.exists()) return

                RandomAccessFile(ctx.targetFile, "r").use { raf ->
                    var currentPos = startByte
                    val buffer = ByteArray(64 * 1024)
                    while (currentPos <= endByte && running) {
                        val torrentByteOffset = ctx.fileOffsetInTorrent + currentPos
                        val pieceIdx = (torrentByteOffset / ctx.pieceLength).toInt()
                            .coerceIn(ctx.firstPiece, ctx.lastPiece)

                        // Prioritize current and next 3 pieces dynamically when seeking
                        if (!ctx.handle.havePiece(pieceIdx)) {
                            for (lookahead in 0..3) {
                                val p = (pieceIdx + lookahead).coerceAtMost(ctx.lastPiece)
                                ctx.handle.piecePriority(p, Priority.TOP_PRIORITY)
                                ctx.handle.setPieceDeadline(p, 50 + lookahead * 50)
                            }
                            var pieceWait = 0
                            while (!ctx.handle.havePiece(pieceIdx) && pieceWait < 20000 && running) {
                                Thread.sleep(100)
                                pieceWait += 100
                            }
                            if (!ctx.handle.havePiece(pieceIdx)) break
                        }

                        raf.seek(currentPos)
                        val remaining = (endByte - currentPos + 1L).coerceAtMost(buffer.size.toLong()).toInt()
                        val read = raf.read(buffer, 0, remaining)
                        if (read <= 0) {
                            Thread.sleep(50)
                            continue
                        }
                        out.write(buffer, 0, read)
                        currentPos += read
                    }
                    out.flush()
                }
            }
        }

        private fun sendSimpleResponse(socket: Socket, status: String) {
            runCatching {
                val out = socket.getOutputStream()
                out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
            }
        }
    }
}
