package com.example.data.remote

import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.data.model.MediaType
import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Built-in CloudStream Extension repository & declarative provider engine.
 * Parses CloudStream repo.json / plugins.json manifests (resolving relative pluginLists URLs)
 * and executes safe HTTP/JSON stream extractors in Kotlin without runtime .dex/.cs3 DCL.
 */
class CloudStreamEngine(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun installFromRepoUrl(rawUrl: String): List<InstalledExtension> = withContext(Dispatchers.IO) {
        val repoUrl = rawUrl.trim()
        val body = okHttpClient.newCall(
            Request.Builder()
                .url(repoUrl)
                .header("User-Agent", "CineStream/1.0 CloudStream-Repo")
                .get()
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} fetching CloudStream repo")
            resp.body?.string() ?: error("Empty CloudStream repo response")
        }

        parseRepoPayload(repoUrl, body)
    }

    suspend fun parseRepoPayload(repoUrl: String, body: String): List<InstalledExtension> = withContext(Dispatchers.IO) {
        val rootElement = json.parseToJsonElement(body)

        // Direct plugins array (plugins.json)
        if (rootElement is JsonArray) {
            val parsed = parsePluginsArray(repoUrl, rootElement)
            if (parsed.isEmpty()) error("No active extensions found in plugins list")
            return@withContext parsed
        }

        // Standard repo.json with pluginLists
        val repoObj = rootElement.jsonObject
        val repoName = (repoObj["name"] as? JsonPrimitive)?.content ?: "CloudStream Repo"
        val baseHttp = repoUrl.toHttpUrlOrNull()
        val pluginLists = (repoObj["pluginLists"] as? JsonArray)?.mapNotNull { el ->
            val raw = (el as? JsonPrimitive)?.content ?: return@mapNotNull null
            baseHttp?.resolve(raw)?.toString() ?: raw
        } ?: emptyList()

        if (pluginLists.isEmpty()) {
            // Single provider manifest fallback
            val name = (repoObj["name"] as? JsonPrimitive)?.content ?: "CloudStream Provider"
            val version = (repoObj["version"] as? JsonPrimitive)?.content ?: "1.0"
            return@withContext listOf(
                InstalledExtension(
                    id = "cs_${repoUrl.hashCode().toUInt()}",
                    name = name,
                    description = (repoObj["description"] as? JsonPrimitive)?.content ?: "CloudStream extension",
                    version = version,
                    kind = ExtensionKind.CLOUDSTREAM,
                    sourceUrl = repoUrl,
                    isEnabled = true,
                    capabilities = listOf("stream", "http-json"),
                    types = listOf("movie", "series"),
                    configJson = body,
                    isBuiltIn = false
                )
            )
        }

        val installed = mutableListOf<InstalledExtension>()
        for (listUrl in pluginLists.take(8)) {
            val listBody = runCatching {
                okHttpClient.newCall(
                    Request.Builder()
                        .url(listUrl)
                        .header("User-Agent", "CineStream/1.0 CloudStream-Repo")
                        .get()
                        .build()
                ).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull() ?: continue
            val arr = runCatching { json.parseToJsonElement(listBody).jsonArray }.getOrNull() ?: continue
            installed.addAll(parsePluginsArray(listUrl, arr, repoName))
        }

        if (installed.isEmpty()) {
            error("Could not load any valid extensions from $repoName pluginLists")
        }
        installed.distinctBy { it.id }
    }

    fun parsePluginsArray(
        sourceUrl: String,
        arr: JsonArray,
        repoLabel: String? = null
    ): List<InstalledExtension> {
        val baseHttp = sourceUrl.toHttpUrlOrNull()
        return arr.take(100).mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val status = (obj["status"] as? JsonPrimitive)?.intOrNull ?: 1
            if (status == 0) return@mapIndexedNotNull null

            val name = (obj["name"] as? JsonPrimitive)?.content ?: return@mapIndexedNotNull null
            val internalName = (obj["internalName"] as? JsonPrimitive)?.content ?: "${name}_$idx"
            val desc = (obj["description"] as? JsonPrimitive)?.content
                ?: repoLabel?.let { "From $it" }
                ?: "CloudStream repository extension"
            val version = (obj["version"] as? JsonPrimitive)?.content ?: "1"
            val tvTypes = (obj["tvTypes"] as? JsonArray)?.mapNotNull {
                (it as? JsonPrimitive)?.content?.lowercase()
            }?.ifEmpty { listOf("movie", "tvseries") } ?: listOf("movie", "tvseries")

            val rawPluginUrl = (obj["url"] as? JsonPrimitive)?.content ?: sourceUrl
            val pluginUrl = baseHttp?.resolve(rawPluginUrl)?.toString() ?: rawPluginUrl
            val isBytecodeCs3 = pluginUrl.endsWith(".cs3", ignoreCase = true)
            val hasHttpEndpoint = !(obj["streamEndpoint"] as? JsonPrimitive)?.content.isNullOrBlank()
            val caps = when {
                hasHttpEndpoint -> listOf("stream", "http-json")
                isBytecodeCs3 -> listOf("cs3-indexed", "metadata")
                else -> listOf("stream", "http")
            }

            InstalledExtension(
                id = "cs_${internalName.lowercase().replace(Regex("[^a-z0-9_]"), "_")}",
                name = name,
                description = desc,
                version = version,
                kind = ExtensionKind.CLOUDSTREAM,
                sourceUrl = pluginUrl,
                isEnabled = !isBytecodeCs3 || hasHttpEndpoint,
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

        val obj = runCatching { json.parseToJsonElement(extension.configJson).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val endpoint = (obj["streamEndpoint"] as? JsonPrimitive)?.content
            ?: (obj["endpoint"] as? JsonPrimitive)?.content
            ?: return@withContext emptyList()
        val resolved = endpoint
            .replace("{imdbId}", imdbId.orEmpty())
            .replace("{type}", type.toStremioType())
            .replace("{season}", (season ?: 1).toString())
            .replace("{episode}", (episode ?: 1).toString())
            .replace("{query}", URLEncoder.encode(title, "UTF-8"))

        val baseHttp = extension.sourceUrl.toHttpUrlOrNull()
        val finalUrl = baseHttp?.resolve(resolved)?.toString() ?: resolved

        val body = runCatching {
            okHttpClient.newCall(Request.Builder().url(finalUrl).get().build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            }
        }.getOrNull() ?: return@withContext emptyList()

        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return@withContext emptyList()
        val streams = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> (parsed["streams"] as? JsonArray)
                ?: (parsed["sources"] as? JsonArray)
                ?: (parsed["links"] as? JsonArray)
                ?: return@withContext emptyList()
            else -> return@withContext emptyList()
        }

        streams.mapIndexedNotNull { idx, sEl ->
            val sObj = sEl as? JsonObject ?: return@mapIndexedNotNull null
            val url = (sObj["url"] as? JsonPrimitive)?.content
                ?: (sObj["file"] as? JsonPrimitive)?.content
                ?: (sObj["link"] as? JsonPrimitive)?.content
            val hash = (sObj["infoHash"] as? JsonPrimitive)?.content
            if (url.isNullOrBlank() && hash.isNullOrBlank()) return@mapIndexedNotNull null
            val headersMap = (sObj["headers"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.content?.let { k to it }
            }?.toMap() ?: emptyMap()

            StreamSource(
                id = "${extension.id}_$idx",
                title = (sObj["name"] as? JsonPrimitive)?.content
                    ?: (sObj["title"] as? JsonPrimitive)?.content
                    ?: extension.name,
                description = (sObj["description"] as? JsonPrimitive)?.content ?: "CloudStream HTTP Extractor",
                providerName = extension.name,
                origin = StreamOrigin.CLOUDSTREAM_EXT,
                quality = (sObj["quality"] as? JsonPrimitive)?.content ?: "1080p",
                url = url,
                infoHash = hash,
                headers = headersMap
            )
        }
    }
}
