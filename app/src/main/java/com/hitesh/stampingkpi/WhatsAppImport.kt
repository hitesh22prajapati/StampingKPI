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
    val qty: Int?,          // total parts (per-side qty × sides for LH/RH or Upper/Lower panels)
    val sides: Int,
    val hold: Int?,
    val scrap: Int?,
    val dtMin: Int?,
    val causes: List<Pair<String, Int>>,
    val runTime: String
) {
    val key get() = "wa:$date|${normKey(model)}|${normKey(panel)}|$shift"
    val ftt: Double? get() = if (qty == null || hold == null || qty == 0) null else 100.0 - pct(hold, qty)
    val problems: List<String> get() = buildList {
        if (date == null) add("no date")
        if (qty == null) add("no Qty")
        if (qty != null && hold != null && hold > qty) add("Hold more than Qty")
    }
    val isReport get() = line != null || qty != null
}

private val IC = setOf(RegexOption.IGNORE_CASE)
private val HEADER = Regex("""^\*?\s*([^*()]+?)\s*\(\s*([^()]+?)\s*\)\s*\*?\s*$""")
private val LABEL = Regex("""^\*?\s*(pl\b|pl-|p/l|date|qty|quantity|hold|scrap|ftt|dt\b|d/t|die|downtime|down time|run|r\.t|r/t|rt\b|shift|[abc]\s*-?\s*shift|rh\b|lh\b|upper|lower|u\b|l\b|spm|remark)""", IC)
private val R_LINE = Regex("""^\*?\s*P\s*/?\s*L\s*[-_ ]?\s*(\d+)""", IC)
private val R_SHIFT = Regex("""\b([ABC])\s*-?\s*SHIFT\b|\bSHIFT\s*[-:=]?\s*([ABC])\b""", IC)
private const val DATE_NUM = """(\d{1,3})\s*[-/.]\s*(\d{1,2})\s*[-/.]\s*(\d{2,4})"""
private val R_DATE = Regex("""^\s*date\s*[-:=]*\s*$DATE_NUM""", IC)
private val R_DATE_LABEL_ONLY = Regex("""^\s*date\s*[-:=]*\s*$""", IC)
private val R_BARE_DATE = Regex("""^$DATE_NUM""")
private val R_FIELD = Regex("""^\s*(?:die\s+)?(qty|quantity|hold|scrap|ftt|dt|d/t|downtime|down time)\b\s*[-:=]*\s*(.*)$""", IC)
private val R_SUB = Regex("""\b(rh|lh|upper|lower|up|low|u|l)\s*[-:=]*\s*(\d+)""", IC)
private val R_SUBLINE = Regex("""^\s*(rh|lh|upper|lower|up|low|u|l)\s*[-:=]*\s*(\d+)""", IC)
private val R_RUN = Regex("""^\s*(run\s*time|r\.t|r/t|rt)\s*[-:=]*\s*(.*)$""", IC)
private val R_LEAD = Regex("""^\s*(\d+)""")
private val R_MIN = Regex("""(\d+)\s*(min(ute)?s?)\b""", IC)
private val R_TRAIL = Regex("""(\d+)\s*$""")
// WhatsApp adds "[11/12/26, 11:52 pm] Name: " when several messages are copied, or "12/11/26, 11:52 PM - Name: " in exports
private val R_WA_PREFIX = Regex("""^\[[^\]]*\]\s*[^:]{1,60}:\s*|^\d{1,2}/\d{1,2}/\d{2,4},\s*\d{1,2}:\d{2}[^-]*-\s*[^:]{1,60}:\s*""")

private fun lead(s: String) = R_LEAD.find(s)?.groupValues?.get(1)?.toIntOrNull()
private fun side(k: String) = when (k.lowercase()) { "up", "upper" -> "u"; "low", "lower" -> "l"; else -> k.lowercase() }
private fun toDate(m: MatchResult): String? = try {
    var y = m.groupValues[3].toInt(); if (y < 100) y += 2000
    LocalDate.of(y, m.groupValues[2].toInt(), m.groupValues[1].toInt()).toString()
} catch (e: Exception) { null }

/** "wr 8 min, split 4min, sc 4" -> [(wr,8),(split,4),(sc,4)] when the parts add up to the total. */
private fun splitCauses(total: Int, txt: String): List<Pair<String, Int>>? {
    val parts = txt.split(Regex("""[,+&/]|\sand\s""")).map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 2) return null
    val out = mutableListOf<Pair<String, Int>>()
    for (p in parts) {
        val m = R_MIN.find(p) ?: R_LEAD.find(p) ?: R_TRAIL.find(p) ?: return null
        val g = m.groups[1]!!
        val cause = (p.substring(0, g.range.first) + p.substring(m.range.last + 1)).trim(' ', '-', ':', ',', '.')
        if (cause.isEmpty()) return null
        out += cause to g.value.toInt()
    }
    return if (out.sumOf { it.second } == total) out else null
}

