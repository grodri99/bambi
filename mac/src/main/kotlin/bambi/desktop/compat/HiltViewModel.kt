package dagger.hilt.android.lifecycle

// Solo marca la clase; los ViewModel se construyen desde di/ViewModels.kt.
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
annotation class HiltViewModel
