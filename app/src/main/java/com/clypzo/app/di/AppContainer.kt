package com.clypzo.app.di

import android.content.Context
import com.clypzo.app.data.local.AppDatabase
import com.clypzo.app.data.local.PreferencesManager
import com.clypzo.app.data.remote.ApiService
import com.clypzo.app.data.remote.NetworkClient
import com.clypzo.app.data.repository.MediaRepository

/**
 * Manual DI container (Phase 1-3 architecture). Guest-only: there is no
 * auth/session dependency because the existing Clypzo API needs no login.
 * Everything is lazy so app start stays cheap; [MediaRepository] is the
 * single entry point ViewModels should depend on.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }

    val preferencesManager: PreferencesManager by lazy {
        PreferencesManager(appContext)
    }

    /** Retrofit view of the same guest API [com.clypzo.app.data.ApiClient] calls. */
    val apiService: ApiService by lazy { NetworkClient.apiService }

    val mediaRepository: MediaRepository by lazy {
        MediaRepository(
            database = database,
            preferencesManager = preferencesManager,
            apiService = apiService,
        )
    }
}
