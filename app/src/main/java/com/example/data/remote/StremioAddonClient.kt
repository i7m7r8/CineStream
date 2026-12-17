package com.example.data.remote

import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.data.model.MediaType
import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource
import com.example.data.model.SubtitleTrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

class StremioAddonClient(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun normalizeManifestUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
            .replaceFirst(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
        val withoutQuery = trimmed.substringBefore('?')
        val query = trimmed.substringAfter('?', "")
        val manifestPath = if (withoutQuery.endsWith("/manifest.json", ignoreCase = true)) {
            withoutQuery
        } else {
            withoutQuery.trimEnd('/') + "/manifest.json"
        }
        return if (query.isNotEmpty()) "$manifestPath?$query" else manifestPath
    }

    fun baseUrlFromManifest(manifestUrl: String): String {
        val withoutQuery = manifestUrl.substringBefore('?')
        return withoutQuery.removeSuffix("/manifest.json").trimEnd('/')
    }

    fun parseManifestJson(manifestUrl: String, body: String): InstalledExtension {
        val root = json.parseToJsonElement(body).jsonObject
        val id = root["id"]?.jsonPrimitive?.content ?: manifestUrl
        val name = root["name"]?.jsonPrimitive?.content ?: "Stremio Addon"
        val description = root["description"]?.jsonPrimitive?.content ?: "Stremio protocol addon"
        val version = root["version"]?.jsonPrimitive?.content ?: "1.0.0"

        val resources = root["resources"]?.jsonArray?.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.content
                is JsonObject -> el["name"]?.jsonPrimitive?.content
                else -> null
            }
        }?.distinct()?.ifEmpty { listOf("stream") } ?: listOf("stream")

        val types = root["types"]?.jsonArray?.mapNotNull {
            (it as? JsonPrimitive)?.content
        }?.distinct()?.ifEmpty { listOf("movie", "series") } ?: listOf("movie", "series")

        return InstalledExtension(
            id = "stremio_${id.hashCode().toUInt()}",
            name = name,
            description = description,
            version = version,
            kind = ExtensionKind.STREMIO,
            sourceUrl = manifestUrl,
            isEnabled = true,
            capabilities = resources,
            types = types,
            configJson = body,
            isBuiltIn = false
        )
    }

    suspend fun fetchManifest(rawUrl: String): InstalledExtension = withContext(Dispatchers.IO) {
        val manifestUrl = normalizeManifestUrl(rawUrl)
        val request = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", "CineStream/1.0 Stremio-Protocol")
            .get()
            .build()
        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} fetching $manifestUrl")
            resp.body?.string() ?: error("Empty manifest response")
        }
        parseManifestJson(manifestUrl, body)
    }

    suspend fun fetchStreams(
        extension: InstalledExtension,
        type: MediaType,
        mediaId: String
    ): List<StreamSource> = withContext(Dispatchers.IO) {
        val stremioType = type.toStremioType()
        if (extension.types.isNotEmpty() && stremioType !in extension.types) {
            return@withContext emptyList()
        }
        if (!supportsIdPrefix(extension, mediaId)) {
            return@withContext emptyList()
        }

        val baseUrl = baseUrlFromManifest(extension.sourceUrl)
        val streamEndpoint = "$baseUrl/stream/$stremioType/$mediaId.json"
        val request = Request.Builder()
            .url(streamEndpoint)
            .header("User-Agent", "CineStream/1.0 Stremio-Protocol")
            .get()
            .build()

        val body = runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string().orEmpty()
            }
        }.getOrNull() ?: return@withContext emptyList()

        if (body.isBlank()) return@withContext emptyList()

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val streamsArray = root["streams"]?.jsonArray ?: return@withContext emptyList()

        streamsArray.mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val url = (obj["url"] as? JsonPrimitive)?.content
            val infoHash = (obj["infoHash"] as? JsonPrimitive)?.content
            if (url.isNullOrBlank() && infoHash.isNullOrBlank()) return@mapIndexedNotNull null

            val fileIdx = (obj["fileIdx"] as? JsonPrimitive)?.intOrNull
            val rawName = (obj["name"] as? JsonPrimitive)?.content ?: extension.name
            val rawTitle = (obj["title"] as? JsonPrimitive)?.content
                ?: (obj["description"] as? JsonPrimitive)?.content
                ?: rawName

            val behaviorHints = obj["behaviorHints"] as? JsonObject
            val hintFilename = (behaviorHints?.get("filename") as? JsonPrimitive)?.content
            val proxyHeaders = ((behaviorHints?.get("proxyHeaders") as? JsonObject)
                ?.get("request") as? JsonObject)
                ?.entries
                ?.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.content?.let { k to it }
                }?.toMap() ?: emptyMap()

            val sources = obj["sources"]?.jsonArray?.mapNotNull {
                (it as? JsonPrimitive)?.content?.removePrefix("tracker:")
            } ?: emptyList()

            val subtitles = obj["subtitles"]?.jsonArray?.mapIndexedNotNull { sIdx, subEl ->
                val sObj = subEl as? JsonObject ?: return@mapIndexedNotNull null
                val sUrl = (sObj["url"] as? JsonPrimitive)?.content ?: return@mapIndexedNotNull null
                val lang = (sObj["lang"] as? JsonPrimitive)?.content ?: "en"
                SubtitleTrackInfo(
                    id = "${extension.id}_sub_${idx}_$sIdx",
                    label = lang.uppercase(),
                    language = lang,
                    url = sUrl
                )
            } ?: emptyList()

            val combinedText = "$rawName $rawTitle ${hintFilename.orEmpty()}"
            val quality = extractQuality(combinedText)
            val sizeLabel = extractSize(combinedText)
            val seeds = extractSeeds(combinedText)

            val displayTitle = rawTitle.lines().firstOrNull()?.take(90)
                ?: hintFilename?.take(90)
                ?: extension.name
            val displayDesc = buildString {
                if (rawName.isNotBlank() && rawName != displayTitle) append(rawName.replace("\n", " "))
                val rest = rawTitle.replace("\n", " • ")
                if (rest.isNotBlank() && rest != displayTitle) {
                    if (isNotEmpty()) append(" • ")
                    append(rest)
                }
            }.take(180)

            StreamSource(
                id = "${extension.id}_${mediaId}_$idx",
                title = displayTitle,
                description = displayDesc,
                providerName = extension.name,
                origin = StreamOrigin.STREMIO_ADDON,
                quality = quality,
                url = url,
                infoHash = infoHash,
                fileIdx = fileIdx,
                trackers = sources,
                sizeLabel = sizeLabel,
                seeds = seeds,
                subtitles = subtitles,
                headers = proxyHeaders
            )
        }
    }

    suspend fun fetchSubtitles(
        extension: InstalledExtension,
        type: MediaType,
        mediaId: String
    ): List<SubtitleTrackInfo> = withContext(Dispatchers.IO) {
        if ("subtitles" !in extension.capabilities) return@withContext emptyList()
        val baseUrl = baseUrlFromManifest(extension.sourceUrl)
        val endpoint = "$baseUrl/subtitles/${type.toStremioType()}/$mediaId.json"
        val body = runCatching {
            okHttpClient.newCall(Request.Builder().url(endpoint).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                resp.body?.string().orEmpty()
            }
        }.getOrNull() ?: return@withContext emptyList()

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return@withContext emptyList()
        val arr = root["subtitles"]?.jsonArray ?: return@withContext emptyList()
        arr.mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val url = (obj["url"] as? JsonPrimitive)?.content ?: return@mapIndexedNotNull null
            val lang = (obj["lang"] as? JsonPrimitive)?.content ?: "en"
            SubtitleTrackInfo(
                id = "${extension.id}_extsub_$idx",
                label = "${lang.uppercase()} (${extension.name.take(14)})",
                language = lang,
                url = url
            )
        }
    }

    private fun supportsIdPrefix(extension: InstalledExtension, mediaId: String): Boolean {
        if (extension.configJson.isBlank()) return true
        val root = runCatching { json.parseToJsonElement(extension.configJson).jsonObject }.getOrNull()
            ?: return true
        val prefixes = root["idPrefixes"]?.jsonArray?.mapNotNull {
            (it as? JsonPrimitive)?.content
        } ?: emptyList()
        if (prefixes.isEmpty()) return true
        return prefixes.any { prefix -> mediaId.startsWith(prefix, ignoreCase = true) }
    }

    private fun extractQuality(text: String): String {
        return when {
            text.contains("2160p", true) || text.contains("4K", true) -> "4K"
            text.contains("1080p", true) -> "1080p"
            text.contains("720p", true) -> "720p"
            text.contains("480p", true) -> "480p"
            else -> "HD"
        }
    }

    private fun extractSize(text: String): String? {
        val regex = Regex("""(\d+(?:\.\d+)?\s*(?:GB|MB|GiB|MiB))""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.value
    }

    private fun extractSeeds(text: String): Int? {
        val regex = Regex("""(?:👤|seeds?:?)\s*(\d+)""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}
