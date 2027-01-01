package com.axiotypic.dataframes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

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
    fun `an error for a column does not quote its name`() {
        val named = DataFrame(listOf(Series(DataType.INT32, listOf(1), "private")))

        val missing = assertFailsWith<NoSuchElementException> { frame["private"] }
        val otherType = assertFailsWith<IllegalArgumentException> { named.get("private", DataType.INT64) }

        assertEquals("There is no column with that name.", missing.message)
        assertEquals("The column has the type int32, not int64.", otherType.message)
    }

    @Test
    fun `finds the label of a value that is equal but not identical`() {
        val decimal = Series(DataType.DECIMAL, listOf(BigDecimal("0.5")), labels = mapOf(BigDecimal("0.50") to "Half"))
        val zero = Series(DataType.FLOAT64.nullable, listOf(-0.0), labels = mapOf(0.0 to "None", null to "Missing"))
        val noon = OffsetDateTime.parse("2026-01-01T12:00:00Z")
        val oneOClock = noon.withOffsetSameInstant(ZoneOffset.ofHours(1))
        val time = Series(DataType.DATETIMEOFFSET, listOf(noon), labels = mapOf(oneOClock to "Noon"))

        assertEquals("Half", decimal.label(decimal.values[0]))
        assertEquals("None", zero.label(zero.values[0]))
        assertEquals("Missing", zero.label(Double.NaN))
        assertEquals("Noon", time.label(time.values[0]))
        assertNull(decimal.label(BigDecimal.ONE))
        assertEquals(setOf(BigDecimal("0.50")), decimal.labels.keys)
    }

    @Test
    fun `the range of a decimal is the same on both sides of zero`() {
        val largest = BigDecimal("79228162514264337593543950335")
        for (value in listOf(largest, largest.negate())) {
            assertEquals(value, Series(DataType.DECIMAL, listOf(value)).values[0])
            val beyond = value + value.signum().toBigDecimal()
            assertFailsWith<IllegalArgumentException> { Series(DataType.DECIMAL, listOf(beyond)) }
            val json = """{"col":[{"vec":{"d":"decimal","v":[$beyond]}}]}"""
            assertFailsWith<DataFrameFormatException> { DataFrame.fromJson(json) }
        }
    }

    private fun readFloat16(numbers: String): List<Float> {
        val json = """{"col":[{"name":"x","vec":{"d":"float16","v":[$numbers]}}]}"""
        return DataFrame.fromJson(json).get("x", DataType.FLOAT16).values
    }

    @Test
    fun `float16 rounds the original number even when a double lands on a midpoint`() {
        val above = "2049.${"0".repeat(1000)}1"
        val values = readFloat16("2049,$above,2050.9999999999999,-2049.0000000000001,2.98023223876953126e-8,-0.2049e4")

        assertEquals(listOf(2048f, 2050f, 2050f, -2050f, 5.9604645e-8f, -2048f), values)
    }

    @Test
    fun `float16 rounds midpoint ties to even with implied trailing zeros`() {
        assertEquals(listOf(4112f, -4112f, 4100f), readFloat16("4.11e3,-411e1,4.10E3"))
    }

    @Test
    fun `float16 accepts a number just below the threshold for infinity`() {
        assertEquals(65504f, readFloat16("65519.9999999999999").single())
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
                { Series(DataType.DATETIME64, listOf(Instant.MIN)) },
                { Series(DataType.DATETIME64, listOf(Instant.MAX)) },
                { Series(DataType.DATETIME64, listOf(Instant.parse("0000-12-31T23:59:59.999Z"))) },
                { Series(DataType.DATETIME64, listOf(Instant.parse("+10000-01-01T00:00:00Z"))) },
                { Series(DataType.STRING, listOf("\ud800")) },
                { Series(DataType.INT32, listOf(3), categories = Categories(listOf(1, 2))) },
                { Series(DataType.INT32, listOf(1), labels = mapOf(1 to "One", 2 to "One")) },
            )

        values.forEach { create -> assertFailsWith<IllegalArgumentException> { create() } }
    }

    @Test
    fun `callers cannot change validated columns values categories or labels`() {
        val values = mutableListOf(0, 1)
        val labels = mutableMapOf(0 to "No", 1 to "Yes")
        val answer = Series(DataType.INT32, values, categories = Categories(values), labels = labels)
        val columns = mutableListOf(answer, answer)
        val table = DataFrame(columns)
        val saved = table.toJson()
        values.clear()
        labels.clear()
        columns.clear()
        assertEquals(saved, table.toJson())

        // Java callers see List and Map with their mutating methods.
        assertFailsWith<UnsupportedOperationException> { (table.columns as MutableList<*>).clear() }
        assertFailsWith<UnsupportedOperationException> { (answer.values as MutableList<*>).clear() }
        assertFailsWith<UnsupportedOperationException> { (answer.categories!!.values as MutableList<*>).clear() }
        assertFailsWith<UnsupportedOperationException> { (answer.labels as MutableMap<*, *>).clear() }
        assertEquals(saved, table.toJson())
    }

    @Test
    fun `a frame refuses columns of different lengths`() {
        val columns = listOf(Series(DataType.INT32, listOf(1)), Series(DataType.INT32, listOf(1, 2)))

        val error = assertFailsWith<IllegalArgumentException> { DataFrame(columns) }

        assertContains(error.message.orEmpty(), "different lengths")
    }

    @Test
    fun `a time with an offset must be in range in UTC too`() {
        for (type in listOf("datetime", "datetimeoffset")) {
            for (time in listOf("0001-01-01T00:59:59.9999999+01:00", "9999-12-31T23:00:00-01:00")) {
                val json = """{"col":[{"vec":{"d":"$type","v":["$time"]}}]}"""
                assertFailsWith<DataFrameFormatException>(json) { DataFrame.fromJson(json) }
            }
            for (time in listOf("0001-01-01T01:00:00+01:00", "9999-12-31T22:59:59.9999999-01:00")) {
                val json = """{"col":[{"vec":{"d":"$type","v":["$time"]}}]}"""
                assertEquals(1, DataFrame.fromJson(json).rowCount)
            }
        }
    }

    @Test
    fun `reads offsets in whole hours with or without minutes`() {
        for (type in listOf("datetime", "datetimeoffset")) {
            fun read(offset: String) =
                DataFrame.fromJson("""{"col":[{"vec":{"d":"$type","v":["2024-02-29T09:30$offset"]}}]}""")

            for (hours in listOf("+01", "-14")) {
                assertEquals(read("$hours:00").toJson(), read(hours).toJson())
            }
            for (invalid in listOf("+1", "-15", "+0100")) {
                assertFailsWith<DataFrameFormatException> { read(invalid) }
            }
        }
    }

    @Test
    fun `a number with a huge exponent fails without filling the memory`() {
        for (type in listOf("int32", "uint64", "decimal", "datetime64")) {
            val json = """{"col":[{"vec":{"d":"$type","v":[1e999999999]}}]}"""
            assertFailsWith<DataFrameFormatException> { DataFrame.fromJson(json) }
        }
    }
}
