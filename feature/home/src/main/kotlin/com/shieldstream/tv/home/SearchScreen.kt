package com.shieldstream.tv.home

import androidx.compose.runtime.rememberCoroutineScope
import com.shieldstream.tv.ui.component.GridCard
import com.shieldstream.tv.ui.component.GridCardGap
import com.shieldstream.tv.ui.component.GridCardWidth
import com.shieldstream.tv.ui.component.GridRowGap
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.ActionMenuDialog
import com.shieldstream.tv.ui.component.ActionMenuItem
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.LineIcons
import com.shieldstream.tv.ui.component.tvClickable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val KEYS = "abcdefghijklmnopqrstuvwxyz1234567890"
private const val KEY_COLUMNS = 6

private val QWERTY_ROWS = listOf("1234567890", "qwertyuiop", "asdfghjklñ", "zxcvbnm")

@Composable
fun SearchScreen(
    onItemClick: (CatalogItem) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    var lockedPick by remember { mutableStateOf<CatalogItem?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3_500)
            viewModel.consumeNotice()
        }
    }
    val recent by viewModel.recentSearches.collectAsStateWithLifecycle()
    val qwerty by viewModel.qwerty.collectAsStateWithLifecycle()

    val firstKey = remember { FocusRequester() }
    val layoutKey = remember { FocusRequester() }
    val micKey = remember { FocusRequester() }
    val cardRequester = remember { FocusRequester() }
    var lastCardKey by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val backOnCard = lastCardKey != null && run {
            repeat(4) {
                if (runCatching { cardRequester.requestFocus() }.isSuccess) return@run true
                delay(60)
            }
            false
        }
        if (!backOnCard) runCatching { firstKey.requestFocus() }
    }

    val keyboard = LocalSoftwareKeyboardController.current
    val fieldRequester = remember { FocusRequester() }
    var systemKeyboard by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    LaunchedEffect(query, systemKeyboard) {
        if (!systemKeyboard && field.text != query) field = TextFieldValue(query, TextRange(query.length))
    }
    LaunchedEffect(systemKeyboard) {
        if (systemKeyboard) {
            withFrameNanos { }
            runCatching { fieldRequester.requestFocus() }
            keyboard?.show()
        }
    }
    fun closeSystemKeyboard() {
        keyboard?.hide()
        systemKeyboard = false
        runCatching { layoutKey.requestFocus() }
    }

    // Búsqueda por voz (RecognizerIntent). Si no hay reconocedor, el teclado sigue funcionando igual.
    val context = LocalContext.current
    val voiceSearchAvailable = remember(context) {
        isVoiceSearchAvailable(context.packageManager) || SpeechRecognizer.isRecognitionAvailable(context)
    }
    val voicePrompt = localizedStringResource(StringsR.string.home_voice_search)
    val speechRecognition = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        spokenQuery(result.resultCode, result.data)?.let { spoken ->
            field = TextFieldValue(spoken, TextRange(spoken.length))
            viewModel.setQuery(spoken)
        }
    }
    fun launchSystemVoice() {
        runCatching { speechRecognition.launch(speechRecognizerIntent(voicePrompt)) }
    }
    // Voz dentro de Bambi: el reconocedor del sistema escucha y lo dicho va apareciendo en el campo de búsqueda,
    // sin abrir la pantalla de voz de Google. Si el sistema no ofrece reconocedor, se usa esa pantalla.
    var listening by remember { mutableStateOf(false) }
    val recognizer = remember(context) { inAppRecognizer(context) }
    DisposableEffect(recognizer) { onDispose { runCatching { recognizer?.destroy() } } }
    fun showSpoken(text: String) {
        field = TextFieldValue(text, TextRange(text.length))
        viewModel.setQuery(text)
    }
    fun launchRecognizer() {
        val inApp = recognizer ?: return launchSystemVoice()
        if (listening) {
            runCatching { inApp.cancel() }
            listening = false
            return
        }
        inApp.setRecognitionListener(
            VoiceListener(
                onListening = { listening = it },
                onText = { text -> showSpoken(text) },
            ),
        )
        listening = runCatching { inApp.startListening(speechRecognizerIntent(voicePrompt, partialResults = true)) }.isSuccess
    }
    // El reconocedor de Google TV exige que quien lo abre tenga permiso de micrófono: se pide la primera vez.
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchRecognizer()
    }
    fun startVoiceSearch() {
        val granted = context.checkPermission(
            android.Manifest.permission.RECORD_AUDIO, android.os.Process.myPid(), android.os.Process.myUid(),
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) launchRecognizer() else runCatching { micPermission.launch(android.Manifest.permission.RECORD_AUDIO) }
    }

    Row(Modifier.fillMaxSize().background(AppColors.Canvas)) {
        Column(
            Modifier
                .width(if (qwerty) 452.dp else 330.dp)
                .fillMaxHeight()
                .padding(start = ContentStart, top = 20.dp, end = 16.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(AppShapes.Key)
                    .background(AppColors.Key)
                    .then(if (systemKeyboard) Modifier.border(2.dp, Color.White, AppShapes.Key) else Modifier)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(
                        value = field,
                        onValueChange = {
                            field = it
                            viewModel.setQuery(it.text.replace("\n", ""))
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { closeSystemKeyboard() }, onDone = { closeSystemKeyboard() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldRequester)
                            .focusProperties { canFocus = systemKeyboard }
                            .onPreviewKeyEvent { event ->
                                val exit = event.key == Key.DirectionDown || event.key == Key.Back || event.key == Key.Escape
                                if (!exit) return@onPreviewKeyEvent false
                                if (event.type == KeyEventType.KeyUp) closeSystemKeyboard()
                                true
                            }
                            .onFocusChanged { if (!it.isFocused && systemKeyboard) systemKeyboard = false },
                    )
                    if (query.isEmpty()) {
                        Text(
                            text = localizedStringResource(if (listening) StringsR.string.home_listening else StringsR.string.home_search),
                            color = if (listening) AppColors.Accent else Color.White.copy(alpha = 0.45f),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (voiceSearchAvailable) {
                    Spacer(Modifier.width(8.dp))
                    KeyButton(width = 42.dp, onClick = ::startVoiceSearch, modifier = Modifier.focusRequester(micKey)) {
                        Icon(
                            AppIcons.Mic,
                            contentDescription = localizedStringResource(StringsR.string.home_voice_search),
                            tint = if (listening) AppColors.Accent else it,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            OnScreenKeyboard(
                qwerty = qwerty,
                firstKeyRequester = firstKey,
                layoutKeyRequester = layoutKey,
                micKeyRequester = if (voiceSearchAvailable) micKey else null,
                onChar = viewModel::type,
                onBackspace = viewModel::backspace,
                onClear = viewModel::clear,
                onToggleLayout = viewModel::toggleKeyboardLayout,
                onSystemKeyboard = { systemKeyboard = true },
            )
        }

        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 20.dp)) {
            val header = when (val s = state) {
                SearchUiState.Loading -> localizedStringResource(StringsR.string.home_searching)
                is SearchUiState.Suggestions -> localizedStringResource(StringsR.string.home_most_watched_today)
                is SearchUiState.Results -> localizedStringResource(StringsR.string.home_search_results_for, s.query)
                is SearchUiState.Empty -> localizedStringResource(StringsR.string.home_no_results_for, s.query)
                is SearchUiState.Error -> s.message
            }
            if (state is SearchUiState.Suggestions && recent.isNotEmpty()) {
                Text(
                    text = localizedStringResource(StringsR.string.home_recent_searches),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                )
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.padding(bottom = 18.dp),
                ) {
                    items(recent.size, key = { recent[it] }) { index -> RecentChip(recent[index]) { viewModel.setQuery(recent[index]) } }
                }
            }
            Text(
                text = header,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
            )
            val items = when (val s = state) {
                is SearchUiState.Suggestions -> s.items
                is SearchUiState.Results -> s.items
                else -> emptyList()
            }
            val results = state as? SearchUiState.Results
            val locked = results?.locked.orEmpty()
            val pending = results?.pending.orEmpty()
            notice?.let { message ->
                Text(
                    text = message,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .padding(start = 12.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            LazyVerticalGrid(
                columns = GridCells.FixedSize(GridCardWidth),
                contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(maxOf(GridCardGap, 8.dp)),
                verticalArrangement = Arrangement.spacedBy(GridRowGap),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.key }) { item ->
                    GridCard(
                        item = item,
                        facts = viewModel.cardFacts,
                        onClick = {
                            viewModel.onResultOpened()
                            onItemClick(item)
                        },
                        onFocused = { lastCardKey = item.key },
                        modifier = if (item.key == lastCardKey) Modifier.focusRequester(cardRequester) else Modifier,
                    )
                }
                if (locked.isNotEmpty()) {
                    item(key = "locked_header", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.padding(top = 12.dp)) {
                            Text(
                                localizedStringResource(StringsR.string.home_ask_an_adult),
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                localizedStringResource(StringsR.string.home_ask_an_adult_hint),
                                color = Color.White.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(locked, key = { "locked_" + it.key }) { item ->
                        val asked = item.key in pending
                        GridCard(
                            item = item,
                            facts = viewModel.cardFacts,
                            onClick = { if (!asked) lockedPick = item },
                            onFocused = { lastCardKey = "locked_" + item.key },
                            modifier = if ("locked_" + item.key == lastCardKey) Modifier.focusRequester(cardRequester) else Modifier,
                            overlay = { LockedOverlay(asked) },
                        )
                    }
                }
            }
        }
    }

    // Después de la pantalla: antes quedaba dibujada por debajo y no se veía.
    lockedPick?.let { item ->
        val close = {
            lockedPick = null
            scope.launch { cardRequester.requestFocusWithRetry() }
            Unit
        }
        ActionMenuDialog(
            title = item.title,
            onDismiss = close,
            actions = listOf(
                ActionMenuItem(localizedStringResource(StringsR.string.home_cancel), LineIcons.Close, close),
                ActionMenuItem(localizedStringResource(StringsR.string.home_ask_an_adult_action), AppIcons.Lock) {
                    viewModel.requestTitle(item)
                    close()
                },
            ),
        )
    }
}

@Composable
private fun OnScreenKeyboard(
    qwerty: Boolean,
    firstKeyRequester: FocusRequester,
    layoutKeyRequester: FocusRequester,
    micKeyRequester: FocusRequester?,
    onChar: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onToggleLayout: () -> Unit,
    onSystemKeyboard: () -> Unit,
) {
    var toggled by remember { mutableStateOf(false) }
    LaunchedEffect(qwerty) {
        if (toggled) {
            withFrameNanos { }
            runCatching { layoutKeyRequester.requestFocus() }
        }
    }
    val rows = if (qwerty) QWERTY_ROWS else KEYS.chunked(KEY_COLUMNS)
    val keyWidth = if (qwerty) 36.dp else 42.dp
    val fullWidth = if (qwerty) 36.dp * 10 + 4.dp * 9 else 42.dp * 6 + 4.dp * 5
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { rowIndex, rowKeys ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rowKeys.forEachIndexed { colIndex, c ->
                    val mod = Modifier
                        .then(
                            if (rowIndex == 0 && micKeyRequester != null) {
                                Modifier.focusProperties { up = micKeyRequester }
                            } else {
                                Modifier
                            },
                        )
                        .then(if (rowIndex == 0 && colIndex == 0) Modifier.focusRequester(firstKeyRequester) else Modifier)
                    KeyButton(width = keyWidth, onClick = { onChar(c) }, modifier = mod) {
                        Text(c.uppercase(), style = MaterialTheme.typography.titleMedium, color = it)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            KeyButton(width = fullWidth - 42.dp - 88.dp - 8.dp, onClick = { onChar(' ') }) {
                Text(localizedStringResource(StringsR.string.home_space), style = MaterialTheme.typography.bodyMedium, color = it)
            }
            KeyButton(width = 42.dp, onClick = onBackspace) {
                Icon(AppIcons.Backspace, contentDescription = localizedStringResource(StringsR.string.home_clear), tint = it, modifier = Modifier.size(20.dp))
            }
            KeyButton(width = 88.dp, onClick = onClear) {
                Text(localizedStringResource(StringsR.string.home_clear), style = MaterialTheme.typography.bodyMedium, color = it)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            KeyButton(
                width = 88.dp,
                onClick = {
                    toggled = true
                    onToggleLayout()
                },
                modifier = Modifier.focusRequester(layoutKeyRequester),
            ) {
                Text(if (qwerty) "ABC" else "QWERTY", style = MaterialTheme.typography.bodyMedium, color = it)
            }
            KeyButton(width = fullWidth - 88.dp - 4.dp, onClick = onSystemKeyboard) {
                Text(localizedStringResource(StringsR.string.home_system_keyboard), style = MaterialTheme.typography.bodyMedium, color = it, maxLines = 1)
            }
        }
    }
}

@Composable
private fun KeyButton(
    width: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(width)
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(AppShapes.Key)
            .background(if (focused) Color.White else AppColors.Key)
            .then(if (focused) Modifier else Modifier.border(1.dp, AppColors.KeyOutline, AppShapes.Key))
            .tvClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content(if (focused) Color.Black else Color.White)
    }
}

/** Candado sobre la carátula: el título no es infantil; si ya se pidió, lo indica. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LockedOverlay(asked: Boolean) {
    Box(
        Modifier
            .matchParentSize()
            .background(Color.Black.copy(alpha = 0.55f)),
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.align(Alignment.Center).padding(8.dp),
    ) {
        Icon(if (asked) AppIcons.Check else AppIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            text = localizedStringResource(if (asked) StringsR.string.home_requested else StringsR.string.home_locked),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
        )
    }
}

// ---- Búsqueda por voz ----

/** Micrófono: solo si el dispositivo resuelve RecognizerIntent.ACTION_RECOGNIZE_SPEECH. */
fun isVoiceSearchAvailable(packageManager: PackageManager): Boolean =
    queryRecognizerActivities(packageManager, speechRecognizerIntent()).isNotEmpty()

private fun queryRecognizerActivities(packageManager: PackageManager, intent: Intent): List<ResolveInfo> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        packageManager.queryIntentActivities(intent, 0)
    }

/**
 * Intent del sistema de reconocimiento de voz; EXTRA_LANGUAGE_MODEL es obligatorio.
 * [languageTag] pide la transcripción en el idioma de la app, que no tiene por qué ser el de la tele.
 */
fun speechRecognizerIntent(
    prompt: String? = null,
    languageTag: String = Lang.locale.toLanguageTag(),
    partialResults: Boolean = false,
): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        if (!prompt.isNullOrBlank()) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        if (partialResults) putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    }

/** Reconocedor dentro de la app (el de Google en la tele); null si el sistema no tiene uno. */
private fun inAppRecognizer(context: android.content.Context): SpeechRecognizer? =
    if (SpeechRecognizer.isRecognitionAvailable(context)) runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() else null

/** Lo que se va oyendo (resultados parciales) y la frase final van al campo de búsqueda. */
private class VoiceListener(
    private val onListening: (Boolean) -> Unit,
    private val onText: (String) -> Unit,
) : RecognitionListener {
    override fun onReadyForSpeech(params: Bundle?) = onListening(true)
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onError(error: Int) = onListening(false)
    override fun onPartialResults(partialResults: Bundle?) {
        firstText(partialResults)?.let(onText)
    }
    override fun onResults(results: Bundle?) {
        firstText(results)?.let(onText)
        onListening(false)
    }
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    private fun firstText(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }?.trim()
}

/** Texto transcrito (EXTRA_RESULTS, el primero no vacío) -> consulta; cancelado o vacío: null, no se toca la búsqueda. */
fun spokenQuery(resultCode: Int, data: Intent?): String? {
    if (resultCode != Activity.RESULT_OK) return null
    return data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        ?.firstOrNull { it.isNotBlank() }
        ?.trim()
}

@Composable
private fun RecentChip(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        text = text,
        color = if (focused) Color.Black else Color.White,
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(AppShapes.Pill)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}