fun parseWhatsApp(text: String): List<WaRecord> {
    val blocks = mutableListOf<MutableList<String>>()
    var open = false
    for (raw in text.lines()) {
        val clean = raw.replace('‎', ' ').replace(' ', ' ').replace("⁠", "").replace("<This message was edited>", "")
        val hasPrefix = R_WA_PREFIX.containsMatchIn(clean)
        var l = clean.replace(R_WA_PREFIX, "").trim()
        if (!HEADER.matches(l)) l = l.replace("*", "").trim()
        if (HEADER.matches(l) && !LABEL.containsMatchIn(l.take(12)) ) { blocks.add(mutableListOf(l)); open = true }
        else if (hasPrefix) open = false            // a new, different message ends the report
        else if (open && l.isNotBlank()) blocks.last().add(l)
    }
    return blocks.map { b -> parseBlock(b) }
}

private fun parseBlock(b: List<String>): WaRecord {
    val h = HEADER.find(b[0])!!
    var line: String? = null; var shift = ""; var date: String? = null
    var qty: Int? = null; var hold: Int? = null; var scrap: Int? = null
    var dtMin: Int? = null; var causes: List<Pair<String, Int>> = emptyList(); var run = ""
    var cur: String? = null; var wantDate = false
    val subs = mapOf("hold" to mutableMapOf<String, Int>(), "scrap" to mutableMapOf(), "ftt" to mutableMapOf(), "qty" to mutableMapOf())
    for (l in b.drop(1)) {
        if (wantDate) {
            wantDate = false
            val m = R_BARE_DATE.find(l)
            if (m != null) { date = toDate(m) ?: date; continue }
        }
        if (R_DATE_LABEL_ONLY.matches(l)) { wantDate = true; continue }
        R_LINE.find(l)?.let { line = it.groupValues[1].trimStart('0').ifEmpty { "0" } }
        R_SHIFT.find(l)?.let { shift = (it.groupValues[1] + it.groupValues[2]).uppercase() }
        val dm = R_DATE.find(l)
        if (dm != null) { date = toDate(dm) ?: date; cur = null; continue }
        R_RUN.find(l)?.let { run = it.groupValues[2].trim(); cur = null; return@let }
        val fm = R_FIELD.find(l)
        if (fm != null) {
            val f = when (val w = fm.groupValues[1].lowercase()) { "quantity" -> "qty"; "d/t", "downtime", "down time" -> "dt"; else -> w }
            val rest = fm.groupValues[2]
            cur = f
            when (f) {
                "hold", "scrap", "ftt" -> {
                    val v = lead(rest)
                    if (v == null) R_SUB.findAll(rest).forEach { subs.getValue(f)[side(it.groupValues[1])] = it.groupValues[2].toInt() }
                    if (f == "hold") hold = v ?: 0
                    if (f == "scrap") scrap = v ?: 0
                }
                "qty" -> {
                    qty = lead(rest)
                    if (qty == null) R_SUB.findAll(rest).forEach { subs.getValue("qty")[side(it.groupValues[1])] = it.groupValues[2].toInt() }
                }
                "dt" -> {
                    val r = rest.trim()
                    val v = lead(r) ?: if (r.isEmpty() || r.lowercase().startsWith("nil")) 0 else null
                    dtMin = v
                    val cause = Regex("""\((.*)\)""").find(r)?.groupValues?.get(1)?.trim()
                        ?: r.replace(Regex("""^\d+\s*(min(ute)?s?)?\.?\s*[-,:]?\s*""", IC), "").trim()
                    if (v != null && v > 0) causes = splitCauses(v, cause) ?: listOf(cause.ifBlank { "Not specified" } to v)
                }
            }
            continue
        }
        val sm = R_SUBLINE.find(l)
        if (sm != null && cur in setOf("hold", "scrap", "ftt", "qty")) {
            subs.getValue(cur!!)[side(sm.groupValues[1])] = sm.groupValues[2].toInt(); continue
        }
        if (LABEL.containsMatchIn(l.take(12))) cur = null
    }
    if (subs.getValue("hold").isNotEmpty()) hold = subs.getValue("hold").values.sum()
    if (subs.getValue("scrap").isNotEmpty()) scrap = subs.getValue("scrap").values.sum()
    val sides: Int
    if (subs.getValue("qty").isNotEmpty()) {
        qty = subs.getValue("qty").values.sum(); sides = 1
    } else {
        sides = maxOf(1, subs.getValue("hold").size, subs.getValue("scrap").size, subs.getValue("ftt").size)
        qty = qty?.let { it * sides }
    }
    return WaRecord(h.groupValues[1].trim(), h.groupValues[2].trim(), line, shift, date, qty, sides, hold, scrap, dtMin, causes, run)
}

