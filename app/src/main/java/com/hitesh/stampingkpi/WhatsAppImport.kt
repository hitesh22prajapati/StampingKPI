package com.hitesh.stampingkpi

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** The production line whose messages are imported. */
const val IMPORT_LINE = "1"

/** One panel report read from a WhatsApp message. */
data class WaRecord(
    val panel: String,
    val model: String,
    val line: String?,      // "1" for PL-1
    val shift: String,      // "A", "B", "C" or ""
    val date: String?,      // yyyy-MM-dd
    val qty: Int?,
    val hold: Int?,
    val scrap: Int?,
    val dtMin: Int?,
    val dtCause: String,
    val runTime: String
) {
    val key get() = "wa:$date|${model.lowercase()}|${panel.lowercase()}|$shift"
    val ftt: Double? get() = if (qty == null || hold == null || qty == 0) null else 100.0 - pct(hold, qty)
    val problems: List<String> get() = buildList {
        if (date == null) add("no date")
        if (qty == null) add("no Qty")
        if (hold == null) add("no Hold")
        if (qty != null && hold != null && hold > qty) add("Hold more than Qty")
    }
}

private val HEADER = Regex("""^\*?\s*([^*()]+?)\s*\(\s*([^()]+?)\s*\)\s*\*?\s*$""")
private val NUM = """\s*[-:=]?\s*(\d+)"""
private val R_LINE = Regex("""^\*?\s*PL\s*[-_ ]?\s*(\d+)""", RegexOption.IGNORE_CASE)
private val R_SHIFT = Regex("""\b([ABC])\s*[- ]?\s*SHIFT\b|\bSHIFT\s*[- ]?\s*([ABC])\b""", RegexOption.IGNORE_CASE)
private val R_DATE = Regex("""^\*?\s*date\s*[-:=]?\s*(\d{1,2})\s*[-/.]\s*(\d{1,2})\s*[-/.]\s*(\d{2,4})""", RegexOption.IGNORE_CASE)
private val R_QTY = Regex("""^\*?\s*(qty|quantity|prod(uction)?)$NUM""", RegexOption.IGNORE_CASE)
private val R_HOLD = Regex("""^\*?\s*hold$NUM""", RegexOption.IGNORE_CASE)
private val R_SCRAP = Regex("""^\*?\s*scrap$NUM""", RegexOption.IGNORE_CASE)
private val R_DT = Regex("""^\*?\s*(dt|d/t|downtime|down time)\s*[-:=]?\s*(.*)$""", RegexOption.IGNORE_CASE)
private val R_RUN = Regex("""^\*?\s*run\s*time\s*[-:=]?\s*(.*)$""", RegexOption.IGNORE_CASE)
// WhatsApp adds "[11/12/26, 11:52 pm] Name: " when several messages are copied, or "11/12/26, 11:52 pm - Name: " in exports
private val R_WA_PREFIX = Regex("""^\[[^\]]*\]\s*[^:]{1,60}:\s*|^\d{1,2}/\d{1,2}/\d{2,4},\s*\d{1,2}:\d{2}[^-]*-\s*[^:]{1,60}:\s*""")

fun parseWhatsApp(text: String): List<WaRecord> {
    val lines = text.lines().map { it.replace('‎', ' ').replace(R_WA_PREFIX, "").trim() }
    val blocks = mutableListOf<MutableList<String>>()
    for (l in lines) {
        if (HEADER.matches(l) && !R_LINE.containsMatchIn(l) && !R_DT.matches(l)) blocks.add(mutableListOf(l))
        else if (blocks.isNotEmpty() && l.isNotBlank()) blocks.last().add(l)
    }
    return blocks.map { b ->
        val h = HEADER.find(b[0])!!
        var line: String? = null; var shift = ""; var date: String? = null
        var qty: Int? = null; var hold: Int? = null; var scrap: Int? = null
        var dtMin: Int? = null; var dtCause = ""; var run = ""
        for (l in b.drop(1)) {
            R_LINE.find(l)?.let { m ->
                line = m.groupValues[1].trimStart('0').ifEmpty { "0" }
                R_SHIFT.find(l)?.let { s -> shift = (s.groupValues[1] + s.groupValues[2]).uppercase() }
            }
            R_DATE.find(l)?.let { m ->
                val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
                var y = m.groupValues[3].toInt(); if (y < 100) y += 2000
                date = try { LocalDate.of(y, mo, d).toString() } catch (e: Exception) { null }
            }
            R_QTY.find(l)?.let { qty = it.groupValues.last().toInt() }
            R_HOLD.find(l)?.let { hold = it.groupValues[1].toInt() }
            R_SCRAP.find(l)?.let { scrap = it.groupValues[1].toInt() }
            R_DT.find(l)?.let { m ->
                val rest = m.groupValues[2].trim()
                dtMin = Regex("""^(\d+)""").find(rest)?.groupValues?.get(1)?.toInt()
                    ?: if (rest.lowercase().startsWith("nil") || rest.isEmpty()) 0 else null
                dtCause = Regex("""\((.*)\)""").find(rest)?.groupValues?.get(1)?.trim()
                    ?: rest.replace(Regex("""^\d+\s*(min(ute)?s?)?\.?\s*[-,:]?\s*""", RegexOption.IGNORE_CASE), "").trim()
            }
            R_RUN.find(l)?.let { run = it.groupValues[1].trim() }
        }
        WaRecord(h.groupValues[1].trim(), h.groupValues[2].trim(), line, shift, date, qty, hold, scrap, dtMin, dtCause, run)
    }
}

