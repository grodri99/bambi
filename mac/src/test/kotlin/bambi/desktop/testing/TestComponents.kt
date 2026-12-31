package bambi.desktop.testing

import bambi.desktop.di.DesktopGraph
import bambi.desktop.di.DesktopModule
import com.shieldstream.tv.data.di.DataModule
import com.shieldstream.tv.data.di.UseCaseModule
import com.shieldstream.tv.settings.nearby.NearbyModule
import com.shieldstream.tv.settings.share.ImageShareModule
import com.shieldstream.tv.strings.StringsModule
import dagger.Component
import javax.inject.Singleton

/** El grafo real con la red caída (para probar el arranque sin conexión). */
@Singleton
@Component(modules = [DataModule::class, UseCaseModule::class, TestNetworkModule::class, StringsModule::class, DesktopModule::class, NearbyModule::class, ImageShareModule::class])
interface OfflineComponent : DesktopGraph
