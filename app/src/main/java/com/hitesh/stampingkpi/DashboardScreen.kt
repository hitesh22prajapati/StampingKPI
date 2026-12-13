package com.hitesh.stampingkpi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Composable
fun DashboardScreen(data: AppData) {
    val s = summarize(data)
    val t = data.targets
    val tr = trend(data)
    val parts = byPart(data)
    val dtGood = { v: Double -> v <= t.downtimeMax }
    val fttGood = { v: Double -> v >= t.fttMin }
    val rejGood = { v: Double -> v <= t.rejMax }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.padding(top = 16.dp)) {
                Text(APP_NAME, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                Caption("Day = latest entered date; MTD = month to date up to that day.")
            }
        }
        item { ExportCard(data) }

        if (s == null) {
            item {
                SectionCard {
                    Text("No data yet", fontWeight = FontWeight.Medium)
                    Caption("Add your part prices in Masters, then enter the first day in Entry.")
                }
            }
        } else {
            val missing = data.days.filter { it.rollout == 0 && it.date.startsWith(s.day.substring(0, 7)) }.map { it.date }.sorted()
            if (missing.isNotEmpty()) item {
                SectionCard {
                    Text("Vehicles rolled out missing", fontWeight = FontWeight.Medium, color = BadColor)
                    Caption("Enter it in the Entry tab for: " + missing.joinToString(", ") { fmtDate(it).dropLast(5) } +
                        ". Rejection cost per vehicle is not correct until then.")
                }
            }
            item {
                Text(buildAnnotatedString {
                    append("On "); bold(fmtDate(s.day), null)
                    append(", downtime was "); bold(fmtPct(s.dtDayPct, 2), dtGood(s.dtDayPct))
                    append(", FTT was "); bold(fmtPct(s.fttDayPct, 1), fttGood(s.fttDayPct))
                    append(" and rejection cost was "); bold(fmtInr(s.rejDayPerVeh, 1), rejGood(s.rejDayPerVeh))
                    append(" per vehicle.")
                }, style = MaterialTheme.typography.bodyLarge)
            }
        }

        item {
            KpiCard(
                title = "Downtime", targetLabel = "Target ≤ " + trimNum(t.downtimeMax) + "%",
                dayValue = s?.let { fmtPct(it.dtDayPct, 2) }, dayGood = s?.let { dtGood(it.dtDayPct) },
                daySub = s?.let { fmtInt(it.dtDayMin) + " min" },
                mtdValue = s?.let { fmtPct(it.dtMtdPct, 2) }, mtdGood = s?.let { dtGood(it.dtMtdPct) },
                mtdSub = s?.let { fmtInt(it.dtMtdMin) + " min" },
                chartLabel = "Downtime % by day"
            ) {
                BarChart(tr.map { it.date to it.downtimePct }, t.downtimeMax, false,
                    { fmtPct(it, 2) }, { trimNum(it) + "%" })
            }
        }
        item {
            KpiCard(
                title = "FTT (first time through)", targetLabel = "Target ≥ " + trimNum(t.fttMin) + "%",
                dayValue = s?.let { fmtPct(it.fttDayPct, 1) }, dayGood = s?.let { fttGood(it.fttDayPct) },
                daySub = s?.let { "Hold ${fmtInt(it.holdDay)} of ${fmtInt(it.partsDay)} parts (${fmtPct(it.holdDayPct, 2)})" },
                mtdValue = s?.let { fmtPct(it.fttMtdPct, 1) }, mtdGood = s?.let { fttGood(it.fttMtdPct) },
                mtdSub = s?.let { "Hold ${fmtInt(it.holdMtd)} of ${fmtInt(it.partsMtd)} parts (${fmtPct(it.holdMtdPct, 2)})" },
                chartLabel = "FTT % by day"
            ) {
                BarChart(tr.map { it.date to it.fttPct }, t.fttMin, true,
                    { fmtPct(it, 1) }, { trimNum(it) + "%" })
            }
        }
        item {
            KpiCard(
                title = "Rejection cost / vehicle", targetLabel = "Target ≤ " + fmtInr(t.rejMax, 0),
                dayValue = s?.let { fmtInr(it.rejDayPerVeh, 1) }, dayGood = s?.let { rejGood(it.rejDayPerVeh) },
                daySub = s?.let { "Total " + fmtInr(it.rejDayCost, 0) },
                mtdValue = s?.let { fmtInr(it.rejMtdPerVeh, 1) }, mtdGood = s?.let { rejGood(it.rejMtdPerVeh) },
                mtdSub = s?.let { "Total " + fmtInr(it.rejMtdCost, 0) },
                chartLabel = "₹ per vehicle by day"
            ) {
                BarChart(tr.map { it.date to it.rejPerVeh }, t.rejMax, false,
                    { fmtInr(it, 1) }, { "₹" + trimNum(it) })
            }
        }

        item {
            SectionCard {
                Text("MTD scrap by part", style = MaterialTheme.typography.titleMedium)
                val w = listOf(1.6f, 1f, 0.8f, 1f)
                TableRow(listOf("Part", "Model", "Qty", "Cost (₹)"), w, header = true)
                HorizontalDivider()
                if (parts.isEmpty()) Caption("No scrap this month.")
                parts.forEach {
                    TableRow(listOf(it.part, it.model, fmtInt(it.qty), fmtInt(Math.round(it.cost))), w)
                }
            }
        }

        item {
            Caption(
                "Downtime % = downtime min ÷ available min. Hold % = hold qty ÷ parts produced × 100, " +
                    "FTT % = 100 − hold %. Rejection cost per vehicle = Σ (part price × scrap qty) ÷ vehicles rolled out. " +
                    "MTD adds up the month's totals first, then divides."
            )
        }
        item { Column(Modifier.padding(bottom = 16.dp)) {} }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.bold(text: String, good: Boolean?) {
    val color = when (good) { true -> GoodColor; false -> BadColor; null -> Color.Unspecified }
    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(text) }
}