/** Saves one record: panel qty (individual), downtime (individual) and scrap (main dashboard). Re-importing replaces. */
fun applyRecord(d: AppData, r: WaRecord): AppData {
    val date = r.date ?: return d
    val part = d.parts.firstOrNull { it.name.equals(r.panel, true) && it.model.equals(r.model, true) }
        ?: d.parts.firstOrNull { it.name.equals(r.panel, true) }
    val model = part?.model?.ifBlank { null } ?: r.model
    val panel = part?.name ?: r.panel
    val now = System.currentTimeMillis()
    val shift = r.shift.ifEmpty { "?" }
    var panels = d.panels.filterNot { it.date == date && it.model.equals(model, true) && it.panel.equals(panel, true) && it.shift == shift }
    if (r.qty != null && r.hold != null) panels = panels + PanelEntry(now, date, model, panel, r.qty, r.hold, shift)
    var downs = d.downtimes.filterNot { it.src == r.key }
    if ((r.dtMin ?: 0) > 0) {
        val typed = r.dtCause.ifBlank { "Not specified" }
        val cause = knownCauses(d).firstOrNull { it.equals(typed, true) } ?: typed
        downs = downs + DowntimeEntry(now + 1, date, model, panel, cause, r.dtMin!!, r.key)
    }
    var scrap = d.scrap.filterNot { it.src == r.key }
    if ((r.scrap ?: 0) > 0) scrap = scrap + ScrapEntry(now + 2, date, panel, r.scrap!!, r.key)
    return d.copy(panels = panels, downtimes = downs, scrap = scrap)
}

fun readClipboard(ctx: Context): String {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return ""
    return (0 until clip.itemCount).joinToString("\n") { clip.getItemAt(it).coerceToText(ctx).toString() }
}

@Composable
fun WhatsAppCard(data: AppData, update: ((AppData) -> AppData) -> Unit, sharedText: String?, onSharedUsed: () -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var unticked by remember { mutableStateOf(setOf<Int>()) }
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) { text = sharedText; unticked = emptySet(); msg = null; onSharedUsed() }
    }
    val all = remember(text) { parseWhatsApp(text) }

    SectionCard {
        Text("Paste from WhatsApp", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Caption("In the group, long-press the panel messages (you can select several), tap Copy, then tap Paste here. Only PL-$IMPORT_LINE messages are imported.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { text = readClipboard(ctx); unticked = emptySet(); msg = null }, modifier = Modifier.weight(1f)) { Text("Paste") }
            OutlinedButton(onClick = { text = ""; msg = null }, modifier = Modifier.weight(1f)) { Text("Clear") }
        }
        if (text.isNotBlank()) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text("Pasted text (fix typos here)") },
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
            )
            if (all.isEmpty()) Caption("No panel messages found. Each message should start with a line like *BSO RH (NEXON)*.", BadColor)
        }

        val records = all.withIndex().toList()
        val pl1 = records.filter { it.value.line == IMPORT_LINE }
        val skipped = records.filter { it.value.line != IMPORT_LINE }
        if (records.isNotEmpty()) {
            Caption("Found ${records.size} message(s): ${pl1.size} PL-$IMPORT_LINE to import" + if (skipped.isNotEmpty()) ", ${skipped.size} skipped" else "")
        }
        pl1.forEach { (i, r) ->
            HorizontalDivider()
            val ok = r.problems.isEmpty()
            Row(verticalAlignment = Alignment.Top) {
                Checkbox(checked = ok && i !in unticked, enabled = ok,
                    onCheckedChange = { unticked = if (it) unticked - i else unticked + i })
                Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${r.panel} (${r.model})", fontWeight = FontWeight.Medium)
                    Caption("PL-${r.line} · ${if (r.shift.isEmpty()) "shift ?" else "${r.shift} shift"} · ${r.date?.let { fmtDate(it) } ?: "date?"}" +
                        if (r.runTime.isNotEmpty()) " · ${r.runTime}" else "")
                    Text("Qty ${r.qty ?: "?"} · Hold ${r.hold ?: "?"} · FTT ${r.ftt?.let { fmtPct(it, 1) } ?: "?"}",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("Scrap ${r.scrap ?: 0} → main dashboard · DT ${r.dtMin ?: 0} min" +
                        if ((r.dtMin ?: 0) > 0) " (${r.dtCause.ifBlank { "Not specified" }})" else "",
                        style = MaterialTheme.typography.bodyMedium)
                    val warn = buildList {
                        addAll(r.problems)
                        val inMaster = data.parts.any { it.name.equals(r.panel, true) }
                        if (!inMaster) add("panel not in Masters – add it with its price")
                        if ((r.scrap ?: 0) > 0 && r.date != null && data.days.none { it.date == r.date })
                            add("no main daily entry for this date yet – add vehicles rolled out for rejection cost")
                        if (r.date != null && data.panels.any { it.date == r.date && it.panel.equals(r.panel, true) && it.shift == r.shift.ifEmpty { "?" } })
                            add("already imported – saving replaces it")
                    }
                    warn.forEach { Caption("• $it", if (it in r.problems) BadColor else MaterialTheme.colorScheme.tertiary) }
                }
            }
        }
        if (skipped.isNotEmpty()) {
            HorizontalDivider()
            Caption("Skipped (not PL-$IMPORT_LINE): " + skipped.joinToString(", ") { "${it.value.panel} PL-${it.value.line ?: "?"}" })
        }
        val toSave = pl1.filter { it.value.problems.isEmpty() && it.index !in unticked }.map { it.value }
        if (pl1.isNotEmpty()) {
            Button(onClick = {
                update { d -> toSave.fold(d) { acc, r -> applyRecord(acc, r) } }
                msg = "Saved ${toSave.size} panel report(s)."
                text = ""
            }, enabled = toSave.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Save ${toSave.size} checked") }
        }
        Message(msg, true)
    }
}