// ---------- Matching names to the part master ----------

fun normKey(s: String): String = buildString(s.length) {
    for (ch in s) { val u = ch.uppercaseChar(); if (u in 'A'..'Z' || u in '0'..'9') append(u) }
}
private fun tidy(s: String) = s.trim().replace(Regex("""\s+"""), " ").uppercase()

private fun editDistance(a: String, b: String): Int {
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var prev = dp[0]; dp[0] = i
        for (j in 1..b.length) {
            val tmp = dp[j]
            dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = tmp
        }
    }
    return dp[b.length]
}

/** Returns (model, panel) using the master's spelling where possible, else earlier entries' spelling, else tidied text. */
fun resolveNames(d: AppData, model: String, panel: String): Pair<String, String> {
    val mk = normKey(model); val pk = normKey(panel)
    val knownModels = (d.parts.map { it.model } + d.panels.map { it.model }).filter { it.isNotBlank() }.distinct()
    val m = knownModels.firstOrNull { normKey(it) == mk }
        ?: knownModels.firstOrNull { mk.length >= 4 && editDistance(normKey(it), mk) <= 2 }
        ?: tidy(model)
    fun matches(p: Part) = normKey(p.name) == pk || p.aliases.split(',').any { it.isNotBlank() && normKey(it) == pk }
    val part = d.parts.firstOrNull { normKey(it.model) == normKey(m) && matches(it) } ?: d.parts.firstOrNull { matches(it) }
    val pn = part?.name
        ?: d.panels.firstOrNull { normKey(it.model) == normKey(m) && normKey(it.panel) == pk }?.panel
        ?: tidy(panel)
    return (part?.model?.ifBlank { null } ?: m) to pn
}

/** Saves one record: panel qty (individual), downtime (individual) and scrap (main dashboard). Re-importing replaces. */
fun applyRecord(d: AppData, r: WaRecord): AppData {
    val date = r.date ?: return d
    val qty = r.qty ?: return d
    val (model, panel) = resolveNames(d, r.model, r.panel)
    val now = System.nanoTime()
    val shift = r.shift.ifEmpty { "?" }
    val panels = d.panels.filterNot { it.date == date && normKey(it.model) == normKey(model) && normKey(it.panel) == normKey(panel) && it.shift == shift } +
        PanelEntry(now, date, model, panel, qty, r.hold ?: 0, shift)
    val known = knownCauses(d)
    val downs = d.downtimes.filterNot { it.src == r.key } + r.causes.mapIndexed { i, (c, m) ->
        DowntimeEntry(now + 1 + i, date, model, panel, known.firstOrNull { it.equals(c, true) } ?: c, m, r.key)
    }
    var scrap = d.scrap.filterNot { it.src == r.key }
    if ((r.scrap ?: 0) > 0) scrap = scrap + ScrapEntry(now + 100, date, panel, r.scrap!!, r.key)
    return d.copy(panels = panels, downtimes = downs, scrap = scrap)
}

fun readClipboard(ctx: Context): String {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = cm.primaryClip ?: return ""
    return (0 until clip.itemCount).joinToString("\n") { clip.getItemAt(it).coerceToText(ctx).toString() }
}

private const val SHOW_LIMIT = 40

