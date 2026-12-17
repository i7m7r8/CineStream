package com.example

import com.example.data.model.StreamOrigin
import com.example.data.model.StreamSource
import com.example.data.remote.NuvioPluginEngine
import com.example.data.remote.OpenCinemaCatalog
import com.example.data.remote.StremioAddonClient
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
    fun stremioClient_normalizesStremioProtocolUrls() {
        val client = StremioAddonClient(OkHttpClient())
        assertEquals(
            "https://torrentio.example.org/manifest.json",
            client.normalizeManifestUrl("stremio://torrentio.example.org")
        )
        assertEquals(
            "https://addon.example.org/manifest.json",
            client.normalizeManifestUrl("https://addon.example.org/manifest.json")
        )
    }

    @Test
    fun nuvioPluginEngine_parsesManifestJson() {
        val engine = NuvioPluginEngine(OkHttpClient())
        val ext = engine.parseManifest(
            "https://example.org/nuvio.json",
            """
            {
              "id": "open_provider",
              "name": "Open Provider",
              "description": "FOSS Nuvio provider",
              "version": "1.0.2",
              "types": ["movie", "series"]
            }
            """.trimIndent()
        )
        assertEquals("Open Provider", ext.name)
        assertEquals("1.0.2", ext.version)
        assertTrue(ext.isEnabled)
    }
}
