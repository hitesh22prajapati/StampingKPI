package com.hitesh.stampingkpi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun IndividualScreen(data: AppData, update: ((AppData) -> AppData) -> Unit, sharedText: String? = null, onSharedUsed: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Every individual change also re-totals the main daily entry for that date
        val upd: ((AppData) -> AppData) -> Unit = { f -> update { d -> syncChanged(d, f(d)) } }
        var view by rememberSaveable { mutableStateOf(0) }
        LaunchedEffect(sharedText) { if (!sharedText.isNullOrBlank()) view = 1 }
        Column {
            Caption("INDIVIDUAL TRACKING")
            Text(if (view == 0) "Part & issue dashboard" else "Individual entry",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Caption("Panel-wise FTT and downtime by part and issue. Separate from the main dashboard.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Dashboard", "Entry").forEachIndexed { i, label ->
                if (view == i) Button(onClick = { view = i }, modifier = Modifier.weight(1f)) { Text(label) }
                else OutlinedButton(onClick = { view = i }, modifier = Modifier.weight(1f)) { Text(label) }
            }
        }
        if (view == 0) {
            IndividualSummary(data)
            ExportCard(data)
        } else {
            WhatsAppCard(data, upd, sharedText, onSharedUsed)
            PanelForm(data, upd)
            DowntimeForm(data, upd)
            RecentIndividual(data, upd)
        }
    }
}

@Composable
private fun StepTitle(no: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) { Text(no, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold) }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

private fun modelOptions(parts: List<Part>) =
    parts.map { it.model.ifBlank { "No model" } }.distinct().sortedBy { it.lowercase() }.map { it to it }

private fun panelOptions(parts: List<Part>, model: String) =
    parts.filter { it.model.ifBlank { "No model" } == model }.map { it.name }.sortedBy { it.lowercase() }.map { it to it }

@Composable
private fun ModelPanelPickers(
    parts: List<Part>, model: String, panel: String,
    onModel: (String) -> Unit, onPanel: (String) -> Unit
) {
    Dropdown("Model", modelOptions(parts), model, { onModel(it); onPanel("") }, emptyText = "Add parts in Masters first")
    Dropdown("Panel", panelOptions(parts, model), panel, onPanel,
        emptyText = if (model.isEmpty()) "Choose a model first" else "No panels for this model")
}

@Composable
private fun PanelForm(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    var date by rememberSaveable { mutableStateOf(todayIso()) }
    var model by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableStateOf("") }
    var produced by rememberSaveable { mutableStateOf("") }
    var held by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }
    val existing = data.panels.firstOrNull { it.date == date && it.model == model && it.panel == panel && it.shift == "" }
    LaunchedEffect(date, model, panel) {
        val e = data.panels.firstOrNull { it.date == date && it.model == model && it.panel == panel && it.shift == "" }
        if (e != null) { produced = e.produced.toString(); held = e.held.toString() } else { produced = ""; held = "" }
    }

    SectionCard {
        StepTitle("01", "Model & panel quantities")
        DateField(date) { date = it; msg = null }
        ModelPanelPickers(data.parts, model, panel, { model = it }, { panel = it })
        NumField("Panel produced quantity", produced, { produced = it })
        NumField("Panel held quantity", held, { held = it })
        if (existing != null) Caption("Editing saved quantities for this date, model and panel. Change and tap Save.", GoodColor)
        Button(onClick = {
            val p = produced.toIntOrNull(); val h = held.toIntOrNull()
            val problems = buildList {
                if (model.isEmpty()) add("choose a model")
                if (panel.isEmpty()) add("choose a panel")
                if (p == null || p <= 0) add("enter panel produced quantity")
                if (h == null) add("enter panel held quantity (0 if none)")
                if (p != null && h != null && h > p) add("held can't be more than produced")
            }
            if (problems.isNotEmpty() || p == null || h == null) {
                ok = false; msg = "Please " + problems.joinToString("; ") + "."
            } else {
                val e = PanelEntry(System.currentTimeMillis(), date, model, panel, p, h)
                update { d -> d.copy(panels = d.panels.filterNot { it.date == date && it.model == model && it.panel == panel && it.shift == "" } + e) }
                ok = true
                msg = "Saved. FTT for $panel: " + fmtPct(100.0 - pct(h, p), 1)
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (existing != null) "Save changes" else "Save panel") }
        Message(msg, ok)
    }
}

