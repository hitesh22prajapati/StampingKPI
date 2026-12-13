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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MastersScreen(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PartMaster(data, update)
        TargetsForm(data, update)
    }
}

@Composable
private fun PartMaster(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var aliases by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }

    SectionCard {
        Text("Part price master", style = MaterialTheme.typography.titleMedium)
        Caption("Enter each part once. Saving the same part name again updates its price.")
        TextInput("Part name", name, { name = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput("Model", model, { model = it }, Modifier.weight(1f))
            NumField("Price (₹)", price, { price = it }, decimal = true, modifier = Modifier.weight(1f))
        }
        TextInput("Other names in WhatsApp (optional, comma separated)", aliases, { aliases = it })
        Caption("e.g. for SUNROOF: S.ROOF, SUN ROOF. Spaces, dots and capitals are ignored anyway.")
        Button(onClick = {
            val n = name.trim(); val p = price.toDoubleOrNull()
            if (n.isEmpty() || p == null || p < 0) {
                ok = false; msg = "Enter a part name and a price."
            } else {
                update { d -> d.copy(parts = d.parts.filter { !it.name.equals(n, ignoreCase = true) } + Part(n, model.trim(), p, aliases.trim())) }
                ok = true; msg = "Part saved."; name = ""; model = ""; price = ""; aliases = ""
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Save part") }
        Message(msg, ok)

        val w = listOf(1.6f, 1f, 1f)
        TableRow(listOf("Part", "Model", "Price (₹)"), w, header = true, trailing = {})
        HorizontalDivider()
        if (data.parts.isEmpty()) Caption("No parts yet.")
        data.parts.sortedBy { it.name.lowercase() }.forEach { p ->
            TableRow(listOf(p.name + if (p.aliases.isNotBlank()) "\n(${p.aliases})" else "", p.model, fmtInr(p.price, 0).removePrefix("₹")), w, trailing = {
                IconButton(onClick = { update { d -> d.copy(parts = d.parts.filter { it.name != p.name }) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove ${p.name}")
                }
            })
        }
    }
}

@Composable
private fun TargetsForm(data: AppData, update: ((AppData) -> AppData) -> Unit) {
    val t = data.targets
    var dt by rememberSaveable(t) { mutableStateOf(trimNum(t.downtimeMax)) }
    var ftt by rememberSaveable(t) { mutableStateOf(trimNum(t.fttMin)) }
    var rej by rememberSaveable(t) { mutableStateOf(trimNum(t.rejMax)) }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var ok by rememberSaveable { mutableStateOf(true) }

    SectionCard {
        Text("Targets", style = MaterialTheme.typography.titleMedium)
        Caption("Change any target and save. Cards and charts recolour straight away.")
        NumField("Downtime max (%)", dt, { dt = it }, decimal = true)
        NumField("FTT min (%)", ftt, { ftt = it }, decimal = true)
        NumField("Rejection cost max (₹/vehicle)", rej, { rej = it }, decimal = true)
        Button(onClick = {
            val a = dt.toDoubleOrNull(); val b = ftt.toDoubleOrNull(); val c = rej.toDoubleOrNull()
            if (a == null || b == null || c == null || a !in 0.0..100.0 || b !in 0.0..100.0 || c < 0) {
                ok = false; msg = "Downtime and FTT must be between 0 and 100, and rejection cost 0 or more."
            } else {
                update { it.copy(targets = Targets(a, b, c)) }
                ok = true; msg = "Targets saved."
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Save targets") }
        Message(msg, ok)
    }
}
