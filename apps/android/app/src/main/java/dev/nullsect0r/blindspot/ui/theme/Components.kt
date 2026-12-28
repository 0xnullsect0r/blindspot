package dev.nullsect0r.blindspot.ui.theme

import androidx.compose.ui.res.stringResource
import dev.nullsect0r.blindspot.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val T = Tokens

/** The focus ring: 2 dp accent-bright outline (MASTER.md). */
fun Modifier.focusRing(focused: Boolean) = if (focused) this.border(2.dp, T.accentBright) else this

enum class ButtonKind { PRIMARY, SECONDARY, GHOST, DANGER }

/** Flat 48 dp button: primary is filled accent with ink text; secondary is outlined bone. */
@Composable
fun BsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** Tighter sides for buttons sharing a row (long translations). */
    dense: Boolean = false,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val (bg, fg, border) = when (kind) {
        ButtonKind.PRIMARY -> Triple(if (pressed) T.accentBright else T.accent, T.ink, if (pressed) T.accentBright else T.accent)
        ButtonKind.SECONDARY -> Triple(if (pressed) T.ink3 else Color.Transparent, T.bone, T.edge)
        ButtonKind.GHOST -> Triple(if (pressed) T.ink3 else Color.Transparent, T.accentBright, Color.Transparent)
        ButtonKind.DANGER -> Triple(if (pressed) T.ink3 else Color.Transparent, T.danger, T.danger)
    }
    Row(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .background(if (enabled) bg else Color.Transparent)
            .border(1.dp, if (enabled) border else T.line)
            .focusRing(focused)
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (dense) 8.dp else 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) fg else T.muted)
            Spacer(Modifier.width(if (dense) 6.dp else 8.dp))
        }
        Text(text.uppercase(), style = Type.control, color = if (enabled) fg else T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A square 48 dp icon button with a spoken label (never icon-only for TalkBack). */
@Composable
fun BsIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = T.bone, filled: Boolean = true, active: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    Box(
        modifier
            .size(48.dp)
            .background(if (pressed) T.ink3 else if (filled) T.ink2 else Color.Transparent)
            .border(1.dp, if (active) T.accentBright else if (filled) T.line else Color.Transparent)
            .focusRing(focused)
            .clickable(src, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(22.dp), tint = if (active) T.accentBright else tint) }
}

/** `— LABEL —————` : a section's label on a rule. */
@Composable
fun LabelRule(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Text("— " + text.uppercase(), style = Type.label, color = T.label)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(T.line))
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = T.label) =
    Text(text.uppercase(), style = Type.label, color = color, modifier = modifier)

/** Thin rule. */
@Composable
fun Rule(modifier: Modifier = Modifier, color: Color = T.line) = Box(modifier.fillMaxWidth().height(1.dp).background(color))

/** Raised panel: ink-2 with a 1 dp line border. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), border: Color = T.line, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.background(T.ink2).border(1.dp, border).padding(padding), content = content)
}

/** A bordered status chip: a mono label, an optional icon. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = T.paper, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .background(T.ink2)
            .border(1.dp, T.line)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 32.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(14.dp), tint = color); Spacer(Modifier.width(6.dp)) }
        Text(text.uppercase(), style = Type.label, color = color, maxLines = 1)
    }
}

/** Numbered row (`01`, `02`…) instead of a card grid. */
@Composable
fun NumberedRow(n: Int, title: String, body: String?, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text("%02d".format(n), style = Type.num(14.sp), color = T.label, modifier = Modifier.width(36.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.h3, color = T.bone)
                if (body != null) Text(body, style = Type.small, color = T.paper)
            }
            if (trailing != null) trailing()
        }
        Rule()
    }
}

/** A row for settings and lists: title, optional subtitle, trailing content, whole row clickable. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = T.paper,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = iconTint); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyStrong, color = T.bone)
            if (subtitle != null) Text(subtitle, style = Type.small, color = T.paper)
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

/** Flat square switch: a 44×24 track, accent when on, with a word so state is never colour alone. */
@Composable
fun BsSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Text(stringResource(if (checked) R.string.common_on else R.string.common_off).uppercase(java.util.Locale.getDefault()), style = Type.label, color = if (checked) T.accentBright else T.label)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(44.dp, 24.dp).background(if (checked) T.accent else T.ink).border(1.dp, if (checked) T.accent else T.lineStrong).padding(3.dp)) {
            Box(Modifier.size(18.dp).align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).background(if (checked) T.ink else T.paper))
        }
    }
}

/** A setting with a switch; the whole row toggles and TalkBack reads it as a switch. */
@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, icon: ImageVector? = null) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = T.paper); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyStrong, color = T.bone)
            if (subtitle != null) Text(subtitle, style = Type.small, color = T.paper)
        }
        Spacer(Modifier.width(12.dp))
        BsSwitch(checked)
    }
}

