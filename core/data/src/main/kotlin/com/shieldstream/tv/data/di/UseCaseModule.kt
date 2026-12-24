package com.shieldstream.tv.data.di

import com.shieldstream.tv.domain.PrioritizeSourcesUseCase
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.ResolveStreamUseCase
import com.shieldstream.tv.strings.ResourceResolveStreamTexts
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.AllDebridAuthRepository
import com.shieldstream.tv.domain.AllDebridRepository
import com.shieldstream.tv.domain.TorrentioLinkResolver
import com.shieldstream.tv.domain.ValidateTokenUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.map
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UseCaseModule {

    @Provides
    @Singleton
    fun provideRemoteBridge(): com.shieldstream.tv.domain.RemoteBridge = com.shieldstream.tv.domain.RemoteBridge()

    @Provides
    @Singleton
    fun providePrioritizeSourcesUseCase(): PrioritizeSourcesUseCase = PrioritizeSourcesUseCase()

    @Provides
    @Singleton
    fun provideResolveStreamUseCase(
        repo: RealDebridRepository,
        allDebridTorrents: AllDebridRepository,
        torBox: com.shieldstream.tv.domain.TorBoxRepository,
        torrentio: TorrentioLinkResolver,
        allDebrid: AllDebridAuthRepository,
        settings: SettingsRepository,
        texts: ResourceResolveStreamTexts,
    ): ResolveStreamUseCase = ResolveStreamUseCase(
        repo,
        allDebridTorrents,
        torBox,
        torrentio,
        allDebrid,
        settings.debridService,
        texts,
        backupDebrid = settings.extras.map { extras ->
            com.shieldstream.tv.domain.DebridService.entries.firstOrNull { it.name == extras.backupDebrid }
        },
    )

    @Provides
    @Singleton
    fun provideValidateTokenUseCase(
        realDebrid: RealDebridRepository,
        settings: SettingsRepository,
    ): ValidateTokenUseCase = ValidateTokenUseCase(realDebrid, settings)
}
