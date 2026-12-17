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
 * Built-in Nuvio Plugin protocol engine.
 * Supports installing Nuvio-compatible JSON plugin manifests (providers/endpoints)
 * and executing pure-Kotlin HTTP/JSON stream queries safely without dynamic code loading.
 */
class NuvioPluginEngine(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun installFromUrl(rawUrl: String): InstalledExtension = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val request = Request.Builder().url(url).get().build()
        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} loading Nuvio plugin")
            resp.body?.string() ?: error("Empty Nuvio plugin response")
        }
        parseManifest(url, body)
    }

    fun parseManifest(sourceUrl: String, rawJson: String): InstalledExtension {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val id = root["id"]?.jsonPrimitive?.content ?: "nuvio_${sourceUrl.hashCode()}"
        val name = root["name"]?.jsonPrimitive?.content ?: "Nuvio Provider"
        val description = root["description"]?.jsonPrimitive?.content ?: "Nuvio stream plugin"
        val version = root["version"]?.jsonPrimitive?.content ?: "1.0.0"
        val types = root["types"]?.jsonArray?.mapNotNull {
            runCatching { it.jsonPrimitive.content }.getOrNull()
        } ?: listOf("movie", "series")

        return InstalledExtension(
            id = "nuvio_${id.lowercase().replace(Regex("[^a-z0-9_]"), "_")}",
            name = name,
            description = description,
            version = version,
            kind = ExtensionKind.NUVIO,
            sourceUrl = sourceUrl,
            isEnabled = true,
            capabilities = listOf("stream", "http-json"),
            types = types,
            configJson = rawJson,
            isBuiltIn = false
        )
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
        // Built-in Archive.org Public Domain Nuvio Provider
        if (extension.id == "nuvio_archive_foss") {
            return@withContext queryArchiveOrg(title, extension.name)
        }

        // Declarative JSON endpoint template in Nuvio plugin config
        val root = runCatching { json.parseToJsonElement(extension.configJson).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val templateUrl = root["streamEndpoint"]?.jsonPrimitive?.content
            ?: root["url"]?.jsonPrimitive?.content
            ?: return@withContext emptyList()

        val resolvedUrl = templateUrl
            .replace("{imdbId}", imdbId.orEmpty())
            .replace("{tmdbId}", tmdbId?.toString().orEmpty())
            .replace("{type}", type.toStremioType())
            .replace("{season}", (season ?: 1).toString())
            .replace("{episode}", (episode ?: 1).toString())
            .replace("{query}", URLEncoder.encode(title, "UTF-8"))

        val body = runCatching {
            okHttpClient.newCall(Request.Builder().url(resolvedUrl).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string().orEmpty()
            }
        }.getOrNull() ?: return@withContext emptyList()

        val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val arr = parsed["streams"]?.jsonArray ?: return@withContext emptyList()

        arr.mapIndexedNotNull { idx, elem ->
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val streamUrl = obj["url"]?.jsonPrimitive?.content
            val infoHash = obj["infoHash"]?.jsonPrimitive?.content
            if (streamUrl.isNullOrBlank() && infoHash.isNullOrBlank()) return@mapIndexedNotNull null
            StreamSource(
                id = "${extension.id}_$idx",
                title = obj["name"]?.jsonPrimitive?.content ?: obj["title"]?.jsonPrimitive?.content ?: extension.name,
                description = obj["description"]?.jsonPrimitive?.content ?: "Nuvio Plugin Stream",
                providerName = extension.name,
                origin = StreamOrigin.NUVIO_PLUGIN,
                quality = obj["quality"]?.jsonPrimitive?.content ?: "1080p",
                url = streamUrl,
                infoHash = infoHash,
                sizeLabel = obj["size"]?.jsonPrimitive?.content
            )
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
            val docObj = runCatching { doc.jsonObject }.getOrNull() ?: continue
            val identifier = docObj["identifier"]?.jsonPrimitive?.content ?: continue
            val docTitle = docObj["title"]?.jsonPrimitive?.content ?: identifier

            // Verify metadata files for MP4
            val metaUrl = "https://archive.org/metadata/$identifier/files"
            val metaBody = runCatching {
                okHttpClient.newCall(Request.Builder().url(metaUrl).get().build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull() ?: continue

            val files = runCatching { json.parseToJsonElement(metaBody).jsonObject["result"]?.jsonArray }.getOrNull()
                ?: continue
            val mp4File = files.firstOrNull { f ->
                val fName = runCatching { f.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
                fName.endsWith(".mp4", ignoreCase = true)
            }?.jsonObject ?: continue

            val fileName = mp4File["name"]?.jsonPrimitive?.content ?: continue
            val sizeBytes = mp4File["size"]?.jsonPrimitive?.content?.toLongOrNull()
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
