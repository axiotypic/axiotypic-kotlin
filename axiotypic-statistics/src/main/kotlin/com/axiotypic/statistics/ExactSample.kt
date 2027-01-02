package com.axiotypic.statistics

import java.math.BigInteger
import kotlin.math.absoluteValue
import kotlin.math.sqrt

/**
 * A sample of finite numbers as whole [counts] of a unit, which is 2 to the power of minus [places].
 *
 * Every `Double` is a whole number times a power of two, so sums and products of the counts are exact. [divide]
 * converts the result back to a `Double`. Rounding at each step could hide the scatter around a line or invent some.
 * It could also overflow.
 */
internal class ExactSample(
    values: DoubleArray,
) {
    val places: Int = values.maxOf { -BinaryNumber(it).exponent }.coerceAtLeast(0)

    val counts: List<BigInteger> =
        values.map {
            val number = BinaryNumber(it)
            number.significand.toBigInteger().shiftLeft(number.exponent + places)
        }
}

/** The odd [significand], or zero, that gives a number when multiplied by 2 to the power of [exponent]. */
private class BinaryNumber(
    value: Double,
) {
    val significand: Long
    val exponent: Int

    init {
        val bits = value.absoluteValue.toRawBits()
        val field = (bits ushr FRACTION_BITS).toInt()
        val fraction = bits and (1L shl FRACTION_BITS) - 1
        // The smallest numbers have no leading one, and the same exponent as the next larger ones.
        val whole = if (field == 0) fraction else fraction or (1L shl FRACTION_BITS)
        val zeros = if (whole == 0L) 0 else whole.countTrailingZeroBits()
        significand = if (value < 0) -(whole shr zeros) else whole shr zeros
        exponent = if (whole == 0L) 0 else field.coerceAtLeast(1) - EXPONENT_BIAS + zeros
    }
}

/**
 * Divides two whole numbers, takes the [squareRoot] if asked to, and then multiplies by 2 to the power of [exponent].
 *
 * The denominator must be positive. A square root keeps the sign of the numerator.
 */
internal fun divide(
    numerator: BigInteger,
    denominator: BigInteger,
    exponent: Int = 0,
    squareRoot: Boolean = false,
): Double {
    if (numerator.signum() == 0) return 0.0
    val size = numerator.abs().bitLength() - denominator.bitLength()
    // For a possible subnormal result, divide in units of Double.MIN_VALUE. Rounding to a Double before
    // scaling could turn a value just off the midpoint into a tie. These counts fit in 53 bits.
    val tiny = !squareRoot && size + exponent <= java.lang.Double.MIN_EXPONENT
    // Otherwise get 60 to 62 bits of the quotient. An even shift has a whole square root.
    val shift = if (tiny) exponent + FRACTION_BITS - java.lang.Double.MIN_EXPONENT else 60 - (size and 1.inv())
    val divisor = denominator.shiftLeft((-shift).coerceAtLeast(0))
    val (quotient, rest) = numerator.abs().shiftLeft(shift.coerceAtLeast(0)).divideAndRemainder(divisor)
    if (tiny) {
        val half = rest.shiftLeft(1).compareTo(divisor)
        val roundUp = half > 0 || (half == 0 && quotient.testBit(0))
        val units = if (roundUp) quotient.toLong() + 1 else quotient.toLong()
        return numerator.signum() * (units * Double.MIN_VALUE)
    }
    // An odd last bit stands for the rest. Without it, a quotient just past the middle of two numbers would round down.
    val bits = if (rest.signum() == 0) quotient.toLong() else quotient.toLong() or 1
    val value =
        if (squareRoot) {
            Math.scalb(sqrt(bits.toDouble()), exponent - shift / 2)
        } else {
            Math.scalb(bits.toDouble(), exponent - shift)
        }
    return numerator.signum() * value
}

/** Adds the products of two samples and rounds once, as the fused multiply-add of .NET does. Android 10 has none. */
internal fun sumOfProducts(
    x: DoubleArray,
    y: DoubleArray,
): Double {
    if (!x.allFinite() || !y.allFinite()) return x.indices.sumOf { x[it] * y[it] }
    val exactX = ExactSample(x)
    val exactY = ExactSample(y)
    val sum = x.indices.sumOf { exactX.counts[it] * exactY.counts[it] }
    return divide(sum, BigInteger.ONE, -(exactX.places + exactY.places))
}

/** Reads a sample. A missing value becomes NaN. */
internal fun Collection<Number?>.toSample(): DoubleArray {
    val values = iterator()
    return DoubleArray(size) { values.next()?.toDouble() ?: Double.NaN }
}

internal fun DoubleArray.allFinite(): Boolean = all { it.isFinite() }

private const val FRACTION_BITS = 52
private const val EXPONENT_BIAS = 1075
