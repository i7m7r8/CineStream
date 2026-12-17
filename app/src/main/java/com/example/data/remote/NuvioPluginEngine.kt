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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Built-in Nuvio Plugin protocol engine.
 * Supports installing both single Nuvio plugin manifests AND Nuvio multi-provider repositories
 * (providers / plugins arrays) from URL or JSON, and runs pure-Kotlin HTTP/JSON extraction safely.
 */
class NuvioPluginEngine(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun installFromUrl(rawUrl: String): List<InstalledExtension> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "CineStream/1.0 Nuvio-Plugin-Client")
            .get()
            .build()
        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} loading Nuvio plugin")
            resp.body?.string() ?: error("Empty Nuvio plugin response")
        }
        parseManifestOrRepo(url, body)
    }

    fun parseManifest(sourceUrl: String, rawJson: String): InstalledExtension {
        return parseManifestOrRepo(sourceUrl, rawJson).firstOrNull()
            ?: error("No valid Nuvio plugin definitions found")
    }

    fun parseManifestOrRepo(sourceUrl: String, rawJson: String): List<InstalledExtension> {
        val element = json.parseToJsonElement(rawJson)
        if (element is JsonArray) {
            return parsePluginArray(sourceUrl, element)
        }
        val root = element.jsonObject

        // Check if this is a Nuvio repository containing "plugins" or "providers"
        val nestedArray = (root["plugins"] as? JsonArray)
            ?: (root["providers"] as? JsonArray)
            ?: (root["scrapers"] as? JsonArray)
        if (nestedArray != null) {
            val repoName = (root["name"] as? JsonPrimitive)?.content
            val parsed = parsePluginArray(sourceUrl, nestedArray, repoName)
            if (parsed.isNotEmpty()) return parsed
        }

        val id = (root["id"] as? JsonPrimitive)?.content ?: "nuvio_${sourceUrl.hashCode().toUInt()}"
        val name = (root["name"] as? JsonPrimitive)?.content ?: "Nuvio Provider"
        val description = (root["description"] as? JsonPrimitive)?.content ?: "Nuvio stream plugin"
        val version = (root["version"] as? JsonPrimitive)?.content ?: "1.0.0"
        val types = (root["types"] as? JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.content?.lowercase()
        }?.ifEmpty { listOf("movie", "series") } ?: listOf("movie", "series")

        val hasEndpoint = !extractEndpointTemplate(root).isNullOrBlank()
        val caps = if (hasEndpoint) listOf("stream", "http-json") else listOf("manifest", "http-json")

        return listOf(
            InstalledExtension(
                id = "nuvio_${id.lowercase().replace(Regex("[^a-z0-9_]"), "_")}",
                name = name,
                description = description,
                version = version,
                kind = ExtensionKind.NUVIO,
                sourceUrl = sourceUrl,
                isEnabled = true,
                capabilities = caps,
                types = types,
                configJson = rawJson,
                isBuiltIn = false
            )
        )
    }

    private fun parsePluginArray(
        baseUrl: String,
        arr: JsonArray,
        repoName: String? = null
    ): List<InstalledExtension> {
        val baseHttp = baseUrl.toHttpUrlOrNull()
        return arr.take(50).mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content ?: return@mapIndexedNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.content ?: "${name}_$idx"
            val desc = (obj["description"] as? JsonPrimitive)?.content
                ?: repoName?.let { "From $it" }
                ?: "Nuvio plugin provider"
            val version = (obj["version"] as? JsonPrimitive)?.content ?: "1.0.0"
            val types = (obj["types"] as? JsonArray)?.mapNotNull {
                (it as? JsonPrimitive)?.content?.lowercase()
            }?.ifEmpty { listOf("movie", "series") } ?: listOf("movie", "series")
            val rawPluginUrl = (obj["url"] as? JsonPrimitive)?.content ?: baseUrl
            val resolvedUrl = baseHttp?.resolve(rawPluginUrl)?.toString() ?: rawPluginUrl

            InstalledExtension(
                id = "nuvio_${id.lowercase().replace(Regex("[^a-z0-9_]"), "_")}",
                name = name,
                description = desc,
                version = version,
                kind = ExtensionKind.NUVIO,
                sourceUrl = resolvedUrl,
                isEnabled = true,
                capabilities = listOf("stream", "http-json"),
                types = types,
                configJson = obj.toString(),
                isBuiltIn = false
            )
        }
    }

    suspend fun fetchStreams(
        extension: InstalledExtension,
        title: String,
        imdbId: String?,
        tmdbId: Int?,
        type: MediaType,
        season: Int?,
        episode: Int?
    ): List<StreamSource> = withContext(Dispatchers.IO) {
        if (extension.id == "nuvio_archive_foss") {
            return@withContext queryArchiveOrg(title, extension.name)
        }

        val root = runCatching { json.parseToJsonElement(extension.configJson).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val templateUrl = extractEndpointTemplate(root) ?: return@withContext emptyList()

        val resolvedUrl = templateUrl
            .replace("{imdbId}", imdbId.orEmpty())
            .replace("{tmdbId}", tmdbId?.toString().orEmpty())
            .replace("{type}", type.toStremioType())
            .replace("{season}", (season ?: 1).toString())
            .replace("{episode}", (episode ?: 1).toString())
            .replace("{query}", URLEncoder.encode(title, "UTF-8"))

        val baseHttp = extension.sourceUrl.toHttpUrlOrNull()
        val finalUrl = baseHttp?.resolve(resolvedUrl)?.toString() ?: resolvedUrl

        val body = runCatching {
            okHttpClient.newCall(
                Request.Builder()
                    .url(finalUrl)
                    .header("User-Agent", "CineStream/1.0 Nuvio-Plugin-Client")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string().orEmpty()
            }
        }.getOrNull() ?: return@withContext emptyList()

        val parsedEl = runCatching { json.parseToJsonElement(body) }.getOrNull()
            ?: return@withContext emptyList()
        val arr: JsonArray = when (parsedEl) {
            is JsonArray -> parsedEl
            is JsonObject -> (parsedEl["streams"] as? JsonArray)
                ?: (parsedEl["sources"] as? JsonArray)
                ?: (parsedEl["links"] as? JsonArray)
                ?: (parsedEl["results"] as? JsonArray)
                ?: return@withContext emptyList()
            else -> return@withContext emptyList()
        }

        arr.mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val streamUrl = (obj["url"] as? JsonPrimitive)?.content
                ?: (obj["file"] as? JsonPrimitive)?.content
                ?: (obj["src"] as? JsonPrimitive)?.content
                ?: (obj["link"] as? JsonPrimitive)?.content
                ?: (obj["streamUrl"] as? JsonPrimitive)?.content
            val infoHash = (obj["infoHash"] as? JsonPrimitive)?.content
            if (streamUrl.isNullOrBlank() && infoHash.isNullOrBlank()) return@mapIndexedNotNull null

            val headersMap = (obj["headers"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.content?.let { k to it }
            }?.toMap() ?: emptyMap()

            StreamSource(
                id = "${extension.id}_$idx",
                title = (obj["name"] as? JsonPrimitive)?.content
                    ?: (obj["title"] as? JsonPrimitive)?.content
                    ?: (obj["label"] as? JsonPrimitive)?.content
                    ?: extension.name,
                description = (obj["description"] as? JsonPrimitive)?.content ?: "Nuvio Plugin Stream",
                providerName = extension.name,
                origin = StreamOrigin.NUVIO_PLUGIN,
                quality = (obj["quality"] as? JsonPrimitive)?.content ?: "1080p",
                url = streamUrl,
                infoHash = infoHash,
                sizeLabel = (obj["size"] as? JsonPrimitive)?.content,
                headers = headersMap
            )
        }
    }

    private fun extractEndpointTemplate(root: JsonObject): String? {
        return (root["streamEndpoint"] as? JsonPrimitive)?.content
            ?: (root["endpoint"] as? JsonPrimitive)?.content
            ?: (root["apiUrl"] as? JsonPrimitive)?.content
            ?: (root["url"] as? JsonPrimitive)?.content?.takeIf {
                it.contains("{") || it.contains("stream", ignoreCase = true)
            }
    }

    private fun queryArchiveOrg(title: String, providerName: String): List<StreamSource> {
        val cleanQuery = title.replace(Regex("[^a-zA-Z0-9 ]"), " ").trim()
        if (cleanQuery.isBlank()) return emptyList()
        val encoded = URLEncoder.encode("title:($cleanQuery) AND mediatype:(movies)", "UTF-8")
        val searchUrl = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier,title&rows=3&output=json"

        val body = runCatching {
            okHttpClient.newCall(Request.Builder().url(searchUrl).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                resp.body?.string().orEmpty()
            }
        }.getOrNull() ?: return emptyList()

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val docs = root["response"]?.jsonObject?.get("docs")?.jsonArray ?: return emptyList()

        val results = mutableListOf<StreamSource>()
        for (doc in docs) {
            val docObj = doc as? JsonObject ?: continue
            val identifier = (docObj["identifier"] as? JsonPrimitive)?.content ?: continue
            val docTitle = (docObj["title"] as? JsonPrimitive)?.content ?: identifier

            val metaUrl = "https://archive.org/metadata/$identifier/files"
            val metaBody = runCatching {
                okHttpClient.newCall(Request.Builder().url(metaUrl).get().build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull() ?: continue

            val files = runCatching { json.parseToJsonElement(metaBody).jsonObject["result"]?.jsonArray }.getOrNull()
                ?: continue
            val mp4File = files.firstOrNull { f ->
                val fName = ((f as? JsonObject)?.get("name") as? JsonPrimitive)?.content.orEmpty()
                fName.endsWith(".mp4", ignoreCase = true)
            } as? JsonObject ?: continue

            val fileName = (mp4File["name"] as? JsonPrimitive)?.content ?: continue
            val sizeBytes = (mp4File["size"] as? JsonPrimitive)?.content?.toLongOrNull()
            val sizeLabel = sizeBytes?.let { "${it / (1024 * 1024)} MB" }
            val streamUrl = "https://archive.org/download/$identifier/${URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")}"

            results.add(
                StreamSource(
                    id = "nuvio_ia_$identifier",
                    title = "$docTitle (Archive.org Public Domain)",
                    description = "Internet Archive MP4 • Multi-Chunk Download & Stream",
                    providerName = providerName,
                    origin = StreamOrigin.NUVIO_PLUGIN,
                    quality = "HD",
                    url = streamUrl,
                    sizeLabel = sizeLabel
                )
            )
        }
        return results
    }
}
