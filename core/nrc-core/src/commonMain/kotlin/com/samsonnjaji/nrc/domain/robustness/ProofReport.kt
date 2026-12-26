package com.samsonnjaji.nrc.domain.robustness

import kotlin.math.roundToInt

/** What a reader must know before trusting the result: everything that was not tested, in plain sentences. */
fun ConditionReport.notTested(): List<String> = buildList {
    val missing = EnvironmentScenario.entries - rows.map { it.condition }.toSet()
    if (missing.isNotEmpty()) add("Not recorded: ${missing.joinToString { it.displayName.lowercase() }}.")
    rows.filter { it.checkedMissionCount < it.missionCount }.forEach { row ->
        add(
            if (row.checkedMissionCount == 0) "${row.condition.displayName}: nobody checked these recordings for mistakes."
            else "${row.condition.displayName}: only ${row.checkedMissionCount} of ${row.missionCount} missions were checked for mistakes."
        )
    }
    rows.filter { it.confidentPercent == null }.forEach { add("${it.condition.displayName}: the robot reported no detections.") }
    comparison?.let {
        if (it.changes.isEmpty()) add("${it.before} and ${it.after} were not recorded in the same condition, so they cannot be compared.")
    }
    if (models.isEmpty()) add("The perception model was not named.")
    if (models.size > 1) add("The recordings mix ${models.size} models, so a difference can come from the model and not from the condition.")
}

/** The result in one sentence. Marked mistakes come before confidence, because confidence is only the model's own opinion. */
fun ConditionReport.finding(): String {
    val checked = rows.filter { it.mistakesPerMinute != null }
    val worst = mostMistakes
    return when {
        worst != null -> "$robotId makes the most mistakes in ${worst.condition.displayName.lowercase()}: ${worst.mistakesPerMinute!!.short()} per minute."
        checked.size > 1 -> "No single condition causes the most mistakes in these recordings."
        checked.size == 1 -> "$robotId makes ${checked[0].mistakesPerMinute!!.short()} mistakes per minute in ${checked[0].condition.displayName.lowercase()}."
        hardest != null -> "${hardest!!.condition.displayName} is hardest: ${hardest!!.confidentPercent}% of detections reach ${(confidenceThreshold * 100).roundToInt()}% confidence."
        rows.count { it.confidentPercent != null } < 2 -> "There are not enough detections to compare confidence."
        else -> "No single condition is hardest in these recordings."
    }
}

/** Which camera made fewer mistakes, condition by condition. */
fun ConditionRow.twoEyes(): String? {
    val event = eventCamera ?: return null
    val name = condition.displayName
    val normalRate = mistakesPerMinute
    val eventRate = event.mistakesPerMinute
    return when {
        normalRate == null || eventRate == null -> "$name: nobody checked these recordings, so the cameras cannot be compared by mistakes."
        normalRate == eventRate -> "$name: both cameras made ${normalRate.short()} mistakes per minute."
        else -> "$name: the ${if (eventRate < normalRate) "event" else "normal"} camera made fewer mistakes, " +
            "${minOf(eventRate, normalRate).short()} per minute against ${maxOf(eventRate, normalRate).short()}."
    }
}

/** What changed from the earlier to the later model in one condition. */
fun ModelChange.sentence(): String {
    val name = after.condition.displayName
    val byMistakes = before.mistakesPerMinute != null && after.mistakesPerMinute != null
    val numbers = if (byMistakes) "${before.mistakesPerMinute!!.short()} mistakes per minute before, ${after.mistakesPerMinute!!.short()} after"
    else "${before.confidentPercent}% confident before, ${after.confidentPercent}% after, not checked for mistakes in both"
    val change = gain ?: return "$name: there is nothing to compare."
    val word = if (byMistakes) (if (change > 0) "Better" else "Worse") else (if (change > 0) "More confident" else "Less confident")
    return "$name: ${if (change == 0f) "No change" else word}. $numbers."
}

private fun String.escaped() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun minutes(ms: Long): String = if (ms < 60_000) "${ms / 1000} s" else "${(ms / 60_000f).short()} min"

