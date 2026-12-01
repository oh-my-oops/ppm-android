package dev.ohmyoops.ppm.protocol

/**
 * The web's `src/shared/semver.ts`: semver comparison with prerelease precedence, because PPM's beta
 * channel ships `0.27.0-beta.N` before `0.27.0`. A comparison that drops the prerelease part would
 * call `0.27.0-beta.2` and `0.27.0` equal, and a beta machine would never be offered the stable.
 *
 * Tolerant on purpose: a leading `v`, missing minor/patch parts and build metadata are accepted, and
 * a part that is not a number counts as 0, so a malformed version never throws.
 *
 * The server's versions go through [compareSemver]; this app's own releases keep [compareVersions].
 */
data class ParsedSemver(
    val major: Int,
    val minor: Int,
    val patch: Int,
    /** Dot-separated prerelease identifiers (`["beta", "2"]`); empty for a release. */
    val prerelease: List<String>,
)

fun parseSemver(version: String): ParsedSemver {
    val noBuild = version.trim().let { if (it.startsWith("v", ignoreCase = true)) it.substring(1) else it }.substringBefore("+")
    val dash = noBuild.indexOf('-')
    val core = if (dash == -1) noBuild else noBuild.substring(0, dash)
    val pre = if (dash == -1) "" else noBuild.substring(dash + 1)
    // `Number.parseInt`: the leading digits (after an optional sign), else 0.
    val parts = core.split(".").map { part -> LEADING_INT.find(part.trimStart())?.value?.toIntOrNull() ?: 0 }
    return ParsedSemver(
        parts.getOrElse(0) { 0 },
        parts.getOrElse(1) { 0 },
        parts.getOrElse(2) { 0 },
        if (pre.isEmpty()) emptyList() else pre.split("."),
    )
}

/** True for a version carrying a prerelease part (`0.27.0-beta.1`). */
fun isPrerelease(version: String): Boolean = parseSemver(version).prerelease.isNotEmpty()

/** -1 when a < b, 0 when equal, 1 when a > b, by semver precedence (build metadata ignored). */
fun compareSemver(a: String, b: String): Int {
    val pa = parseSemver(a)
    val pb = parseSemver(b)
    for ((x, y) in listOf(pa.major to pb.major, pa.minor to pb.minor, pa.patch to pb.patch)) {
        if (x != y) return if (x < y) -1 else 1
    }
    // A release outranks every prerelease of the same version.
    if (pa.prerelease.isEmpty() || pb.prerelease.isEmpty()) {
        if (pa.prerelease.size == pb.prerelease.size) return 0
        return if (pa.prerelease.isEmpty()) 1 else -1
    }
    val n = maxOf(pa.prerelease.size, pb.prerelease.size)
    for (i in 0 until n) {
        // The shorter list of otherwise equal identifiers ranks lower.
        val x = pa.prerelease.getOrNull(i) ?: return -1
        val y = pb.prerelease.getOrNull(i) ?: return 1
        val d = compareIdentifiers(x, y)
        if (d != 0) return d
    }
    return 0
}

private fun compareIdentifiers(a: String, b: String): Int {
    val an = NUMERIC.matches(a)
    val bn = NUMERIC.matches(b)
    if (an && bn) return a.toBigInteger().compareTo(b.toBigInteger()).coerceIn(-1, 1)
    // A numeric identifier always ranks below an alphanumeric one.
    if (an) return -1
    if (bn) return 1
    return a.compareTo(b).coerceIn(-1, 1)
}

private val NUMERIC = Regex("""\d+""")
private val LEADING_INT = Regex("""^[+-]?\d+""")
