package com.shieldstream.tv.data.di

import com.shieldstream.tv.data.repository.AllDebridAuthRepositoryImpl
import com.shieldstream.tv.data.repository.AllDebridRepositoryImpl
import com.shieldstream.tv.data.repository.ApiKeysRepositoryImpl
import com.shieldstream.tv.data.repository.EpisodeReleaseRepositoryImpl
import com.shieldstream.tv.data.repository.EpisodeTrackingRepositoryImpl
import com.shieldstream.tv.data.repository.TorrentioLinkResolverImpl
import com.shieldstream.tv.domain.TorrentioLinkResolver
import com.shieldstream.tv.data.repository.CatalogRepositoryImpl
import com.shieldstream.tv.domain.AllDebridAuthRepository
import com.shieldstream.tv.domain.AllDebridRepository
import com.shieldstream.tv.domain.ApiKeysRepository
import com.shieldstream.tv.domain.EpisodeReleaseRepository
import com.shieldstream.tv.domain.EpisodeTrackingRepository
import com.shieldstream.tv.data.repository.RealDebridRepositoryImpl
import com.shieldstream.tv.data.repository.SettingsRepositoryImpl
import com.shieldstream.tv.data.repository.WatchProgressRepositoryImpl
import com.shieldstream.tv.domain.CatalogRepository
import com.shieldstream.tv.domain.RealDebridRepository
import com.shieldstream.tv.domain.SettingsRepository
import com.shieldstream.tv.domain.SubtitleRepository
import com.shieldstream.tv.data.subtitles.SubtitleRepositoryImpl
import com.shieldstream.tv.domain.WatchProgressRepository
import com.shieldstream.tv.data.repository.ProfileRepositoryImpl
import com.shieldstream.tv.data.repository.TraktRepositoryImpl
import com.shieldstream.tv.domain.ProfileRepository
import com.shieldstream.tv.domain.TraktRepository
import com.shieldstream.tv.data.update.UpdateRepositoryImpl
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.data.skip.IntroDbRepository
import com.shieldstream.tv.domain.SkipSegmentsRepository
import com.shieldstream.tv.data.repository.MyListRepositoryImpl
import com.shieldstream.tv.domain.MyListRepository
import com.shieldstream.tv.domain.RequestRepository
import com.shieldstream.tv.domain.TrackMemoryRepository
import com.shieldstream.tv.data.repository.TrackMemoryRepositoryImpl
import com.shieldstream.tv.data.repository.RequestRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindAllDebridAuthRepository(impl: AllDebridAuthRepositoryImpl): AllDebridAuthRepository

    @Binds
    @Singleton
    abstract fun bindAllDebridRepository(impl: AllDebridRepositoryImpl): AllDebridRepository

    @Binds
    @Singleton
    abstract fun bindTorBoxRepository(impl: com.shieldstream.tv.data.repository.TorBoxRepositoryImpl): com.shieldstream.tv.domain.TorBoxRepository

    @Binds
    @Singleton
    abstract fun bindDebridCacheRepository(impl: com.shieldstream.tv.data.repository.DebridCacheRepositoryImpl): com.shieldstream.tv.domain.DebridCacheRepository

    @Binds
    @Singleton
    abstract fun bindTorrentioLinkResolver(impl: TorrentioLinkResolverImpl): TorrentioLinkResolver

    @Binds
    @Singleton
    abstract fun bindApiKeysRepository(impl: ApiKeysRepositoryImpl): ApiKeysRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindRealDebridRepository(impl: RealDebridRepositoryImpl): RealDebridRepository

    @Binds
    @Singleton
    abstract fun bindCatalogRepository(impl: CatalogRepositoryImpl): CatalogRepository

    @Binds
    @Singleton
    abstract fun bindEpisodeTrackingRepository(impl: EpisodeTrackingRepositoryImpl): EpisodeTrackingRepository

    @Binds
    @Singleton
    abstract fun bindEpisodeReleaseRepository(impl: EpisodeReleaseRepositoryImpl): EpisodeReleaseRepository

    @Binds
    @Singleton
    abstract fun bindWatchProgressRepository(impl: WatchProgressRepositoryImpl): WatchProgressRepository

    @Binds
    @Singleton
    abstract fun bindSubtitleRepository(impl: SubtitleRepositoryImpl): SubtitleRepository

    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun bindTraktRepository(impl: TraktRepositoryImpl): TraktRepository

    @Binds
    @Singleton
    abstract fun bindBackupRepository(impl: com.shieldstream.tv.data.backup.BambiBackup): com.shieldstream.tv.domain.BackupRepository

    @Binds
    @Singleton
    abstract fun bindTraktListsRepository(impl: TraktRepositoryImpl): com.shieldstream.tv.domain.TraktListsRepository

    @Binds
    @Singleton
    abstract fun bindUpdateRepository(impl: UpdateRepositoryImpl): UpdateRepository

    @Binds
    @Singleton
    abstract fun bindSkipSegmentsRepository(impl: IntroDbRepository): SkipSegmentsRepository

    @Binds
    @Singleton
    abstract fun bindMyListRepository(impl: MyListRepositoryImpl): MyListRepository

    @Binds
    @Singleton
    abstract fun bindRequestRepository(impl: RequestRepositoryImpl): RequestRepository

    @Binds
    @Singleton
    abstract fun bindExternalRatingsRepository(impl: com.shieldstream.tv.data.repository.ExternalRatingsRepositoryImpl): com.shieldstream.tv.domain.ExternalRatingsRepository

    @Binds
    @Singleton
    abstract fun bindYearReviewRepository(impl: com.shieldstream.tv.data.repository.YearReviewRepositoryImpl): com.shieldstream.tv.domain.YearReviewRepository

    @Binds
    @Singleton
    abstract fun bindTrackMemoryRepository(impl: TrackMemoryRepositoryImpl): TrackMemoryRepository

}
