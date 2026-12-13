package com.hitesh.stampingkpi

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

const val APP_NAME = "Tool and Die DPR"
const val MIME_PDF = "application/pdf"
const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Everything one report covers: the month of the latest entry, up to that day. */
class Report(all: AppData) {
    val day: String = reportDay(all) ?: todayIso()
    val month = day.substring(0, 7)
    private fun inMonth(date: String) = date.startsWith(month) && date <= day
    val data = all.copy(
        days = all.days.filter { inMonth(it.date) },
        scrap = all.scrap.filter { inMonth(it.date) },
        panels = all.panels.filter { inMonth(it.date) },
        downtimes = all.downtimes.filter { inMonth(it.date) }
    )
    val summary = summarize(data)
    val trend = trend(data)
    val byPart = byPart(data)
    val price = all.parts.associate { it.name to it.price }
    val model = all.parts.associate { it.name to it.model }
    val indDay = individualDay(data)
    val panelFtt = indDay?.let { panelFtt(data, it) } ?: emptyList()
    val partDowntime = indDay?.let { partDowntime(data, it) } ?: emptyList()
    val causes = indDay?.let { causeTotals(data, it) } ?: emptyList()
    val monthLabel: String = LocalDate.parse(day).format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))
    val fileBase = "$APP_NAME - $monthLabel"
    val isEmpty = all.days.isEmpty() && all.panels.isEmpty() && all.downtimes.isEmpty()
}

fun dayCost(r: Report, date: String) = r.data.scrap.filter { it.date == date }.sumOf { it.qty * (r.price[it.part] ?: 0.0) }

// =====================================================================
// Sharing
// =====================================================================

fun exportAndSend(ctx: Context, all: AppData, excel: Boolean, email: Boolean) {
    val r = Report(all)
    if (r.isEmpty) {
        Toast.makeText(ctx, "Nothing to export yet. Enter some data first.", Toast.LENGTH_LONG).show()
        return
    }
    val dir = File(ctx.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
    val file = File(dir, r.fileBase + if (excel) ".xlsx" else ".pdf")
    try {
        if (excel) writeXlsx(file, r) else writePdf(file, r)
    } catch (e: Exception) {
        Toast.makeText(ctx, "Couldn't create the file: ${e.message}", Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    val subject = "$APP_NAME – ${fmtDate(r.day)}"
    val body = "Please find attached the $APP_NAME report (day ${fmtDate(r.day)}, MTD ${r.monthLabel})."
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (excel) MIME_XLSX else MIME_PDF
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (email) {
        // Only email apps can answer a mailto: selector
        val mail = Intent(send).apply { selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) }
        try {
            ctx.startActivity(mail)
            return
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "No email app found, showing all apps.", Toast.LENGTH_SHORT).show()
        }
    }
    ctx.startActivity(Intent.createChooser(send, "Share report"))
}

// =====================================================================
// Excel (.xlsx) — written directly, no library needed
// =====================================================================

private sealed class Cell {
    data class T(val text: String, val s: Int = ST_TEXT) : Cell()
    data class N(val v: Double, val s: Int) : Cell()
}

private const val ST_HEAD = 1
private const val ST_TEXT = 2
private const val ST_INT = 3
private const val ST_PCT2 = 4
private const val ST_PCT1 = 5
private const val ST_INR0 = 6
private const val ST_INR1 = 7
private const val ST_TITLE = 8
private const val ST_MUTED = 9
private const val ST_OK = 10
private const val ST_MISS = 11
private const val ST_BOLD = 12
private const val BOLD_OFFSET = 10 // ST_INT+10 = bold int, … ST_INR1+10 = bold inr1

private class Sheet(val name: String, val widths: List<Double>) {
    val rows = mutableListOf<List<Cell?>>()
    fun row(vararg c: Cell?) { rows.add(c.toList()) }
    fun blank() { rows.add(emptyList()) }
}

private fun t(s: String, st: Int = ST_TEXT) = Cell.T(s, st)
private fun n(v: Number, st: Int) = Cell.N(v.toDouble(), st)
private fun shortDate(iso: String) = LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("dd-MMM-yy", Locale.ENGLISH))

