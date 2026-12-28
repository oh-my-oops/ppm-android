package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.CreditHold
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

private fun whole(value: String): String {
    val number = value.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return value
    return NumberFormat.getIntegerInstance().format(number.roundToLong())
}

private fun at(seconds: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).format(Instant.ofEpochSecond(seconds).atZone(zone))

/** The web's `codexCreditLines`: what Codex says about credits and spend, apart from the included allowance. */
fun codexCreditLines(limits: JsonObject?, zone: ZoneId = ZoneId.systemDefault()): List<String> {
    if (limits == null) return emptyList()
    val lines = mutableListOf<String>()
    if (limits["ordinaryUsageAllowed"].bool == false) lines += "Included usage paused"
    val main = limits["rateLimits"].takeIf { it.obj != null }
    val mainId = main["limitId"].string ?: "codex"
    val buckets = LinkedHashMap<String, JsonElement>()
    limits["rateLimitsByLimitId"].obj?.let(buckets::putAll)
    main?.let { buckets[mainId] = it }
    for ((id, bucket) in buckets) {
        val credits = bucket["credits"]
        val balance = credits["balance"].string
        if (credits["unlimited"].bool == true) lines += "Credits: unlimited"
        else if (balance != null) lines += "Credits: ${whole(balance)}"
        val spend = bucket["individualLimit"].takeIf { it.obj != null }
        val reached = bucket["spendControlReached"].bool == true
        if (spend != null) {
            lines += "$id spend: ${whole(spend["used"].string.orEmpty())} / ${whole(spend["limit"].string.orEmpty())} " +
                (spend["unit"].string ?: "credits") + if (reached) " · limit reached" else ""
        } else if (reached) {
            lines += "$id: spend limit reached"
        }
        if (id == mainId) continue
        for (window in listOf(bucket["primary"], bucket["secondary"])) {
            if (window.obj == null) continue
            val hours = ((window["windowDurationMins"].double ?: 0.0) / 60).roundToLong()
            val used = (window["usedPercent"].double ?: 0.0).roundToLong()
            val resets = window["resetsAt"].long?.takeIf { it != 0L }?.let { " · resets ${at(it, zone)}" }.orEmpty()
            lines += "$id ${hours}h: $used%$resets"
        }
    }
    return lines
}

/** The web's "On hold" line, while the server's credit hold still holds. */
fun codexCreditHoldLine(hold: CreditHold?, now: Long, zone: ZoneId = ZoneId.systemDefault()): String? {
    if (hold == null || hold.cleared) return null
    val until = hold.until
    if (until != null && until * 1000 <= now) return null
    val why = if (hold.reason.orEmpty().lowercase().contains("workspace")) "workspace credits used up" else "usage limit reached"
    return "On hold: $why · " + if (until != null && until != 0L) "until ${at(until, zone)}" else "until cleared"
}
