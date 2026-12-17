package com.example

import android.app.Application
import androidx.room.Room
import com.example.data.download.MultiChunkDownloader
import com.example.data.local.CineStreamDatabase
import com.example.data.local.SettingsStore
import com.example.data.remote.CinemetaApiService
import com.example.data.remote.CloudStreamEngine
import com.example.data.remote.NuvioPluginEngine
import com.example.data.remote.StremioAddonClient
import com.example.data.remote.TmdbApiService
import com.example.data.repository.ExtensionRepository
import com.example.data.repository.MediaRepository
import com.example.data.torrent.TorrentStreamEngine
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class CineStreamApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.extensionRepository.ensureBuiltInExtensions()
        }
    }
}

class AppContainer(application: Application) {

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val tmdbApi: TmdbApiService = Retrofit.Builder()
        .baseUrl("https://api.themoviedb.org/3/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(TmdbApiService::class.java)

    private val cinemetaApi: CinemetaApiService = Retrofit.Builder()
        .baseUrl("https://v3-cinemeta.strem.io/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(CinemetaApiService::class.java)

    val database: CineStreamDatabase = Room.databaseBuilder(
        application,
        CineStreamDatabase::class.java,
        "cinestream_db"
    ).build()

    val settingsStore = SettingsStore(application)
    val stremioClient = StremioAddonClient(okHttpClient)
    val nuvioEngine = NuvioPluginEngine(okHttpClient)
    val cloudStreamEngine = CloudStreamEngine(okHttpClient)

    val torrentEngine = TorrentStreamEngine(application)
    val multiChunkDownloader = MultiChunkDownloader(application, okHttpClient, database.cineStreamDao())

    val mediaRepository = MediaRepository(
        tmdbApi = tmdbApi,
        cinemetaApi = cinemetaApi,
        dao = database.cineStreamDao()
    )

    val extensionRepository = ExtensionRepository(
        dao = database.cineStreamDao(),
        stremioClient = stremioClient,
        nuvioEngine = nuvioEngine,
        cloudStreamEngine = cloudStreamEngine
    )
}
