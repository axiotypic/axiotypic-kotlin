package com.axiotypic.dataframes

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import java.math.BigDecimal
import java.math.BigInteger
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Reads and writes the values of one type, as .NET does. */
internal abstract class Codec<T : Any> {
    /** Whether a missing value can also be `"NaN"`, `"NA"` or `"NULL"` in the JSON. */
    open val namesMissing: Boolean get() = false

    /** The value that .NET uses to mark a missing one, which a series with missing values cannot hold. */
    open val reserved: T? get() = null

    /** Gets the value that [json] holds, or `null` if this type has no such value. */
    abstract fun read(json: JsonPrimitive): T?

    abstract fun write(value: T): JsonPrimitive

    /** Whether .NET can hold the value. */
    open fun isValid(value: T): Boolean = true

    /** Gets a key that is the same for equal values, such as 1.0 and 1.00. */
    open fun key(value: T): Any = value

    open fun isMissing(value: T): Boolean = false
}

private val NUMBER = Regex("""-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?""")

/** The text of a JSON number. kotlinx.serialization also gives other text that has no quotes, such as `true`. */
private val JsonPrimitive.number: String? get() = content.takeIf { !isString && NUMBER.matches(it) }

private val JsonPrimitive.text: String? get() = content.takeIf { isString }

@OptIn(ExperimentalSerializationApi::class)
private fun literal(text: String): JsonPrimitive = JsonUnquotedLiteral(text)

/** `toDouble` and `toFloat` round a number that is too large to infinity. */
private fun <T : Any> JsonPrimitive.float(
    parse: (String) -> T,
    isFinite: (T) -> Boolean,
): T? =
    if (isString) {
        when (content.lowercase()) {
            "nan", "na" -> parse("NaN")
            "infinity" -> parse("Infinity")
            "-infinity" -> parse("-Infinity")
            else -> null
        }
    } else {
        number?.let(parse)?.takeIf(isFinite)
    }

internal object Float64Codec : Codec<Double>() {
    override val namesMissing get() = true

    override fun read(json: JsonPrimitive) = json.float(String::toDouble, Double::isFinite)

    override fun write(value: Double) = if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString())

    // Makes -0.0 and 0.0 equal.
    override fun key(value: Double) = value + 0.0

    override fun isMissing(value: Double) = value.isNaN()
}

internal open class FloatCodec : Codec<Float>() {
    override val namesMissing get() = true

    override fun read(json: JsonPrimitive) = json.float(String::toFloat, Float::isFinite)

    override fun write(value: Float) = if (value.isFinite()) JsonPrimitive(value) else JsonPrimitive(value.toString())

    override fun key(value: Float) = value + 0.0f

    override fun isMissing(value: Float) = value.isNaN()
}

internal object Float32Codec : FloatCodec()

internal object Float16Codec : FloatCodec() {
    // Half a unit beyond the largest number, 65504. From here on, a number rounds to infinity.
    private const val LIMIT = 65_520.0
    private const val SMALLEST_EXPONENT = -14
    private const val FRACTION_BITS = 10

    override fun read(json: JsonPrimitive): Float? {
        val number = json.number ?: return super.read(json)
        val value = number.toDouble()
        if (Math.abs(value) > LIMIT) return null
        val unit = spacing(value)
        val units = value / unit
        var rounded = Math.rint(units)
        // A double can land on a midpoint even if the original number was just to one side.
        if (Math.abs(units - rounded) == 0.5) {
            val side = compareToMidpoint(number, value)
            if (side < 0) rounded = Math.floor(units)
            if (side > 0) rounded = Math.ceil(units)
        }
        return (rounded * unit).takeIf { Math.abs(it) < LIMIT }?.toFloat()
    }

    override fun isValid(value: Float) =
        !value.isFinite() || (Math.abs(value) < LIMIT && value % spacing(value.toDouble()) == 0.0)

    private fun spacing(value: Double): Double =
        Math.scalb(1.0, maxOf(Math.getExponent(value), SMALLEST_EXPONENT) - FRACTION_BITS)

    // No float16 midpoint is within a double's rounding distance of a power of ten. The original
    // and the midpoint therefore have the same decimal exponent. Compare their significant digits
    // without converting a potentially long input to a BigDecimal.
    private fun compareToMidpoint(
        number: String,
        midpoint: Double,
    ): Int {
        val digits = BigDecimal(Math.abs(midpoint)).stripTrailingZeros().unscaledValue().toString()
        val sign = if (midpoint < 0) -1 else 1
        var index = 0
        for (digit in number) {
            if (digit == 'e' || digit == 'E') break
            if (digit == '-' || digit == '.' || (digit == '0' && index == 0)) continue
            val expected = digits.getOrNull(index++) ?: '0'
            if (digit != expected) return sign * (digit - expected)
        }
        return if (index < digits.length) -sign else 0
    }
}

