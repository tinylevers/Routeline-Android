package dev.kosuke.routeline.core

/**
 * Streaming RFC-4180 CSV parser backed directly by a UTF-8 [ByteArray].
 *
 * Strips a leading UTF-8 BOM if present, indexes trimmed header names on construction,
 * and streams subsequent non-blank rows in [forEachRow] without materializing all rows.
 */
class CSVFile(private val data: ByteArray) {
    constructor(text: String) : this(text.toByteArray(Charsets.UTF_8))

    /** Mapping from trimmed column name to 0-based column index. */
    val header: Map<String, Int>

    private val dataStartOffset: Int

    init {
        val start = skipBom(data)
        val headerCursor = RowCursor(data, start)
        val headerMap = LinkedHashMap<String, Int>()
        var nextOffset = start
        while (headerCursor.readNextRow()) {
            nextOffset = headerCursor.position
            if (headerCursor.isBlankLine()) continue
            for (i in 0 until headerCursor.fieldCount) {
                val name = headerCursor.row.string(i).trim()
                if (name.isNotEmpty()) {
                    headerMap.putIfAbsent(name, i)
                }
            }
            break
        }
        header = headerMap
        dataStartOffset = nextOffset
    }

    /**
     * Streams each non-blank data row after the header to [body].
     *
     * Note: The [CSVRow] instance passed to [body] is backed by reusable buffers
     * for the duration of the callback; callers should extract needed values inside [body].
     */
    fun forEachRow(body: (CSVRow) -> Unit) {
        val cursor = RowCursor(data, dataStartOffset)
        while (cursor.readNextRow()) {
            if (cursor.isBlankLine()) continue
            body(cursor.row)
        }
    }

    private companion object {
        const val BOM_0: Byte = 0xEF.toByte()
        const val BOM_1: Byte = 0xBB.toByte()
        const val BOM_2: Byte = 0xBF.toByte()

        fun skipBom(bytes: ByteArray): Int =
            if (bytes.size >= 3 && bytes[0] == BOM_0 && bytes[1] == BOM_1 && bytes[2] == BOM_2) 3 else 0
    }
}

/**
 * Zero-allocation view over the fields of a single parsed CSV row.
 */
