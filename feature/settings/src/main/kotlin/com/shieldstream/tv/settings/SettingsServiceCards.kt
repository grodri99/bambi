package com.shieldstream.tv.settings

import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.strings.keyNameResource
import com.shieldstream.tv.strings.titleResource
import com.shieldstream.tv.strings.usedForResource
import com.shieldstream.tv.strings.whereToGetResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.domain.ApiService
import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.component.TvButton
import com.shieldstream.tv.ui.component.onBackKey
import com.shieldstream.tv.ui.theme.DisplayFont

// Ajustes → Cuentas y claves: cada servicio, debrid activo, configuración desde el móvil y editor de claves.

/** Cuenta o clave de un servicio: a la derecha cómo está; para qué sirve y el detalle, abajo. */
@Composable
internal fun ServiceSetting(ui: ServiceUi, onClick: () -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    val (color, status) = when (val s = ui.status) {
        ServiceStatus.Missing -> (if (ui.service.required || ui.service.isDebrid) SettingsAmber else null) to
            localizedStringResource(StringsR.string.settings_not_set_up)
        ServiceStatus.Checking -> null to localizedStringResource(StringsR.string.settings_checking)
        is ServiceStatus.Ok -> (if (s.warning) SettingsAmber else SettingsGreen) to
            localizedStringResource(StringsR.string.settings_connected)
        is ServiceStatus.Bad -> SettingsRed to s.message
    }
    OpenSetting(
        title = localizedStringResource(ui.service.titleResource),
        help = listOfNotNull(
            // Un error, la cuenta o hasta cuándo es premium no caben en la fila: enteros, lo primero.
            when (val s = ui.status) {
                is ServiceStatus.Bad -> s.message
                is ServiceStatus.Ok -> s.detail
                else -> null
            },
            localizedStringResource(ui.service.usedForResource).takeIf { note == null || !ui.service.isDebrid },
            note,
            ui.maskedKey,
        ).joinToString("\n"),
        value = if (ui.status is ServiceStatus.Bad) localizedStringResource(StringsR.string.settings_service_failing) else status,
        dot = color,
        onClick = onClick,
        modifier = modifier,
        leading = { ServiceLogo(ui.service, size = 30.dp) },
    )
}

@Composable
private fun ServiceLogo(service: ApiService, size: Dp = 52.dp) {
    val (initials, color) = when (service) {
        ApiService.REAL_DEBRID -> "RD" to Color(0xFF6DB33F)
        ApiService.TORBOX -> "TB" to Color(0xFF7C5CFF)
        ApiService.PREMIUMIZE -> "PM" to Color(0xFFE5533D)
        ApiService.ALLDEBRID -> "AD" to Color(0xFFE9A21B)
        ApiService.DEBRID_LINK -> "DL" to Color(0xFF2F7DE1)
        ApiService.OFFCLOUD -> "OC" to Color(0xFF1FA58E)
        ApiService.TMDB -> "TM" to Color(0xFF01B4E4)
        ApiService.OPENSUBTITLES -> "OS" to Color(0xFF3A8DDE)
        ApiService.SUBDL -> "SD" to Color(0xFFF08A24)
        ApiService.MDBLIST -> "MD" to Color(0xFF4C8DF6)
        ApiService.AIOSTREAMS -> "+" to Color(0xFF8E5CF7)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).background(color, CircleShape),
    ) {
        Text(initials, fontFamily = DisplayFont, fontSize = (size.value * 0.46f).sp, color = Color.White)
    }
}

@Composable
internal fun PhoneConfigSetting(onClick: () -> Unit) = OpenSetting(
    title = localizedStringResource(StringsR.string.settings_configure_from_phone),
    help = localizedStringResource(StringsR.string.settings_phone_config_card_body),
    onClick = onClick,
)

@Composable
internal fun SetupGuideSetting(onClick: () -> Unit) = OpenSetting(
    title = localizedStringResource(StringsR.string.settings_setup_guide),
    help = localizedStringResource(StringsR.string.settings_repeat_the_first_run_setup_step_by),
    onClick = onClick,
)

