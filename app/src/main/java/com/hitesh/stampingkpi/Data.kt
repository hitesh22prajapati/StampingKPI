package com.hitesh.stampingkpi

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Part(val name: String, val model: String, val price: Double)

data class DayEntry(
    val date: String,          // yyyy-MM-dd
    val rollout: Int,          // vehicles rolled out
    val partsProduced: Int,    // stamping parts produced
    val holdQty: Int,          // parts on hold
    val availableMin: Int,
    val downtimeMin: Int
)

data class ScrapEntry(val id: Long, val date: String, val part: String, val qty: Int)

data class Targets(val downtimeMax: Double = 2.5, val fttMin: Double = 95.0, val rejMax: Double = 50.0)

data class AppData(
    val parts: List<Part> = emptyList(),
    val days: List<DayEntry> = emptyList(),
    val scrap: List<ScrapEntry> = emptyList(),
    val targets: Targets = Targets()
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
            Part(it.getString("name"), it.optString("model", ""), it.getDouble("price"))
        }
        val days = o.optJSONArray("days").objects().map {
            DayEntry(
                it.getString("date"), it.getInt("rollout"), it.getInt("partsProduced"),
                it.getInt("holdQty"), it.getInt("availableMin"), it.getInt("downtimeMin")
            )
        }
        val scrap = o.optJSONArray("scrap").objects().map {
            ScrapEntry(it.getLong("id"), it.getString("date"), it.getString("part"), it.getInt("qty"))
        }
        val t = o.optJSONObject("targets")
        val targets = if (t == null) Targets() else Targets(
            t.optDouble("downtimeMax", 2.5), t.optDouble("fttMin", 95.0), t.optDouble("rejMax", 50.0)
        )
        return AppData(parts, days, scrap, targets)
    }

    private fun toJson(d: AppData) = JSONObject().apply {
        put("parts", JSONArray(d.parts.map {
            JSONObject().put("name", it.name).put("model", it.model).put("price", it.price)
        }))
        put("days", JSONArray(d.days.map {
            JSONObject().put("date", it.date).put("rollout", it.rollout)
                .put("partsProduced", it.partsProduced).put("holdQty", it.holdQty)
                .put("availableMin", it.availableMin).put("downtimeMin", it.downtimeMin)
        }))
        put("scrap", JSONArray(d.scrap.map {
            JSONObject().put("id", it.id).put("date", it.date).put("part", it.part).put("qty", it.qty)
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

private fun pct(a: Number, b: Number): Double = if (b.toDouble() == 0.0) 0.0 else 100.0 * a.toDouble() / b.toDouble()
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
