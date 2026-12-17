package com.example

import com.example.data.model.ExtensionKind
import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource
import com.example.data.remote.CloudStreamEngine
import com.example.data.remote.NuvioPluginEngine
import com.example.data.remote.OpenCinemaCatalog
import com.example.data.remote.StremioAddonClient
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CineStreamUnitTest {

    @Test
    fun openCinemaCatalog_providesPlayableHttpAndTorrentStreams() {
        val items = OpenCinemaCatalog.items
        assertTrue(items.isNotEmpty())
        val bbbStreams = OpenCinemaCatalog.getStreams("foss_big_buck_bunny")
        assertTrue(bbbStreams.any { it.isHttpDownloadable })
        assertTrue(bbbStreams.any { it.isTorrent && !it.toMagnetUri().isNullOrBlank() })
    }

    @Test
    fun streamSource_toMagnetUri_encodesInfoHashAndTrackers() {
        val stream = StreamSource(
            id = "s1",
            title = "Big Buck Bunny 1080p",
            description = "Test",
            providerName = "TestAddon",
            origin = StreamOrigin.STREMIO_ADDON,
            quality = "1080p",
            infoHash = "dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c"
        )
        val magnet = stream.toMagnetUri()
        assertNotNull(magnet)
        assertTrue(magnet!!.startsWith("magnet:?xt=urn:btih:dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c"))
        assertTrue(magnet.contains("&tr="))
        assertFalse(stream.isHttpDownloadable)
    }

    @Test
    fun stremioClient_parsesObjectResourcesManifestAndNormalizesUrl() {
        val client = StremioAddonClient(OkHttpClient())
        assertEquals(
            "https://torrentio.example.org/manifest.json",
            client.normalizeManifestUrl("stremio://torrentio.example.org")
        )
        assertEquals(
            "https://addon.example.org/manifest.json?cfg=1",
            client.normalizeManifestUrl("https://addon.example.org/manifest.json?cfg=1")
        )

        val ext = client.parseManifestJson(
            "https://addon.example.org/manifest.json",
            """
            {
              "id": "org.example.torrentio",
              "name": "Torrentio Test",
              "version": "0.0.15",
              "description": "Object resources manifest",
              "types": ["movie", "series"],
              "resources": [
                { "name": "stream", "types": ["movie", "series"], "idPrefixes": ["tt"] },
                "subtitles"
              ]
            }
            """.trimIndent()
        )
        assertEquals("Torrentio Test", ext.name)
        assertEquals(listOf("stream", "subtitles"), ext.capabilities)
        assertEquals(ExtensionKind.STREMIO, ext.kind)
    }

    @Test
    fun nuvioPluginEngine_parsesSingleAndMultiProviderRepos() {
        val engine = NuvioPluginEngine(OkHttpClient())
        val single = engine.parseManifest(
            "https://example.org/nuvio.json",
            """
            {
              "id": "open_provider",
              "name": "Open Provider",
              "description": "FOSS Nuvio provider",
              "version": "1.0.2",
              "types": ["movie", "series"],
              "streamEndpoint": "https://api.example.org/streams/{imdbId}"
            }
            """.trimIndent()
        )
        assertEquals("Open Provider", single.name)
        assertTrue("stream" in single.capabilities)

        val repo = engine.parseManifestOrRepo(
            "https://example.org/nuvio-repo.json",
            """
            {
              "name": "Community Nuvio Repo",
              "providers": [
                { "id": "p1", "name": "Provider One", "streamEndpoint": "https://one.example.org/{imdbId}" },
                { "id": "p2", "name": "Provider Two", "streamEndpoint": "https://two.example.org/{query}" }
              ]
            }
            """.trimIndent()
        )
        assertEquals(2, repo.size)
        assertEquals("Provider One", repo[0].name)
        assertEquals("Provider Two", repo[1].name)
    }

    @Test
    fun cloudStreamEngine_parsesPluginsJsonAndFiltersInactive() = runBlocking {
        val engine = CloudStreamEngine(OkHttpClient())
        val list = engine.parseRepoPayload(
            "https://repo.example.org/plugins.json",
            """
            [
              {
                "name": "Active HTTP Provider",
                "internalName": "ActiveHttp",
                "version": 3,
                "status": 1,
                "tvTypes": ["Movie", "TvSeries"],
                "streamEndpoint": "https://stream.example.org/{imdbId}"
              },
              {
                "name": "Disabled Provider",
                "internalName": "DisabledExt",
                "version": 1,
                "status": 0,
                "url": "disabled.cs3"
              },
              {
                "name": "Legacy CS3",
                "internalName": "LegacyCs3",
                "version": 2,
                "status": 1,
                "url": "builds/legacy.cs3"
              }
            ]
            """.trimIndent()
        )
        assertEquals(2, list.size)
        assertEquals("Active HTTP Provider", list[0].name)
        assertTrue(list[0].isEnabled)
        assertEquals("https://repo.example.org/builds/legacy.cs3", list[1].sourceUrl)
        assertFalse(list[1].isEnabled)
    }
}
