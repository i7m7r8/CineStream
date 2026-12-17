package com.example.data.repository

import com.example.data.local.CineStreamDao
import com.example.data.local.ExtensionEntity
import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.data.model.MediaItem
import com.example.data.model.StreamSource
import com.example.data.model.SubtitleTrackInfo
import com.example.data.remote.CloudStreamEngine
import com.example.data.remote.NuvioPluginEngine
import com.example.data.remote.OpenCinemaCatalog
import com.example.data.remote.StremioAddonClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ExtensionRepository(
    private val dao: CineStreamDao,
    private val stremioClient: StremioAddonClient,
    private val nuvioEngine: NuvioPluginEngine,
    private val cloudStreamEngine: CloudStreamEngine
) {
    val extensions: Flow<List<InstalledExtension>> = dao.observeExtensions().map { list ->
        list.map { it.toModel() }
    }

    suspend fun ensureBuiltInExtensions() = withContext(Dispatchers.IO) {
        val builtins = listOf(
            ExtensionEntity(
                id = "stremio_cinemeta_builtin",
                name = "Cinemeta (Official Stremio)",
                description = "Built-in FOSS catalog & IMDb metadata addon for movies and TV series.",
                version = "3.0.14",
                kind = ExtensionKind.STREMIO.name,
                sourceUrl = "https://v3-cinemeta.strem.io/manifest.json",
                isEnabled = true,
                capabilitiesCsv = "catalog,meta",
                typesCsv = "movie,series",
                configJson = "",
                isBuiltIn = true
            ),
            ExtensionEntity(
                id = "nuvio_archive_foss",
                name = "Internet Archive (Nuvio Plugin)",
                description = "Built-in Nuvio HTTP provider searching legal public-domain MP4 films on Archive.org.",
                version = "1.2.0",
                kind = ExtensionKind.NUVIO.name,
                sourceUrl = "builtin://nuvio/archive-org",
                isEnabled = true,
                capabilitiesCsv = "stream,http-json",
                typesCsv = "movie",
                configJson = "",
                isBuiltIn = true
            ),
            ExtensionEntity(
                id = "cs_blender_open_movies",
                name = "Blender Open Cinema (CloudStream)",
                description = "Built-in CloudStream-compatible provider for Creative Commons 4K/1080p & P2P streams.",
                version = "2.0.0",
                kind = ExtensionKind.CLOUDSTREAM.name,
                sourceUrl = "builtin://cloudstream/open-cinema",
                isEnabled = true,
                capabilitiesCsv = "stream,torrent",
                typesCsv = "movie",
                configJson = "",
                isBuiltIn = true
            )
        )
        // Use IGNORE conflict strategy so user's enabled/disabled toggle persists across restarts
        builtins.forEach { dao.insertExtensionIfAbsent(it) }
    }

    suspend fun installStremioAddon(manifestUrl: String): Result<InstalledExtension> = runCatching {
        val ext = stremioClient.fetchManifest(manifestUrl)
        dao.upsertExtension(ext.toEntity())
        ext
    }

    suspend fun installNuvioPlugin(urlOrJson: String): Result<List<InstalledExtension>> = runCatching {
        val trimmed = urlOrJson.trim()
        val list = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            nuvioEngine.parseManifestOrRepo("local://custom-nuvio-plugin", trimmed)
        } else {
            nuvioEngine.installFromUrl(trimmed)
        }
        list.forEach { dao.upsertExtension(it.toEntity()) }
        list
    }

    suspend fun installCloudStreamRepo(urlOrJson: String): Result<List<InstalledExtension>> = runCatching {
        val trimmed = urlOrJson.trim()
        val list = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            cloudStreamEngine.parseRepoPayload("local://custom-cloudstream-repo", trimmed)
        } else {
            cloudStreamEngine.installFromRepoUrl(trimmed)
        }
        list.forEach { dao.upsertExtension(it.toEntity()) }
        list
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        dao.setExtensionEnabled(id, enabled)
    }

    suspend fun uninstall(id: String) {
        dao.deleteExtension(id)
    }

    suspend fun fetchAllStreams(
        item: MediaItem,
        season: Int? = null,
        episode: Int? = null
    ): List<StreamSource> = withContext(Dispatchers.IO) {
        val openStreams = OpenCinemaCatalog.getStreams(item.id) +
            (item.imdbId?.let { OpenCinemaCatalog.getStreams(it) } ?: emptyList())

        val enabled = dao.getEnabledExtensions().map { it.toModel() }
        val stremioImdbId = item.imdbId?.let { id ->
            if (season != null && episode != null) "$id:$season:$episode" else id
        }
        val stremioTmdbId = item.tmdbId?.let { id ->
            if (season != null && episode != null) "tmdb:$id:$season:$episode" else "tmdb:$id"
        }

        val (dynamicStreams, extraSubtitles) = coroutineScope {
            val streamDeferred = enabled.map { ext ->
                async {
                    runCatching {
                        when (ext.kind) {
                            ExtensionKind.STREMIO -> {
                                if ("stream" in ext.capabilities || ext.capabilities.isEmpty()) {
                                    val imdbResults = stremioImdbId?.let {
                                        stremioClient.fetchStreams(ext, item.type, it)
                                    } ?: emptyList()
                                    if (imdbResults.isNotEmpty()) {
                                        imdbResults
                                    } else {
                                        val fallbackId = stremioTmdbId ?: item.id
                                        stremioClient.fetchStreams(ext, item.type, fallbackId)
                                    }
                                } else {
                                    emptyList()
                                }
                            }
                            ExtensionKind.NUVIO -> {
                                nuvioEngine.fetchStreams(
                                    extension = ext,
                                    title = item.title,
                                    imdbId = item.imdbId,
                                    tmdbId = item.tmdbId,
                                    type = item.type,
                                    season = season,
                                    episode = episode
                                )
                            }
                            ExtensionKind.CLOUDSTREAM -> {
                                cloudStreamEngine.fetchStreams(
                                    extension = ext,
                                    title = item.title,
                                    imdbId = item.imdbId,
                                    type = item.type,
                                    season = season,
                                    episode = episode
                                )
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            }

            val subDeferred = enabled
                .filter { it.kind == ExtensionKind.STREMIO && "subtitles" in it.capabilities }
                .map { ext ->
                    async {
                        val targetId = stremioImdbId ?: stremioTmdbId ?: item.id
                        runCatching {
                            stremioClient.fetchSubtitles(ext, item.type, targetId)
                        }.getOrDefault(emptyList())
                    }
                }

            val streams = streamDeferred.awaitAll().flatten()
            val subs = subDeferred.awaitAll().flatten()
            streams to subs
        }

        val combined = (openStreams + dynamicStreams)
            .distinctBy { "${it.url}_${it.infoHash}_${it.title}" }

        if (extraSubtitles.isEmpty()) {
            combined
        } else {
            combined.map { s ->
                s.copy(subtitles = (s.subtitles + extraSubtitles).distinctBy { it.url })
            }
        }
    }

    private fun ExtensionEntity.toModel() = InstalledExtension(
        id = id,
        name = name,
        description = description,
        version = version,
        kind = runCatching { ExtensionKind.valueOf(kind) }.getOrDefault(ExtensionKind.STREMIO),
        sourceUrl = sourceUrl,
        isEnabled = isEnabled,
        capabilities = capabilitiesCsv.split(",").filter { it.isNotBlank() },
        types = typesCsv.split(",").filter { it.isNotBlank() },
        configJson = configJson,
        isBuiltIn = isBuiltIn
    )

    private fun InstalledExtension.toEntity() = ExtensionEntity(
        id = id,
        name = name,
        description = description,
        version = version,
        kind = kind.name,
        sourceUrl = sourceUrl,
        isEnabled = isEnabled,
        capabilitiesCsv = capabilities.joinToString(","),
        typesCsv = types.joinToString(","),
        configJson = configJson,
        isBuiltIn = isBuiltIn
    )
}
