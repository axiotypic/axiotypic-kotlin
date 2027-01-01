package com.axiotypic.statistics.bayesian

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertEquals

class DiagnosticsReferenceTest {
    @TestFactory
    fun chains() =
        cases("chain_diagnostics.json", 4).map { case ->
            dynamicTest(case.text("name")) {
                val chains = case.getValue("chains").jsonArray.map { it.draws() }
                val tolerances = case.getValue("tolerances").jsonObject

                fun compare(
                    name: String,
                    actual: Double,
                ) = assertEquals(case.number(name), actual, tolerances.number(name), name)

                when (case.text("operation")) {
                    "rankDiagnostics" -> {
                        val result = rankDiagnostics(chains)
                        compare("rHat", result.rHat)
                        compare("bulkEffectiveSampleSize", result.bulk)
                        compare("tailEffectiveSampleSize", result.tail)
                    }

                    "originalScaleDiagnostics" -> {
                        // The centered case already has each half's mean subtracted.
                        val result = splitDiagnostics(chains)
                        compare("rHat", result.rHat)
                        compare("effectiveSampleSize", result.effectiveSampleSize)
                    }

                    else -> {
                        error("Unknown diagnostics operation.")
                    }
                }
            }
        }

    @TestFactory
    fun energies() =
        cases("energy_fraction.json", 7).map { case ->
            dynamicTest(case.text("name")) {
                val expected = case.number("ebfmi")
                val energies = case.getValue("energies").draws()
                // Relative tolerance from ReferenceValues/energy/README.md in the .NET tests.
                assertEquals(expected, energyFraction(energies), expected * 1e-12)
                for (exponent in listOf(-950, 950)) {
                    val scaled = DoubleArray(energies.size) { Math.scalb(energies[it], exponent) }
                    assertEquals(energyFraction(energies), energyFraction(scaled))
                }
            }
        }

    private fun cases(
        name: String,
        count: Int,
    ): List<JsonObject> {
        val file = File("../test-data/axiotypic-dotnet/$name")
        val cases =
            Json
                .parseToJsonElement(file.readText())
                .jsonObject
                .getValue("cases")
                .jsonArray
        assertEquals(count, cases.size)
        return cases.map { it.jsonObject }
    }

    private fun JsonElement.draws() = jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.double
}
