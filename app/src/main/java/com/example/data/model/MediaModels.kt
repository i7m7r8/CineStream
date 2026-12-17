package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    MOVIE,
    SERIES;

    fun toStremioType(): String = when (this) {
        MOVIE -> "movie"
        SERIES -> "series"
    }
}

@Serializable
enum class PlayerEngine {
    EXOPLAYER,
    VLC
}

@Serializable
enum class StreamOrigin {
    STREMIO_ADDON,
    NUVIO_PLUGIN,
    CLOUDSTREAM_EXT,
    OPEN_CINEMA,
    DIRECT_INPUT
}

data class MediaItem(
    val id: String,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseYear: String,
    val rating: Double,
    val type: MediaType,
    val genres: List<String> = emptyList(),
    val isFossOpenCinema: Boolean = false
)

data class MediaDetail(
    val item: MediaItem,
    val runtimeMinutes: Int? = null,
    val tagline: String? = null,
    val status: String? = null,
    val seasons: List<SeasonInfo> = emptyList(),
    val cast: List<CastMember> = emptyList()
)

data class SeasonInfo(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val episodes: List<EpisodeInfo> = emptyList()
)

data class EpisodeInfo(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String,
    val stillUrl: String?,
    val runtimeMinutes: Int? = null
)

data class CastMember(
    val name: String,
    val character: String,
    val profileUrl: String? = null
)

data class StreamSource(
    val id: String,
    val title: String,
    val description: String,
    val providerName: String,
    val origin: StreamOrigin,
    val quality: String,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val trackers: List<String> = emptyList(),
    val sizeLabel: String? = null,
    val seeds: Int? = null,
    val subtitles: List<SubtitleTrackInfo> = emptyList(),
    val headers: Map<String, String> = emptyMap()
) {
    val isTorrent: Boolean
        get() = !infoHash.isNullOrBlank() || (url?.startsWith("magnet:", ignoreCase = true) == true)

    val isHttpDownloadable: Boolean
        get() = !isTorrent && !url.isNullOrBlank() &&
            (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) &&
            !url.contains(".m3u8", ignoreCase = true) && !url.contains(".mpd", ignoreCase = true)

    fun toMagnetUri(): String? {
        if (url?.startsWith("magnet:", ignoreCase = true) == true) return url
        val hash = infoHash?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val dn = java.net.URLEncoder.encode(title, "UTF-8")
        val defaultTrackers = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "wss://tracker.openwebtorrent.com"
        )
        val allTrackers = (trackers + defaultTrackers).distinct()
        val trParams = allTrackers.joinToString("") { "&tr=${java.net.URLEncoder.encode(it, "UTF-8")}" }
        return "magnet:?xt=urn:btih:$hash&dn=$dn$trParams"
    }
}

data class SubtitleTrackInfo(
    val id: String,
    val label: String,
    val language: String,
    val url: String
)