private fun writeXlsx(file: File, r: Report) {
    val sheets = mutableListOf<Sheet>()
    val tg = r.data.targets

    // Summary
    sheets += Sheet("Summary", listOf(32.0, 14.0, 14.0, 12.0, 12.0, 12.0)).apply {
        row(t(APP_NAME, ST_TITLE))
        row(t("Day: ${fmtDate(r.day)}   ·   MTD: ${r.monthLabel} up to that day", ST_MUTED))
        blank()
        row(t("KPI", ST_HEAD), t("Day", ST_HEAD), t("MTD", ST_HEAD), t("Target", ST_HEAD), t("Day status", ST_HEAD), t("MTD status", ST_HEAD))
        val s = r.summary
        if (s == null) row(t("No main daily data this month"))
        else {
            fun st(ok: Boolean) = if (ok) t("OK", ST_OK) else t("MISS", ST_MISS)
            row(t("Downtime %"), n(s.dtDayPct / 100, ST_PCT2), n(s.dtMtdPct / 100, ST_PCT2), t("≤ ${trimNum(tg.downtimeMax)}%"),
                st(s.dtDayPct <= tg.downtimeMax), st(s.dtMtdPct <= tg.downtimeMax))
            row(t("Downtime (min)"), n(s.dtDayMin, ST_INT), n(s.dtMtdMin, ST_INT))
            row(t("FTT %"), n(s.fttDayPct / 100, ST_PCT1), n(s.fttMtdPct / 100, ST_PCT1), t("≥ ${trimNum(tg.fttMin)}%"),
                st(s.fttDayPct >= tg.fttMin), st(s.fttMtdPct >= tg.fttMin))
            row(t("Hold qty"), n(s.holdDay, ST_INT), n(s.holdMtd, ST_INT))
            row(t("Qty produced"), n(s.partsDay, ST_INT), n(s.partsMtd, ST_INT))
            row(t("Rejection cost / vehicle (₹)"), n(s.rejDayPerVeh, ST_INR1), n(s.rejMtdPerVeh, ST_INR1), t("≤ ₹${trimNum(tg.rejMax)}"),
                st(s.rejDayPerVeh <= tg.rejMax), st(s.rejMtdPerVeh <= tg.rejMax))
            row(t("Rejection cost total (₹)"), n(s.rejDayCost, ST_INR0), n(s.rejMtdCost, ST_INR0))
            val dayE = r.data.days.firstOrNull { it.date == s.day }
            row(t("Vehicles rolled out"), n(dayE?.rollout ?: 0, ST_INT), n(r.data.days.sumOf { it.rollout }, ST_INT))
        }
    }

    // Daily
    sheets += Sheet("Daily", listOf(12.0, 12.0, 12.0, 10.0, 10.0, 12.0, 12.0, 11.0, 14.0, 14.0)).apply {
        row(*listOf("Date", "Vehicles rolled out", "Qty produced", "Hold qty", "FTT %", "Production time min", "Downtime min",
            "Downtime %", "Rejection cost ₹", "Rej cost / vehicle ₹").map { t(it, ST_HEAD) }.toTypedArray())
        r.data.days.sortedBy { it.date }.forEach { d ->
            val cost = dayCost(r, d.date)
            row(t(shortDate(d.date)), n(d.rollout, ST_INT), n(d.partsProduced, ST_INT), n(d.holdQty, ST_INT),
                n((100 - pct(d.holdQty, d.partsProduced)) / 100, ST_PCT1), n(d.availableMin, ST_INT), n(d.downtimeMin, ST_INT),
                n(pct(d.downtimeMin, d.availableMin) / 100, ST_PCT2), n(cost, ST_INR0),
                n(if (d.rollout == 0) 0.0 else cost / d.rollout, ST_INR1))
        }
        r.summary?.let { s ->
            val ds = r.data.days
            row(t("MTD total", ST_BOLD), n(ds.sumOf { it.rollout }, ST_INT + BOLD_OFFSET), n(s.partsMtd, ST_INT + BOLD_OFFSET),
                n(s.holdMtd, ST_INT + BOLD_OFFSET), n(s.fttMtdPct / 100, ST_PCT1 + BOLD_OFFSET),
                n(ds.sumOf { it.availableMin }, ST_INT + BOLD_OFFSET), n(s.dtMtdMin, ST_INT + BOLD_OFFSET),
                n(s.dtMtdPct / 100, ST_PCT2 + BOLD_OFFSET), n(s.rejMtdCost, ST_INR0 + BOLD_OFFSET), n(s.rejMtdPerVeh, ST_INR1 + BOLD_OFFSET))
        }
    }

    // Scrap
    sheets += Sheet("Scrap", listOf(12.0, 26.0, 12.0, 8.0, 12.0, 12.0)).apply {
        row(*listOf("Date", "Part", "Model", "Qty", "Price ₹", "Cost ₹").map { t(it, ST_HEAD) }.toTypedArray())
        r.data.scrap.sortedWith(compareBy<ScrapEntry> { it.date }.thenBy { it.id }).forEach { e ->
            val p = r.price[e.part] ?: 0.0
            row(t(shortDate(e.date)), t(e.part), t(r.model[e.part] ?: ""), n(e.qty, ST_INT), n(p, ST_INR0), n(p * e.qty, ST_INR0))
        }
    }

    sheets += Sheet("Scrap by part", listOf(26.0, 12.0, 10.0, 14.0)).apply {
        row(*listOf("Part", "Model", "MTD qty", "MTD cost ₹").map { t(it, ST_HEAD) }.toTypedArray())
        r.byPart.forEach { row(t(it.part), t(it.model), n(it.qty, ST_INT), n(it.cost, ST_INR0)) }
    }

    sheets += Sheet("Part master", listOf(26.0, 12.0, 12.0)).apply {
        row(*listOf("Part", "Model", "Price ₹").map { t(it, ST_HEAD) }.toTypedArray())
        r.data.parts.sortedBy { it.name.lowercase() }.forEach { row(t(it.name), t(it.model), n(it.price, ST_INR0)) }
    }

    // Individual tracking
    sheets += Sheet("Panel FTT", listOf(14.0, 24.0, 12.0, 10.0, 10.0, 12.0, 10.0, 10.0)).apply {
        row(*listOf("Model", "Panel", "Day produced", "Day held", "Day FTT %", "MTD produced", "MTD held", "MTD FTT %")
            .map { t(it, ST_HEAD) }.toTypedArray())
        r.panelFtt.forEach { p ->
            row(t(p.model), t(p.panel), n(p.dayProduced, ST_INT), n(p.dayHeld, ST_INT),
                p.dayFtt?.let { n(it / 100, ST_PCT1) } ?: t("—"),
                n(p.mtdProduced, ST_INT), n(p.mtdHeld, ST_INT), n(p.mtdFtt / 100, ST_PCT1))
        }
        blank()
        row(t("Daily panel entries", ST_BOLD))
        row(*listOf("Date", "Model", "Panel", "Produced", "Held", "FTT %").map { t(it, ST_HEAD) }.toTypedArray())
        r.data.panels.sortedWith(compareBy<PanelEntry> { it.date }.thenBy { it.model }.thenBy { it.panel }).forEach { e ->
            row(t(shortDate(e.date)), t(e.model), t(e.panel), n(e.produced, ST_INT), n(e.held, ST_INT),
                n((100 - pct(e.held, e.produced)) / 100, ST_PCT1))
        }
    }

    sheets += Sheet("Downtime by part", listOf(14.0, 24.0, 10.0, 10.0, 10.0, 28.0)).apply {
        row(*listOf("Model", "Panel", "Day min", "MTD min", "Share %", "Top issue").map { t(it, ST_HEAD) }.toTypedArray())
        r.partDowntime.forEach { p ->
            row(t(p.model), t(p.panel), n(p.dayMin, ST_INT), n(p.mtdMin, ST_INT), n(p.share / 100, ST_PCT1), t(p.topCause))
        }
    }

    sheets += Sheet("Downtime by issue", listOf(32.0, 10.0, 12.0, 10.0)).apply {
        row(*listOf("Issue", "MTD min", "Occurrences", "Share %").map { t(it, ST_HEAD) }.toTypedArray())
        r.causes.forEach { c -> row(t(c.cause), n(c.minutes, ST_INT), n(c.count, ST_INT), n(c.share / 100, ST_PCT1)) }
        blank()
        row(t("Downtime log", ST_BOLD))
        row(*listOf("Date", "Model", "Panel", "Issue", "Minutes").map { t(it, ST_HEAD) }.toTypedArray())
        r.data.downtimes.sortedWith(compareBy<DowntimeEntry> { it.date }.thenBy { it.id }).forEach { e ->
            row(t(shortDate(e.date)), t(e.model), t(e.panel), t(e.cause), n(e.minutes, ST_INT))
        }
    }

    ZipOutputStream(FileOutputStream(file)).use { z ->
        fun put(name: String, text: String) {
            z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry()
        }
        put("[Content_Types].xml", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            sheets.indices.forEach {
                append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("</Types>")
        })
        put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        put("xl/workbook.xml", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
            sheets.forEachIndexed { i, s -> append("""<sheet name="${xml(s.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
            append("</sheets></workbook>")
        })
        put("xl/_rels/workbook.xml.rels", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            sheets.indices.forEach {
                append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""")
            }
            append("""<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        })
        put("xl/styles.xml", STYLES)
        sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s)) }
    }
}

private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun colName(i: Int): String {
    var n = i + 1; val sb = StringBuilder()
    while (n > 0) { val m = (n - 1) % 26; sb.insert(0, ('A' + m)); n = (n - 1) / 26 }
    return sb.toString()
}

private fun sheetXml(s: Sheet) = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
    if (s.rows.isNotEmpty() && s.name != "Summary") {
        append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
    }
    append("<cols>")
    s.widths.forEachIndexed { i, w -> append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
    append("</cols><sheetData>")
    s.rows.forEachIndexed { ri, row ->
        val r = ri + 1
        val isHead = row.any { it is Cell.T && it.s == ST_HEAD }
        append(if (isHead) """<row r="$r" ht="30" customHeight="1">""" else """<row r="$r">""")
        row.forEachIndexed { ci, c ->
            val ref = colName(ci) + r
            when (c) {
                is Cell.T -> append("""<c r="$ref" t="inlineStr" s="${c.s}"><is><t xml:space="preserve">${xml(c.text)}</t></is></c>""")
                is Cell.N -> append("""<c r="$ref" s="${c.s}"><v>${if (c.v.isFinite()) c.v else 0.0}</v></c>""")
                null -> {}
            }
        }
        append("</row>")
    }
    append("</sheetData></worksheet>")
}

// Style ids: 0 default, 1 header, 2 text, 3 int, 4 pct2, 5 pct1, 6 inr0, 7 inr1, 8 title, 9 muted,
// 10 OK, 11 MISS, 12 bold text, 13 bold int, 14 bold pct2, 15 bold pct1, 16 bold inr0, 17 bold inr1
private val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="3"><numFmt numFmtId="164" formatCode="0.0%"/><numFmt numFmtId="165" formatCode="&quot;₹&quot;#,##0"/><numFmt numFmtId="166" formatCode="&quot;₹&quot;#,##0.0"/></numFmts>
<fonts count="7">
<font><sz val="11"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
<font><b/><sz val="16"/><name val="Calibri"/></font>
<font><sz val="10"/><color rgb="FF667085"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><color rgb="FF1B873F"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><color rgb="FFC62828"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><name val="Calibri"/></font>
</fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF1E3A8A"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border>
<border><left style="thin"><color rgb="FFD0D5DD"/></left><right style="thin"><color rgb="FFD0D5DD"/></right><top style="thin"><color rgb="FFD0D5DD"/></top><bottom style="thin"><color rgb="FFD0D5DD"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="18">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/>
<xf numFmtId="3" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
<xf numFmtId="10" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
<xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
<xf numFmtId="166" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="4" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center"/></xf>
<xf numFmtId="0" fontId="5" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center"/></xf>
<xf numFmtId="0" fontId="6" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1"/>
<xf numFmtId="3" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1"/>
<xf numFmtId="10" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1"/>
<xf numFmtId="164" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1"/>
<xf numFmtId="165" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1"/>
<xf numFmtId="166" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1"/>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

// =====================================================================
// PDF — A4, drawn with Android's PdfDocument
// =====================================================================

private const val PW = 595f
private const val PH = 842f
private const val M = 36f
private const val NAVY = 0xFF1E3A8A.toInt()
private const val GOOD = 0xFF1B873F.toInt()
private const val BAD = 0xFFC62828.toInt()
private const val BAR = 0xFF3E6FD8.toInt()
private const val GRID = 0xFFE4E7EC.toInt()
private const val MUT = 0xFF667085.toInt()
private const val PANEL = 0xFFF5F7FA.toInt()
private const val BLACK = 0xFF111111.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

private class Pdf(val r: Report) {
    val doc = PdfDocument()
    var pageNo = 0
    lateinit var page: PdfDocument.Page
    lateinit var c: Canvas
    var y = 0f

    fun paint(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint().apply {
        this.color = color; textSize = size; isAntiAlias = true; textAlign = align
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    fun fill(color: Int) = Paint().apply { this.color = color; style = Paint.Style.FILL; isAntiAlias = true }

    fun newPage(title: String) {
        if (pageNo > 0) doc.finishPage(page)
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(PW.toInt(), PH.toInt(), pageNo).create())
        c = page.canvas
        c.drawRect(0f, 0f, PW, 70f, fill(NAVY))
        c.drawText(title, M, 34f, paint(WHITE, 18f, true))
        c.drawText("Day: ${fmtDate(r.day)}   ·   MTD: ${r.monthLabel} up to that day", M, 54f, paint(WHITE, 10f))
        c.drawText("Generated ${fmtDate(todayIso())}  ·  page $pageNo", PW - M, 54f, paint(WHITE, 9f, align = Paint.Align.RIGHT))
        y = 90f
    }

    fun ensure(h: Float, title: String) { if (y + h > PH - 40f) newPage(title) }

    fun heading(text: String) { c.drawText(text, M, y + 12f, paint(BLACK, 12f, true)); y += 20f }

    /** Table with alternating rows; colors per cell optional. */
    fun table(title: String, contTitle: String, headers: List<String>, rows: List<List<Pair<String, Int?>>>, widths: List<Float>, right: Set<Int>, boldLast: Boolean = false) {
        val rh = 14f
        ensure(20f + rh * 2, contTitle)
        heading(title)
        fun header() {
            c.drawRect(M, y, M + widths.sum(), y + rh, fill(NAVY))
            var x = M
            headers.forEachIndexed { i, h ->
                if (i in right) c.drawText(h, x + widths[i] - 4f, y + 10f, paint(WHITE, 7f, true, Paint.Align.RIGHT))
                else c.drawText(h, x + 4f, y + 10f, paint(WHITE, 7f, true))
                x += widths[i]
            }
            y += rh
        }
        header()
        if (rows.isEmpty()) { c.drawText("Nothing this month.", M + 4f, y + 10f, paint(MUT, 7.5f)); y += rh }
        rows.forEachIndexed { ri, row ->
            if (y + rh > PH - 40f) { newPage(contTitle); header() }
            if (ri % 2 == 1) c.drawRect(M, y, M + widths.sum(), y + rh, fill(PANEL))
            var x = M
            val bold = boldLast && ri == rows.lastIndex
            row.forEachIndexed { i, (text, color) ->
                val p = paint(color ?: BLACK, 7f, bold, if (i in right) Paint.Align.RIGHT else Paint.Align.LEFT)
                val clipped = clip(text, p, widths[i] - 8f)
                c.drawText(clipped, if (i in right) x + widths[i] - 4f else x + 4f, y + 10f, p)
                x += widths[i]
            }
            y += rh
        }
        y += 16f
    }

    fun clip(s: String, p: Paint, w: Float): String {
        if (p.measureText(s) <= w) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > w) t = t.dropLast(1)
        return "$t…"
    }

    fun kpiCard(x: Float, top: Float, w: Float, h: Float, title: String, tgt: String,
                dayV: String, dayG: Boolean?, daySub: String, mtdV: String, mtdG: Boolean?, mtdSub: String,
                series: List<Pair<String, Double>>, target: Double, higherBetter: Boolean, fmt: (Double) -> String) {
        val box = RectF(x, top, x + w, top + h)
        c.drawRoundRect(box, 6f, 6f, fill(PANEL))
        c.drawRoundRect(box, 6f, 6f, Paint().apply { color = GRID; style = Paint.Style.STROKE; strokeWidth = 1f })
        c.drawText(title, x + 10f, top + 18f, paint(BLACK, 11f, true))
        c.drawText(tgt, x + 10f, top + 30f, paint(MUT, 8f))
        listOf(Triple("Day", dayV to dayG, daySub), Triple("MTD", mtdV to mtdG, mtdSub)).forEachIndexed { i, (lab, v, sub) ->
            val xx = x + 10f + i * (w - 20f) / 2
            c.drawText(lab, xx, top + 46f, paint(MUT, 8f))
            c.drawText(v.first, xx, top + 66f, paint(when (v.second) { true -> GOOD; false -> BAD; null -> BLACK }, 16f, true))
            c.drawText(clip(sub, paint(MUT, 7f), (w - 20f) / 2 - 4f), xx, top + 78f, paint(MUT, 7f))
        }
        if (series.isEmpty()) return
        val cx = x + 30f; val cw = w - 40f; val cTop = top + 92f; val cBot = top + h - 16f
        val vals = series.map { it.second }
        val lo = if (higherBetter) kotlin.math.floor(min(vals.min(), target) - 1.0) else 0.0
        val hi0 = if (higherBetter) 100.0 else max(vals.max(), target) * 1.15
        val hi = if (hi0 <= lo) lo + 1.0 else hi0
        fun yy(v: Double) = (cBot - (v - lo) / (hi - lo) * (cBot - cTop)).toFloat()
        val tick = paint(MUT, 6f, align = Paint.Align.RIGHT)
        for (k in 0..4) {
            val v = lo + (hi - lo) * k / 4
            c.drawLine(cx, yy(v), cx + cw, yy(v), Paint().apply { color = GRID; strokeWidth = 0.6f })
            c.drawText(fmt(v), cx - 3f, yy(v) + 2f, tick)
        }
        val step = cw / series.size
        val every = max(1, (series.size * 12f / cw).toInt() + 1)
        series.forEachIndexed { i, (date, v) ->
            val ok = if (higherBetter) v >= target else v <= target
            c.drawRect(cx + i * step + step * 0.15f, yy(max(v, lo)), cx + i * step + step * 0.85f, cBot, fill(if (ok) BAR else BAD))
            if (i % every == 0) c.drawText(date.takeLast(2).trimStart('0'), cx + i * step + step / 2, cBot + 8f, paint(MUT, 6f, align = Paint.Align.CENTER))
        }
        c.drawLine(cx, yy(target), cx + cw, yy(target), Paint().apply {
            color = BLACK; strokeWidth = 1f; style = Paint.Style.STROKE; pathEffect = DashPathEffect(floatArrayOf(3f, 2f), 0f)
        })
    }

    fun finish(file: File) {
        doc.finishPage(page)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
    }
}

private fun inr(v: Double, d: Int) = fmtInr(v, d)

private fun writePdf(file: File, r: Report) {
    val p = Pdf(r)
    val tg = r.data.targets

    // ---------- Page 1: main dashboard ----------
    p.newPage(APP_NAME)
    val s = r.summary
    if (s == null) {
        p.c.drawText("No main daily data this month.", M, p.y + 12f, p.paint(MUT, 10f)); p.y += 30f
    } else {
        val cw = (PW - 2 * M - 20f) / 3; val ch = 222f; val top = p.y
        p.kpiCard(M, top, cw, ch, "Downtime", "Target ≤ ${trimNum(tg.downtimeMax)}%",
            fmtPct(s.dtDayPct, 2), s.dtDayPct <= tg.downtimeMax, "${fmtInt(s.dtDayMin)} min",
            fmtPct(s.dtMtdPct, 2), s.dtMtdPct <= tg.downtimeMax, "${fmtInt(s.dtMtdMin)} min",
            r.trend.map { it.date to it.downtimePct }, tg.downtimeMax, false) { "${trimNum(it)}%" }
        p.kpiCard(M + cw + 10f, top, cw, ch, "FTT", "Target ≥ ${trimNum(tg.fttMin)}%",
            fmtPct(s.fttDayPct, 1), s.fttDayPct >= tg.fttMin, "Hold ${fmtInt(s.holdDay)} of ${fmtInt(s.partsDay)}",
            fmtPct(s.fttMtdPct, 1), s.fttMtdPct >= tg.fttMin, "Hold ${fmtInt(s.holdMtd)} of ${fmtInt(s.partsMtd)}",
            r.trend.map { it.date to it.fttPct }, tg.fttMin, true) { "${trimNum(it)}%" }
        p.kpiCard(M + 2 * (cw + 10f), top, cw, ch, "Rejection ₹/vehicle", "Target ≤ ₹${trimNum(tg.rejMax)}",
            inr(s.rejDayPerVeh, 1), s.rejDayPerVeh <= tg.rejMax, "Total ${inr(s.rejDayCost, 0)}",
            inr(s.rejMtdPerVeh, 1), s.rejMtdPerVeh <= tg.rejMax, "Total ${inr(s.rejMtdCost, 0)}",
            r.trend.map { it.date to it.rejPerVeh }, tg.rejMax, false) { "₹${trimNum(it)}" }
        p.y = top + ch + 20f
    }

    val dayRows = r.data.days.sortedBy { it.date }.map { d ->
        val cost = dayCost(r, d.date)
        val ftt = 100 - pct(d.holdQty, d.partsProduced)
        val dtp = pct(d.downtimeMin, d.availableMin)
        val rpv = if (d.rollout == 0) 0.0 else cost / d.rollout
        listOf(fmtDate(d.date).dropLast(5) to null, fmtInt(d.rollout) to null, fmtInt(d.partsProduced) to null,
            fmtInt(d.holdQty) to null, fmtPct(ftt, 1) to (if (ftt >= tg.fttMin) GOOD else BAD),
            fmtInt(d.availableMin) to null, fmtInt(d.downtimeMin) to null,
            fmtPct(dtp, 2) to (if (dtp <= tg.downtimeMax) GOOD else BAD), inr(cost, 0) to null,
            inr(rpv, 1) to (if (rpv <= tg.rejMax) GOOD else BAD))
    }.toMutableList<List<Pair<String, Int?>>>()
    if (s != null) {
        val ds = r.data.days
        dayRows += listOf("MTD" to null, fmtInt(ds.sumOf { it.rollout }) to null, fmtInt(s.partsMtd) to null, fmtInt(s.holdMtd) to null,
            fmtPct(s.fttMtdPct, 1) to null, fmtInt(ds.sumOf { it.availableMin }) to null, fmtInt(s.dtMtdMin) to null,
            fmtPct(s.dtMtdPct, 2) to null, inr(s.rejMtdCost, 0) to null, inr(s.rejMtdPerVeh, 1) to null)
    }
    p.table("Daily figures", APP_NAME,
        listOf("Date", "Vehicles", "Parts", "Hold", "FTT %", "Prod time", "Down min", "Down %", "Rej cost", "₹/vehicle"),
        dayRows, listOf(46f, 46f, 52f, 40f, 50f, 52f, 52f, 50f, 66f, 69f), (1..9).toSet(), boldLast = s != null)

    p.table("MTD scrap by part", APP_NAME, listOf("Part", "Model", "Qty", "Cost"),
        r.byPart.map { listOf(it.part to null, it.model to null, fmtInt(it.qty) to null, inr(it.cost, 0) to null) },
        listOf(200f, 100f, 80f, 143f), setOf(2, 3))

    p.c.drawText("Downtime % = downtime ÷ production time · FTT % = 100 − hold ÷ qty produced × 100 · Rejection cost/vehicle = Σ(price × scrap qty) ÷ vehicles rolled out",
        M, PH - 24f, p.paint(MUT, 6.5f))

    // ---------- Page 2: individual tracking ----------
    if (r.indDay != null) {
        val title = "$APP_NAME – Part & issue"
        p.newPage(title)
        p.c.drawText("Individual tracking · Day ${fmtDate(r.indDay)} · separate from the main dashboard", M, p.y, p.paint(MUT, 8f))
        p.y += 14f
        p.table("Panel FTT", title, listOf("Model", "Panel", "Day prod", "Day held", "Day FTT", "MTD prod", "MTD held", "MTD FTT"),
            r.panelFtt.map { f ->
                listOf(f.model to null, f.panel to null, fmtInt(f.dayProduced) to null, fmtInt(f.dayHeld) to null,
                    (f.dayFtt?.let { fmtPct(it, 1) } ?: "—") to f.dayFtt?.let { if (it >= tg.fttMin) GOOD else BAD },
                    fmtInt(f.mtdProduced) to null, fmtInt(f.mtdHeld) to null,
                    fmtPct(f.mtdFtt, 1) to (if (f.mtdFtt >= tg.fttMin) GOOD else BAD))
            }, listOf(70f, 140f, 50f, 45f, 50f, 55f, 50f, 63f), (2..7).toSet())

        p.table("Downtime by part (MTD)", title, listOf("Model", "Panel", "Day min", "MTD min", "Share", "Top issue"),
            r.partDowntime.map { d ->
                listOf(d.model to null, d.panel to null, fmtInt(d.dayMin) to null, fmtInt(d.mtdMin) to null,
                    fmtPct(d.share, 1) to null, d.topCause to null)
            }, listOf(70f, 130f, 50f, 55f, 50f, 168f), setOf(2, 3, 4))

        // Downtime by issue: table with bars
        val rh = 16f
        p.ensure(40f, title)
        p.heading("Downtime by issue (MTD)")
        val maxMin = r.causes.maxOfOrNull { it.minutes } ?: 1
        if (r.causes.isEmpty()) { p.c.drawText("Nothing this month.", M + 4f, p.y + 10f, p.paint(MUT, 7.5f)); p.y += rh }
        r.causes.forEach { cz ->
            p.ensure(rh, title)
            val lp = p.paint(BLACK, 7.5f)
            p.c.drawText(p.clip(cz.cause, lp, 150f), M, p.y + 11f, lp)
            val bx = M + 160f; val bw = 260f
            p.c.drawRect(bx, p.y + 3f, bx + bw, p.y + 12f, p.fill(GRID))
            p.c.drawRect(bx, p.y + 3f, bx + bw * cz.minutes / maxMin, p.y + 12f, p.fill(BAR))
            p.c.drawText("${fmtInt(cz.minutes)} min · ${fmtPct(cz.share, 0)} · ${cz.count}×", PW - M, p.y + 11f,
                p.paint(BLACK, 7.5f, align = Paint.Align.RIGHT))
            p.y += rh
        }
    }
    p.finish(file)
}
