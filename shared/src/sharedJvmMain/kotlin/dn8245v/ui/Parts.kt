package dn8245v.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dn8245v.Loaded

val PAGE_WIDTH = 1080.dp
private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography

/** Cards in one column on a phone and two on a computer. */
@Composable
fun Page(gap: Dp = 12.dp, content: LazyStaggeredGridScope.() -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Adaptive(330.dp), Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp),
        verticalItemSpacing = gap, horizontalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val inside = @Composable { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }
    val shape = MaterialTheme.shapes.large
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape, colors.surfaceContainerLow, content = inside)
    else Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = colors.surfaceContainerLow, content = inside)
}

@Composable
fun Section(title: String, icon: ImageVector? = null, about: String? = null, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Panel {
    Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Badge(icon)
        Text(title, Modifier.weight(1f), style = type.titleMedium)
        // Buttons keep their full touch size and reach into the card's padding instead of stretching the row.
        if (action != null) Box(Modifier.wrapContentHeight(unbounded = true).offset(x = 12.dp)) { action() }
    }
    if (about != null) Note(about)
    content()
}

/** An icon in a tinted square. */
@Composable
fun Badge(icon: ImageVector, tint: Color = colors.onPrimaryContainer, ground: Color = colors.primaryContainer, size: Dp = 36.dp) =
    Box(Modifier.size(size).background(ground, RoundedCornerShape(size / 3.2f)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(size * 0.56f), tint) }

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = type.bodyMedium, color = colors.onSurfaceVariant)

@Composable
fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, style = type.bodyMedium, color = colors.onSurfaceVariant)
    Text(value, Modifier.weight(1f), style = type.bodyMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
}

@Composable
fun Pill(text: String, tint: Color, ground: Color) = Text(text, Modifier.background(ground, CircleShape).padding(10.dp, 4.dp), style = type.labelMedium, color = tint)

/** How much of something is used. */
@Composable
fun Meter(label: String, value: String, part: Float) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Fact(label, value)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(colors.primary, CircleShape))
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, about: String? = null, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = type.bodyLarge)
        if (about != null) Note(about, Modifier.padding(top = 2.dp))
    }
    AppSwitch(checked, enabled)
}

/** Without its own click, for a row that toggles as a whole. */
@Composable
fun AppSwitch(checked: Boolean, enabled: Boolean, onChange: ((Boolean) -> Unit)? = null, modifier: Modifier = Modifier) = Switch(
    checked, onChange, modifier, enabled = enabled,
    colors = SwitchDefaults.colors(uncheckedThumbColor = colors.outline, uncheckedTrackColor = colors.surfaceVariant, uncheckedBorderColor = colors.surfaceVariant),
)

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, secret: Boolean = false, hint: String? = null, enabled: Boolean = true, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, { onChange(it.replace("\n", "")) }, modifier, label = { Text(label, maxLines = 1) }, singleLine = true, enabled = enabled, shape = MaterialTheme.shapes.medium,
        supportingText = hint?.let { { Text(it) } },
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Decimal else KeyboardType.Text),
        trailingIcon = if (secret) { { IconButton({ shown = !shown }) { Icon(if (shown) AppIcons.EyeOff else AppIcons.Eye, if (shown) "Hide" else "Show") } } } else null,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outline.copy(alpha = 0.6f)),
    )
}

@Composable
fun <T> Choices(label: String, options: List<T>, chosen: T, name: (T) -> String, onChoose: (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(label, style = type.labelLarge, color = colors.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (o in options) Chip(name(o), o == chosen) { onChoose(o) } }
}

@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) = FilterChip(
    chosen, onClick, { Text(text, Modifier.widthIn(min = 20.dp), textAlign = TextAlign.Center) }, shape = CircleShape,
    colors = FilterChipDefaults.filterChipColors(containerColor = colors.surfaceContainerLow, selectedContainerColor = colors.primary, selectedLabelColor = colors.onPrimary),
    border = FilterChipDefaults.filterChipBorder(true, chosen, borderColor = colors.outline.copy(alpha = 0.4f)),
)

