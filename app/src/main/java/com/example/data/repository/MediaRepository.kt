package com.example.data.repository

import com.example.BuildConfig
import com.example.data.local.CineStreamDao
import com.example.data.local.WatchlistEntity
import com.example.data.model.CastMember
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.SeasonInfo
import com.example.data.remote.CinemetaApiService
import com.example.data.remote.CinemetaMetaDto
import com.example.data.remote.OpenCinemaCatalog
import com.example.data.remote.TmdbApiService
import com.example.data.remote.TmdbMediaDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.net.URLEncoder

data class DiscoverCatalog(
    val featured: List<MediaItem>,
    val trendingMovies: List<MediaItem>,
    val popularSeries: List<MediaItem>,
    val openCinema: List<MediaItem>,
    val isTmdbActive: Boolean
)

class MediaRepository(
    private val tmdbApi: TmdbApiService,
    private val cinemetaApi: CinemetaApiService,
    private val dao: CineStreamDao
) {
    private val tmdbKey: String
        get() = BuildConfig.TMDB_API_KEY.trim()

    val isTmdbConfigured: Boolean
        get() = tmdbKey.isNotBlank() && !tmdbKey.equals("YOUR_TMDB_API_KEY", ignoreCase = true)

    val watchlist: Flow<List<MediaItem>> = dao.observeWatchlist().map { rows ->
        rows.map { row ->
            MediaItem(
                id = row.id,
                tmdbId = row.tmdbId,
                imdbId = row.imdbId,
                title = row.title,
                overview = row.overview,
                posterUrl = row.posterUrl,
                backdropUrl = row.backdropUrl,
                releaseYear = row.releaseYear,
                rating = row.rating,
                type = runCatching { MediaType.valueOf(row.mediaType) }.getOrDefault(MediaType.MOVIE),
                isFossOpenCinema = row.id.startsWith("foss_")
            )
        }
    }

    fun observeInWatchlist(id: String): Flow<Boolean> = dao.observeIsInWatchlist(id)

    suspend fun toggleWatchlist(item: MediaItem, currentlySaved: Boolean) {
        if (currentlySaved) {
            dao.removeFromWatchlist(item.id)
        } else {
            dao.addToWatchlist(
                WatchlistEntity(
                    id = item.id,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    title = item.title,
                    overview = item.overview,
                    posterUrl = item.posterUrl,
                    backdropUrl = item.backdropUrl,
                    releaseYear = item.releaseYear,
                    rating = item.rating,
                    mediaType = item.type.name
                )
            )
        }
    }

    suspend fun loadDiscoverCatalog(): DiscoverCatalog = withContext(Dispatchers.IO) {
        val openMovies = OpenCinemaCatalog.items
        if (isTmdbConfigured) {
            val tmdbResult = runCatching {
                coroutineScope {
                    val trendingDef = async { tmdbApi.getTrending(tmdbKey) }
                    val moviesDef = async { tmdbApi.getPopularMovies(tmdbKey) }
                    val seriesDef = async { tmdbApi.getPopularSeries(tmdbKey) }
                    val trending = trendingDef.await().results.mapNotNull { it.toMediaItem(null) }
                    val movies = moviesDef.await().results.mapNotNull { it.toMediaItem(MediaType.MOVIE) }
                    val series = seriesDef.await().results.mapNotNull { it.toMediaItem(MediaType.SERIES) }
                    DiscoverCatalog(
                        featured = (trending.take(5) + openMovies.take(2)).distinctBy { it.id },
                        trendingMovies = movies,
                        popularSeries = series,
                        openCinema = openMovies,
                        isTmdbActive = true
                    )
                }
            }.getOrNull()
            if (tmdbResult != null) return@withContext tmdbResult
        }

        // Public Cinemeta + Open Cinema fallback (zero API key required)
        val movies = runCatching {
            cinemetaApi.getTopCatalog("movie").metas.take(24).map { it.toMediaItem() }
        }.getOrDefault(emptyList())

        val series = runCatching {
            cinemetaApi.getTopCatalog("series").metas.take(24).map { it.toMediaItem() }
        }.getOrDefault(emptyList())

        val featured = (movies.take(3) + series.take(2) + openMovies.take(2)).distinctBy { it.id }
        DiscoverCatalog(
            featured = featured.ifEmpty { openMovies },
            trendingMovies = movies.ifEmpty { openMovies },
            popularSeries = series,
            openCinema = openMovies,
            isTmdbActive = false
        )
    }

    suspend fun searchMedia(query: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()

        val localFoss = OpenCinemaCatalog.items.filter {
            it.title.contains(clean, ignoreCase = true) ||
                it.genres.any { g -> g.contains(clean, ignoreCase = true) }
        }

        val remoteResults = if (isTmdbConfigured) {
            runCatching {
                tmdbApi.searchMulti(tmdbKey, clean).results.mapNotNull { it.toMediaItem(null) }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        if (remoteResults.isNotEmpty()) {
            return@withContext (localFoss + remoteResults).distinctBy { it.id }
        }

        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val cinemetaMovies = runCatching {
            cinemetaApi.searchCatalog("movie", encoded).metas.take(15).map { it.toMediaItem() }
        }.getOrDefault(emptyList())
        val cinemetaSeries = runCatching {
            cinemetaApi.searchCatalog("series", encoded).metas.take(15).map { it.toMediaItem() }
        }.getOrDefault(emptyList())

        (localFoss + cinemetaMovies + cinemetaSeries).distinctBy { it.id }
    }

    suspend fun getMediaDetail(id: String, type: MediaType): MediaDetail? = withContext(Dispatchers.IO) {
        OpenCinemaCatalog.getDetail(id)?.let { return@withContext it }

        if (id.startsWith("tmdb_") && isTmdbConfigured) {
            val tmdbId = id.removePrefix("tmdb_movie_").removePrefix("tmdb_series_").toIntOrNull()
            if (tmdbId != null) {
                val detail = runCatching {
                    val dto = if (type == MediaType.MOVIE) {
                        tmdbApi.getMovieDetail(tmdbId, tmdbKey)
                    } else {
                        tmdbApi.getSeriesDetail(tmdbId, tmdbKey)
                    }
                    val item = MediaItem(
                        id = id,
                        tmdbId = dto.id,
                        imdbId = dto.externalIds?.imdbId,
                        title = dto.title ?: dto.name ?: "Untitled",
                        overview = dto.overview.orEmpty(),
                        posterUrl = dto.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                        backdropUrl = dto.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
                        releaseYear = (dto.releaseDate ?: dto.firstAirDate)?.take(4).orEmpty(),
                        rating = dto.voteAverage ?: 0.0,
                        type = type,
                        genres = dto.genres.map { it.name }
                    )
                    val seasons = if (type == MediaType.SERIES) {
                        dto.seasons.filter { it.seasonNumber > 0 }.map { s ->
                            val epList = if (s.seasonNumber == 1) {
                                runCatching {
                                    tmdbApi.getSeasonDetail(tmdbId, 1, tmdbKey).episodes.map { ep ->
                                        EpisodeInfo(
                                            id = "${item.imdbId ?: item.id}:1:${ep.episodeNumber}",
                                            seasonNumber = 1,
                                            episodeNumber = ep.episodeNumber,
                                            title = ep.name ?: "Episode ${ep.episodeNumber}",
                                            overview = ep.overview.orEmpty(),
                                            stillUrl = ep.stillPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                                            runtimeMinutes = ep.runtime
                                        )
                                    }
                                }.getOrDefault(emptyList())
                            } else {
                                emptyList()
                            }
                            SeasonInfo(
                                seasonNumber = s.seasonNumber,
                                name = s.name ?: "Season ${s.seasonNumber}",
                                episodeCount = s.episodeCount,
                                episodes = epList
                            )
                        }
                    } else {
                        emptyList()
                    }
                    MediaDetail(
                        item = item,
                        runtimeMinutes = dto.runtime ?: dto.episodeRunTime.firstOrNull(),
                        tagline = dto.tagline,
                        status = dto.status,
                        seasons = seasons,
                        cast = dto.credits?.cast?.take(12)?.map {
                            CastMember(
                                name = it.name,
                                character = it.character.orEmpty(),
                                profileUrl = it.profilePath?.let { p -> "https://image.tmdb.org/t/p/w185$p" }
                            )
                        } ?: emptyList()
                    )
                }.getOrNull()
                if (detail != null) return@withContext detail
            }
        }

        // Cinemeta detail lookup (works for tt... IMDb IDs)
        val cleanId = id.removePrefix("tmdb_movie_").removePrefix("tmdb_series_")
        val meta = runCatching {
            cinemetaApi.getMeta(type.toStremioType(), cleanId).meta
        }.getOrNull() ?: return@withContext null

        val groupedSeasons = meta.videos
            .filter { (it.season ?: 0) > 0 }
            .groupBy { it.season ?: 1 }
            .toSortedMap()
            .map { (seasonNum, eps) ->
                SeasonInfo(
                    seasonNumber = seasonNum,
                    name = "Season $seasonNum",
                    episodeCount = eps.size,
                    episodes = eps.sortedBy { it.episode ?: 0 }.map { ep ->
                        EpisodeInfo(
                            id = ep.id,
                            seasonNumber = seasonNum,
                            episodeNumber = ep.episode ?: 1,
                            title = ep.title ?: ep.name ?: "Episode ${ep.episode ?: 1}",
                            overview = ep.overview.orEmpty(),
                            stillUrl = ep.thumbnail
                        )
                    }
                )
            }

        MediaDetail(
            item = meta.toMediaItem(),
            runtimeMinutes = meta.runtime?.filter { it.isDigit() }?.toIntOrNull(),
            tagline = null,
            status = null,
            seasons = groupedSeasons,
            cast = meta.cast.take(10).map { CastMember(name = it, character = "Cast") }
        )
    }

    suspend fun loadTmdbSeasonEpisodes(
        tmdbId: Int,
        imdbId: String?,
        seasonNumber: Int
    ): List<EpisodeInfo> = withContext(Dispatchers.IO) {
        if (!isTmdbConfigured) return@withContext emptyList()
        runCatching {
            tmdbApi.getSeasonDetail(tmdbId, seasonNumber, tmdbKey).episodes.map { ep ->
                EpisodeInfo(
                    id = "${imdbId ?: "tmdb_$tmdbId"}:$seasonNumber:${ep.episodeNumber}",
                    seasonNumber = seasonNumber,
                    episodeNumber = ep.episodeNumber,
                    title = ep.name ?: "Episode ${ep.episodeNumber}",
                    overview = ep.overview.orEmpty(),
                    stillUrl = ep.stillPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                    runtimeMinutes = ep.runtime
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun TmdbMediaDto.toMediaItem(forcedType: MediaType?): MediaItem? {
        val resolvedType = forcedType ?: when (mediaType) {
            "movie" -> MediaType.MOVIE
            "tv" -> MediaType.SERIES
            else -> return null
        }
        val itemTitle = title ?: name ?: return null
        val prefix = if (resolvedType == MediaType.MOVIE) "tmdb_movie_" else "tmdb_series_"
        return MediaItem(
            id = "$prefix$id",
            tmdbId = id,
            imdbId = null,
            title = itemTitle,
            overview = overview.orEmpty(),
            posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
            backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
            releaseYear = (releaseDate ?: firstAirDate)?.take(4).orEmpty(),
            rating = voteAverage ?: 0.0,
            type = resolvedType,
            genres = genreIds.mapNotNull { tmdbGenreMap[it] }
        )
    }

    private fun CinemetaMetaDto.toMediaItem(): MediaItem {
        val resolvedType = if (type == "series") MediaType.SERIES else MediaType.MOVIE
        return MediaItem(
            id = id,
            tmdbId = null,
            imdbId = imdbId ?: id.takeIf { it.startsWith("tt") },
            title = name,
            overview = description.orEmpty(),
            posterUrl = poster,
            backdropUrl = background ?: poster,
            releaseYear = releaseInfo?.take(4).orEmpty(),
            rating = imdbRating?.toDoubleOrNull() ?: 0.0,
            type = resolvedType,
            genres = genres
        )
    }

    companion object {
        private val tmdbGenreMap = mapOf(
            28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
            80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
            14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
            9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 53 to "Thriller",
            10752 to "War", 37 to "Western", 10759 to "Action & Adventure", 10765 to "Sci-Fi & Fantasy"
        )
    }
}
