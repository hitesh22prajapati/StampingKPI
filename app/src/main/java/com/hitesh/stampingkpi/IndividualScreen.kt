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
fun IndividualScreen(data: AppData) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Caption("INDIVIDUAL TRACKING")
            Text("Part & issue dashboard", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Caption("Panel-wise FTT and downtime by part and issue, from the WhatsApp reports entered in the Entry tab.")
        }
        IndividualSummary(data)
        ExportCard(data)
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
fun RecentIndividual(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    SectionCard {
        Text("Imported panel reports", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Caption("Delete a wrong import here; main daily totals update automatically.")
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
