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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

class StremioAddonClient(private val okHttpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun normalizeManifestUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().replace("stremio://", "https://")
        return if (trimmed.endsWith("/manifest.json", ignoreCase = true)) {
            trimmed
        } else {
            trimmed.trimEnd('/') + "/manifest.json"
        }
    }

    fun baseUrlFromManifest(manifestUrl: String): String {
        return manifestUrl.removeSuffix("/manifest.json").trimEnd('/')
    }

    suspend fun fetchManifest(rawUrl: String): InstalledExtension = withContext(Dispatchers.IO) {
        val manifestUrl = normalizeManifestUrl(rawUrl)
        val request = Request.Builder().url(manifestUrl).get().build()
        val body = okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} fetching $manifestUrl")
            resp.body?.string() ?: error("Empty manifest response")
        }

        val root = json.parseToJsonElement(body).jsonObject
        val id = root["id"]?.jsonPrimitive?.content ?: manifestUrl
        val name = root["name"]?.jsonPrimitive?.content ?: "Stremio Addon"
        val description = root["description"]?.jsonPrimitive?.content ?: "Stremio protocol addon"
        val version = root["version"]?.jsonPrimitive?.content ?: "1.0.0"

        val resources = root["resources"]?.jsonArray?.mapNotNull { el ->
            el.jsonPrimitive.content.takeIf { true }
                ?: runCatching { el.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull()
        } ?: listOf("stream")

        val types = root["types"]?.jsonArray?.mapNotNull {
            runCatching { it.jsonPrimitive.content }.getOrNull()
        } ?: listOf("movie", "series")

        InstalledExtension(
            id = "stremio_${id.hashCode()}",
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

    suspend fun fetchStreams(
        extension: InstalledExtension,
        type: MediaType,
        mediaId: String
    ): List<StreamSource> = withContext(Dispatchers.IO) {
        val baseUrl = baseUrlFromManifest(extension.sourceUrl)
        val streamEndpoint = "$baseUrl/stream/${type.toStremioType()}/$mediaId.json"
        val request = Request.Builder().url(streamEndpoint).get().build()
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
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val url = obj["url"]?.jsonPrimitive?.content
            val infoHash = obj["infoHash"]?.jsonPrimitive?.content
            if (url.isNullOrBlank() && infoHash.isNullOrBlank()) return@mapIndexedNotNull null

            val fileIdx = obj["fileIdx"]?.jsonPrimitive?.intOrNull
            val rawName = obj["name"]?.jsonPrimitive?.content ?: extension.name
            val rawTitle = obj["title"]?.jsonPrimitive?.content
                ?: obj["description"]?.jsonPrimitive?.content
                ?: rawName

            val sources = obj["sources"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.content }.getOrNull()?.removePrefix("tracker:")
            } ?: emptyList()

            val subtitles = obj["subtitles"]?.jsonArray?.mapIndexedNotNull { sIdx, subEl ->
                val sObj = runCatching { subEl.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
                val sUrl = sObj["url"]?.jsonPrimitive?.content ?: return@mapIndexedNotNull null
                val lang = sObj["lang"]?.jsonPrimitive?.content ?: "en"
                SubtitleTrackInfo(
                    id = "${extension.id}_sub_${idx}_$sIdx",
                    label = lang.uppercase(),
                    language = lang,
                    url = sUrl
                )
            } ?: emptyList()

            val combinedText = "$rawName $rawTitle"
            val quality = extractQuality(combinedText)
            val sizeLabel = extractSize(combinedText)
            val seeds = extractSeeds(combinedText)

            StreamSource(
                id = "${extension.id}_${mediaId}_$idx",
                title = rawTitle.lines().firstOrNull()?.take(90) ?: extension.name,
                description = rawTitle.replace("\n", " • ").take(180),
                providerName = extension.name,
                origin = StreamOrigin.STREMIO_ADDON,
                quality = quality,
                url = url,
                infoHash = infoHash,
                fileIdx = fileIdx,
                trackers = sources,
                sizeLabel = sizeLabel,
                seeds = seeds,
                subtitles = subtitles
            )
        }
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
