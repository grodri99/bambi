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
    private val updateRepo: String = "grodri99/bambi",
) {
    @Provides @Singleton @ApplicationContext
    fun provideContext(): Context = context

    @Provides @Singleton
    fun provideSecretStore(): SecretStore = secrets

    @Provides @Singleton
    fun provideSelectedContentHolder(): SelectedContentHolder = SelectedContentHolder()

    @Provides @Singleton
    fun provideAppVersion(): AppVersion = AppVersion(name = versionName, isDebug = false, updateRepo = updateRepo)

    @Provides @Singleton
    fun provideTraktCredentials(): TraktCredentials = credentials

    @Provides @Singleton
    fun provideDownloads(impl: DownloadsRepositoryDesktop): DownloadsRepository = impl

    companion object {
        /**
         * La app de Trakt: la propia de local.properties si tiene traktClientId; si no, la que trae la versión publicada
         * (como el APK de la tele). Sin ninguna, Trakt no está disponible.
         */
        fun traktCredentials(localProperties: File, built: Properties = Properties()): TraktCredentials {
            val own = Properties()
            if (localProperties.isFile) localProperties.inputStream().use(own::load)
            val p = if (own.getProperty("traktClientId").isNullOrBlank()) built else own
            fun get(key: String, default: String = "") = p.getProperty(key)?.trim().orEmpty().ifEmpty { default }
            return TraktCredentials(get("traktClientId"), get("traktClientSecret"), get("traktRedirectUri", "urn:ietf:wg:oauth:2.0:oob"))
        }
    }
}