@Composable
private fun DowntimeForm(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    var date by rememberSaveable { mutableStateOf(todayIso()) }
    var model by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableStateOf("") }
    var cause by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }
    val known = knownCauses(data)
    val typed = cause.trim().lowercase()
    val suggestions = known.filter { typed.isEmpty() || (it.lowercase().contains(typed) && it.lowercase() != typed) }.take(12)

    SectionCard {
        StepTitle("02", "Downtime by part & issue")
        DateField(date) { date = it; msg = null }
        ModelPanelPickers(data.parts, model, panel, { model = it }, { panel = it })
        TextInput("Issue / cause", cause, { cause = it })
        if (suggestions.isNotEmpty()) {
            Caption(if (typed.isEmpty()) "Issues used before (tap to pick)" else "Matching issues")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(suggestions) { c -> SuggestionChip(onClick = { cause = c }, label = { Text(c) }) }
            }
        }
        NumField("Downtime minutes", minutes, { minutes = it })
        Button(onClick = {
            val m = minutes.toIntOrNull()
            val problems = buildList {
                if (model.isEmpty()) add("choose a model")
                if (panel.isEmpty()) add("choose a panel")
                if (cause.isBlank()) add("enter the issue")
                if (m == null || m <= 0) add("enter downtime minutes")
            }
            if (problems.isNotEmpty() || m == null) {
                ok = false; msg = "Please " + problems.joinToString("; ") + "."
            } else {
                // Reuse the earlier spelling if this cause was typed before
                val c = known.firstOrNull { it.equals(cause.trim(), ignoreCase = true) } ?: cause.trim()
                val e = DowntimeEntry(System.currentTimeMillis(), date, model, panel, c, m)
                update { d -> d.copy(downtimes = d.downtimes + e) }
                ok = true; msg = "Downtime saved: $c, $m min."
                cause = ""; minutes = ""
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Save downtime") }
        Message(msg, ok)
    }
}

@Composable
private fun IndividualSummary(data: AppData) {
    val day = individualDay(data)
    SectionCard {
        Text("Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (day == null) {
            Caption("Nothing entered yet.")
            return@SectionCard
        }
        Caption("Day = ${fmtDate(day)} · MTD = month to that day")

        Text("Panel FTT", fontWeight = FontWeight.Medium)
        val rows = panelFtt(data, day)
        val w = listOf(1.6f, 0.9f, 0.9f)
        TableRow(listOf("Model / panel", "Day FTT", "MTD FTT"), w, header = true)
        HorizontalDivider()
        if (rows.isEmpty()) Caption("No panel quantities this month.")
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.weight(1.6f)) {
                    Text(r.panel, style = MaterialTheme.typography.bodyMedium)
                    Caption("${r.model} · held ${fmtInt(r.mtdHeld)} of ${fmtInt(r.mtdProduced)}")
                }
                val dft = r.dayFtt
                Text(dft?.let { fmtPct(it, 1) } ?: "—", Modifier.weight(0.9f),
                    color = when { dft == null -> MaterialTheme.colorScheme.onSurfaceVariant; dft >= data.targets.fttMin -> GoodColor; else -> BadColor },
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text(fmtPct(r.mtdFtt, 1), Modifier.weight(0.9f),
                    color = if (r.mtdFtt >= data.targets.fttMin) GoodColor else BadColor,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Medium)
            }
        }

        Text("Downtime by part", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        val pd = partDowntime(data, day)
        val pw = listOf(1.6f, 0.7f, 0.8f)
        TableRow(listOf("Model / panel", "Day min", "MTD min"), pw, header = true)
        HorizontalDivider()
        if (pd.isEmpty()) Caption("No downtime this month.")
        pd.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.weight(1.6f)) {
                    Text(r.panel, style = MaterialTheme.typography.bodyMedium)
                    Caption("${r.model} · top issue: ${r.topCause}")
                }
                Text(if (r.dayMin == 0) "—" else fmtInt(r.dayMin), Modifier.weight(0.7f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text("${fmtInt(r.mtdMin)} (${fmtPct(r.share, 0)})", Modifier.weight(0.8f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Medium)
            }
        }

        Text("MTD downtime by issue", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        val causes = causeTotals(data, day)
        if (causes.isEmpty()) Caption("No downtime this month.")
        val maxMin = causes.maxOfOrNull { it.minutes } ?: 1
        causes.forEach { c ->
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(c.cause, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text("${fmtInt(c.minutes)} min · ${fmtPct(c.share, 0)}", style = MaterialTheme.typography.bodyMedium)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(c.minutes.toFloat() / maxMin).background(BarColor))
                }
            }
        }
    }
}

@Composable
private fun RecentIndividual(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    SectionCard {
        StepTitle("03", "Latest entries")
        Text("Panel quantities", fontWeight = FontWeight.Medium)
        val pw = listOf(0.9f, 1.5f, 1f)
        TableRow(listOf("Date", "Panel", "Prod / held"), pw, header = true, trailing = {})
        HorizontalDivider()
        val p = data.panels.sortedWith(compareByDescending<PanelEntry> { it.date }.thenByDescending { it.id }).take(10)
        if (p.isEmpty()) Caption("None yet.")
        p.forEach { e ->
            TableRow(listOf(fmtDate(e.date).dropLast(5), "${e.panel} (${e.model})" + (if (e.shift.isNotEmpty()) " · ${e.shift}" else ""), "${fmtInt(e.produced)} / ${fmtInt(e.held)}"), pw, trailing = {
                IconButton(onClick = { update { d -> d.copy(panels = d.panels.filter { it.id != e.id }) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove entry")
                }
            })
        }

        Text("Downtime", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        val dw = listOf(0.9f, 1.5f, 1f)
        TableRow(listOf("Date", "Cause / panel", "Min"), dw, header = true, trailing = {})
        HorizontalDivider()
        val dts = data.downtimes.sortedWith(compareByDescending<DowntimeEntry> { it.date }.thenByDescending { it.id }).take(10)
        if (dts.isEmpty()) Caption("None yet.")
        dts.forEach { e ->
            TableRow(listOf(fmtDate(e.date).dropLast(5), "${e.cause} · ${e.panel}", fmtInt(e.minutes)), dw, trailing = {
                IconButton(onClick = { update { d -> d.copy(downtimes = d.downtimes.filter { it.id != e.id }) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove entry")
                }
            })
        }
    }
}
