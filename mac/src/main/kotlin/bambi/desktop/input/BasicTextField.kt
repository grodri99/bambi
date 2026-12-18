package bambi.desktop.input

import androidx.compose.foundation.text.BasicTextField as FoundationTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle

/**
 * Igual que el de Foundation, pero avisa a [InputMode] de que hay un campo de texto con el foco
 * (Esc y las flechas dentro del campo no deben cambiar de pantalla). El staging cambia el import de los originales.
 */
@Composable
fun BasicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = TextStyle.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    cursorBrush: Brush = SolidColor(androidx.compose.ui.graphics.Color.Black),
    decorationBox: @Composable (innerTextField: @Composable () -> Unit) -> Unit = @Composable { innerTextField -> innerTextField() },
) {
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(focused) {
        val hadFocus = focused
        if (hadFocus) InputMode.textFocus++
        onDispose { if (hadFocus) InputMode.textFocus-- }
    }
    FoundationTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.onFocusChanged { focused = it.hasFocus },
        enabled = enabled,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        cursorBrush = cursorBrush,
        decorationBox = decorationBox,
    )
}
