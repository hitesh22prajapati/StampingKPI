package com.hitesh.stampingkpi

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// ---------- Colours ----------
val GoodColor = Color(0xFF1B873F)
val BadColor = Color(0xFFC62828)
val BarColor = Color(0xFF3E6FD8)

// ---------- Formatting ----------
private val inLocale = Locale("en", "IN")

fun fmtInt(v: Number): String = NumberFormat.getIntegerInstance(inLocale).format(v.toLong())
fun fmtPct(v: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f%%", v)
fun fmtInr(v: Double, decimals: Int): String =
    "₹" + NumberFormat.getNumberInstance(inLocale).apply {
        minimumFractionDigits = decimals; maximumFractionDigits = decimals
    }.format(v)

fun fmtDate(iso: String): String = try {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
} catch (e: Exception) { iso }

fun todayIso(): String = LocalDate.now().toString()

// ---------- Building blocks ----------
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
fun Caption(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)

@Composable
fun NumField(
    label: String, value: String, onChange: (String) -> Unit,
    decimal: Boolean = false, modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = { s ->
            val okChars = s.all { it.isDigit() || (decimal && it == '.') }
            if (okChars && s.count { it == '.' } <= 1) onChange(s)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun TextInput(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        singleLine = true, modifier = modifier.fillMaxWidth()
    )
}

@Composable
fun DateField(date: String, onChange: (String) -> Unit) {
    val ctx = LocalContext.current
    OutlinedButton(
        onClick = {
            val d = try { LocalDate.parse(date) } catch (e: Exception) { LocalDate.now() }
            DatePickerDialog(ctx, { _, y, m, dd -> onChange(LocalDate.of(y, m + 1, dd).toString()) },
                d.year, d.monthValue - 1, d.dayOfMonth).show()
        },
        modifier = Modifier.fillMaxWidth()
    ) { Text("Date: " + fmtDate(date)) }
}

/** A dropdown field with a ▼ arrow. options = (value, label). */
@Composable
fun Dropdown(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    emptyText: String = "Nothing to choose yet",
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.first == selected }?.second ?: ""
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = shown,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text(if (options.isEmpty()) emptyText else "Choose") },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        // Transparent layer so a tap anywhere on the field opens the list
        Box(
            Modifier
                .matchParentSize()
                .padding(top = 8.dp)
                .clickable(enabled = options.isNotEmpty()) { open = true }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); open = false })
            }
        }
    }
}

@Composable
fun PartPicker(parts: List<Part>, selected: String, onSelect: (String) -> Unit) {
    Dropdown(
        label = "Part",
        options = parts.sortedBy { it.name.lowercase() }
            .map { it.name to (if (it.model.isBlank()) it.name else "${it.name} (${it.model})") },
        selected = selected,
        onSelect = onSelect,
        emptyText = "Add parts in Masters first"
    )
}

@Composable
fun Message(text: String?, good: Boolean) {
    if (text != null) Caption(text, if (good) GoodColor else BadColor)
}

/** A row of table cells; weights keep columns lined up. */
@Composable
fun TableRow(cells: List<String>, weights: List<Float>, header: Boolean = false, trailingWeight: Float = 0.5f, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        cells.forEachIndexed { i, c ->
            Text(
                c,
                modifier = Modifier.weight(weights[i]),
                style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (header) FontWeight.Medium else FontWeight.Normal,
                textAlign = if (i >= 2) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start
            )
        }
        if (trailing != null) Box(Modifier.weight(trailingWeight)) { trailing() }
    }
}

/** Daily bar chart with a dashed target line. Bars that miss the target turn red. Tap a bar to read it. */
@Composable
fun BarChart(
    points: List<Pair<String, Double>>,
    target: Double,
    higherIsBetter: Boolean,
    valueFmt: (Double) -> String,
    tickFmt: (Double) -> String
) {
    if (points.isEmpty()) {
        Caption("—")
        return
    }
    var sel by remember(points) { mutableStateOf<Int?>(null) }
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val refColor = MaterialTheme.colorScheme.onSurface
    val textPx = with(LocalDensity.current) { 11.sp.toPx() }
    val vals = points.map { it.second }
    val lo = if (higherIsBetter) floor(min(vals.min(), target) - 2.0) else 0.0
    val hiRaw = if (higherIsBetter) 100.0 else max(vals.max(), target) * 1.15
    val hi = if (hiRaw <= lo) lo + 1.0 else hiRaw
    val good = { v: Double -> if (higherIsBetter) v >= target else v <= target }

    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .pointerInput(points) {
                    detectTapGestures { off ->
                        val left = 44.dp.toPx()
                        val step = (size.width - left) / points.size
                        if (off.x >= left) sel = ((off.x - left) / step).toInt().coerceIn(0, points.size - 1)
                    }
                }
        ) {
            val left = 44.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = 20.dp.toPx()
            val plotH = size.height - top - bottom
            fun y(v: Double) = (top + (1 - (v - lo) / (hi - lo)) * plotH).toFloat()
            val paint = android.graphics.Paint().apply {
                color = textColor; textSize = textPx; isAntiAlias = true
            }
            // grid + y labels
            for (i in 0..4) {
                val v = lo + (hi - lo) * i / 4
                val yy = y(v)
                drawLine(gridColor, Offset(left, yy), Offset(size.width, yy), strokeWidth = 1f)
                drawIntoCanvas { it.nativeCanvas.drawText(tickFmt(v), 0f, yy + textPx / 3, paint) }
            }
            // bars
            val step = (size.width - left) / points.size
            val bw = step * 0.7f
            points.forEachIndexed { i, (_, v) ->
                val x = left + i * step + (step - bw) / 2
                val yTop = y(max(v, lo))
                drawRect(
                    color = if (good(v)) BarColor else BadColor,
                    topLeft = Offset(x, yTop),
                    size = androidx.compose.ui.geometry.Size(bw, y(lo) - yTop),
                    alpha = if (sel == null || sel == i) 1f else 0.55f
                )
            }
            // x labels (day of month), thinned to fit
            val every = max(1, (points.size * 26.dp.toPx() / (size.width - left)).toInt() + 1)
            points.forEachIndexed { i, (date, _) ->
                if (i % every == 0) {
                    val label = date.takeLast(2).trimStart('0')
                    val w = paint.measureText(label)
                    drawIntoCanvas {
                        it.nativeCanvas.drawText(label, left + i * step + step / 2 - w / 2, size.height - 4f, paint)
                    }
                }
            }
            // target line
            drawLine(
                refColor, Offset(left, y(target)), Offset(size.width, y(target)),
                strokeWidth = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))
            )
        }
        Caption(sel?.let { "${fmtDate(points[it].first)}: ${valueFmt(points[it].second)}" } ?: "Tap a bar to see its value")
    }
}
