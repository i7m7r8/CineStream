package com.example.data.remote

import com.example.data.model.CastMember
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource

/**
 * Built-in Creative Commons / Blender Foundation Open Cinema catalog.
 * Provides legal, ad-free public-domain direct HTTP streams and WebTorrent/BitTorrent infoHashes
 * so ExoPlayer, LibVLC, Multi-Chunk Downloader, and Direct Torrent Streaming work out of the box.
 */
object OpenCinemaCatalog {

    val items: List<MediaItem> = listOf(
        MediaItem(
            id = "foss_big_buck_bunny",
            imdbId = "tt1254207",
            title = "Big Buck Bunny",
            overview = "A giant rabbit with a heart bigger than himself wakes up from hibernation to confront three bullying rodents in a lush animated forest.",
            posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            releaseYear = "2008",
            rating = 8.4,
            type = MediaType.MOVIE,
            genres = listOf("Animation", "Comedy", "FOSS CC-BY"),
            isFossOpenCinema = true
        ),
        MediaItem(
            id = "foss_sintel",
            imdbId = "tt1727587",
            title = "Sintel",
            overview = "A lonely young woman travels across treacherous lands searching for a baby dragon she once rescued, uncovering a heartbreaking truth.",
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/05/sintel_poster_small.jpg",
            releaseYear = "2010",
            rating = 8.6,
            type = MediaType.MOVIE,
            genres = listOf("Fantasy", "Adventure", "FOSS CC-BY"),
            isFossOpenCinema = true
        ),
        MediaItem(
            id = "foss_tears_of_steel",
            imdbId = "tt2285752",
            title = "Tears of Steel",
            overview = "In a dystopian Amsterdam, a group of warriors and scientists gather at the Oude Kerk to stage a desperate stand against sentient robots.",
            posterUrl = "https://mango.blender.org/wp-content/uploads/2012/09/01_thom_celia_bridge.jpg",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2012/05/tos_banner.jpg",
            releaseYear = "2012",
            rating = 7.9,
            type = MediaType.MOVIE,
            genres = listOf("Sci-Fi", "Action", "FOSS CC-BY"),
            isFossOpenCinema = true
        ),
        MediaItem(
            id = "foss_cosmos_laundromat",
            imdbId = "tt4709604",
            title = "Cosmos Laundromat",
            overview = "On a desolate island, a suicidal sheep named Franck meets his fate in a quirky salesman who offers him the gift of a lifetime.",
            posterUrl = "https://gooseberry.blender.org/wp-content/uploads/2015/08/cosmos_laundromat_poster.jpg",
            backdropUrl = "https://gooseberry.blender.org/wp-content/uploads/2015/07/franck_victor.jpg",
            releaseYear = "2015",
            rating = 8.1,
            type = MediaType.MOVIE,
            genres = listOf("Animation", "Surreal", "FOSS CC-BY"),
            isFossOpenCinema = true
        ),
        MediaItem(
            id = "foss_elephants_dream",
            imdbId = "tt0807840",
            title = "Elephants Dream",
            overview = "Two strange characters explore a capricious and seemingly infinite industrial machine world in the very first Blender open movie.",
            posterUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/poster_ed.jpg",
            backdropUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/ed_proog_emo.jpg",
            releaseYear = "2006",
            rating = 7.5,
            type = MediaType.MOVIE,
            genres = listOf("Sci-Fi", "Experimental", "FOSS CC-BY"),
            isFossOpenCinema = true
        )
    )

    fun getDetail(id: String): MediaDetail? {
        val item = items.find { it.id == id || it.imdbId == id } ?: return null
        val runtime = when (item.id) {
            "foss_big_buck_bunny" -> 10
            "foss_sintel" -> 15
            "foss_tears_of_steel" -> 12
            "foss_cosmos_laundromat" -> 12
            else -> 11
        }
        return MediaDetail(
            item = item,
            runtimeMinutes = runtime,
            tagline = "Creative Commons Open Cinema • Zero DRM • Zero Ads",
            status = "Public Release",
            cast = listOf(
                CastMember("Blender Institute", "Open Movie Studio"),
                CastMember("Creative Commons 3.0", "FOSS License")
            )
        )
    }

