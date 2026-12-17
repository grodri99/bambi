package com.shieldstream.tv.data.update

import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.domain.UpdateState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** En Mac no hay actualización por APK: el estado es siempre Unsupported. */
@Singleton
class UpdateRepositoryImpl @Inject constructor() : UpdateRepository {
    override val state: StateFlow<UpdateState> = MutableStateFlow<UpdateState>(UpdateState.Unsupported).asStateFlow()
    override val promptDismissed: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override fun check(manual: Boolean) = Unit
    override fun downloadAndInstall() = Unit
    override fun dismissPrompt() = Unit
}
