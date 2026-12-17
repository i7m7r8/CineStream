package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaType
import com.example.data.model.PlayerEngine
import com.example.data.model.StreamSource
import com.example.ui.components.OriginBadge
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaTeal
import com.example.ui.viewmodel.DetailViewModel
import java.util.Locale

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onPlayStream: (
        title: String,
        streamUrl: String,
        magnetUri: String,
        fileIdx: Int,
        engine: PlayerEngine,
        subtitlesJson: String,
        headersJson: String
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val inWatchlist by viewModel.isInWatchlist.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                CircularProgressIndicator(color = CinemaCrimson)
            }
            return@Scaffold
        }

        val detail = state.detail
        if (detail == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.errorMessage ?: "Title unavailable",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("Go Back") }
                }
            }
            return@Scaffold
        }

        val item = detail.item

        LazyColumn(
            contentPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding() + 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Backdrop + Poster Header
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(310.dp)
                ) {
                    AsyncImage(
                        model = item.backdropUrl ?: item.posterUrl,
                        contentDescription = item.title,
                        placeholder = painterResource(id = R.drawable.img_cinema_hero),
                        error = painterResource(id = R.drawable.img_cinema_hero),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.45f),
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.background
                                    )
                                )
                            )
                    )

                    // Top Navigation Row
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                top = innerPadding.calculateTopPadding() + 8.dp,
                                start = 12.dp,
                                end = 12.dp
                            )
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("detail_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }
                        }

                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = { viewModel.toggleWatchlist() },
                                modifier = Modifier.testTag("detail_watchlist_button")
                            ) {
                                Icon(
                                    imageVector = if (inWatchlist) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = "Toggle Watchlist",
                                    tint = if (inWatchlist) CinemaAmber else Color.White
                                )
                            }
                        }
                    }

                    // Bottom Poster + Title Block
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 16.dp)
                    ) {
                        AsyncImage(
                            model = item.posterUrl ?: item.backdropUrl,
                            contentDescription = item.title,
                            placeholder = painterResource(id = R.drawable.img_cinema_hero),
                            error = painterResource(id = R.drawable.img_cinema_hero),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 92.dp, height = 136.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (item.rating > 0.0) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Rounded.Star,
                                            null,
                                            tint = CinemaAmber,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = String.format(Locale.US, "%.1f", item.rating),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                                if (item.releaseYear.isNotBlank()) {
                                    Text(
                                        text = item.releaseYear,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                detail.runtimeMinutes?.let { mins ->
                                    Text(
                                        text = "${mins}m",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (item.genres.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = item.genres.take(3).joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaTeal
                                )
                            }
                        }
                    }
                }
            }

            // Overview
            if (item.overview.isNotBlank()) {
                item {
                    Text(
                        text = item.overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            // TV Series Season & Episode Selector
            if (item.type == MediaType.SERIES && detail.seasons.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = "Seasons & Episodes",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(detail.seasons, key = { it.seasonNumber }) { season ->
                                FilterChip(
                                    selected = state.selectedSeasonNumber == season.seasonNumber,
                                    onClick = { viewModel.selectSeason(season.seasonNumber) },
                                    label = { Text(season.name) }
                                )
                            }
                        }
                    }
                }

                if (state.episodes.isNotEmpty()) {
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(state.episodes, key = { it.id }) { ep ->
                                EpisodeCard(
                                    episode = ep,
                                    selected = state.selectedEpisode?.id == ep.id,
                                    onClick = { viewModel.selectEpisode(ep) }
                                )
                            }
                        }
                    }
                }
            }

            // Streams Header
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Column {
                        Text(
                            text = "Available Streams",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Aggregated from Stremio, Nuvio, CloudStream & FOSS",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { viewModel.fetchStreams() },
                        modifier = Modifier.testTag("refresh_streams_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh streams")
                    }
                }
            }

            if (state.isFetchingStreams) {
                item {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = CinemaCrimson,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Querying addons & plugins...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            } else if (state.streams.isEmpty() && state.streamsLoadedOnce) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "No Streams Found from Active Addons",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Install a Stremio stream addon, Nuvio plugin, or CloudStream extension in the Extensions tab, or try a title in FOSS Open Cinema.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.streams, key = { it.id }) { stream ->
                    val subsJson = remember(stream.subtitles) {
                        if (stream.subtitles.isEmpty()) ""
                        else kotlinx.serialization.json.Json.encodeToString(
                            kotlinx.serialization.builtins.ListSerializer(
                                kotlinx.serialization.builtins.MapSerializer(
                                    kotlinx.serialization.serializer<String>(),
                                    kotlinx.serialization.serializer<String>()
                                )
                            ),
                            stream.subtitles.map {
                                mapOf("label" to it.label, "lang" to it.language, "url" to it.url)
                            }
                        )
                    }
                    val hdrsJson = remember(stream.headers) {
                        if (stream.headers.isEmpty()) ""
                        else kotlinx.serialization.json.Json.encodeToString(
                            kotlinx.serialization.builtins.MapSerializer(
                                kotlinx.serialization.serializer<String>(),
                                kotlinx.serialization.serializer<String>()
                            ),
                            stream.headers
                        )
                    }
                    StreamSourceCard(
                        stream = stream,
                        onPlayExo = {
                            onPlayStream(
                                item.title,
                                stream.url.orEmpty(),
                                stream.toMagnetUri().orEmpty(),
                                stream.fileIdx ?: -1,
                                PlayerEngine.EXOPLAYER,
                                subsJson,
                                hdrsJson
                            )
                        },
                        onPlayVlc = {
                            onPlayStream(
                                item.title,
                                stream.url.orEmpty(),
                                stream.toMagnetUri().orEmpty(),
                                stream.fileIdx ?: -1,
                                PlayerEngine.VLC,
                                subsJson,
                                hdrsJson
                            )
                        },
                        onMultiChunkDownload = { viewModel.startMultiChunkDownload(stream) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(
    episode: EpisodeInfo,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) CinemaCrimson.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (selected) CinemaCrimson else MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .width(200.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = "S${episode.seasonNumber} • E${episode.episodeNumber}",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) CinemaCrimson else CinemaTeal
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = episode.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (episode.overview.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = episode.overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StreamSourceCard(
    stream: StreamSource,
    onPlayExo: () -> Unit,
    onPlayVlc: () -> Unit,
    onMultiChunkDownload: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("stream_card_${stream.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = CinemaCrimson.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = stream.quality,
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaCrimson,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                OriginBadge(origin = stream.origin, label = stream.providerName.take(18))
                if (stream.isTorrent) {
                    Surface(
                        color = CinemaAmber.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (stream.seeds != null) "P2P • ${stream.seeds} SEEDS" else "P2P TORRENT",
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaAmber,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                stream.sizeLabel?.let { sz ->
                    Text(
                        text = sz,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = stream.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (stream.description.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stream.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onPlayExo,
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("play_exo_${stream.id}")
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ExoPlayer", style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = onPlayVlc,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("play_vlc_${stream.id}")
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("LibVLC", style = MaterialTheme.typography.labelLarge)
                }

                if (stream.isHttpDownloadable) {
                    IconButton(
                        onClick = onMultiChunkDownload,
                        modifier = Modifier.testTag("download_multichunk_${stream.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Multi-Chunk Download",
                            tint = CinemaTeal
                        )
                    }
                }
            }
        }
    }
}
