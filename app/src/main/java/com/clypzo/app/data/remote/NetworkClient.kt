package com.clypzo.app.data.remote

import com.clypzo.app.data.ApiClient
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Builds the Retrofit stack against the same base URL and timeouts as the
 * existing [ApiClient]. Guest-only: no auth interceptor, no token storage.
 */
object NetworkClient {

    /** Retrofit requires a trailing slash; ApiClient.BASE_URL has none. */
    val baseUrl: String get() = ApiClient.BASE_URL.trimEnd('/') + "/"

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .header("User-Agent", "ClypzoAndroid/1.0")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    val retrofit: Retrofit by lazy { createRetrofit(baseUrl) }

    val apiService: ApiService by lazy { retrofit.create(ApiService::class.java) }

    fun createRetrofit(baseUrl: String): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl.trimEnd('/') + "/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    fun createApiService(baseUrl: String = this.baseUrl): ApiService =
        createRetrofit(baseUrl).create(ApiService::class.java)
}