/** One page to share or print. It needs no other file and no internet. */
fun ConditionReport.toHtml(createdAt: String): String = buildString {
    fun row(tag: String, cells: List<Any?>) = append(cells.joinToString("", "<tr>", "</tr>\n") { "<$tag>${it.toString().escaped()}</$tag>" })
    append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
    append("<title>${"Perception test of $robotId".escaped()}</title>\n<style>$PROOF_STYLE</style></head><body><main>\n")
    append("<h1>${"Perception test of $robotId".escaped()}</h1>\n<p class=\"finding\">${finding().escaped()}</p>\n<dl>")
    listOf(
        "Model" to models.joinToString().ifEmpty { "Not named" },
        "Recorded" to minutes(rows.sumOf { it.durationMs }),
        "Checked for mistakes" to minutes(rows.sumOf { it.checkedDurationMs }),
        "Report made" to createdAt
    ).forEach { (name, value) -> append("<div><dt>$name</dt><dd>${value.escaped()}</dd></div>") }
    append("</dl>\n<h2>Results</h2>\n<div class=\"wide\"><table>\n")
    row("th", listOf("Condition", "Recorded", "Checked", "Missed", "False alarms", "Mistakes per minute", "Confident detections"))
    rows.forEach {
        row(
            "td",
            listOf(
                it.condition.displayName, minutes(it.durationMs), if (it.checkedMissionCount == 0) "Not checked" else minutes(it.checkedDurationMs),
                it.missed ?: "–", it.falseAlarms ?: "–", it.mistakesPerMinute?.short() ?: "–", it.confidentPercent?.let { share -> "$share%" } ?: "–"
            )
        )
    }
    append("</table></div>\n")
    fun section(title: String, lines: List<String>, note: String) {
        if (lines.isEmpty()) return
        append("<h2>${title.escaped()}</h2>\n<ul>")
        lines.forEach { append("<li>${it.escaped()}</li>") }
        append("</ul>\n<p>$note</p>\n")
    }
    section("Normal camera and event camera", rows.mapNotNull { it.twoEyes() }, "The table above counts the normal camera.")
    comparison?.let { section("From ${it.before} to ${it.after}", it.changes.map(ModelChange::sentence), "The comparison is fair only when both models saw the same scenes.") }
    append("<h2>What was not tested</h2>\n<ul>")
    notTested().ifEmpty { listOf("Every condition NRC knows was recorded and checked.") }.forEach { append("<li>${it.escaped()}</li>") }
    append("</ul>\n<h2>How it was measured</h2>\n<p>Missed objects and false alarms were marked by a person who watched the robot or its recording. ")
    append("Mistakes nobody noticed are not counted. ")
    if (labelCheckedMissionCount > 0) append("In $labelCheckedMissionCount of the recordings, which come from a dataset, they were counted by comparing the detections with the dataset's labels at 50% overlap. ")
    append("Confident detections are those of at least ${(confidenceThreshold * 100).roundToInt()}% confidence. ")
    append("Confidence is the model's own score, not accuracy. The scenes can differ between recordings.</p>\n")
    append("<p><strong>This is evidence from these recordings, not a safety certificate.</strong></p>\n")
    append("<h2>Recordings</h2>\n<ul>")
    missionNames.forEach { append("<li>${it.escaped()}</li>") }
    append("</ul>\n<footer>Made with NRC, Neuromorphic Robotics Console. Report ${id.escaped()}.</footer></main></body></html>\n")
}

private const val PROOF_STYLE =
    "body{margin:0;background:#fff;color:#12161b;font:16px/1.55 'Ubuntu Sans',system-ui,sans-serif}main{max-width:820px;margin:0 auto;padding:48px 24px}" +
        "h1{font-weight:300;font-size:2.4rem;line-height:1.15;margin:0}h2{font-size:1.15rem;margin:36px 0 8px}.finding{font-size:1.35rem;margin:16px 0 28px;color:#944800}" +
        "dl{display:flex;flex-wrap:wrap;gap:16px 40px;margin:0}dt{color:#4f5966}dd{margin:0;font-weight:600}.wide{overflow-x:auto}" +
        "table{border-collapse:collapse;width:100%;font-variant-numeric:tabular-nums}th,td{text-align:right;padding:9px 0 9px 16px;border-bottom:1px solid #cfd6dd}" +
        "th{color:#4f5966;font-weight:400;vertical-align:bottom}th:first-child,td:first-child{text-align:left;padding-left:0}ul{padding-left:20px;margin:0}" +
        "footer{margin-top:40px;padding-top:16px;border-top:1px solid #cfd6dd;color:#4f5966}@media print{main{padding:0}}"
