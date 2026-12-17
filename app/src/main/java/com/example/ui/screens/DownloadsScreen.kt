package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTaskUi
import com.example.data.model.PlayerEngine
import com.example.data.model.TorrentSessionState
import com.example.ui.components.formatBytes
import com.example.ui.components.formatSpeed
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaTeal
import com.example.ui.viewmodel.DownloadsViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    onPlayLocalFile: (title: String, fileUri: String, engine: PlayerEngine) -> Unit,
    modifier: Modifier = Modifier
) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val torrentSessions by viewModel.torrentSessions.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.torrentCacheBytes.collectAsStateWithLifecycle()

    var showNewDownloadDialog by rememberSaveable { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var newTitle by rememberSaveable { mutableStateOf("") }
    var newUrl by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Downloads & P2P",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "${settings.downloadChunkCount}-chunk HTTP engine • Sequential Torrent Cache",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier.testTag("downloads_settings_button")
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Engine settings")
                    }
                    Button(
                        onClick = { showNewDownloadDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                        modifier = Modifier.testTag("add_multichunk_button")
                    ) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("URL")
                    }
                }
            }
        }

        // Active P2P Sequential Torrents
        if (torrentSessions.isNotEmpty()) {
            item {
                Text(
                    text = "Active Torrent Streams",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(torrentSessions.values.toList(), key = { it.id }) { session ->
                TorrentSessionCard(
                    session = session,
                    onPlay = { url ->
                        onPlayLocalFile(session.title, url, settings.defaultPlayerEngine)
                    },
                    onStop = { viewModel.stopTorrent(session.id) }
                )
            }
        }

        // Multi-Chunk HTTP Downloads
        item {
            Text(
                text = "Multi-Chunk Downloads",
                style = MaterialTheme.typography.titleLarge
            )
        }

        if (downloads.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_vault),
                            contentDescription = "No downloads",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(148.dp, 106.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "No Multi-Chunk Downloads Yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap the download icon on any HTTP stream or add a direct video URL above to split across ${settings.downloadChunkCount} parallel threads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(downloads, key = { it.id }) { task ->
                MultiChunkDownloadCard(
                    task = task,
                    onPause = { viewModel.pauseDownload(task.id) },
                    onResume = { viewModel.resumeDownload(task.id) },
                    onDelete = { viewModel.deleteDownload(task.id) },
                    onPlayExo = {
                        onPlayLocalFile(
                            task.title,
                            File(task.filePath).toURI().toString(),
                            PlayerEngine.EXOPLAYER
                        )
                    },
                    onPlayVlc = {
                        onPlayLocalFile(
                            task.title,
                            File(task.filePath).toURI().toString(),
                            PlayerEngine.VLC
                        )
                    }
                )
            }
        }
    }

    if (showNewDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showNewDownloadDialog = false },
            title = { Text("New ${settings.downloadChunkCount}-Chunk Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Title (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newUrl,
                        onValueChange = { newUrl = it },
                        label = { Text("Direct Video / File URL") },
                        placeholder = { Text("https://example.com/movie.mp4") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("multichunk_url_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = newUrl.trim().startsWith("http", ignoreCase = true),
                    onClick = {
                        viewModel.startNewDownload(newTitle, newUrl)
                        newTitle = ""
                        newUrl = ""
                        showNewDownloadDialog = false
                    },
                    modifier = Modifier.testTag("confirm_multichunk_download")
                ) {
                    Text("Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDownloadDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text("Playback & Engine Settings", style = MaterialTheme.typography.headlineSmall)

                Column {
                    Text("Default Video Engine", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.defaultPlayerEngine == PlayerEngine.EXOPLAYER,
                            onClick = { viewModel.setDefaultPlayer(PlayerEngine.EXOPLAYER) },
                            label = { Text("Media3 ExoPlayer") }
                        )
                        FilterChip(
                            selected = settings.defaultPlayerEngine == PlayerEngine.VLC,
                            onClick = { viewModel.setDefaultPlayer(PlayerEngine.VLC) },
                            label = { Text("LibVLC (Bundled)") }
                        )
                    }
                }

                Column {
                    Text("Multi-Chunk Parallel Threads", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(4, 8, 12, 16).forEach { count ->
                            FilterChip(
                                selected = settings.downloadChunkCount == count,
                                onClick = { viewModel.setDownloadChunks(count) },
                                label = { Text("${count}x") }
                            )
                        }
                    }
                }

                Column {
                    Text("Torrent Sequential Buffer", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(16, 24, 48, 64).forEach { mb ->
                            FilterChip(
                                selected = settings.torrentSequentialBufferMb == mb,
                                onClick = { viewModel.setTorrentBufferMb(mb) },
                                label = { Text("$mb MB") }
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Metadata Source", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (viewModel.isTmdbConfigured) "TMDB v3 API Key Active"
                                else "Open Cinemeta (Configure TMDB_API_KEY in AI Studio Secrets)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text("Torrent Stream Cache", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = formatBytes(cacheBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { viewModel.clearTorrentCache() }) {
                        Text("Clear Cache")
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentSessionCard(
    session: TorrentSessionState,
    onPlay: (String) -> Unit,
    onStop: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${session.statusText} • ${session.peersCount} peers • ${formatSpeed(session.downloadRateBytesPerSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CinemaTeal
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop torrent")
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (session.progressPercent / 100f).coerceIn(0f, 1f) },
                color = CinemaAmber,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            if (session.isReadyToStream && !session.streamUrl.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onPlay(session.streamUrl) },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resume Stream")
                }
            }
        }
    }
}

@Composable
private fun MultiChunkDownloadCard(
    task: DownloadTaskUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onPlayExo: () -> Unit,
    onPlayVlc: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_card_${task.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    val statusLine = buildString {
                        append(task.status.name)
                        if (task.totalBytes > 0) {
                            append(" • ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}")
                        }
                        if (task.status == DownloadStatus.DOWNLOADING && task.speedBytesPerSec > 0) {
                            append(" • ${formatSpeed(task.speedBytesPerSec)}")
                        }
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (task.status == DownloadStatus.COMPLETED) CinemaTeal
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "${task.chunkCount} CHUNKS",
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Main Aggregate Progress
            LinearProgressIndicator(
                progress = { task.progress },
                color = if (task.status == DownloadStatus.COMPLETED) CinemaTeal else CinemaCrimson,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            // Per-Chunk Thread Visualization Bars
            if (task.chunks.size > 1 && task.status != DownloadStatus.COMPLETED) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    task.chunks.forEach { chunk ->
                        LinearProgressIndicator(
                            progress = { chunk.progress },
                            color = CinemaTeal,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            if (!task.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when (task.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Pause, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                    }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Resume")
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        Button(
                            onClick = onPlayExo,
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ExoPlayer")
                        }
                        OutlinedButton(onClick = onPlayVlc, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("LibVLC")
                        }
                    }
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete download",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
