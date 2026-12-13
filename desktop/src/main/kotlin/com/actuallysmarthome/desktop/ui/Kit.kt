@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package com.actuallysmarthome.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The PC app's own small widget kit: flat panels, thin faders, LED toggles and square buttons,
 * closer to a desktop mixer than to a phone's cards and bubbles.
 */
object Ui {
    val bg = Color(0xFF0F1114)
    val panel = Color(0xFF161920)
    val raised = Color(0xFF1F232B)
    val hover = Color(0xFF2A2F39)
    val line = Color(0xFF2A2F38)
    val groove = Color(0xFF0A0C0F)
    val text = Color(0xFFE6E8EC)
    val muted = Color(0xFF8B929D)
    val accent = Color(0xFFFFC857)
    val onAccent = Color(0xFF231A00)
    val led = Color(0xFF6BE38E)
    val danger = Color(0xFFFF6B6B)
    val corner = RoundedCornerShape(4.dp)
}

val rainbow = Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) })
val warmth = Brush.horizontalGradient(listOf(Color(0xFFFFB86B), Color(0xFFFFF1DC), Color(0xFFDDE8FF)))

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Ui.text, size: TextUnit = 13.sp, weight: FontWeight? = null, maxLines: Int = 1) =
    Text(text, modifier, color = color, fontSize = size, fontWeight = weight, maxLines = maxLines, overflow = TextOverflow.Ellipsis, lineHeight = (size.value + 4).sp)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, color: Color = Ui.muted) =
    Text(text, modifier, color = color, fontSize = 11.sp, lineHeight = 15.sp)

/** Small upper-case heading with a rule after it. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), color = Ui.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp).height(1.dp).background(Ui.line))
        trailing()
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(Ui.corner).background(Ui.panel).border(1.dp, Ui.line, Ui.corner).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Flat rectangular button. */
@Composable
fun FlatButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
    danger: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg = when {
        !enabled -> Ui.raised.copy(alpha = 0.5f)
        primary -> if (hovered) Ui.accent.copy(alpha = 0.85f) else Ui.accent
        selected -> Ui.hover
        hovered -> Ui.hover
        else -> Ui.raised
    }
    val fg = when {
        !enabled -> Ui.muted
        primary -> Ui.onAccent
        danger -> Ui.danger
        selected -> Ui.accent
        else -> Ui.text
    }
    Box(
        modifier.height(26.dp).clip(Ui.corner).background(bg)
            .border(1.dp, if (selected) Ui.accent.copy(alpha = 0.6f) else Ui.line, Ui.corner)
            .hoverable(source).pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = if (primary) FontWeight.SemiBold else null, maxLines = 1, softWrap = false)
    }
}

/** A square icon button with a tooltip. */
@Composable
fun IconBtn(icon: ImageVector, tip: String, onClick: () -> Unit, active: Boolean = false, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Tip(tip) {
        Box(
            modifier.size(26.dp).clip(Ui.corner).background(if (hovered) Ui.hover else Color.Transparent)
                .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = source, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, tip, Modifier.size(16.dp), tint = if (active) Ui.accent else Ui.muted)
        }
    }
}

@Composable
fun Tip(text: String, content: @Composable () -> Unit) = TooltipArea(
    tooltip = {
        Box(Modifier.clip(Ui.corner).background(Ui.raised).border(1.dp, Ui.line, Ui.corner).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(text, color = Ui.text, fontSize = 11.sp)
        }
    },
    delayMillis = 450,
    content = content,
)

/** On/off switch drawn as a small slot with an LED, instead of a big phone toggle. */
@Composable
fun LedToggle(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(width = 34.dp, height = 18.dp).clip(Ui.corner)
            .background(Ui.groove).border(1.dp, if (checked) Ui.accent.copy(alpha = 0.5f) else Ui.line, Ui.corner)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier.size(width = 14.dp, height = 12.dp).clip(RoundedCornerShape(2.dp))
                .background(if (checked) Ui.accent else Ui.hover),
        )
    }
}

/** A labelled row with an LED toggle at the end. */
@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null, enabled: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(title, color = if (enabled) Ui.text else Ui.muted)
            hint?.let { Hint(it) }
        }
        Spacer(Modifier.width(8.dp))
        LedToggle(checked, onChange, enabled)
    }
}

/**
 * Thin horizontal fader. Click or drag anywhere on it, or use the mouse wheel over it. While it is
 * held it shows its own value, so slow device replies don't make it jump.
 */
