package com.hitesh.stampingkpi

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Part(val name: String, val model: String, val price: Double, val aliases: String = "")

data class DayEntry(
    val date: String,          // yyyy-MM-dd
    val rollout: Int,          // vehicles rolled out
    val partsProduced: Int,    // stamping parts produced
    val holdQty: Int,          // parts on hold
    val availableMin: Int,
    val downtimeMin: Int
)

data class ScrapEntry(val id: Long, val date: String, val part: String, val qty: Int, val src: String = "")

data class PanelEntry(val id: Long, val date: String, val model: String, val panel: String, val produced: Int, val held: Int, val shift: String = "")

data class DowntimeEntry(val id: Long, val date: String, val model: String, val panel: String, val cause: String, val minutes: Int, val src: String = "")

data class Targets(val downtimeMax: Double = 2.5, val fttMin: Double = 95.0, val rejMax: Double = 50.0)

data class AppData(
    val parts: List<Part> = emptyList(),
    val days: List<DayEntry> = emptyList(),
    val scrap: List<ScrapEntry> = emptyList(),
    val targets: Targets = Targets(),
    val panels: List<PanelEntry> = emptyList(),
    val downtimes: List<DowntimeEntry> = emptyList()
)

/** Saves everything in one JSON file in the app's private storage. */
class Store(private val file: File) {

    fun load(): AppData = try {
        if (!file.exists()) AppData() else parse(JSONObject(file.readText()))
    } catch (e: Exception) {
        AppData()
    }

    fun save(d: AppData) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(d).toString())
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun parse(o: JSONObject): AppData {
        val parts = o.optJSONArray("parts").objects().map {
            Part(it.getString("name"), it.optString("model", ""), it.getDouble("price"), it.optString("aliases", ""))
        }
        val days = o.optJSONArray("days").objects().map {
            DayEntry(
                it.getString("date"), it.getInt("rollout"), it.getInt("partsProduced"),
                it.getInt("holdQty"), it.getInt("availableMin"), it.getInt("downtimeMin")
            )
        }
        val scrap = o.optJSONArray("scrap").objects().map {
            ScrapEntry(it.getLong("id"), it.getString("date"), it.getString("part"), it.getInt("qty"), it.optString("src", ""))
        }
        val t = o.optJSONObject("targets")
        val targets = if (t == null) Targets() else Targets(
            t.optDouble("downtimeMax", 2.5), t.optDouble("fttMin", 95.0), t.optDouble("rejMax", 50.0)
        )
        val panels = o.optJSONArray("panels").objects().map {
            PanelEntry(it.getLong("id"), it.getString("date"), it.getString("model"), it.getString("panel"),
                it.getInt("produced"), it.getInt("held"), it.optString("shift", ""))
        }
        val downtimes = o.optJSONArray("downtimes").objects().map {
            DowntimeEntry(it.getLong("id"), it.getString("date"), it.getString("model"), it.getString("panel"),
                it.getString("cause"), it.getInt("minutes"), it.optString("src", ""))
        }
        return AppData(parts, days, scrap, targets, panels, downtimes)
    }

    private fun toJson(d: AppData) = JSONObject().apply {
        put("parts", JSONArray(d.parts.map {
            JSONObject().put("name", it.name).put("model", it.model).put("price", it.price).put("aliases", it.aliases)
        }))
        put("days", JSONArray(d.days.map {
            JSONObject().put("date", it.date).put("rollout", it.rollout)
                .put("partsProduced", it.partsProduced).put("holdQty", it.holdQty)
                .put("availableMin", it.availableMin).put("downtimeMin", it.downtimeMin)
        }))
        put("scrap", JSONArray(d.scrap.map {
            JSONObject().put("id", it.id).put("date", it.date).put("part", it.part).put("qty", it.qty).put("src", it.src)
        }))
        put("panels", JSONArray(d.panels.map {
            JSONObject().put("id", it.id).put("date", it.date).put("model", it.model).put("panel", it.panel)
                .put("produced", it.produced).put("held", it.held).put("shift", it.shift)
        }))
        put("downtimes", JSONArray(d.downtimes.map {
            JSONObject().put("id", it.id).put("date", it.date).put("model", it.model).put("panel", it.panel)
                .put("cause", it.cause).put("minutes", it.minutes).put("src", it.src)
        }))
        put("targets", JSONObject().put("downtimeMax", d.targets.downtimeMax)
            .put("fttMin", d.targets.fttMin).put("rejMax", d.targets.rejMax))
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}

