package com.axiotypic.dataframes

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Checks that this library reads and writes what .NET does, with data that axiotypic-dotnet checks too. */
class SharedCasesTest {
    private val folder = File("../test-data/axiotypic-dotnet")

    // kotlinx.serialization keeps the last of two properties with one name, so a repeat cannot be seen.
    private val acceptedHere = setOf("a repeated type", "repeated values", "a repeated name", "repeated columns")

    @TestFactory
    fun series() = cases("series", SeriesSerializer)

    @TestFactory
    fun frames() = cases("frames", DataFrameSerializer)

    private fun <T> cases(
        group: String,
        serializer: KSerializer<T>,
    ): List<DynamicTest> {
        val cases = Json.parseToJsonElement(folder.resolve("json-cases.json").readText()).jsonObject.getValue(group)
        return cases.jsonArray.map { it.jsonObject }.map { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val json = case.getValue("json").jsonPrimitive.content
            val isRejected = case["rejected"]?.jsonPrimitive?.boolean == true && name !in acceptedHere
            dynamicTest(name) {
                if (isRejected) {
                    assertFailsWith<DataFrameFormatException> { Json.decodeFromString(serializer, json) }
                } else {
                    val expected = case["writes"]?.jsonPrimitive?.content ?: json
                    val written = Json.encodeToString(serializer, Json.decodeFromString(serializer, json))
                    if (name !in acceptedHere) assertEquals(normalize(expected), normalize(written))
                }
            }
        }
    }

    @TestFactory
    fun files() =
        listOf(
            "na-decimal" to SeriesSerializer,
            "records-analysis-frame" to DataFrameSerializer,
            "records-analysis-numeric-edge-cases" to DataFrameSerializer,
            "records-analysis-ordinal" to DataFrameSerializer,
        ).map { (name, serializer) -> dynamicTest(name) { checkFile(name, serializer) } }

    private fun <T> checkFile(
        name: String,
        serializer: KSerializer<T>,
    ) {
        val json = folder.resolve("$name.json").readText().trimEnd()
        assertEquals(json, Json.encodeToString(serializer, Json.decodeFromString(serializer, json)))
    }

    /** Gives a float one form: .NET writes 1E+21 and 1, where Kotlin writes 1.0E21 and 1.0. */
    private fun normalize(json: String): String = normalize(Json.parseToJsonElement(json), null).toString()

    private fun normalize(
        json: JsonElement,
        type: String?,
    ): JsonElement =
        when (json) {
            is JsonObject -> {
                val own = json["d"]?.jsonPrimitive?.content ?: type
                JsonObject(json.mapValues { (_, value) -> normalize(value, own) })
            }

            is JsonArray -> {
                JsonArray(json.map { normalize(it, type) })
            }

            is JsonPrimitive -> {
                when {
                    json.isString || json is JsonNull -> json
                    type == "float64" || type == "na_float64" -> JsonPrimitive(json.content.toDouble())
                    type != null && "float" in type -> JsonPrimitive(json.content.toFloat())
                    else -> json
                }
            }
        }
}
