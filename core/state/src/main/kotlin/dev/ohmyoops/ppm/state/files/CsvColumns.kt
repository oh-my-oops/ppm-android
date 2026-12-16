package dev.ohmyoops.ppm.state.files

/**
 * The CSV preview's column decisions (`csv-preview-model.ts`): how wide each column starts, and which
 * columns hold numbers (drawn right-aligned).
 */
object CsvColumns {
    const val MIN_WIDTH = 64
    const val MAX_WIDTH = 360

    /** Rows looked at to size the columns and to tell number columns. */
    const val SAMPLE_ROWS = 200

    /** The narrowest a column can be dragged. */
    const val MIN_RESIZE_WIDTH = 48

    private const val CELL_PADDING = 18
    private const val SORT_ICON = 16

    /** A text's width in the grid's 12 px proportional font, guessed per character. */
    fun estimateTextWidth(text: String): Double {
        var w = 0.0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val ch = text[i]
            w += when {
                "il.,:;'|!`ijtf ".indexOf(ch) >= 0 -> 3.6
                "mwMW@%".indexOf(ch) >= 0 -> 10.5
                ch in '0'..'9' -> 7.0
                ch in 'A'..'Z' -> 8.0
                cp > 0x2e7f -> 12.0
                else -> 6.6
            }
            i += Character.charCount(cp)
        }
        return w
    }

    /**
     * Each column's starting width: its widest header (with the sort arrow) or value line in the first
     * rows, plus padding, held between 64 and 360.
     */
    fun widths(headers: List<String>, rows: List<List<String>>, measure: (String) -> Double = ::estimateTextWidth): List<Int> {
        val sample = minOf(rows.size, SAMPLE_ROWS)
        return headers.mapIndexed { c, header ->
            var widest = measure(header.ifEmpty { "Column ${c + 1}" }) + SORT_ICON
            for (r in 0 until sample) {
                val v = rows[r].getOrNull(c)
                if (v.isNullOrEmpty()) continue
                for (line in v.split('\n')) widest = maxOf(widest, measure(line))
            }
            Math.round(minOf(MAX_WIDTH.toDouble(), maxOf(MIN_WIDTH.toDouble(), widest + CELL_PADDING))).toInt()
        }
    }

    private val NUMBER = Regex(
        "^\\(?[-+]?[\$£€¥]?\\s?(?:\\d{1,3}(?:,\\d{3})+|\\d+)?(?:\\.\\d+)?%?\\)?$|^[-+]?\\d+(?:\\.\\d+)?e[-+]?\\d+$",
        RegexOption.IGNORE_CASE,
    )
    private val DIGIT = Regex("\\d")

    /** A value that reads as a number: `1234`, `-1,234.50`, `(12.00)`, `£26.60`, `12%`, `1.2e5`. */
    fun looksNumeric(value: String): Boolean {
        val v = value.trim()
        return DIGIT.containsMatchIn(v) && NUMBER.matches(v)
    }

    /** Columns whose every non-empty sampled value is a number, and that have at least one. */
    fun numeric(columnCount: Int, rows: List<List<String>>): List<Boolean> {
        val sample = minOf(rows.size, SAMPLE_ROWS)
        return (0 until columnCount).map { c ->
            var seen = false
            var numeric = true
            var r = 0
            while (r < sample && numeric) {
                val v = rows[r].getOrNull(c)?.trim()
                r++
                if (v.isNullOrEmpty()) continue
                seen = true
                numeric = looksNumeric(v)
            }
            seen && numeric
        }
    }
}
