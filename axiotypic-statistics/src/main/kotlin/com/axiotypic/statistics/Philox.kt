package com.axiotypic.statistics

import org.apache.commons.statistics.distribution.NormalDistribution

/**
 * The sequential part of .NET's Philox4x64-10 generator. Each owner draws four unsigned words
 * per block, starting at block one. A generator belongs to one study or one chain.
 */
internal class Philox(
    seed: ULong,
    high: ULong = 0uL,
    child: UInt? = null,
) {
    private val key0: ULong
    private val key1: ULong
    private var counter = 0uL
    private val block = LongArray(4)
    private var next = block.size

    init {
        val key = expandSeed(seed, high, child)
        key0 = key[0].toULong()
        key1 = key[1].toULong()
    }

    fun nextULong(): ULong {
        if (next == block.size) generate()
        return block[next++].toULong()
    }

    fun nextDouble(): Double = (nextULong() shr 11).toLong() * (1.0 / (1L shl 53))

    fun nextNormal(): Double = standardNormal(::nextDouble)

    // Salmon et al., https://doi.org/10.1145/2063384.2063405. All arithmetic wraps at 64 bits.
    private fun generate() {
        // No study or chain needs more than 2^64 - 1 blocks. Never silently repeat a block.
        check(counter != ULong.MAX_VALUE) { "The stream is exhausted." }
        var a = ++counter
        var b = 0uL
        var c = 0uL
        var d = 0uL
        var k0 = key0
        var k1 = key1
        repeat(10) {
            val nextA = highProduct(c, RIGHT) xor b xor k0
            val nextC = highProduct(a, LEFT) xor d xor k1
            b = c * RIGHT
            d = a * LEFT
            a = nextA
            c = nextC
            k0 += 0x9e3779b97f4a7c15uL
            k1 += 0xbb67ae8584caa73buL
        }
        block[0] = a.toLong()
        block[1] = b.toLong()
        block[2] = c.toLong()
        block[3] = d.toLong()
        next = 0
    }
}

private const val LEFT = 0xd2e7470ee14c6c93uL
private const val RIGHT = 0xca5a826395121157uL
private const val MASK = 0xffff_ffffuL

// Android 10 lacks multiplyHigh. Split each factor into two 32-bit halves and carry the middle
// terms separately so that none of the partial sums needs a 65th bit.
private fun highProduct(
    x: ULong,
    y: ULong,
): ULong {
    val lowX = x and MASK
    val lowY = y and MASK
    val highX = x shr 32
    val highY = y shr 32
    val middle = highX * lowY + ((lowX * lowY) shr 32)
    val other = lowX * highY + (middle and MASK)
    return highX * highY + (middle shr 32) + (other shr 32)
}

// NumPy and Axiotypic.Numerics use a four-word SeedSequence. Mix the words in place before including
// the child index, even when it is zero. All operations wrap at 32 bits. See Melissa O'Neill's method:
// https://www.pcg-random.org/posts/developing-a-seed_seq-alternative.html
private fun expandSeed(
    low: ULong,
    high: ULong,
    child: UInt?,
): LongArray {
    var factor = 0x43b0d7e5u

    fun scramble(
        input: UInt,
        multiplier: UInt,
    ): UInt {
        val value = input xor factor
        factor *= multiplier
        val product = value * factor
        return product xor (product shr 16)
    }

    val pool = intArrayOf(low.toInt(), (low shr 32).toInt(), high.toInt(), (high shr 32).toInt())

    fun mix(
        index: Int,
        input: UInt,
    ) {
        val other = scramble(input, 0x931e8875u)
        val value = pool[index].toUInt() * 0xca01f9ddu - other * 0x4973f715u
        pool[index] = (value xor (value shr 16)).toInt()
    }

    for (i in pool.indices) pool[i] = scramble(pool[i].toUInt(), 0x931e8875u).toInt()
    for (source in pool.indices) {
        for (target in pool.indices) {
            if (target != source) mix(target, pool[source].toUInt())
        }
    }
    if (child != null) for (target in pool.indices) mix(target, child)

    factor = 0x8b51f9ddu
    return LongArray(2) { i ->
        val lower = scramble(pool[2 * i].toUInt(), 0x58f38dedu)
        val upper = scramble(pool[2 * i + 1].toUInt(), 0x58f38dedu)
        (upper.toLong() shl 32) or lower.toLong()
    }
}

private val normal = NormalDistribution.of(0.0, 1.0)

// The inverse normal distribution needs an open interval. Redraw zero to match .NET's word order.
internal inline fun standardNormal(uniform: () -> Double): Double {
    var p: Double
    do {
        p = uniform()
    } while (p == 0.0)
    return normal.inverseCumulativeProbability(p)
}
