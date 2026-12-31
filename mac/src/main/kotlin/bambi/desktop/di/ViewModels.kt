package bambi.desktop.di

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.createSavedStateHandle
import dagger.Binds
import dagger.BindsInstance
import dagger.Module
import dagger.Subcomponent
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import javax.inject.Provider
import kotlin.reflect.KClass
import com.shieldstream.tv.home.SearchViewModel
import com.shieldstream.tv.home.DownloadsViewModel
import com.shieldstream.tv.home.HomeViewModel
import com.shieldstream.tv.home.EpisodeCenterViewModel
import com.shieldstream.tv.home.MyListViewModel
import com.shieldstream.tv.home.CategoryViewModel
import com.shieldstream.tv.home.WhatToWatchViewModel
import com.shieldstream.tv.home.YearReviewViewModel
import com.shieldstream.tv.nearby.NearbyArrivalViewModel
import com.shieldstream.tv.player.PauseInfoViewModel
import com.shieldstream.tv.player.HandoffViewModel
import com.shieldstream.tv.details.PersonViewModel
import com.shieldstream.tv.details.DetailsViewModel
import com.shieldstream.tv.settings.SetupViewModel
import com.shieldstream.tv.settings.SetupGateViewModel
import com.shieldstream.tv.settings.DownloadStorageViewModel
import com.shieldstream.tv.settings.SettingsViewModel
import com.shieldstream.tv.settings.requests.RequestsViewModel
import com.shieldstream.tv.settings.update.UpdateViewModel
import com.shieldstream.tv.settings.transfer.MaintenanceViewModel
import com.shieldstream.tv.details.TraktListsViewModel
import com.shieldstream.tv.settings.AddonsViewModel
import com.shieldstream.tv.settings.AllDebridConnectViewModel
import com.shieldstream.tv.settings.profiles.TraktConnectViewModel
import com.shieldstream.tv.settings.profiles.ProfileEditViewModel
import com.shieldstream.tv.settings.profiles.ProfilesViewModel
import com.shieldstream.tv.settings.phoneconfig.PhoneConfigViewModel

/** Todos los ViewModel de las pantallas originales (los de @HiltViewModel que copia `stageCore`). */
@Module
abstract class ViewModelsModule {
    @Binds @IntoMap @ClassKey(SearchViewModel::class)
    abstract fun searchViewModel(vm: SearchViewModel): ViewModel