// Far more digits than any type keeps. Without a limit, hostile text could take minutes.
private const val MAX_NUMBER_LENGTH = 1000

private fun JsonPrimitive.exactNumber(): BigDecimal? =
    number?.takeIf { it.length <= MAX_NUMBER_LENGTH }?.toBigDecimalOrNull()

/** Gets a whole number of up to 64 bits, which the JSON can write as 1000, 1000.0 or 1e3. */
private fun JsonPrimitive.wholeNumber(): BigInteger? {
    val number = exactNumber() ?: return null
    // Checked first, because 1e999999999 is short and its digits would fill the memory.
    val digits = number.precision().toLong() - number.scale()
    if (number.signum() == 0) return BigInteger.ZERO
    if (digits !in 1..20) return null
    return try {
        number.toBigIntegerExact()
    } catch (_: ArithmeticException) {
        null
    }
}

internal class WholeNumberCodec<T : Any>(
    private val minimum: Long,
    private val maximum: Long,
    private val convert: (Long) -> T,
) : Codec<T>() {
    constructor(minimum: T, maximum: T, convert: (Long) -> T) :
        this(minimum.toString().toLong(), maximum.toString().toLong(), convert)

    override val namesMissing get() = true

    override val reserved = convert(maximum)

    override fun read(json: JsonPrimitive): T? {
        val number = json.number?.toLongOrNull() ?: json.wholeNumber()?.takeIf { it.bitLength() < 64 }?.toLong()
        return number?.takeIf { it in minimum..maximum }?.let(convert)
    }

    override fun write(value: T) = literal(value.toString())
}

internal object UInt64Codec : Codec<ULong>() {
    override val namesMissing get() = true

    override val reserved get() = ULong.MAX_VALUE

    override fun read(json: JsonPrimitive) = json.wholeNumber()?.toString()?.toULongOrNull()

    override fun write(value: ULong) = literal(value.toString())
}

// From the start of year 1 to the end of year 9999.
private const val FIRST_SECOND = -62_135_596_800
private const val LAST_SECOND = 253_402_300_799

private val Instant.isYearValid: Boolean get() = epochSecond in FIRST_SECOND..LAST_SECOND

internal object InstantCodec : Codec<Instant>() {
    private val milliseconds =
        WholeNumberCodec(FIRST_SECOND * 1000, LAST_SECOND * 1000 + 999) { Instant.ofEpochMilli(it) }

    override val namesMissing get() = true

    override val reserved get() = milliseconds.reserved

    override fun read(json: JsonPrimitive) = milliseconds.read(json)

    override fun write(value: Instant) = JsonPrimitive(value.toEpochMilli())

    override fun isValid(value: Instant) = value.isYearValid && value.nano % 1_000_000 == 0
}

internal object DecimalCodec : Codec<BigDecimal>() {
    private const val MAX_SCALE = 28
    private const val MAX_BITS = 96

    override fun read(json: JsonPrimitive) = json.exactNumber()?.let(::fit)

    override fun write(value: BigDecimal) = literal(checkNotNull(fit(value)).toPlainString())

    override fun isValid(value: BigDecimal) = fit(value) != null

    override fun key(value: BigDecimal): BigDecimal = value.stripTrailingZeros()

    /** `bitLength` leaves out the sign, so that of -2^96 is 96 and that of 2^96 is 97. */
    private val BigDecimal.hasRoom: Boolean get() = unscaledValue().abs().bitLength() <= MAX_BITS

    /** Gets the number with a scale that .NET can hold. This drops zeros at the end only where it must. */
    private fun fit(value: BigDecimal): BigDecimal? {
        if (value.signum() == 0) return BigDecimal.ZERO.setScale(value.scale().coerceIn(0, MAX_SCALE))
        if (value.scale() < -MAX_SCALE) return null
        var number = if (value.scale() < 0) value.setScale(0) else value
        if (number.scale() > MAX_SCALE || !number.hasRoom) {
            val shortest = number.stripTrailingZeros()
            val scale = maxOf(shortest.scale(), 0)
            if (scale > MAX_SCALE) return null
            number = shortest.setScale(minOf(number.scale(), MAX_SCALE))
            while (!number.hasRoom) {
                if (number.scale() == scale) return null
                number = number.setScale(number.scale() - 1)
            }
        }
        return number
    }
}

private val DATE_TIME =
    Regex("""(\d{4}-\d\d-\d\d)(?:T(\d\d:\d\d)(?::(\d\d)(?:\.(\d{1,16}))?)?(Z|[+-]\d\d(?::\d\d)?)?)?""")
private const val END_OF_DAY = "24:00:00"
private const val MAX_OFFSET_HOURS = 14

/** .NET keeps 7 digits of a second. */
private const val TICK_DIGITS = 7
private const val NANOSECONDS_PER_TICK = 100

