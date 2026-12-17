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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.PlayerEngine
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaTeal
import com.example.ui.viewmodel.DiscoverViewModel
import java.util.Locale

@Composable
fun SearchScreen(
    viewModel: DiscoverViewModel,
    onOpenDetail: (String, MediaType) -> Unit,
    onPlayDirect: (title: String, streamUrl: String, magnetUri: String, engine: PlayerEngine) -> Unit,
    onQueueMultiChunk: (title: String, url: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    var directInput by rememberSaveable { mutableStateOf("") }

    val filteredResults = searchState.results.filter { item ->
        searchState.selectedTypeFilter == null || item.type == searchState.selectedTypeFilter
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Search & Direct Stream",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Search TMDB / Cinemeta or paste any magnet link / direct video URL",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Catalog Search Input
        item {
            OutlinedTextField(
                value = searchState.query,
                onValueChange = { viewModel.updateSearchQuery(it) },
                placeholder = { Text("Search movies, TV series, or IMDb title...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchState.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_query_input")
            )
        }

        // Type Filter Chips
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = searchState.selectedTypeFilter == null,
                    onClick = { viewModel.setSearchTypeFilter(null) },
                    label = { Text("All") }
                )
                FilterChip(
                    selected = searchState.selectedTypeFilter == MediaType.MOVIE,
                    onClick = { viewModel.setSearchTypeFilter(MediaType.MOVIE) },
                    label = { Text("Movies") }
                )
                FilterChip(
                    selected = searchState.selectedTypeFilter == MediaType.SERIES,
                    onClick = { viewModel.setSearchTypeFilter(MediaType.SERIES) },
                    label = { Text("TV Series") }
                )
            }
        }

        // Direct Magnet / URL Streamer Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = CinemaTeal,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Direct Magnet / HTTP Stream Launcher",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = directInput,
                        onValueChange = { directInput = it },
                        placeholder = { Text("magnet:?xt=urn:btih:... or https://.../video.mp4") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_magnet_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    val trimmed = directInput.trim()
                    val isMagnet = trimmed.startsWith("magnet:", ignoreCase = true)
                    val isHttp = trimmed.startsWith("http://", ignoreCase = true) ||
                        trimmed.startsWith("https://", ignoreCase = true)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                onPlayDirect(
                                    "Direct Stream",
                                    if (isHttp) trimmed else "",
                                    if (isMagnet) trimmed else "",
                                    PlayerEngine.EXOPLAYER
                                )
                            },
                            enabled = isMagnet || isHttp,
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("direct_play_exoplayer")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ExoPlayer")
                        }
                        OutlinedButton(
                            onClick = {
                                onPlayDirect(
                                    "Direct Stream",
                                    if (isHttp) trimmed else "",
                                    if (isMagnet) trimmed else "",
                                    PlayerEngine.VLC
                                )
                            },
                            enabled = isMagnet || isHttp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("direct_play_vlc")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("LibVLC")
                        }
                        if (isHttp) {
                            IconButton(
                                onClick = { onQueueMultiChunk("Direct Download", trimmed) },
                                modifier = Modifier.testTag("direct_multichunk_button")
                            ) {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = "Multi-Chunk Download",
                                    tint = CinemaTeal
                                )
                            }
                        }
                    }
                }
            }
        }

        if (searchState.isSearching) {
            item {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    CircularProgressIndicator(color = CinemaCrimson)
                }
            }
        } else if (searchState.hasSearched && filteredResults.isEmpty()) {
            item {
                Text(
                    text = "No results found for \"${searchState.query}\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredResults, key = { it.id }) { item ->
                SearchResultRow(
                    item = item,
                    onClick = { onOpenDetail(item.id, item.type) }
                )
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    item: MediaItem,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("search_result_${item.id}")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = item.posterUrl ?: item.backdropUrl,
                contentDescription = item.title,
                placeholder = painterResource(id = R.drawable.img_cinema_hero),
                error = painterResource(id = R.drawable.img_cinema_hero),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 66.dp, height = 96.dp)
                    .clip(MaterialTheme.shapes.small)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (item.type == MediaType.MOVIE) "MOVIE" else "SERIES",
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaTeal,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (item.releaseYear.isNotBlank()) {
                        Text(
                            text = item.releaseYear,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.rating > 0.0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = CinemaAmber,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f", item.rating),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
                if (item.overview.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