    fun getStreams(mediaIdOrImdb: String): List<StreamSource> {
        return when (mediaIdOrImdb) {
            "foss_big_buck_bunny", "tt1254207" -> listOf(
                StreamSource(
                    id = "bbb_hls",
                    title = "Big Buck Bunny • Adaptive HLS Stream",
                    description = "Mux / Blender Open Cinema HLS • Instant ExoPlayer & VLC playback",
                    providerName = "Open Cinema FOSS",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    url = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                    sizeLabel = "HLS Live"
                ),
                StreamSource(
                    id = "bbb_mp4",
                    title = "Big Buck Bunny • Direct MP4 (Multi-Chunk Ready)",
                    description = "HTTP Byte-Range supported • Supports 8-thread Multi-Chunk Download",
                    providerName = "Open Cinema FOSS",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                    sizeLabel = "158 MB"
                ),
                StreamSource(
                    id = "bbb_torrent",
                    title = "Big Buck Bunny • P2P Sequential Torrent",
                    description = "WebTorrent / BitTorrent public swarm • Sequential streaming",
                    providerName = "Open Cinema P2P",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    infoHash = "dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c",
                    sizeLabel = "276 MB",
                    seeds = 42,
                    trackers = listOf(
                        "udp://tracker.leechers-paradise.org:6969",
                        "udp://tracker.coppersurfer.tk:6969",
                        "udp://tracker.opentrackr.org:1337/announce",
                        "wss://tracker.openwebtorrent.com"
                    )
                )
            )

            "foss_sintel", "tt1727587" -> listOf(
                StreamSource(
                    id = "sintel_mp4",
                    title = "Sintel • Direct MP4 (Multi-Chunk Ready)",
                    description = "Blender Foundation Open Movie • Byte-Range HTTP",
                    providerName = "Open Cinema FOSS",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                    sizeLabel = "194 MB"
                ),
                StreamSource(
                    id = "sintel_torrent",
                    title = "Sintel • P2P Sequential Torrent",
                    description = "WebTorrent / BitTorrent public swarm • Sequential streaming",
                    providerName = "Open Cinema P2P",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    infoHash = "08ada5a7a6183aae1e09d831df6748d566095a10",
                    sizeLabel = "129 MB",
                    seeds = 31,
                    trackers = listOf(
                        "udp://tracker.opentrackr.org:1337/announce",
                        "wss://tracker.openwebtorrent.com"
                    )
                )
            )

            "foss_tears_of_steel", "tt2285752" -> listOf(
                StreamSource(
                    id = "tos_mp4",
                    title = "Tears of Steel • Direct MP4 (Multi-Chunk Ready)",
                    description = "Blender Foundation 4K/1080p Open Sci-Fi Film",
                    providerName = "Open Cinema FOSS",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                    sizeLabel = "185 MB"
                )
            )

            "foss_cosmos_laundromat", "tt4709604" -> listOf(
                StreamSource(
                    id = "cosmos_torrent",
                    title = "Cosmos Laundromat • P2P Sequential Torrent",
                    description = "Blender Institute CC-BY Public Swarm",
                    providerName = "Open Cinema P2P",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "1080p",
                    infoHash = "c9e15763f722f23e98a29decdfae341b98d53056",
                    sizeLabel = "220 MB",
                    seeds = 18
                )
            )

            "foss_elephants_dream", "tt0807840" -> listOf(
                StreamSource(
                    id = "ed_mp4",
                    title = "Elephants Dream • Direct MP4 (Multi-Chunk Ready)",
                    description = "Blender Open Movie • Byte-Range HTTP",
                    providerName = "Open Cinema FOSS",
                    origin = StreamOrigin.OPEN_CINEMA,
                    quality = "720p",
                    url = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
                    sizeLabel = "169 MB"
                )
            )

            else -> emptyList()
        }
    }
}