@Composable
fun WhatsAppCard(data: AppData, update: ((AppData) -> AppData) -> Unit, sharedText: String?, onSharedUsed: () -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var bigText by remember { mutableStateOf<String?>(null) }   // exported chats are too long to edit
    var msg by rememberSaveable { mutableStateOf<String?>(null) }
    var unticked by remember { mutableStateOf(setOf<Int>()) }
    var showAll by remember { mutableStateOf(false) }
    val source = bigText ?: text
    val all = remember(source) { parseWhatsApp(source) }

    fun alreadyIn(r: WaRecord): Boolean {
        val date = r.date ?: return false
        val (m, p) = resolveNames(data, r.model, r.panel)
        val sh = r.shift.ifEmpty { "?" }
        return data.panels.any { it.date == date && it.shift == sh && normKey(it.panel) == normKey(p) && normKey(it.model) == normKey(m) }
    }
    fun load(t: String) {
        if (t.length > 6000) { bigText = t; text = "" } else { text = t; bigText = null }
        msg = null; showAll = false
        unticked = parseWhatsApp(t).withIndex().filter { it.value.line == IMPORT_LINE && alreadyIn(it.value) }.map { it.index }.toSet()
    }
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) { load(sharedText); onSharedUsed() }
    }

    SectionCard {
        Text("Paste from WhatsApp", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Caption("Long-press the panel messages in the group (select several), tap Copy, then Paste here. Only PL-$IMPORT_LINE reports are imported.")
        Caption("Whole history: WhatsApp group > ⋮ > More > Export chat > Without media > Tool and Die DPR.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { load(readClipboard(ctx)) }, modifier = Modifier.weight(1f)) { Text("Paste") }
            OutlinedButton(onClick = { text = ""; bigText = null; msg = null }, modifier = Modifier.weight(1f)) { Text("Clear") }
        }
        bigText?.let { Caption("Chat file loaded (${fmtInt(it.lines().size)} lines).") }
        if (bigText == null && text.isNotBlank()) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text("Pasted text (fix typos here)") },
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
            )
        }
        val records = all.withIndex().filter { it.value.isReport }
        val pl1 = records.filter { it.value.line == IMPORT_LINE }.sortedByDescending { it.value.date ?: "" }
        val skipped = records.count { it.value.line != null && it.value.line != IMPORT_LINE }
        if (source.isNotBlank() && pl1.isEmpty()) Caption("No PL-$IMPORT_LINE panel reports found. A report starts with a line like *BSO RH (NEXON)*.", BadColor)
        if (pl1.isNotEmpty()) {
            val dates = pl1.mapNotNull { it.value.date }
            Caption("Found ${pl1.size} PL-$IMPORT_LINE report(s)" +
                (if (dates.isNotEmpty()) " from ${fmtDate(dates.min())} to ${fmtDate(dates.max())}" else "") +
                (if (skipped > 0) "; $skipped other-line reports skipped" else "") + ". Already-imported ones are unticked.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { unticked = emptySet() }, modifier = Modifier.weight(1f)) { Text("Tick all") }
                OutlinedButton(onClick = { unticked = pl1.map { it.index }.toSet() }, modifier = Modifier.weight(1f)) { Text("Untick all") }
            }
        }
        val shown = if (showAll) pl1 else pl1.take(SHOW_LIMIT)
        shown.forEach { (i, r) ->
            HorizontalDivider()
            val ok = r.problems.isEmpty()
            val (m, p) = resolveNames(data, r.model, r.panel)
            Row(verticalAlignment = Alignment.Top) {
                Checkbox(checked = ok && i !in unticked, enabled = ok,
                    onCheckedChange = { unticked = if (it) unticked - i else unticked + i })
                Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("$p ($m)", fontWeight = FontWeight.Medium)
                    Caption("PL-${r.line} · ${if (r.shift.isEmpty()) "shift ?" else "${r.shift} shift"} · ${r.date?.let { fmtDate(it) } ?: "date?"}" +
                        if (r.runTime.isNotEmpty()) " · ${r.runTime}" else "")
                    Text("Qty ${r.qty?.let { fmtInt(it) } ?: "?"}" + (if (r.sides > 1) " (${r.sides} sides)" else "") +
                        " · Hold ${r.hold ?: 0} · FTT ${r.ftt?.let { fmtPct(it, 1) } ?: "?"}", style = MaterialTheme.typography.bodyMedium)
                    Text("Scrap ${r.scrap ?: 0} → main · DT ${r.dtMin ?: 0} min" +
                        if (r.causes.isNotEmpty()) " (" + r.causes.joinToString(", ") { "${it.first} ${it.second}" } + ")" else "",
                        style = MaterialTheme.typography.bodyMedium)
                    val warn = buildList {
                        addAll(r.problems)
                        if (r.dtMin == null) add("DT not read as minutes – counted as 0")
                        if (data.parts.none { normKey(it.name) == normKey(p) }) add("panel not in Masters – add it with its price")
                        if (alreadyIn(r)) add("already imported – tick to replace")
                    }
                    warn.forEach { Caption("• $it", if (it in r.problems) BadColor else MaterialTheme.colorScheme.tertiary) }
                }
            }
        }
        if (!showAll && pl1.size > SHOW_LIMIT) {
            OutlinedButton(onClick = { showAll = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Show all ${pl1.size} (only the newest $SHOW_LIMIT shown)")
            }
        }
        val toSave = pl1.filter { it.value.problems.isEmpty() && it.index !in unticked }.map { it.value }
        if (pl1.isNotEmpty()) {
            Button(onClick = {
                update { d -> toSave.fold(d) { acc, r -> applyRecord(acc, r) } }
                msg = "Saved ${toSave.size} report(s). Main daily totals updated – enter vehicles rolled out for those dates."
                text = ""; bigText = null
            }, enabled = toSave.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Save ${toSave.size} ticked") }
        }
        Message(msg, true)
    }
}
