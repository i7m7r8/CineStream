package com.example.ui.navigation

import com.example.data.model.MediaType
import com.example.data.model.PlayerEngine
import kotlinx.serialization.Serializable

@Serializable
data object DiscoverRoute

@Serializable
data object SearchRoute

@Serializable
data object ExtensionsRoute

@Serializable
data object DownloadsRoute

@Serializable
data class DetailRoute(
    val mediaId: String,
    val mediaType: MediaType
)

@Serializable
data class PlayerRoute(
    val title: String,
    val streamUrl: String = "",
    val magnetUri: String = "",
    val fileIdx: Int = -1,
    val engine: PlayerEngine = PlayerEngine.EXOPLAYER,
    val subtitleUrlsJson: String = "",
    val headersJson: String = ""
)
