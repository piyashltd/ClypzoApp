package com.clypzo.app.data.remote

import com.clypzo.app.data.model.ContentsResponseDto
import com.clypzo.app.data.model.DetailResponseDto
import com.clypzo.app.data.model.SuggestResponseDto
import com.clypzo.app.data.model.TrendingResponseDto
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit view of the existing guest Clypzo API — same paths/params as
 * [com.clypzo.app.data.ApiClient], no auth header and no login endpoints.
 * The repository still calls ApiClient first (proven parsing); this service
 * is the typed alternative for new ViewModels.
 */
interface ApiService {

    @GET("api/v1/contents")
    suspend fun contents(
        @Query("type") type: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 24,
        @Query("q") query: String? = null,
        @Query("tag") tag: String? = null,
        @Query("filter") filter: String? = null,
        @Query("status") status: String? = null,
        @Query("language") language: String? = null,
    ): ContentsResponseDto

    @GET("api/v1/contents/{type}/{id}")
    suspend fun detail(
        @Path("type") type: String,
        @Path("id") id: String,
    ): DetailResponseDto

    @GET("api/v1/search/suggest")
    suspend fun suggest(
        @Query("q") query: String,
        @Query("limit") limit: Int = 12,
    ): SuggestResponseDto

    @GET("api/v1/search/trending")
    suspend fun trending(
        @Query("limit") limit: Int = 12,
    ): TrendingResponseDto
}
