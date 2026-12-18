package bambi.desktop.di

import android.content.Context
import bambi.desktop.replace.DownloadsRepositoryDesktop
import bambi.desktop.secrets.SecretStore
import com.shieldstream.tv.domain.AppVersion
import com.shieldstream.tv.domain.DownloadsRepository
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.TraktCredentials
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Properties
import javax.inject.Singleton

/** Lo que en Android pone el módulo `app` (AppModule, DownloadsModule), más el llavero y el contexto. */
@Module(subcomponents = [ViewModelComponent::class])
class DesktopModule(
    private val context: Context,
    private val secrets: SecretStore,
    private val credentials: TraktCredentials = TraktCredentials(""),
    private val versionName: String = "dev",
) {
    @Provides @Singleton @ApplicationContext
    fun provideContext(): Context = context

    @Provides @Singleton
    fun provideSecretStore(): SecretStore = secrets

    @Provides @Singleton
    fun provideSelectedContentHolder(): SelectedContentHolder = SelectedContentHolder()

    @Provides @Singleton
    fun provideAppVersion(): AppVersion = AppVersion(name = versionName, isDebug = false, updateRepo = "raulfdeztdo/bambi")

    @Provides @Singleton
    fun provideTraktCredentials(): TraktCredentials = credentials

    @Provides @Singleton
    fun provideDownloads(impl: DownloadsRepositoryDesktop): DownloadsRepository = impl

    companion object {
        /** Lee traktClientId, traktClientSecret y traktRedirectUri de local.properties; sin archivo, sin Trakt. */
        fun traktCredentials(localProperties: File): TraktCredentials {
            val p = Properties()
            if (localProperties.isFile) localProperties.inputStream().use(p::load)
            return TraktCredentials(
                p.getProperty("traktClientId", ""),
                p.getProperty("traktClientSecret", ""),
                p.getProperty("traktRedirectUri", "urn:ietf:wg:oauth:2.0:oob"),
            )
        }
    }
}