// ---------- Calculations (same formulas as the web dashboard) ----------

data class Summary(
    val day: String,
    val dtDayMin: Int, val dtDayPct: Double, val dtMtdMin: Int, val dtMtdPct: Double,
    val partsDay: Int, val holdDay: Int, val holdDayPct: Double, val fttDayPct: Double,
    val partsMtd: Int, val holdMtd: Int, val holdMtdPct: Double, val fttMtdPct: Double,
    val rejDayCost: Double, val rejDayPerVeh: Double, val rejMtdCost: Double, val rejMtdPerVeh: Double
)

data class TrendPoint(val date: String, val downtimePct: Double, val fttPct: Double, val rejPerVeh: Double)

data class PartCost(val part: String, val model: String, val qty: Int, val cost: Double)

fun pct(a: Number, b: Number): Double = if (b.toDouble() == 0.0) 0.0 else 100.0 * a.toDouble() / b.toDouble()
private fun per(a: Double, b: Int): Double = if (b == 0) 0.0 else a / b

private fun scrapCost(rows: List<ScrapEntry>, price: Map<String, Double>) =
    rows.sumOf { it.qty * (price[it.part] ?: 0.0) }

fun summarize(d: AppData): Summary? {
    if (d.days.isEmpty()) return null
    val price = d.parts.associate { it.name to it.price }
    val day = d.days.maxOf { it.date }
    val month = day.substring(0, 7)
    val inMtd = { date: String -> date.startsWith(month) && date <= day }
    val mtd = d.days.filter { inMtd(it.date) }
    val e = d.days.first { it.date == day }
    val cDay = scrapCost(d.scrap.filter { it.date == day }, price)
    val cMtd = scrapCost(d.scrap.filter { inMtd(it.date) }, price)
    val rollM = mtd.sumOf { it.rollout }
    val partsM = mtd.sumOf { it.partsProduced }
    val holdM = mtd.sumOf { it.holdQty }
    return Summary(
        day = day,
        dtDayMin = e.downtimeMin, dtDayPct = pct(e.downtimeMin, e.availableMin),
        dtMtdMin = mtd.sumOf { it.downtimeMin }, dtMtdPct = pct(mtd.sumOf { it.downtimeMin }, mtd.sumOf { it.availableMin }),
        partsDay = e.partsProduced, holdDay = e.holdQty,
        holdDayPct = pct(e.holdQty, e.partsProduced), fttDayPct = 100.0 - pct(e.holdQty, e.partsProduced),
        partsMtd = partsM, holdMtd = holdM,
        holdMtdPct = pct(holdM, partsM), fttMtdPct = 100.0 - pct(holdM, partsM),
        rejDayCost = cDay, rejDayPerVeh = per(cDay, e.rollout),
        rejMtdCost = cMtd, rejMtdPerVeh = per(cMtd, rollM)
    )
}

fun trend(d: AppData): List<TrendPoint> {
    val price = d.parts.associate { it.name to it.price }
    val costByDay = d.scrap.groupBy { it.date }.mapValues { scrapCost(it.value, price) }
    return d.days.sortedBy { it.date }.map {
        TrendPoint(
            it.date,
            pct(it.downtimeMin, it.availableMin),
            100.0 - pct(it.holdQty, it.partsProduced),
            per(costByDay[it.date] ?: 0.0, it.rollout)
        )
    }
}

fun byPart(d: AppData): List<PartCost> {
    if (d.days.isEmpty()) return emptyList()
    val day = d.days.maxOf { it.date }
    val month = day.substring(0, 7)
    val parts = d.parts.associateBy { it.name }
    return d.scrap.filter { it.date.startsWith(month) && it.date <= day }
        .groupBy { it.part }
        .map { (name, rows) ->
            val p = parts[name]
            val qty = rows.sumOf { it.qty }
            PartCost(name, p?.model ?: "", qty, qty * (p?.price ?: 0.0))
        }
        .sortedByDescending { it.cost }
}

// ---------- Individual tracking ----------

data class PanelFtt(
    val model: String, val panel: String,
    val dayProduced: Int, val dayHeld: Int, val mtdProduced: Int, val mtdHeld: Int
) {
    val dayFtt: Double? get() = if (dayProduced == 0) null else 100.0 - pct(dayHeld, dayProduced)
    val mtdFtt: Double get() = 100.0 - pct(mtdHeld, mtdProduced)
}

data class CauseTotal(val cause: String, val minutes: Int, val count: Int, val share: Double)

