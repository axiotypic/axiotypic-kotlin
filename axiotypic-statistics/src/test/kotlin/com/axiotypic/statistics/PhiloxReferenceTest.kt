package com.axiotypic.statistics

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

class PhiloxReferenceTest {
    private val reference = readReference("random_sequences.json")

    @TestFactory
    fun rawStreams() =
        reference
            .objects("raw")
            .filter { it.text("engine") == "Philox" }
            .map { row ->
                dynamicTest(row.name) {
                    val seed = BigInteger(row.text("seed"))
                    val child =
                        row
                            .getValue("stream")
                            .takeUnless { it == JsonNull }
                            ?.jsonPrimitive
                            ?.content
                            ?.toUInt()
                    val random = Philox(seed.toLong().toULong(), seed.shiftRight(64).toLong().toULong(), child)
                    val first = row.words("first")
                    val last = row.words("after10000")
                    val bytes = ByteBuffer.allocate(10_005 * Long.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                    repeat(10_005) { i ->
                        val word = random.nextULong()
                        if (i < first.size) assertEquals(first[i], word, "word $i")
                        if (i >= 10_000) assertEquals(last[i - 10_000], word, "word $i")
                        bytes.putLong(word.toLong())
                    }
                    // The .NET fixture checks every intervening word in little-endian order.
                    val digest = MessageDigest.getInstance("SHA-256").digest(bytes.array())
                    assertEquals(row.text("sha256"), digest.toHexString())
                }
            }

    @Test
    fun `uniform draws use the high 53 bits`() {
        val row = reference.objects("mixed").single { it.name == "Philox" }
        val random = Philox(12345uL)
        // The file reads 11 half words first. The spare half does not contribute to a double.
        repeat((row.getValue("unsigned").jsonArray.size + 1) / 2) { random.nextULong() }
        for (expected in row.numbers("doubles")) assertEquals(expected, random.nextDouble())
    }

    @Test
    fun `normal draws match the shared quantiles`() {
        val row = reference.objects("samples").single { it.name == "Philox" }
        val random = Philox(9876uL)
        for (expected in row.numbers("normal")) {
            assertEquals(expected, 100.0 + 15.0 * random.nextNormal(), 5e-13 * maxOf(1.0, abs(expected)))
        }
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.words(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content.toULong() }
}
