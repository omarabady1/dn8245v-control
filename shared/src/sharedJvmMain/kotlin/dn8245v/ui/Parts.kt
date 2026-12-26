package dn8245v.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dn8245v.AppState
import dn8245v.router.HuaweiRouter
import dn8245v.router.RouterException

/** Shapes from Google's Material icons (Apache 2.0). */
object AppIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()
    val Wifi = icon("Wifi", "M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z")
    val Devices = icon("Devices", "M4,6h18V4H4C2.9,4 2,4.9 2,6v11H0v3h14v-3H4V6zM23,8h-6c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1V9C24,8.45 23.55,8 23,8zM22,17h-4v-7h4V17z")
    val Network = icon("Network", "M13,22h8v-7h-3v-4h-5V9h3V2H8v7h3v2H6v4H3v7h8v-7H8v-2h8v2h-3V22z")
}

/** A page of cards that stays readable on a wide screen. */
@Composable
fun Page(content: LazyListScope.() -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        Modifier.widthIn(max = 860.dp).fillMaxWidth(), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
fun Section(title: String, about: String? = null, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (about != null) Note(about)
                }
                action?.invoke()
            }
            content()
        }
    }

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, about: String? = null, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (about != null) Note(about)
    }
    Switch(checked, onCheckedChange = null, enabled = enabled)
}

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, secret: Boolean = false, hint: String? = null, enabled: Boolean = true, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, { onChange(it.replace("\n", "")) }, modifier, label = { Text(label) }, singleLine = true, enabled = enabled,
        supportingText = hint?.let { { Text(it) } },
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Decimal else KeyboardType.Text),
        trailingIcon = if (secret) { { TextButton({ shown = !shown }) { Text(if (shown) "Hide" else "Show") } } } else null,
    )
}

@Composable
fun <T> Choices(label: String, options: List<T>, chosen: T, name: (T) -> String, onChoose: (T) -> Unit) = Column {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in options) FilterChip(o == chosen, { onChoose(o) }, { Text(name(o)) })
    }
}

@Composable
fun Modifier.verticalScrollable(): Modifier = verticalScroll(rememberScrollState())

/** A form in a dialog. [save] is null while the form can't be saved. */
@Composable
fun FormDialog(title: String, onClose: () -> Unit, confirm: String = "Save", save: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onDismissRequest = onClose, title = { Text(title) },
    text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) },
    confirmButton = { Button({ save?.invoke(); onClose() }, enabled = save != null) { Text(confirm) } },
    dismissButton = { TextButton(onClose) { Text("Cancel") } },
)

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onClose: () -> Unit, onConfirm: () -> Unit) = FormDialog(title, onClose, confirm, onConfirm) { Text(text) }

/** Something read from the router when a screen opens. */
class Loaded<T>(private val app: AppState, private val read: (HuaweiRouter) -> T) {
    var value by mutableStateOf<T?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var version by mutableIntStateOf(0); private set
    fun reload() { version++ }
    suspend fun load() {
        problem = null
        try {
            value = app.read(read)
        } catch (e: RouterException) {
            problem = e.message
        }
    }
}

@Composable
fun <T> rememberLoaded(app: AppState, read: (HuaweiRouter) -> T): Loaded<T> {
    val state = remember { Loaded(app, read) }
    LaunchedEffect(state.version) { state.load() }
    return state
}

@Composable
fun <T> Show(state: Loaded<T>, content: @Composable (T) -> Unit) {
    state.problem?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(state::reload) { Text("Try again") }
    }
    val value = state.value
    if (value != null) content(value) else if (state.problem == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
}

/** The last three minutes of one number, drawn from zero. */
@Composable
fun Sparkline(values: List<Double>, color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    if (values.size < 2) return@Canvas
    val top = maxOf(values.max(), 0.1)
    val step = size.width / (SPARK_POINTS - 1)
    val left = size.width - step * (values.size - 1)
    fun point(i: Int) = Offset(left + i * step, size.height - 2.dp.toPx() - (values[i] / top).toFloat() * (size.height - 4.dp.toPx()))
    val line = Path().apply { moveTo(point(0).x, point(0).y); for (i in 1 until values.size) lineTo(point(i).x, point(i).y) }
    val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(left, size.height); close() }
    drawPath(area, color.copy(alpha = 0.12f))
    drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}
private const val SPARK_POINTS = 60
