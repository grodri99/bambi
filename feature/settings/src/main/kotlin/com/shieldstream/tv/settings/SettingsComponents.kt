package com.shieldstream.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.component.ChoicePanel
import com.shieldstream.tv.ui.component.FocusRow
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.TvSwitch
import com.shieldstream.tv.ui.theme.AppColors

// Piezas comunes de Ajustes: cada ajuste es una fila con su nombre y su valor. Lo que hace se explica abajo del todo,
// solo el de la fila que tiene el foco.

internal val SettingsBackground: Brush get() = AppColors.ScreenGradient

internal val SettingsMuted = Color.White.copy(alpha = 0.6f)

internal val SettingsGreen = Color(0xFF46D369)

internal val SettingsAmber = Color(0xFFF5B83D)

internal val SettingsRed = Color(0xFFFF5A5F)

/** Explicación que se enseña abajo: la del ajuste enfocado. */
@Stable
internal class SettingsHelp {
    var text by mutableStateOf("")
}

internal val LocalSettingsHelp = staticCompositionLocalOf { SettingsHelp() }

/** Sitio de una fila en su sección: quién le da el foco y a quién avisa cuando lo tiene. */
internal class RowSlot(val requester: FocusRequester, val onFocus: () -> Unit)

internal val LocalRowSlot = compositionLocalOf<RowSlot?> { null }

/** Título de un grupo de filas dentro de una sección. */
@Composable
internal fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = SettingsMuted,
        modifier = modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
internal fun SettingRow(
    title: String,
    help: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** No se puede tocar ahora mismo: se ve apagado, pero se puede leer por qué. */
    dimmed: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.(ink: Color, focused: Boolean) -> Unit,
) {
    val pane = LocalSettingsHelp.current
    val slot = LocalRowSlot.current
    var focused by remember { mutableStateOf(false) }
    // La explicación puede cambiar con el foco puesto (al tocar el propio ajuste).
    LaunchedEffect(focused, help) { if (focused) pane.text = help }
    FocusRow(
        onClick = onClick,
        onFocusChange = {
            focused = it
            if (it) slot?.onFocus?.invoke()
        },
        modifier = modifier
            .heightIn(min = 50.dp)
            .then(if (slot != null) Modifier.focusRequester(slot.requester) else Modifier),
    ) { rowInk, rowFocused ->
        val ink = if (dimmed) rowInk.copy(alpha = 0.5f) else rowInk
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Text(
            title,
            color = ink,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(20.dp))
        trailing(ink, rowFocused)
    }
}

/** Sí o no: OK lo cambia. */
@Composable
internal fun SwitchSetting(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SettingRow(title = title, help = help, onClick = { onChange(!checked) }, modifier = modifier) { _, focused ->
        TvSwitch(checked = checked, onLight = focused)
    }
}

/** Algo que se abre: otra pantalla, un panel o una acción. [value] sale a la derecha. */
@Composable
internal fun OpenSetting(
    title: String,
    help: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    dimmed: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    /** Punto de color delante del valor (estado de un servicio). */
    dot: Color? = null,
    chevron: Boolean = true,
) {
    SettingRow(title = title, help = help, onClick = onClick, modifier = modifier, dimmed = dimmed, leading = leading) { ink, _ ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) {
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                Spacer(Modifier.width(8.dp))
            }
            if (value != null) {
                Text(
                    value,
                    color = ink.copy(alpha = ink.alpha * 0.68f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 250.dp),
                )
            }
            if (chevron) {
                Spacer(Modifier.width(8.dp))
                Icon(LineIcons.ChevronRight, contentDescription = null, tint = ink.copy(alpha = ink.alpha * 0.68f), modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Una de varias: OK abre el panel de la derecha con todas y la actual marcada. */
@Composable
internal fun ChoiceSetting(
    title: String,
    help: String,
    choices: List<Choice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    value: String? = choices.getOrNull(selected)?.label,
    keepOpen: Boolean = false,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    OpenSetting(title = title, help = help, value = value, onClick = { if (enabled) open = true }, modifier = modifier, dimmed = !enabled, chevron = enabled)
    if (open) {
        ChoicePanel(
            title = title,
            // Si la explicación es la de la opción puesta, ya se lee en ella.
            summary = help.takeIf { choices.none { choice -> choice.note == it } },
            choices = choices,
            selected = selected,
            onSelect = { if (it != selected) onSelect(it) },
            onClose = { open = false },
            keepOpen = keepOpen,
        )
    }
}
