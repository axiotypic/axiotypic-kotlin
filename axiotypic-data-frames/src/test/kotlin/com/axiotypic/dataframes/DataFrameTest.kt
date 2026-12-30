package com.axiotypic.dataframes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class DataFrameTest {
    private val frame =
        DataFrame(
            listOf(
                Series(DataType.INT32, listOf(0, 1), "answer", labels = mapOf(0 to "No", 1 to "Yes")),
                Series(DataType.FLOAT64.nullable, listOf(1.5, null), "score"),
            ),
        )

    @Test
    fun `gets a column as its type`() {
        val scores: List<Double?> = frame.get("score", DataType.FLOAT64.nullable).values

        assertContentEquals(listOf(1.5, null), scores)
        assertEquals(2, frame.rowCount)
    }

    @Test
    fun `does not get a column that is missing or has another type`() {
        assertFailsWith<NoSuchElementException> { frame["other"] }
        assertFailsWith<IllegalArgumentException> { frame.get("score", DataType.FLOAT64) }
    }

    @Test
    fun `reads a frame that is part of another class`() {
        @Serializable
        data class Report(
            val title: String,
            val frame: DataFrame,
        )

        val report = Json.decodeFromString<Report>("""{"title":"Progress","frame":${frame.toJson()}}""")

        assertEquals("Yes", report.frame.get("answer", DataType.INT32).labels[1])
        assertEquals("""{"title":"Progress","frame":${frame.toJson()}}""", Json.encodeToString(report))
    }

    @Test
    fun `an error says where the problem is and does not quote the value`() {
        val json = """{"col":[{"vec":{"d":"int32","v":[1]}},{"vec":{"d":"int8","v":[1,"private"]}}]}"""

        val error = assertFailsWith<DataFrameFormatException> { DataFrame.fromJson(json) }

        assertEquals("Column 1, value 1: expected a valid int8.", error.message)
    }

    @Test
    fun `an error for text that is not JSON does not quote it`() {
        val error = assertFailsWith<DataFrameFormatException> { DataFrame.fromJson("""{"col":[private""") }

        assertFalse("private" in error.stackTraceToString())
    }

    @Test
    fun `a constructor refuses a value that NET could not read`() {
        val values =
            listOf<() -> Series<*>>(
                { Series(DataType.INT32.nullable, listOf(Int.MAX_VALUE)) },
                { Series(DataType.FLOAT16, listOf(0.1f)) },
                { Series(DataType.DECIMAL, listOf(BigDecimal("1e-29"))) },
                { Series(DataType.DATETIME64, listOf(Instant.ofEpochSecond(0, 1))) },
                { Series(DataType.STRING, listOf("\ud800")) },
                { Series(DataType.INT32, listOf(3), categories = Categories(listOf(1, 2))) },
                { Series(DataType.INT32, listOf(1), labels = mapOf(1 to "One", 2 to "One")) },
            )

        values.forEach { create -> assertFailsWith<IllegalArgumentException> { create() } }
    }

    @Test
    fun `a frame refuses columns of different lengths`() {
        val columns = listOf(Series(DataType.INT32, listOf(1)), Series(DataType.INT32, listOf(1, 2)))

        val error = assertFailsWith<IllegalArgumentException> { DataFrame(columns) }

        assertContains(error.message.orEmpty(), "different lengths")
    }

    @Test
    fun `a number with a huge exponent fails without filling the memory`() {
        for (type in listOf("int32", "uint64", "decimal", "datetime64")) {
            val json = """{"col":[{"vec":{"d":"$type","v":[1e999999999]}}]}"""
            assertFailsWith<DataFrameFormatException> { DataFrame.fromJson(json) }
        }
    }
}
