package dev.kosuke.routeline.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CSVTests {
    private fun rows(text: String): Pair<Map<String, Int>, List<List<String>>> {
        val file = CSVFile(text.toByteArray(Charsets.UTF_8))
        val result = mutableListOf<List<String>>()
        file.forEachRow { row ->
            result.add((0 until file.header.size).map { row.string(it) })
        }
        return file.header to result
    }

    @Test
    fun parsesHeaderAndRows() {
        val (header, dataRows) = rows("a,b,c\n1,2,3\n4,5,6\n")
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2), header)
        assertEquals(listOf(listOf("1", "2", "3"), listOf("4", "5", "6")), dataRows)
    }

    @Test
    fun handlesCRLFAndMissingFinalNewline() {
        val (_, dataRows) = rows("a,b\r\n1,2\r\n3,4")
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4")), dataRows)
    }

    @Test
    fun handlesQuotedFieldsWithCommasAndEscapedQuotes() {
        val (_, dataRows) = rows("name,note\n\"Park, N\",\"say \"\"hi\"\"\"\n")
        assertEquals(listOf(listOf("Park, N", "say \"hi\"")), dataRows)
    }

    @Test
    fun keepsEmptyFieldsAndSkipsBlankLines() {
        val (_, dataRows) = rows("a,b,c\n1,,3\n\n,,\n")
        assertEquals(listOf(listOf("1", "", "3"), listOf("", "", "")), dataRows)
    }

    @Test
    fun skipsByteOrderMark() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "id,name\n1,x\n".toByteArray(Charsets.UTF_8)
        val file = CSVFile(bytes)
        assertEquals(0, file.header["id"])
        assertEquals(1, file.header["name"])
    }

    @Test
    fun parsesNumbers() {
        val file = CSVFile("n,x,s\n-12,43.5,abc\n".toByteArray(Charsets.UTF_8))
        var count = 0
        file.forEachRow { row ->
            count += 1
            assertEquals(-12, row.int(file.header["n"]))
            assertEquals(43.5, row.double(file.header["x"]))
            assertNull(row.int(file.header["s"]))
            assertNull(row.int(99))
            assertNull(row.int(null))
        }
        assertEquals(1, count)
    }

    @Test
    fun parsesGTFSTimesPastMidnight() {
        assertEquals(15 * 3600 + 49 * 60, parseGTFSTime("15:49:00"))
        assertEquals(5 * 3600 + 3 * 60 + 9, parseGTFSTime("5:03:09"))
        assertEquals(25 * 3600 + 10 * 60, parseGTFSTime("25:10:00"))
        assertNull(parseGTFSTime(""))
        assertNull(parseGTFSTime("12:30"))
        assertNull(parseGTFSTime(":10:00"))
        assertNull(parseGTFSTime("12:30:00:00"))
    }
}