fun trimNum(v: Double): String =
    if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

@Composable
private fun KpiCard(
    title: String, targetLabel: String,
    dayValue: String?, dayGood: Boolean?, daySub: String?,
    mtdValue: String?, mtdGood: Boolean?, mtdSub: String?,
    chartLabel: String,
    chart: @Composable () -> Unit
) {
    SectionCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Caption(targetLabel)
        }
        Row(Modifier.fillMaxWidth()) {
            BigValue("Day", dayValue, dayGood, daySub, Modifier.weight(1f))
            BigValue("MTD", mtdValue, mtdGood, mtdSub, Modifier.weight(1f))
        }
        Caption(chartLabel)
        chart()
    }
}

@Composable
private fun BigValue(label: String, value: String?, good: Boolean?, sub: String?, modifier: Modifier) {
    Column(modifier.padding(end = 8.dp)) {
        Caption(label)
        Text(
            value ?: "—",
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = FontFamily.Serif,
            color = when (good) { true -> GoodColor; false -> BadColor; null -> MaterialTheme.colorScheme.onSurface }
        )
        if (sub != null) Caption(sub)
    }
}

/** Share or email the report as PDF or Excel. */
@Composable
fun ExportCard(data: AppData) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    SectionCard {
        Text("Export report", style = MaterialTheme.typography.titleMedium)
        Caption("Covers the month of the latest entry: main dashboard + part & issue tracking.")
        listOf(false to "PDF", true to "Excel").forEach { (excel, label) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(
                    onClick = { exportAndSend(ctx, data, excel = excel, email = false) }, modifier = Modifier.weight(1f)
                ) {
                    Text("Share $label")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { exportAndSend(ctx, data, excel = excel, email = true) }, modifier = Modifier.weight(1f)
                ) {
                    Text("Email $label")
                }
            }
        }
    }
}