class CSVRow internal constructor(
    private val data: ByteArray,
) {
    internal var fieldCount: Int = 0
    internal var starts: IntArray = IntArray(INITIAL_CAPACITY)
    internal var ends: IntArray = IntArray(INITIAL_CAPACITY)
    internal var quoted: BooleanArray = BooleanArray(INITIAL_CAPACITY)
    internal var hasEscapedQuotes: BooleanArray = BooleanArray(INITIAL_CAPACITY)

    internal fun ensureCapacity(index: Int) {
        if (index < starts.size) return
        val next = starts.size * 2
        starts = starts.copyOf(next)
        ends = ends.copyOf(next)
        quoted = quoted.copyOf(next)
        hasEscapedQuotes = hasEscapedQuotes.copyOf(next)
    }

    /** Returns the UTF-8 string at [index], or `""` if [index] is null or out of range. */
    fun string(index: Int?): String {
        if (index == null || index < 0 || index >= fieldCount) return ""
        val start = starts[index]
        val end = ends[index]
        if (start >= end) return ""
        if (!hasEscapedQuotes[index]) {
            return String(data, start, end - start, Charsets.UTF_8)
        }
        return decodeUnescapedQuotes(start, end)
    }

    /**
     * Fast ASCII byte integer parser with optional leading `-`.
     * Guards against overflow across the full range including [Int.MIN_VALUE].
     */
    fun int(index: Int?): Int? {
        if (index == null || index < 0 || index >= fieldCount) return null
        if (hasEscapedQuotes[index]) return null
        var i = starts[index]
        var end = ends[index]
        while (i < end && isAsciiSpaceOrTab(data[i])) i++
        while (end > i && isAsciiSpaceOrTab(data[end - 1])) end--
        if (i >= end) return null

        var negative = false
        if (data[i] == MINUS) {
            negative = true
            i++
            if (i >= end) return null
        }

        val limit = if (negative) Int.MIN_VALUE else -Int.MAX_VALUE
        val multMin = limit / 10
        var acc = 0
        while (i < end) {
            val digit = data[i].toInt() - ZERO_CODE
            if (digit < 0 || digit > 9) return null
            if (acc < multMin) return null
            acc *= 10
            if (acc < limit + digit) return null
            acc -= digit
            i++
        }
        return if (negative) acc else -acc
    }

    /** Parses a finite [Double] at [index], returning `null` if missing, invalid, or non-finite. */
    fun double(index: Int?): Double? {
        if (index == null || index < 0 || index >= fieldCount) return null
        if (hasEscapedQuotes[index]) return null
        var i = starts[index]
        var end = ends[index]
        while (i < end && isAsciiSpaceOrTab(data[i])) i++
        while (end > i && isAsciiSpaceOrTab(data[end - 1])) end--
        if (i >= end) return null
        for (j in i until end) {
            when (data[j].toInt().toChar()) {
                'd', 'D', 'f', 'F', 'x', 'X' -> return null
            }
        }
        val text = String(data, i, end - i, Charsets.UTF_8)
        val parsed = text.toDoubleOrNull() ?: return null
        return if (parsed.isFinite()) parsed else null
    }

    private fun decodeUnescapedQuotes(start: Int, end: Int): String {
        val out = ByteArray(end - start)
        var outLen = 0
        var i = start
        while (i < end) {
            val b = data[i]
            out[outLen++] = b
            if (b == QUOTE && i + 1 < end && data[i + 1] == QUOTE) {
                i += 2
            } else {
                i++
            }
        }
        return String(out, 0, outLen, Charsets.UTF_8)
    }

    private companion object {
        const val INITIAL_CAPACITY = 16
        const val QUOTE: Byte = '"'.code.toByte()
        const val MINUS: Byte = '-'.code.toByte()
        const val ZERO_CODE: Int = '0'.code
        const val SPACE: Byte = ' '.code.toByte()
        const val TAB: Byte = '\t'.code.toByte()

        fun isAsciiSpaceOrTab(b: Byte): Boolean = b == SPACE || b == TAB
    }
}

private class RowCursor(
    private val data: ByteArray,
    var position: Int,
) {
    val row = CSVRow(data)
    val fieldCount: Int get() = row.fieldCount

    fun isBlankLine(): Boolean =
        row.fieldCount == 1 && !row.quoted[0] && row.starts[0] == row.ends[0]

    fun readNextRow(): Boolean {
        val n = data.size
        if (position >= n) return false

        var count = 0
        while (true) {
            row.ensureCapacity(count)
            val isQuoted = position < n && data[position] == QUOTE
            var escaped = false
            val fieldStart: Int
            val fieldEnd: Int

            if (isQuoted) {
                position++ // Skip opening quote.
                fieldStart = position
                var closed = false
                var endPos = n
                while (position < n) {
                    if (data[position] == QUOTE) {
                        if (position + 1 < n && data[position + 1] == QUOTE) {
                            escaped = true
                            position += 2
                        } else {
                            endPos = position
                            closed = true
                            position++ // Skip closing quote.
                            break
                        }
                    } else {
                        position++
                    }
                }
                fieldEnd = endPos
                if (closed) {
                    while (position < n && data[position] != COMMA && data[position] != CR && data[position] != LF) {
                        position++
                    }
                }
            } else {
                fieldStart = position
                while (position < n && data[position] != COMMA && data[position] != CR && data[position] != LF) {
                    position++
                }
                fieldEnd = position
            }

            row.starts[count] = fieldStart
            row.ends[count] = fieldEnd
            row.quoted[count] = isQuoted
            row.hasEscapedQuotes[count] = escaped
            count++

            if (position < n && data[position] == COMMA) {
                position++
                continue
            }

            if (position < n && data[position] == CR) {
                position++
                if (position < n && data[position] == LF) {
                    position++
                }
            } else if (position < n && data[position] == LF) {
                position++
            }
            break
        }

        row.fieldCount = count
        return true
    }

    private companion object {
        const val QUOTE: Byte = '"'.code.toByte()
        const val COMMA: Byte = ','.code.toByte()
        const val CR: Byte = '\r'.code.toByte()
        const val LF: Byte = '\n'.code.toByte()
    }
}
