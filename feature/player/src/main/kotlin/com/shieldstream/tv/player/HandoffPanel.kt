package com.shieldstream.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shieldstream.tv.domain.NearbyTv
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.localizedStringResource
import com.shieldstream.tv.ui.component.AppIcons
import com.shieldstream.tv.ui.component.Choice
import com.shieldstream.tv.ui.component.ChoicePanel
import com.shieldstream.tv.ui.component.FocusRow
import com.shieldstream.tv.ui.component.SidePanel
import com.shieldstream.tv.ui.component.requestFocusWithRetry
import com.shieldstream.tv.ui.theme.AppColors
import kotlinx.coroutines.delay

/** «Pasar a otra tele»: las de casa que tienen Bambi abierta, o dejarlo esperando a que se abra en alguna. */
@Composable
internal fun HandoffPanel(viewModel: HandoffViewModel, snapshot: () -> PlaybackSnapshot?, onClose: () -> Unit, onDone: () -> Unit) {
    val tvs by viewModel.tvs.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ownName by viewModel.ownName.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        viewModel.look()
        onDispose { viewModel.stopLooking() }
    }
    SidePanel(
        title = localizedStringResource(StringsR.string.handoff_title),
        summary = localizedStringResource(StringsR.string.handoff_summary),
        width = 440.dp,
        onClose = onClose,
    ) {
        val done = state as? HandoffState.Done
        if (done != null) {
            HandoffDone(done.tvName)
            return@SidePanel
        }
        // El foco empieza en lo que haya y se va a la primera tele en cuanto sale, salvo que ya se haya tocado el mando.
        val firstTv = remember { FocusRequester() }
        val fallback = remember { FocusRequester() }
        var touched by remember { mutableStateOf(false) }
        val ready = tvs.firstOrNull { it.state == NearbyTv.State.FREE }?.id
        LaunchedEffect(Unit) { fallback.requestFocusWithRetry() }
        LaunchedEffect(ready) { if (ready != null && !touched) firstTv.requestFocusWithRetry() }
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.onPreviewKeyEvent {
                touched = true
                false
            },
        ) {
            if (tvs.isEmpty()) Searching()
            tvs.forEach { tv ->
                val refused = (state as? HandoffState.Refused)?.takeIf { it.tvId == tv.id }
                HandoffRow(
                    icon = AppIcons.Tv,
                    title = tv.name,
                    note = when {
                        refused != null && !refused.busy -> localizedStringResource(StringsR.string.handoff_failed)
                        refused != null || tv.state == NearbyTv.State.WATCHING -> localizedStringResource(StringsR.string.handoff_tv_watching)
                        tv.state == NearbyTv.State.KIDS -> localizedStringResource(StringsR.string.handoff_tv_kids)
                        tv.state == NearbyTv.State.OTHER_ACCOUNT -> localizedStringResource(StringsR.string.handoff_tv_other)
                        else -> localizedStringResource(StringsR.string.handoff_tv_ready)
                    },
                    busy = (state as? HandoffState.Sending)?.tvId == tv.id,
                    dimmed = tv.state != NearbyTv.State.FREE,
                    modifier = if (tv.id == ready) Modifier.focusRequester(firstTv) else Modifier,
                ) { if (tv.state == NearbyTv.State.FREE) snapshot()?.let { viewModel.send(tv, it, onDone) } }
            }
            Spacer(Modifier.height(10.dp))
            HandoffRow(
                icon = AppIcons.Pause,
                title = localizedStringResource(StringsR.string.handoff_wait),
                note = localizedStringResource(StringsR.string.handoff_wait_summary),
                modifier = Modifier.focusRequester(fallback),
            ) { snapshot()?.let { viewModel.leaveWaiting(it, onDone) } }
            HandoffRow(
                icon = AppIcons.Edit,
                title = localizedStringResource(StringsR.string.handoff_this_tv, ownName),
                note = localizedStringResource(StringsR.string.handoff_rename),
            ) { naming = true }
        }
    }
    if (naming) {
        val names = localizedStringResource(StringsR.string.handoff_tv_names).split('|')
        ChoicePanel(
            title = localizedStringResource(StringsR.string.settings_tv_name),
            summary = localizedStringResource(StringsR.string.settings_tv_name_summary),
            choices = names.map { Choice(it) },
            selected = names.indexOf(ownName),
            onSelect = { viewModel.rename(names[it]) },
            onClose = { naming = false },
        )
    }
}

@Composable
private fun Searching() {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LONG_SEARCH_MS)
        long = true
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
        CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            text = localizedStringResource(if (long) StringsR.string.handoff_none else StringsR.string.handoff_searching),
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 14.sp,
            lineHeight = 19.sp,
        )
    }
}

@Composable
private fun HandoffRow(
    icon: ImageVector,
    title: String,
    note: String,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    dimmed: Boolean = false,
    onClick: () -> Unit,
) {
    FocusRow(onClick = onClick, modifier = modifier) { rowInk, _ ->
        val ink = if (dimmed) rowInk.copy(alpha = 0.55f) else rowInk
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = ink,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(note, color = ink.copy(alpha = ink.alpha * 0.66f), fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (busy) {
            Spacer(Modifier.width(12.dp))
            CircularProgressIndicator(color = ink, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ColumnScope.HandoffDone(tvName: String?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 90.dp),
    ) {
        Box(Modifier.size(72.dp).background(AppColors.Accent, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (tvName != null) AppIcons.Check else AppIcons.Pause, contentDescription = null, tint = AppColors.OnAccent, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = if (tvName != null) localizedStringResource(StringsR.string.handoff_done, tvName) else localizedStringResource(StringsR.string.handoff_done_waiting),
            color = Color.White,
            fontSize = 19.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = localizedStringResource(if (tvName != null) StringsR.string.handoff_done_summary else StringsR.string.handoff_wait_summary),
            color = Color.White.copy(alpha = 0.66f),
            fontSize = 14.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
    }
}

private const val LONG_SEARCH_MS = 6_000L
