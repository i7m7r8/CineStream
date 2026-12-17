package com.example.data.remote

import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.data.model.MediaType
import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Built-in CloudStream Extension repository & declarative provider engine.
 * Parses CloudStream repo.json / plugins.json manifests and runs safe HTTP/JSON stream
 * extractors in Kotlin (without runtime .dex/.cs3 dynamic code loading for Play & OS security).
 */
class CloudStreamEngine(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun installFromRepoUrl(rawUrl: String): List<InstalledExtension> = withContext(Dispatchers.IO) {
        val repoUrl = rawUrl.trim()
        val body = okHttpClient.newCall(Request.Builder().url(repoUrl).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} fetching CloudStream repo")
            resp.body?.string() ?: error("Empty CloudStream repo response")
        }

        val rootElement = json.parseToJsonElement(body)

        // Direct plugins array (plugins.json)
        if (rootElement is kotlinx.serialization.json.JsonArray) {
            return@withContext parsePluginsArray(repoUrl, rootElement)
        }

        // Standard repo.json with pluginLists
        val repoObj = rootElement.jsonObject
        val repoName = repoObj["name"]?.jsonPrimitive?.content ?: "CloudStream Repo"
        val pluginLists = repoObj["pluginLists"]?.jsonArray?.mapNotNull {
            runCatching { it.jsonPrimitive.content }.getOrNull()
        } ?: emptyList()

        if (pluginLists.isEmpty()) {
            // Single provider manifest fallback
            val name = repoObj["name"]?.jsonPrimitive?.content ?: "CloudStream Provider"
            val version = repoObj["version"]?.jsonPrimitive?.content ?: "1.0"
            return@withContext listOf(
                InstalledExtension(
                    id = "cs_${repoUrl.hashCode()}",
                    name = name,
                    description = repoObj["description"]?.jsonPrimitive?.content ?: "CloudStream extension",
                    version = version,
                    kind = ExtensionKind.CLOUDSTREAM,
                    sourceUrl = repoUrl,
                    isEnabled = true,
                    capabilities = listOf("stream", "repo"),
                    types = listOf("movie", "series"),
                    configJson = body,
                    isBuiltIn = false
                )
            )
        }

        val installed = mutableListOf<InstalledExtension>()
        for (listUrl in pluginLists.take(3)) {
            val listBody = runCatching {
                okHttpClient.newCall(Request.Builder().url(listUrl).get().build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull() ?: continue
            val arr = runCatching { json.parseToJsonElement(listBody).jsonArray }.getOrNull() ?: continue
            installed.addAll(parsePluginsArray(listUrl, arr, repoName))
        }
        installed
    }

    private fun parsePluginsArray(
        sourceUrl: String,
        arr: kotlinx.serialization.json.JsonArray,
        repoLabel: String? = null
    ): List<InstalledExtension> {
        return arr.take(15).mapIndexedNotNull { idx, elem ->
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapIndexedNotNull null
            val internalName = obj["internalName"]?.jsonPrimitive?.content ?: "${name}_$idx"
            val desc = obj["description"]?.jsonPrimitive?.content
                ?: repoLabel?.let { "From $it" }
                ?: "CloudStream repository extension"
            val version = obj["version"]?.jsonPrimitive?.content ?: "1"
            val tvTypes = obj["tvTypes"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.content.lowercase() }.getOrNull()
            } ?: listOf("movie", "tvseries")
            val pluginUrl = obj["url"]?.jsonPrimitive?.content ?: sourceUrl
            val isBytecodeCs3 = pluginUrl.endsWith(".cs3", ignoreCase = true)
            val caps = if (isBytecodeCs3) listOf("indexed", "metadata") else listOf("stream", "http")

            InstalledExtension(
                id = "cs_${internalName.lowercase().replace(Regex("[^a-z0-9_]"), "_")}",
                name = name,
                description = desc,
                version = version,
                kind = ExtensionKind.CLOUDSTREAM,
                sourceUrl = pluginUrl,
                isEnabled = !isBytecodeCs3,
                capabilities = caps,
                types = tvTypes,
                configJson = obj.toString(),
                isBuiltIn = false
            )
        }
    }

    suspend fun fetchStreams(
        extension: InstalledExtension,
        title: String,
        imdbId: String?,
        type: MediaType,
        season: Int?,
        episode: Int?
    ): List<StreamSource> = withContext(Dispatchers.IO) {
        if (extension.id == "cs_blender_open_movies") {
            return@withContext OpenCinemaCatalog.items
                .filter {
                    it.title.contains(title, ignoreCase = true) ||
                        (imdbId != null && it.imdbId == imdbId)
                }
                .flatMap { item ->
                    OpenCinemaCatalog.getStreams(item.id).map {
                        it.copy(
                            id = "cs_${it.id}",
                            providerName = extension.name,
                            origin = StreamOrigin.CLOUDSTREAM_EXT
                        )
                    }
                }
        }

        // Safe declarative HTTP endpoint if provided in CloudStream JSON config
        val obj = runCatching { json.parseToJsonElement(extension.configJson).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val endpoint = obj["streamEndpoint"]?.jsonPrimitive?.content ?: return@withContext emptyList()
        val resolved = endpoint
            .replace("{imdbId}", imdbId.orEmpty())
            .replace("{type}", type.toStremioType())
            .replace("{season}", (season ?: 1).toString())
            .replace("{episode}", (episode ?: 1).toString())
            .replace("{query}", URLEncoder.encode(title, "UTF-8"))

        val body = runCatching {
            okHttpClient.newCall(Request.Builder().url(resolved).get().build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            }
        }.getOrNull() ?: return@withContext emptyList()

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext emptyList()
        val streams = root["streams"]?.jsonArray ?: return@withContext emptyList()
        streams.mapIndexedNotNull { idx, sEl ->
            val sObj = runCatching { sEl.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val url = sObj["url"]?.jsonPrimitive?.content
            val hash = sObj["infoHash"]?.jsonPrimitive?.content
            if (url.isNullOrBlank() && hash.isNullOrBlank()) return@mapIndexedNotNull null
            StreamSource(
                id = "${extension.id}_$idx",
                title = sObj["name"]?.jsonPrimitive?.content ?: extension.name,
                description = sObj["description"]?.jsonPrimitive?.content ?: "CloudStream HTTP Extractor",
                providerName = extension.name,
                origin = StreamOrigin.CLOUDSTREAM_EXT,
                quality = sObj["quality"]?.jsonPrimitive?.content ?: "1080p",
                url = url,
                infoHash = hash
            )
        }
    }
}
