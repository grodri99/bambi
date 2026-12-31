package bambi.desktop.di

import bambi.desktop.secrets.SecretStore
import com.shieldstream.tv.data.di.DataModule
import com.shieldstream.tv.data.di.UseCaseModule
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.*
import com.shieldstream.tv.network.di.NetworkModule
import com.shieldstream.tv.settings.nearby.NearbyModule
import com.shieldstream.tv.settings.share.ImageShareModule
import com.shieldstream.tv.strings.StringsModule
import com.shieldstream.tv.strings.Texts
import dagger.Component
import javax.inject.Singleton

@Singleton
@Component(modules = [DataModule::class, UseCaseModule::class, NetworkModule::class, StringsModule::class, DesktopModule::class, NearbyModule::class, ImageShareModule::class])
interface DesktopComponent : DesktopGraph

/** Lo que las pantallas necesitan del grafo; también lo implementa el componente de desarrollo con datos de mentira. */
interface DesktopGraph {
    fun viewModels(): ViewModelComponent.Factory
    fun allDebridAuth(): AllDebridAuthRepository
    fun allDebrid(): AllDebridRepository
    fun torBox(): TorBoxRepository
    fun debridCache(): DebridCacheRepository
    fun torrentioLinkResolver(): TorrentioLinkResolver
    fun apiKeys(): ApiKeysRepository
    fun settings(): SettingsRepository
    fun remoteBridge(): com.shieldstream.tv.domain.RemoteBridge
    fun realDebrid(): RealDebridRepository
    fun catalog(): CatalogRepository
    fun episodeTracking(): EpisodeTrackingRepository
    fun episodeRelease(): EpisodeReleaseRepository
    fun watchProgress(): WatchProgressRepository
    fun subtitles(): SubtitleRepository
    fun profiles(): ProfileRepository
    fun trakt(): TraktRepository
    fun updates(): UpdateRepository
    fun skipSegments(): SkipSegmentsRepository
    fun myList(): MyListRepository
    fun requests(): RequestRepository
    fun trackMemory(): TrackMemoryRepository
    fun downloads(): DownloadsRepository
    fun nearby(): NearbyTvs
    fun selectedContent(): SelectedContentHolder
    fun prioritizeSources(): PrioritizeSourcesUseCase
    fun resolveStream(): ResolveStreamUseCase
    fun validateToken(): ValidateTokenUseCase
    fun texts(): Texts
    fun tokenStore(): TokenStore
    fun secretStore(): SecretStore
    fun okHttp(): okhttp3.OkHttpClient
}