private fun String.toDate(): LocalDate? =
    try {
        LocalDate.parse(this).takeIf { length == 10 && it.year in 1..9999 }
    } catch (_: DateTimeException) {
        null
    }

private fun JsonPrimitive.dateTime(): DateTime? {
    val (day, clock, seconds, digits, offset) = text?.let(DATE_TIME::matchEntire)?.destructured ?: return null
    val date = day.toDate() ?: return null
    val time = "${clock.ifEmpty { "00:00" }}:${seconds.ifEmpty { "00" }}"
    val nanoseconds = digits.take(TICK_DIGITS).padEnd(9, '0').toInt()
    return try {
        val local =
            if (time == END_OF_DAY && nanoseconds == 0) {
                date.plusDays(1).atStartOfDay()
            } else {
                date.atTime(LocalTime.parse(time)).withNano(nanoseconds)
            }
        DateTime(local, offset.ifEmpty { null }?.let(ZoneOffset::of)).takeIf { it.isValid }
    } catch (_: DateTimeException) {
        null
    }
}

/** With an offset, the time must be in range both as it is written and in UTC. */
private val DateTime.isValid: Boolean
    get() =
        local.year in 1..9999 &&
            local.nano % NANOSECONDS_PER_TICK == 0 &&
            (offset == null || (offset.isWholeMinutes && local.toInstant(offset).isYearValid))

private val ZoneOffset.isWholeMinutes: Boolean
    get() = totalSeconds % 60 == 0 && Math.abs(totalSeconds) <= MAX_OFFSET_HOURS * 3600

private fun LocalDateTime.toJsonText(): String {
    val seconds = withNano(0).toString().let { if (it.length == 16) "$it:00" else it }
    val fraction = (nano / NANOSECONDS_PER_TICK).toString().padStart(TICK_DIGITS, '0').trimEnd('0')
    return if (fraction.isEmpty()) seconds else "$seconds.$fraction"
}

internal object DateTimeCodec : Codec<DateTime>() {
    override fun read(json: JsonPrimitive) = json.dateTime()

    override fun write(value: DateTime) = JsonPrimitive(value.local.toJsonText() + (value.offset?.id ?: ""))

    override fun isValid(value: DateTime) = value.isValid

    override fun key(value: DateTime): Instant = value.local.toInstant(value.offset ?: ZoneOffset.UTC)
}

internal object OffsetDateTimeCodec : Codec<OffsetDateTime>() {
    // .NET takes a time without an offset to be in the zone of whoever reads it, so its value is not known here.
    override fun read(json: JsonPrimitive) = json.dateTime()?.let { time -> time.offset?.let(time.local::atOffset) }

    override fun write(value: OffsetDateTime): JsonPrimitive {
        val offset = value.offset.id.replace("Z", "+00:00")
        return JsonPrimitive(value.toLocalDateTime().toJsonText() + offset)
    }

    override fun isValid(value: OffsetDateTime) = DateTime(value.toLocalDateTime(), value.offset).isValid

    override fun key(value: OffsetDateTime): Instant = value.toInstant()
}

internal object DateCodec : Codec<LocalDate>() {
    override fun read(json: JsonPrimitive) = json.text?.toDate()

    override fun write(value: LocalDate) = JsonPrimitive(value.toString())

    override fun isValid(value: LocalDate) = value.year in 1..9999
}

internal object BooleanCodec : Codec<Boolean>() {
    override fun read(json: JsonPrimitive) = if (json.isString) null else json.content.toBooleanStrictOrNull()

    override fun write(value: Boolean) = JsonPrimitive(value)
}

internal object CharCodec : Codec<Char>() {
    override fun read(json: JsonPrimitive) = json.text?.singleOrNull()?.takeIf(::isValid)

    override fun write(value: Char) = JsonPrimitive(value.toString())

    override fun isValid(value: Char) = !value.isSurrogate()
}

internal object StringCodec : Codec<String>() {
    override fun read(json: JsonPrimitive) = json.text?.takeIf(::isValid)

    override fun write(value: String) = JsonPrimitive(value)

    override fun isValid(value: String) = value.isWellFormed
}

/** Whether the text has no half of a surrogate pair, which UTF-8 cannot hold. */
internal val String.isWellFormed: Boolean
    get() {
        var i = 0
        while (i < length) {
            if (this[i].isSurrogate()) {
                if (i + 1 == length || !Character.isSurrogatePair(this[i], this[i + 1])) return false
                i++
            }
            i++
        }
        return true
    }

private val MISSING_NAMES = setOf("nan", "na", "null")

/** Whether the JSON stands for a missing value in a series that can have them. */
internal fun Codec<*>.isMissing(json: JsonPrimitive): Boolean =
    json is JsonNull || (namesMissing && json.isString && json.content.lowercase() in MISSING_NAMES)
