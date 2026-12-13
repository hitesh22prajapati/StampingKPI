package com.hitesh.stampingkpi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun EntryScreen(data: AppData, update: ((AppData) -> AppData) -> Unit, sharedText: String? = null, onSharedUsed: () -> Unit = {}) {
    // Panel/downtime changes also re-total the main daily entry for that date
    val upd: ((AppData) -> AppData) -> Unit = { f -> update { d -> syncChanged(d, f(d)) } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        WhatsAppCard(data, upd, sharedText, onSharedUsed)
        DailyForm(data, update)
        ScrapForm(data, update)
        RecentIndividual(data, upd)
    }
}

@Composable
private fun DailyForm(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    var date by rememberSaveable { mutableStateOf(todayIso()) }
    var rollout by rememberSaveable { mutableStateOf("") }
    var parts by rememberSaveable { mutableStateOf("") }
    var hold by rememberSaveable { mutableStateOf("") }
    var avail by rememberSaveable { mutableStateOf("960") }
    var down by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }
    val existing = data.days.firstOrNull { it.date == date }
    // When a saved date is picked, show its saved figures so they can be edited
    LaunchedEffect(date, existing) {
        val e = existing
        if (e != null) {
            rollout = if (e.rollout > 0) e.rollout.toString() else ""; parts = e.partsProduced.toString(); hold = e.holdQty.toString()
            avail = e.availableMin.toString(); down = e.downtimeMin.toString()
        } else {
            rollout = ""; parts = ""; hold = ""; down = ""
            if (avail.isBlank()) avail = "960"
        }
    }

    SectionCard {
        Text("Daily entry", style = MaterialTheme.typography.titleMedium)
        DateField(date) { date = it; msg = null }
        val fromPanels = hasIndividual(data, date)
        if (fromPanels) Caption("Parts produced, hold qty and downtime are the totals of all panel entries for this date (WhatsApp / Individual). Enter vehicles rolled out.", MaterialTheme.colorScheme.tertiary)
        if (existing != null && existing.rollout == 0) Caption("Vehicles rolled out is still missing for this date.", BadColor)
        if (existing != null) Caption("Editing saved figures for ${fmtDate(date)}. Change any value and tap Save day.", GoodColor)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Vehicles rolled out", rollout, { rollout = it }, modifier = Modifier.weight(1f))
            NumField("Parts produced", parts, { parts = it }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumField("Hold qty", hold, { hold = it }, modifier = Modifier.weight(1f))
            NumField("Available min", avail, { avail = it }, modifier = Modifier.weight(1f))
        }
        NumField("Downtime min", down, { down = it })
        Button(onClick = {
            val r = rollout.toIntOrNull(); val p = parts.toIntOrNull(); val h = hold.toIntOrNull()
            val a = avail.toIntOrNull(); val d = down.toIntOrNull()
            val problems = buildList {
                if (r == null || r <= 0) add("enter vehicles rolled out")
                if (p == null || p <= 0) add("enter parts produced")
                if (h == null) add("enter hold qty (0 if none)")
                if (a == null || a <= 0) add("enter available minutes")
                if (d == null) add("enter downtime minutes (0 if none)")
                if (p != null && h != null && h > p) add("hold qty can't be more than parts produced")
                if (a != null && d != null && d > a) add("downtime can't be more than available minutes")
            }
            if (problems.isNotEmpty() || r == null || p == null || h == null || a == null || d == null) {
                ok = false
                msg = "Please " + problems.joinToString("; ") + "."
            } else {
                val entry = DayEntry(date, r, p, h, a, d)
                update { it.copy(days = it.days.filter { e -> e.date != date } + entry) }
                ok = true; msg = if (existing != null) "Changes saved for ${fmtDate(date)}." else "Day saved for ${fmtDate(date)}."
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (existing != null) "Save changes" else "Save day") }
        Message(msg, ok)

        Caption("Saved days (tap Edit to change one)")
        val w = listOf(1.1f, 0.8f, 0.8f, 0.7f)
        TableRow(listOf("Date", "Vehicles", "Parts", "Down"), w, header = true, trailingWeight = 1.3f, trailing = {})
        HorizontalDivider()
        val saved = data.days.sortedByDescending { it.date }.take(15)
        if (saved.isEmpty()) Caption("None yet.")
        saved.forEach { e ->
            TableRow(listOf(fmtDate(e.date).dropLast(5), fmtInt(e.rollout), fmtInt(e.partsProduced), fmtInt(e.downtimeMin)), w, trailingWeight = 1.3f, trailing = {
                Row {
                    TextButton(onClick = { date = e.date; msg = null }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Edit") }
                    IconButton(onClick = { update { d -> d.copy(days = d.days.filter { it.date != e.date }) } }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${e.date}")
                    }
                }
            })
        }
    }
}

@Composable
private fun ScrapForm(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    var date by rememberSaveable { mutableStateOf(todayIso()) }
    var part by rememberSaveable { mutableStateOf("") }
    var qty by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }

    SectionCard {
        Text("Scrap panel entry", style = MaterialTheme.typography.titleMedium)
        DateField(date) { date = it; msg = null }
        PartPicker(data.parts, part) { part = it }
        NumField("Scrap qty", qty, { qty = it })
        Button(onClick = {
            val q = qty.toIntOrNull()
            if (part.isEmpty() || q == null || q < 1) {
                ok = false; msg = "Pick a part and enter a quantity of at least 1."
            } else {
                update { it.copy(scrap = it.scrap + ScrapEntry(System.currentTimeMillis(), date, part, q)) }
                ok = true; msg = "Scrap added."; qty = ""
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Add scrap") }
        Message(msg, ok)

        Caption("Latest scrap entries")
        val w = listOf(1.2f, 1.6f, 0.6f)
        TableRow(listOf("Date", "Part", "Qty"), w, header = true, trailing = {})
        HorizontalDivider()
        val latest = data.scrap.sortedWith(compareByDescending<ScrapEntry> { it.date }.thenByDescending { it.id }).take(15)
        if (latest.isEmpty()) Caption("None yet.")
        latest.forEach { e ->
            TableRow(listOf(fmtDate(e.date), e.part, fmtInt(e.qty)), w, trailing = {
                IconButton(onClick = { update { d -> d.copy(scrap = d.scrap.filter { it.id != e.id }) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove scrap entry")
                }
            })
        }
    }
}
