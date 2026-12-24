package com.shieldstream.tv.ambient

import android.service.dreams.DreamService
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.shieldstream.tv.home.AmbientScreen
import com.shieldstream.tv.home.AmbientSlides
import com.shieldstream.tv.ui.theme.ShieldStreamTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** El mismo salvapantallas para el sistema: se elige en los ajustes de la tele (Salvapantallas → Bambi). */
@AndroidEntryPoint
class BambiDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {

    @Inject
    lateinit var slides: AmbientSlides

    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@BambiDream)
            setViewTreeSavedStateRegistryOwner(this@BambiDream)
            setContent { ShieldStreamTheme { AmbientScreen(slides) } }
        }
        window.decorView.setViewTreeLifecycleOwner(this)
        window.decorView.setViewTreeSavedStateRegistryOwner(this)
        setContentView(view)
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDetachedFromWindow() {
        registry.currentState = Lifecycle.State.CREATED
        super.onDetachedFromWindow()
    }

    override fun onDestroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }
}
