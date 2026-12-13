package dev.nullsect0r.blindspot.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import dev.nullsect0r.blindspot.R
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.nullsect0r.blindspot.ui.theme.LocalMotion
import dev.nullsect0r.blindspot.ui.theme.Tokens
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The bottom sheet with three detents (minimised / peek / full), a spring between them, a drag
 * handle that TalkBack can operate (custom actions), and a flat house-style top edge.
 */
@Composable
fun DetentSheet(
    detent: Sheet,
    onDetent: (Sheet) -> Unit,
    peekHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val full = constraints.maxHeight.toFloat()
        val minH = with(d) { 72.dp.toPx() }
        val peekH = with(d) { peekHeight.toPx() }.coerceAtMost(full * 0.6f)
        val fullH = full * 0.88f
        fun offsetFor(s: Sheet) = full - when (s) { Sheet.MIN -> minH; Sheet.PEEK -> peekH; Sheet.FULL -> fullH }
        val y = remember { Animatable(offsetFor(detent)) }
        val scope = rememberCoroutineScope()
        val reduced = LocalMotion.current.reduced
        LaunchedEffect(detent, peekH, full) {
            if (reduced) y.snapTo(offsetFor(detent)) else y.animateTo(offsetFor(detent), spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
        }
        val drag = rememberDraggableState { delta -> scope.launch { y.snapTo((y.value + delta).coerceIn(offsetFor(Sheet.FULL), offsetFor(Sheet.MIN))) } }
        Column(
            Modifier
                .offset { IntOffset(0, y.value.roundToInt()) }
                .fillMaxWidth()
                .height(with(d) { (full - y.value).coerceAtLeast(minH).toDp() })
                .background(Tokens.ink)
                .border(1.dp, Tokens.line)
                .draggable(drag, Orientation.Vertical, onDragStopped = { v ->
                    val target = when {
                        v < -1200 -> if (y.value > offsetFor(Sheet.PEEK)) Sheet.PEEK else Sheet.FULL
                        v > 1200 -> if (y.value < offsetFor(Sheet.PEEK)) Sheet.PEEK else Sheet.MIN
                        else -> Sheet.entries.minBy { abs(offsetFor(it) - y.value) }
                    }
                    if (target == detent) scope.launch { y.animateTo(offsetFor(target), spring(dampingRatio = 0.9f)) }
                    onDetent(target)
                }),
        ) {
            val sheetCd = stringResource(R.string.sheet_cd, stringResource(when (detent) { Sheet.MIN -> R.string.sheet_state_min; Sheet.PEEK -> R.string.sheet_state_peek; Sheet.FULL -> R.string.sheet_state_full }))
            val expand = stringResource(R.string.sheet_expand)
            val collapse = stringResource(R.string.sheet_collapse)
            Box(
                Modifier.fillMaxWidth().height(24.dp).semantics {
                    contentDescription = sheetCd
                    customActions = listOf(
                        CustomAccessibilityAction(expand) { onDetent(if (detent == Sheet.MIN) Sheet.PEEK else Sheet.FULL); true },
                        CustomAccessibilityAction(collapse) { onDetent(if (detent == Sheet.FULL) Sheet.PEEK else Sheet.MIN); true },
                    )
                },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(40.dp, 3.dp).background(Tokens.lineStrong)) }
            content()
        }
    }
}

