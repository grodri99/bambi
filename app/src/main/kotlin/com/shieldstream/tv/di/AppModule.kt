package com.shieldstream.tv.di

import com.shieldstream.tv.BuildConfig
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.TraktCredentials
import com.shieldstream.tv.domain.AppVersion
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSelectedContentHolder(): SelectedContentHolder = SelectedContentHolder()

    @Provides
    @Singleton
    fun provideAppVersion(): AppVersion =
        AppVersion(
            name = BuildConfig.VERSION_NAME,
            // La app móvil no se actualiza sola: el actualizador descargaría el APK de Android TV (otro paquete).
            isDebug = BuildConfig.DEBUG || BuildConfig.APPLICATION_ID.endsWith(".debug") || BuildConfig.MOBILE_UI,
            updateRepo = "grodri99/bambi",
        )

    @Provides
    @Singleton
    fun provideTraktCredentials(): TraktCredentials =
        TraktCredentials(BuildConfig.TRAKT_CLIENT_ID, BuildConfig.TRAKT_CLIENT_SECRET, BuildConfig.TRAKT_REDIRECT_URI)
}
