package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Path

@JsonClass(generateAdapter = true)
data class CinemetaCatalogResponse(
    val metas: List<CinemetaMetaDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CinemetaMetaResponse(
    val meta: CinemetaMetaDto? = null
)

@JsonClass(generateAdapter = true)
data class CinemetaMetaDto(
    val id: String,
    @Json(name = "imdb_id") val imdbId: String? = null,
    val type: String = "movie",
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val videos: List<CinemetaVideoDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CinemetaVideoDto(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val overview: String? = null,
    val thumbnail: String? = null
)

interface CinemetaApiService {
    @GET("catalog/{type}/top.json")
    suspend fun getTopCatalog(@Path("type") type: String): CinemetaCatalogResponse

    @GET("catalog/{type}/top/search={query}.json")
    suspend fun searchCatalog(
        @Path("type") type: String,
        @Path("query", encoded = true) query: String
    ): CinemetaCatalogResponse

    @GET("meta/{type}/{id}.json")
    suspend fun getMeta(
        @Path("type") type: String,
        @Path("id") id: String
    ): CinemetaMetaResponse
}