/** Servicio debrid en uso: Real-Debrid, TorBox, Premiumize, AllDebrid, Debrid-Link u Offcloud. */
@Composable
internal fun DebridSetting(active: DebridService, onChange: (DebridService) -> Unit, modifier: Modifier = Modifier) {
    val all = DebridService.entries
    ChoiceSetting(
        title = localizedStringResource(StringsR.string.settings_service_in_use),
        help = if (active.viaTorrentio) {
            localizedStringResource(StringsR.string.settings_sources_and_links_through_torrentio)
        } else {
            localizedStringResource(StringsR.string.settings_direct_connection_to_real_debrid)
        },
        choices = all.map { Choice(it.title) },
        selected = all.indexOf(active),
        onSelect = { onChange(all[it]) },
        modifier = modifier,
    )
}

@Composable
internal fun KeyEditorDialog(
    editor: KeyEditor,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
    onAllDebridConnected: () -> Unit,
) {
    var input by rememberSaveable(editor.service) { mutableStateOf("") }
    val fieldRequester = remember { FocusRequester() }
    val saveRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var fieldFocused by remember { mutableStateOf(false) }
    LaunchedEffect(editor.service) {
        withFrameNanos { }
        runCatching { fieldRequester.requestFocus() }
    }
    LaunchedEffect(editor.busy, editor.error) {
        if (!editor.busy && editor.error != null) {
            withFrameNanos { }
            runCatching { saveRequester.requestFocus() }
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .onBackKey(enabled = true) { onClose() },
    ) {
        Column(
            Modifier
                .width(if (editor.service == ApiService.ALLDEBRID) 1040.dp else 720.dp)
                .background(AppColors.Surface, AppShapes.Dialog)
                .border(1.dp, Color.White.copy(alpha = 0.1f), AppShapes.Dialog)
                .padding(36.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ServiceLogo(editor.service)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        localizedStringResource(editor.service.titleResource),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Text(
                        if (editor.service == ApiService.ALLDEBRID) {
                            localizedStringResource(StringsR.string.settings_alldebrid_qr_or_manual)
                        } else {
                            localizedStringResource(
                                StringsR.string.settings_get_key_at,
                                localizedStringResource(editor.service.keyNameResource),
                                localizedStringResource(editor.service.whereToGetResource),
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SettingsMuted,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
            BasicTextField(
                value = input,
                onValueChange = { input = it.replace("\n", "") },
                singleLine = true,
                enabled = !editor.busy,
                textStyle = TextStyle(color = Color.White, fontSize = 20.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    onSave(input)
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldRequester)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        when (event.key) {
                            Key.DirectionCenter, Key.Enter -> {
                                if (event.type == KeyEventType.KeyUp) keyboard?.show()
                                true
                            }
                            Key.DirectionDown -> {
                                if (event.type == KeyEventType.KeyDown) runCatching { saveRequester.requestFocus() }
                                true
                            }
                            else -> false
                        }
                    },
                decorationBox = { field ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(AppColors.Inset, AppShapes.Field)
                            .border(
                                width = if (fieldFocused) 2.dp else 1.dp,
                                color = if (fieldFocused) Color.White else Color.White.copy(alpha = 0.2f),
                                shape = AppShapes.Field,
                            )
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                    ) {
                        if (input.isEmpty()) {
                            Text(
                                if (fieldFocused) localizedStringResource(StringsR.string.settings_press_ok_to_type_the_new_key) else localizedStringResource(StringsR.string.settings_new_key),
                                fontSize = 18.sp,
                                color = Color.White.copy(alpha = 0.35f),
                            )
                        }
                        field()
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    editor.busy -> localizedStringResource(StringsR.string.settings_checking_with_service, localizedStringResource(editor.service.titleResource))
                    editor.error != null -> editor.error
                    else -> localizedStringResource(StringsR.string.settings_key_checked_before_saving, localizedStringResource(editor.service.titleResource))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    editor.busy -> SettingsMuted
                    editor.error != null -> SettingsRed
                    else -> SettingsMuted
                },
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    text = localizedStringResource(StringsR.string.settings_check_and_save),
                    onClick = { onSave(input) },
                    enabled = !editor.busy,
                    modifier = Modifier.focusRequester(saveRequester),
                )
                if (!editor.service.required && editor.hasKey) {
                    TvButton(text = localizedStringResource(StringsR.string.settings_remove_key), onClick = onRemove, enabled = !editor.busy)
                }
                TvButton(text = localizedStringResource(StringsR.string.settings_cancel), onClick = onClose, enabled = !editor.busy)
            }
                }
                if (editor.service == ApiService.ALLDEBRID) {
                    Spacer(Modifier.width(24.dp))
                    AllDebridQrPanel(onConnected = onAllDebridConnected)
                }
            }
        }
    }
}