/** Segmented control: square cells, the chosen one filled. */
@Composable
fun <T0> Segmented(options: List<Pair<T0, String>>, selected: T0, onSelect: (T0) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.border(1.dp, T.lineStrong).selectableGroup()) {
        options.forEachIndexed { i, (v, label) ->
            val on = v == selected
            Box(
                Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .background(if (on) T.accent else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(v) }
                    .drawBehind { if (i > 0) drawLine(T.lineStrong, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx()) },
                contentAlignment = Alignment.Center,
            ) { Text(label.uppercase(), style = Type.control, color = if (on) T.ink else T.bone, maxLines = 1) }
        }
    }
}

/** A flat slider in the accent; the value is shown by the caller in mono. */
@Composable
fun BsSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, steps: Int, modifier: Modifier = Modifier, label: String, onDone: (() -> Unit)? = null) {
    Slider(
        value = value, onValueChange = onChange, valueRange = range, steps = steps, onValueChangeFinished = onDone,
        modifier = modifier.semantics { contentDescription = label },
        colors = SliderDefaults.colors(
            thumbColor = T.accentBright, activeTrackColor = T.accent, inactiveTrackColor = T.lineStrong,
            activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
        ),
    )
}

/** Text field: ink-3 well, 1 dp border, accent-bright when focused, a clear button. */
@Composable
fun BsTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    leading: ImageVector? = null,
    imeAction: ImeAction = ImeAction.Done,
    onIme: () -> Unit = {},
    singleLine: Boolean = true,
    label: String? = null,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier) {
        if (label != null) { Label(label); Spacer(Modifier.height(6.dp)) }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(T.ink3).border(1.dp, if (focused) T.accentBright else T.lineStrong).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { Icon(leading, null, Modifier.size(20.dp), tint = T.paper); Spacer(Modifier.width(10.dp)) }
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (value.isEmpty()) Text(placeholder, style = Type.body, color = T.label, maxLines = 1)
                BasicTextField(
                    value, onChange, singleLine = singleLine, textStyle = Type.body.copy(color = T.bone),
                    cursorBrush = SolidColor(T.accentBright), interactionSource = interaction,
                    keyboardOptions = KeyboardOptions(imeAction = imeAction),
                    keyboardActions = KeyboardActions(onAny = { onIme() }),
                    modifier = Modifier.fillMaxWidth().semantics { if (label == null) contentDescription = placeholder },
                )
            }
            if (value.isNotEmpty()) BsIconButton(Icons.Outlined.Close, stringResource(R.string.common_clear), { onChange("") }, filled = false, tint = T.paper)
        }
    }
}

/** Info / warning banner with an icon, copy and at most one action. */
@Composable
fun Banner(text: String, icon: ImageVector, modifier: Modifier = Modifier, tone: Color = T.paper, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().background(T.ink2).border(1.dp, T.line).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tone)
        Spacer(Modifier.width(12.dp))
        Text(text, style = Type.small, color = T.bone, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        if (action != null && onAction != null) BsButton(action, onAction, kind = ButtonKind.GHOST)
    }
}

/** A designed empty/error state: icon, title, copy, one clear action (docs/spec/states.md). */
@Composable
fun StateView(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null, secondary: String? = null, onSecondary: (() -> Unit)? = null) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.Start) {
        Box(Modifier.size(56.dp).border(1.dp, T.lineStrong), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), tint = T.bone) }
        Spacer(Modifier.height(20.dp))
        Text(title, style = Type.h2, color = T.bone, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Text(body, style = Type.body, color = T.paper)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            BsButton(action, onAction, Modifier.fillMaxWidth())
        }
        if (secondary != null && onSecondary != null) {
            Spacer(Modifier.height(12.dp))
            BsButton(secondary, onSecondary, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
        }
    }
}

/** Digits that roll when they change (motion.md); instant under reduced motion. */
@Composable
fun RollingText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val m = LocalMotion.current
    // One glyph per character on screen; one spoken value for TalkBack ("8:12 PM", not "8", ":", "1", ...).
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        text.forEachIndexed { i, ch ->
            AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    val up = (targetState.digitToIntOrNull() ?: 0) > (initialState.digitToIntOrNull() ?: 0)
                    (slideInVertically(tween(m.large)) { if (up) it else -it } + fadeIn(tween(m.large))) togetherWith
                        (slideOutVertically(tween(m.large)) { if (up) -it else it } + fadeOut(tween(m.large)))
                },
                label = "digit$i",
            ) { c -> Text(c.toString(), Modifier.clearAndSetSemantics {}, style = style, color = color) }
        }
    }
}

/** A label above a big mono number (readouts in sheets and the nav screen). */
@Composable
fun Readout(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = T.bone, size: Dp = 22.dp) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Label(label)
        RollingText(value, Type.num(androidx.compose.ui.unit.TextUnit(size.value, androidx.compose.ui.unit.TextUnitType.Sp)), valueColor)
    }
}

val BorderLine = BorderStroke(1.dp, T.line)

/** The app icon as the launcher draws it: the ink ground and the mark (or the line version). */
@Composable
fun AppIconPreview(line: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(T.ink).border(1.dp, T.line)) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(if (line) dev.nullsect0r.blindspot.R.drawable.ic_launcher_line_foreground else dev.nullsect0r.blindspot.R.drawable.ic_launcher_foreground),
            null, Modifier.matchParentSize(),
        )
    }
}