    @Binds @IntoMap @ClassKey(DownloadsViewModel::class)
    abstract fun downloadsViewModel(vm: DownloadsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(HomeViewModel::class)
    abstract fun homeViewModel(vm: HomeViewModel): ViewModel

    @Binds @IntoMap @ClassKey(EpisodeCenterViewModel::class)
    abstract fun episodeCenterViewModel(vm: EpisodeCenterViewModel): ViewModel

    @Binds @IntoMap @ClassKey(MyListViewModel::class)
    abstract fun myListViewModel(vm: MyListViewModel): ViewModel

    @Binds @IntoMap @ClassKey(CategoryViewModel::class)
    abstract fun categoryViewModel(vm: CategoryViewModel): ViewModel

    @Binds @IntoMap @ClassKey(PersonViewModel::class)
    abstract fun personViewModel(vm: PersonViewModel): ViewModel

    @Binds @IntoMap @ClassKey(DetailsViewModel::class)
    abstract fun detailsViewModel(vm: DetailsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(SetupViewModel::class)
    abstract fun setupViewModel(vm: SetupViewModel): ViewModel

    @Binds @IntoMap @ClassKey(SetupGateViewModel::class)
    abstract fun setupGateViewModel(vm: SetupGateViewModel): ViewModel

    @Binds @IntoMap @ClassKey(DownloadStorageViewModel::class)
    abstract fun downloadStorageViewModel(vm: DownloadStorageViewModel): ViewModel

    @Binds @IntoMap @ClassKey(SettingsViewModel::class)
    abstract fun settingsViewModel(vm: SettingsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(RequestsViewModel::class)
    abstract fun requestsViewModel(vm: RequestsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(UpdateViewModel::class)
    abstract fun updateViewModel(vm: UpdateViewModel): ViewModel

    @Binds @IntoMap @ClassKey(com.shieldstream.tv.settings.ExtrasViewModel::class)
    abstract fun extrasViewModel(vm: com.shieldstream.tv.settings.ExtrasViewModel): ViewModel

    @Binds @IntoMap @ClassKey(com.shieldstream.tv.home.AmbientViewModel::class)
    abstract fun ambientViewModel(vm: com.shieldstream.tv.home.AmbientViewModel): ViewModel

    @Binds @IntoMap @ClassKey(com.shieldstream.tv.settings.remote.PhoneRemoteViewModel::class)
    abstract fun phoneRemoteViewModel(vm: com.shieldstream.tv.settings.remote.PhoneRemoteViewModel): ViewModel

    @Binds @IntoMap @ClassKey(MaintenanceViewModel::class)
    abstract fun maintenanceViewModel(vm: MaintenanceViewModel): ViewModel

    @Binds @IntoMap @ClassKey(TraktListsViewModel::class)
    abstract fun traktListsViewModel(vm: TraktListsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(AddonsViewModel::class)
    abstract fun addonsViewModel(vm: AddonsViewModel): ViewModel

    @Binds @IntoMap @ClassKey(AllDebridConnectViewModel::class)
    abstract fun allDebridConnectViewModel(vm: AllDebridConnectViewModel): ViewModel

    @Binds @IntoMap @ClassKey(TraktConnectViewModel::class)
    abstract fun traktConnectViewModel(vm: TraktConnectViewModel): ViewModel

    @Binds @IntoMap @ClassKey(ProfileEditViewModel::class)
    abstract fun profileEditViewModel(vm: ProfileEditViewModel): ViewModel

    @Binds @IntoMap @ClassKey(ProfilesViewModel::class)
    abstract fun profilesViewModel(vm: ProfilesViewModel): ViewModel

    @Binds @IntoMap @ClassKey(PhoneConfigViewModel::class)
    abstract fun phoneConfigViewModel(vm: PhoneConfigViewModel): ViewModel

    @Binds @IntoMap @ClassKey(WhatToWatchViewModel::class)
    abstract fun whatToWatchViewModel(vm: WhatToWatchViewModel): ViewModel

    @Binds @IntoMap @ClassKey(YearReviewViewModel::class)
    abstract fun yearReviewViewModel(vm: YearReviewViewModel): ViewModel

    @Binds @IntoMap @ClassKey(NearbyArrivalViewModel::class)
    abstract fun nearbyArrivalViewModel(vm: NearbyArrivalViewModel): ViewModel

    @Binds @IntoMap @ClassKey(PauseInfoViewModel::class)
    abstract fun pauseInfoViewModel(vm: PauseInfoViewModel): ViewModel

    @Binds @IntoMap @ClassKey(HandoffViewModel::class)
    abstract fun handoffViewModel(vm: HandoffViewModel): ViewModel
}

/** Hace de ViewModelComponent de Hilt: cada ViewModel recibe el SavedStateHandle de su destino de navegación. */
@Subcomponent(modules = [ViewModelsModule::class, bambi.desktop.player.PlayerModule::class])
interface ViewModelComponent {
    fun providers(): Map<Class<*>, @JvmSuppressWildcards Provider<ViewModel>>

    @Subcomponent.Factory
    interface Factory {
        fun create(@BindsInstance handle: SavedStateHandle): ViewModelComponent
    }
}

val LocalDesktopGraph = staticCompositionLocalOf<DesktopGraph> { error("Falta el grafo de la aplicación") }

private class GraphFactory(private val graph: DesktopGraph) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T {
        val handle = runCatching { extras.createSavedStateHandle() }.getOrElse { SavedStateHandle() }
        val provider = graph.viewModels().create(handle).providers()[modelClass.java]
            ?: error("ViewModel sin registrar: ${modelClass.java.name}")
        @Suppress("UNCHECKED_CAST")
        return provider.get() as T
    }
}

/** Lo que llama `androidx.hilt.navigation.compose.hiltViewModel`. */
@Composable
fun <VM : ViewModel> desktopViewModel(modelClass: Class<VM>, key: String?): VM {
    val graph = LocalDesktopGraph.current
    val owner = checkNotNull(LocalViewModelStoreOwner.current) { "Sin ViewModelStoreOwner" }
    return viewModel(modelClass.kotlin, owner, key, GraphFactory(graph))
}