@Composable
fun Fader(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    track: Brush? = null,
    step: Float = 0f,
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    var held by remember { mutableStateOf<Float?>(null) }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val current by rememberUpdatedState(value)
    val span = range.endInclusive - range.start
    fun snap(v: Float): Float {
        val c = v.coerceIn(range.start, range.endInclusive)
        return if (step > 0f) (Math.round((c - range.start) / step) * step + range.start).coerceIn(range.start, range.endInclusive) else c
    }
    val shown = held ?: value
    val fraction = ((shown - range.start) / span).coerceIn(0f, 1f)

    Canvas(
        modifier.height(18.dp).fillMaxWidth()
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .pointerInput(enabled, range, step) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(x: Float) {
                        val v = snap(range.start + (x / size.width).coerceIn(0f, 1f) * span)
                        held = v
                        change(v)
                    }
                    at(down.position.x)
                    down.consume()
                    drag(down.id) { it.consume(); at(it.position.x) }
                    held = null
                    done()
                }
            }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                if (!enabled) return@onPointerEvent
                val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) {
                    val nudge = if (step > 0f) step else span / 40f
                    val v = snap(current - Math.signum(dy) * nudge)
                    change(v)
                    done()
                    event.changes.forEach { it.consume() }
                }
            },
    ) {
        val h = 6.dp.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(2.dp.toPx())
        if (track != null) {
            drawRoundRect(track, Offset(0f, top), Size(size.width, h), r, alpha = if (enabled) 1f else 0.35f)
        } else {
            drawRoundRect(Ui.groove, Offset(0f, top), Size(size.width, h), r)
            drawRoundRect(if (enabled) Ui.accent else Ui.muted, Offset(0f, top), Size(size.width * fraction, h), r)
        }
        drawRoundRect(Ui.line, Offset(0f, top), Size(size.width, h), r, style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
        // Thumb: a small upright block, like a mixer fader cap.
        val tw = 6.dp.toPx()
        val x = (size.width - tw) * fraction
        drawRoundRect(Color(0xFF0A0C0F), Offset(x - 1f, 0f), Size(tw + 2f, size.height), CornerRadius(2.dp.toPx()))
        drawRoundRect(if (enabled) Ui.text else Ui.muted, Offset(x, 1f), Size(tw, size.height - 2f), CornerRadius(2.dp.toPx()))
    }
}

/** Fader with a fixed-width name in front and a value after it. */
@Composable
fun FaderRow(
    name: String,
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    track: Brush? = null,
    step: Float = 0f,
    readout: String? = null,
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(name, Modifier.width(78.dp), color = Ui.muted, size = 12.sp)
        Fader(value, onChange, Modifier.weight(1f), range, track, step, enabled, onDone)
        if (readout != null) Label(readout, Modifier.width(52.dp).padding(start = 8.dp), color = Ui.muted, size = 11.sp)
    }
}

/** Joined buttons where exactly one is chosen. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.height(24.dp).clip(Ui.corner).border(1.dp, Ui.line, Ui.corner)) {
        options.forEachIndexed { i, o ->
            if (i > 0) Box(Modifier.width(1.dp).height(24.dp).background(Ui.line))
            Box(
                Modifier.weight(1f, fill = false).height(24.dp)
                    .background(if (i == selected) Ui.hover else Ui.raised)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(o, color = if (i == selected) Ui.accent else Ui.text, fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Button showing the current choice; opens a compact menu. */
@Composable
fun <T> Picker(current: String, items: List<T>, label: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FlatButton("$current  ▾", onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Ui.raised, border = BorderStroke(1.dp, Ui.line)) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(label(item), fontSize = 12.sp, color = Ui.text) },
                    onClick = { open = false; onPick(item) },
                    modifier = Modifier.heightIn(min = 28.dp).height(28.dp),
                )
            }
        }
    }
}

/** Compact one-line text box. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
) {
    Box(
        modifier.height(28.dp).clip(Ui.corner).background(Ui.groove).border(1.dp, Ui.line, Ui.corner).padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = Ui.muted, fontSize = 12.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Ui.text, fontSize = 12.sp),
            cursorBrush = SolidColor(Ui.accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A colour square, e.g. for looks and quick colours. */
@Composable
fun Swatch(colour: Color, tip: String, onClick: () -> Unit, selected: Boolean = false, onSecondary: (() -> Unit)? = null) {
    Tip(tip) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(3.dp)).background(colour)
                .border(if (selected) 2.dp else 1.dp, if (selected) Ui.text else Color.Black.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(onClick = onClick)
                .let { m ->
                    if (onSecondary == null) m else m.onPointerEvent(PointerEventType.Press) { e ->
                        if (e.button == androidx.compose.ui.input.pointer.PointerButton.Secondary) onSecondary()
                    }
                },
        )
    }
}

/** Segmented level meter, green to amber to red. */
@Composable
fun Meter(level: Float, modifier: Modifier = Modifier, segments: Int = 28) {
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (segments - 1)) / segments
        val lit = (level.coerceIn(0f, 1f) * segments).toInt()
        for (i in 0 until segments) {
            val colour = when {
                i >= segments * 0.85f -> Ui.danger
                i >= segments * 0.6f -> Ui.accent
                else -> Ui.led
            }
            drawRect(if (i < lit) colour else colour.copy(alpha = 0.12f), Offset(i * (w + gap), 0f), Size(w, size.height))
        }
    }
}

/** Small round status light. */
@Composable
fun StatusDot(colour: Color, size: Int = 8) = Box(Modifier.size(size.dp).clip(RoundedCornerShape(50)).background(colour))
