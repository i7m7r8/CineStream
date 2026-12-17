package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.model.PlayerEngine
import com.example.data.torrent.TorrentStreamEngine
import com.example.ui.components.formatDurationMs
import com.example.ui.components.formatSpeed
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaTeal
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    title: String,
    initialStreamUrl: String,
    magnetUri: String,
    fileIdx: Int,
    initialEngine: PlayerEngine,
    subtitleUrlsJson: String = "",
    headersJson: String = "",
    torrentEngine: TorrentStreamEngine,
    torrentBufferMb: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var activeEngine by remember { mutableStateOf(initialEngine) }
    var resolvedStreamUrl by remember { mutableStateOf(initialStreamUrl) }
    var isLocked by remember { mutableStateOf(false) }
    var showHud by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeModeIndex by remember { mutableIntStateOf(0) } // 0=Fit, 1=Zoom, 2=Fill
    var showTrackDialog by remember { mutableStateOf(false) }
    var vlcTrackInfo by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var selectedVlcSubId by remember { mutableIntStateOf(-1) }

    val torrentSessionId = remember(magnetUri) {
        if (magnetUri.isNotBlank()) "tor_${magnetUri.hashCode().toUInt()}" else null
    }
    val torrentSessions by torrentEngine.sessions.collectAsStateWithLifecycle()
    val currentTorrent = torrentSessionId?.let { torrentSessions[it] }

    // Start sequential torrent stream if magnetUri is provided
    LaunchedEffect(magnetUri) {
        if (magnetUri.isNotBlank() && torrentSessionId != null) {
            torrentEngine.startSequentialStream(
                sessionId = torrentSessionId,
                title = title,
                magnetUri = magnetUri,
                preferredFileIdx = if (fileIdx >= 0) fileIdx else null,
                bufferThresholdMb = torrentBufferMb
            )
        }
    }

    LaunchedEffect(currentTorrent?.isReadyToStream, currentTorrent?.streamUrl) {
        val localUrl = currentTorrent?.streamUrl
        if (currentTorrent?.isReadyToStream == true && !localUrl.isNullOrBlank()) {
            resolvedStreamUrl = localUrl
        }
    }

    val parsedHeaders = remember(headersJson) {
        if (headersJson.isBlank()) emptyMap()
        else runCatching {
            Json.parseToJsonElement(headersJson).jsonObject.mapValues { it.value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }

    val parsedSubtitles = remember(subtitleUrlsJson) {
        if (subtitleUrlsJson.isBlank()) emptyList()
        else runCatching {
            Json.parseToJsonElement(subtitleUrlsJson).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                val u = o["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val l = o["lang"]?.jsonPrimitive?.content ?: "en"
                val lbl = o["label"]?.jsonPrimitive?.content ?: l.uppercase()
                Triple(lbl, l, u)
            }
        }.getOrDefault(emptyList())
    }

    // ExoPlayer instance when activeEngine == EXOPLAYER
    val exoPlayer = remember(activeEngine, parsedHeaders) {
        if (activeEngine == PlayerEngine.EXOPLAYER) {
            val builder = ExoPlayer.Builder(context)
            if (parsedHeaders.isNotEmpty()) {
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setDefaultRequestProperties(parsedHeaders)
                    .setAllowCrossProtocolRedirects(true)
                builder.setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            }
            builder.build().apply {
                playWhenReady = true
            }
        } else {
            null
        }
    }

    // LibVLC instance when activeEngine == VLC
    val vlcHolder = remember(activeEngine) {
        if (activeEngine == PlayerEngine.VLC) {
            runCatching {
                val libVlc = LibVLC(
                    context,
                    arrayListOf(
                        "--no-drop-late-frames",
                        "--no-skip-frames",
                        "--network-caching=1500"
                    )
                )
                val player = VlcMediaPlayer(libVlc)
                libVlc to player
            }.getOrNull()
        } else {
            null
        }
    }

    // Bind media URL & external addon subtitles to active player
    LaunchedEffect(resolvedStreamUrl, activeEngine, parsedSubtitles) {
        if (resolvedStreamUrl.isBlank()) return@LaunchedEffect
        val resumeFrom = positionMs
        if (activeEngine == PlayerEngine.EXOPLAYER && exoPlayer != null) {
            val subConfigs = parsedSubtitles.map { (lbl, lang, subUrl) ->
                val mime = if (subUrl.contains(".vtt", ignoreCase = true)) MimeTypes.TEXT_VTT
                else MimeTypes.APPLICATION_SUBRIP
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(mime)
                    .setLanguage(lang)
                    .setLabel(lbl)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            }
            val item = MediaItem.Builder()
                .setUri(Uri.parse(resolvedStreamUrl))
                .setSubtitleConfigurations(subConfigs)
                .build()
            exoPlayer.setMediaItem(item)
            exoPlayer.prepare()
            if (resumeFrom > 1000L) exoPlayer.seekTo(resumeFrom)
            exoPlayer.setPlaybackSpeed(playbackSpeed)
            exoPlayer.playWhenReady = true
        } else if (activeEngine == PlayerEngine.VLC && vlcHolder != null) {
            val (libVlc, vlcPlayer) = vlcHolder
            val media = Media(libVlc, Uri.parse(resolvedStreamUrl)).apply {
                setHWDecoderEnabled(true, false)
                parsedHeaders.entries.forEach { (key, value) ->
                    when {
                        key.equals("User-Agent", ignoreCase = true) -> addOption(":http-user-agent=$value")
                        key.equals("Referer", ignoreCase = true) ||
                            key.equals("Referrer", ignoreCase = true) -> addOption(":http-referrer=$value")
                    }
                }
                parsedSubtitles.forEach { (_, _, subUrl) ->
                    addSlave(IMedia.Slave(IMedia.Slave.Type.Subtitle, 4, subUrl))
                }
            }
            vlcPlayer.media = media
            media.release()
            vlcPlayer.play()
            if (resumeFrom > 1000L) vlcPlayer.time = resumeFrom
            vlcPlayer.rate = playbackSpeed
        }
    }

    // Poll playback position & state
    LaunchedEffect(activeEngine, exoPlayer, vlcHolder) {
        while (true) {
            if (activeEngine == PlayerEngine.EXOPLAYER && exoPlayer != null) {
                isPlaying = exoPlayer.isPlaying
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                durationMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            } else if (activeEngine == PlayerEngine.VLC && vlcHolder != null) {
                val vlcPlayer = vlcHolder.second
                isPlaying = vlcPlayer.isPlaying
                positionMs = vlcPlayer.time.coerceAtLeast(0L)
                durationMs = vlcPlayer.length.coerceAtLeast(0L)
                vlcTrackInfo = vlcPlayer.spuTracks?.map { it.id to it.name } ?: emptyList()
            }
            delay(500)
        }
    }

    // Release players cleanly
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }
    DisposableEffect(vlcHolder) {
        onDispose {
            vlcHolder?.let { (libVlc, player) ->
                runCatching {
                    player.stop()
                    player.detachViews()
                    player.release()
                    libVlc.release()
                }
            }
        }
    }

    val resizeLabel = when (resizeModeIndex) {
        1 -> "ZOOM"
        2 -> "FILL"
        else -> "FIT"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { showHud = !showHud }
    ) {
        // Video Surface
        if (resolvedStreamUrl.isNotBlank()) {
            if (activeEngine == PlayerEngine.EXOPLAYER && exoPlayer != null) {
                val exoResize = when (resizeModeIndex) {
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view ->
                        view.player = exoPlayer
                        view.resizeMode = exoResize
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (activeEngine == PlayerEngine.VLC && vlcHolder != null) {
                val vlcPlayer = vlcHolder.second
                AndroidView(
                    factory = { ctx ->
                        VLCVideoLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            vlcPlayer.attachViews(this, null, false, false)
                        }
                    },
                    update = {
                        vlcPlayer.scale = when (resizeModeIndex) {
                            1 -> 1.25f
                            else -> 0f
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Torrent Initial Buffering Overlay
        if (resolvedStreamUrl.isBlank() && currentTorrent != null) {
            Surface(
                color = Color(0xEE121620),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(color = CinemaCrimson)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = currentTorrent.statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Peers: ${currentTorrent.peersCount} • Seeds: ${currentTorrent.seedsCount} • ${formatSpeed(currentTorrent.downloadRateBytesPerSec)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CinemaTeal
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (currentTorrent.progressPercent / 100f).coerceIn(0f, 1f) },
                        color = CinemaCrimson,
                        modifier = Modifier.width(220.dp)
                    )
                    if (!currentTorrent.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = currentTorrent.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Unified Player HUD
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            ) {
                // Top Bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("player_back_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Exit player",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (currentTorrent != null) {
                                Text(
                                    text = "P2P • ${currentTorrent.peersCount} peers • ${formatSpeed(currentTorrent.downloadRateBytesPerSec)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaTeal
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Live ExoPlayer <-> LibVLC Switcher
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            onClick = {
                                if (!isLocked) {
                                    activeEngine = if (activeEngine == PlayerEngine.EXOPLAYER) {
                                        PlayerEngine.VLC
                                    } else {
                                        PlayerEngine.EXOPLAYER
                                    }
                                }
                            },
                            modifier = Modifier.testTag("player_engine_switch")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.SwapHoriz,
                                    contentDescription = "Switch player engine",
                                    tint = CinemaAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (activeEngine == PlayerEngine.EXOPLAYER) "ExoPlayer" else "LibVLC",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }

                        IconButton(
                            onClick = { isLocked = !isLocked },
                            modifier = Modifier.testTag("player_lock_button")
                        ) {
                            Icon(
                                imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = if (isLocked) "Unlock controls" else "Lock controls",
                                tint = if (isLocked) CinemaAmber else Color.White
                            )
                        }
                    }
                }

                // Center Transport Controls
                if (!isLocked && resolvedStreamUrl.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = {
                                    val target = (positionMs - 10_000L).coerceAtLeast(0L)
                                    exoPlayer?.seekTo(target)
                                    vlcHolder?.second?.time = target
                                },
                                modifier = Modifier.testTag("player_rewind_10")
                            ) {
                                Icon(
                                    Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        Surface(
                            color = CinemaCrimson,
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = {
                                    if (activeEngine == PlayerEngine.EXOPLAYER && exoPlayer != null) {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    } else if (activeEngine == PlayerEngine.VLC && vlcHolder != null) {
                                        val vp = vlcHolder.second
                                        if (vp.isPlaying) vp.pause() else vp.play()
                                    }
                                },
                                modifier = Modifier
                                    .size(64.dp)
                                    .testTag("player_play_pause")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = {
                                    val target = positionMs + 10_000L
                                    exoPlayer?.seekTo(target)
                                    vlcHolder?.second?.time = target
                                },
                                modifier = Modifier.testTag("player_forward_10")
                            ) {
                                Icon(
                                    Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom Timeline & Quick Tools
                if (!isLocked) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        val safeDuration = durationMs.coerceAtLeast(1L)
                        Slider(
                            value = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { fraction ->
                                val target = (fraction * safeDuration).toLong()
                                positionMs = target
                                exoPlayer?.seekTo(target)
                                vlcHolder?.second?.time = target
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = CinemaCrimson,
                                activeTrackColor = CinemaCrimson,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                            )
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = {
                                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                        val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
                                        playbackSpeed = next
                                        exoPlayer?.setPlaybackSpeed(next)
                                        vlcHolder?.second?.rate = next
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.Speed, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${playbackSpeed}x", color = Color.White)
                                }

                                TextButton(
                                    onClick = { resizeModeIndex = (resizeModeIndex + 1) % 3 },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.AspectRatio, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(resizeLabel, color = Color.White)
                                }

                                IconButton(
                                    onClick = { showTrackDialog = true },
                                    modifier = Modifier.testTag("player_tracks_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.Subtitles,
                                        contentDescription = "Subtitles and tracks",
                                        tint = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTrackDialog) {
        AlertDialog(
            onDismissRequest = { showTrackDialog = false },
            title = { Text("Subtitles & Engine Info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Active Engine: ${if (activeEngine == PlayerEngine.EXOPLAYER) "Media3 ExoPlayer" else "LibVLC (Bundled)"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (activeEngine == PlayerEngine.VLC && vlcTrackInfo.isNotEmpty()) {
                        Text("VLC Subtitle Tracks:", style = MaterialTheme.typography.titleSmall)
                        vlcTrackInfo.forEach { (id, name) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedVlcSubId = id
                                        vlcHolder?.second?.spuTrack = id
                                        showTrackDialog = false
                                    }
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (selectedVlcSubId == id) "✓ $name" else name,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Embedded & addon subtitle tracks are selected automatically when available. Switch to LibVLC anytime for MKV/ASS/SRT fallback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTrackDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}