/** Slides up from the bottom on a phone and sits in the middle of a computer screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, about: String? = null, icon: @Composable (() -> Unit)? = null, buttons: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val phone = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 600.dp
    val inside = @Composable {
        Column {
            Row(Modifier.padding(start = 24.dp, end = 12.dp, top = if (phone) 0.dp else 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                icon?.invoke()
                Column(Modifier.weight(1f)) {
                    Text(title, style = type.titleLarge)
                    if (about != null) Note(about)
                }
                IconButton(onClose) { Icon(AppIcons.Close, "Close", tint = colors.onSurfaceVariant) }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(24.dp, 4.dp, 24.dp, if (buttons == null) 24.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
            if (buttons != null) Row(Modifier.fillMaxWidth().padding(24.dp, 12.dp, 24.dp, 20.dp), Arrangement.spacedBy(12.dp), content = buttons)
        }
    }
    if (phone) ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surfaceContainerHigh) { inside() }
    else Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(24.dp).width(520.dp), MaterialTheme.shapes.extraLarge, colors.surfaceContainerHigh) { inside() }
    }
}

/** A form in a sheet. [save] is null while the form can't be saved. */
@Composable
fun FormSheet(title: String, onClose: () -> Unit, confirm: String = "Save", save: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Sheet(title, onClose, buttons = {
    OutlinedButton(onClose, Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
    Button({ save?.invoke(); onClose() }, Modifier.weight(1f).height(48.dp), enabled = save != null) { Text(confirm) }
}, content = content)

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onClose, title = { Text(title, style = type.titleLarge) }, text = { Text(text, style = type.bodyLarge) },
    confirmButton = { Button({ onConfirm(); onClose() }, colors = ButtonDefaults.buttonColors(colors.error, colors.onError)) { Text(confirm) } },
    dismissButton = { TextButton(onClose) { Text("Cancel") } },
)

/** What the router said last, gray lines before the first answer, and the reason when it can't answer. */
@Composable
fun <T : Any> ColumnScope.Show(state: Loaded<T>, retry: () -> Unit, lines: Int = 1, content: @Composable ColumnScope.(T) -> Unit) {
    val value = state.value
    val problem = state.problem
    if (problem != null) Problem(problem, retry)
    if (value != null) content(value) else if (problem == null) repeat(lines) { Blank() }
}

@Composable
fun Problem(text: String, retry: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(AppIcons.Warning, null, Modifier.size(20.dp), colors.error)
    Text(text, Modifier.weight(1f), style = type.bodyMedium, color = colors.error)
    TextButton(retry) { Text("Try again") }
}

@Composable
fun Blank(modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().height(20.dp).semantics { contentDescription = "Loading" }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Box(Modifier.fillMaxWidth(0.4f).height(12.dp).background(colors.surfaceVariant, CircleShape))
    Box(Modifier.fillMaxWidth(0.35f).height(12.dp).background(colors.surfaceVariant, CircleShape))
}

/** The last three minutes of one number, drawn from zero. */
@Composable
fun Sparkline(history: List<Double>, color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val values = history.takeLast(SPARK_POINTS)
    val bottom = size.height - 1.dp.toPx()
    drawLine(color.copy(alpha = 0.35f), Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
    if (values.size < 2) return@Canvas
    val top = maxOf(values.max(), 0.1)
    val end = size.width - 4.dp.toPx()
    val step = end / (SPARK_POINTS - 1)
    fun point(i: Int) = Offset(end - step * (values.size - 1 - i), bottom - (values[i] / top).toFloat() * (bottom - 5.dp.toPx()))
    val line = Path().apply { moveTo(point(0).x, point(0).y); for (i in 1 until values.size) lineTo(point(i).x, point(i).y) }
    val area = Path().apply { addPath(line); lineTo(end, bottom); lineTo(point(0).x, bottom); close() }
    drawPath(area, color.copy(alpha = 0.18f))
    drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(color, 4.dp.toPx(), point(values.lastIndex))
}
private const val SPARK_POINTS = 60