/** Latest date with individual data, or null. */
fun individualDay(d: AppData): String? =
    (d.panels.map { it.date } + d.downtimes.map { it.date }).maxOrNull()

fun panelFtt(d: AppData, day: String): List<PanelFtt> {
    val month = day.substring(0, 7)
    return d.panels.filter { it.date.startsWith(month) && it.date <= day }
        .groupBy { it.model to it.panel }
        .map { (k, rows) ->
            val today = rows.filter { it.date == day }
            PanelFtt(k.first, k.second, today.sumOf { it.produced }, today.sumOf { it.held },
                rows.sumOf { it.produced }, rows.sumOf { it.held })
        }
        .filter { it.mtdProduced > 0 }
        .sortedBy { it.mtdFtt }
}

fun causeTotals(d: AppData, day: String): List<CauseTotal> {
    val month = day.substring(0, 7)
    val rows = d.downtimes.filter { it.date.startsWith(month) && it.date <= day }
    val total = rows.sumOf { it.minutes }
    return rows.groupBy { it.cause.trim().lowercase() }
        .map { (_, list) ->
            val m = list.sumOf { it.minutes }
            // show the most recently typed spelling of the cause
            CauseTotal(list.maxBy { it.id }.cause.trim(), m, list.size, pct(m, total))
        }
        .sortedByDescending { it.minutes }
}

/** Causes typed before, most used first; matching ignores case. */
fun knownCauses(d: AppData): List<String> =
    d.downtimes.groupBy { it.cause.trim().lowercase() }
        .map { (_, list) -> list.maxBy { it.id }.cause.trim() to list.size }
        .sortedByDescending { it.second }
        .map { it.first }

/** Month (yyyy-MM) a report covers: the latest date with any data. */
fun reportDay(d: AppData): String? =
    (d.days.map { it.date } + d.panels.map { it.date } + d.downtimes.map { it.date } + d.scrap.map { it.date }).maxOrNull()

data class PartDowntime(val model: String, val panel: String, val dayMin: Int, val mtdMin: Int, val share: Double, val topCause: String)

fun partDowntime(d: AppData, day: String): List<PartDowntime> {
    val month = day.substring(0, 7)
    val rows = d.downtimes.filter { it.date.startsWith(month) && it.date <= day }
    val total = rows.sumOf { it.minutes }
    return rows.groupBy { it.model to it.panel }
        .map { (k, list) ->
            val m = list.sumOf { it.minutes }
            val top = list.groupBy { it.cause.trim().lowercase() }.maxBy { e -> e.value.sumOf { it.minutes } }.value.maxBy { it.id }.cause.trim()
            PartDowntime(k.first, k.second, list.filter { it.date == day }.sumOf { it.minutes }, m, pct(m, total), top)
        }
        .sortedByDescending { it.mtdMin }
}

// ---------- Main daily entry totals from individual data ----------

/** For a date with panel/downtime entries, main parts produced, hold and downtime = sum of all panels. Vehicles and available min are kept. */
fun syncMainDay(d: AppData, date: String): AppData {
    val ps = d.panels.filter { it.date == date }
    val ds = d.downtimes.filter { it.date == date }
    if (ps.isEmpty() && ds.isEmpty()) return d
    val old = d.days.firstOrNull { it.date == date }
    val e = DayEntry(
        date = date,
        rollout = old?.rollout ?: 0,
        partsProduced = if (ps.isNotEmpty()) ps.sumOf { it.produced } else old?.partsProduced ?: 0,
        holdQty = if (ps.isNotEmpty()) ps.sumOf { it.held } else old?.holdQty ?: 0,
        availableMin = old?.availableMin ?: 960,
        downtimeMin = ds.sumOf { it.minutes }
    )
    return d.copy(days = d.days.filter { it.date != date } + e)
}

/** Re-totals every date whose panel or downtime entries changed between old and new. */
fun syncChanged(old: AppData, new: AppData): AppData {
    val op = old.panels.toSet(); val np = new.panels.toSet()
    val od = old.downtimes.toSet(); val nd = new.downtimes.toSet()
    val dates = ((op - np) + (np - op)).map { it.date } + ((od - nd) + (nd - od)).map { it.date }
    return dates.toSet().fold(new) { acc, date -> syncMainDay(acc, date) }
}

/** True if this date's main totals come from individual entries. */
fun hasIndividual(d: AppData, date: String) = d.panels.any { it.date == date } || d.downtimes.any { it.date == date }
