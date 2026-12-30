package com.axiotypic.dataframes

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * The type of a series. Each value of the series is a [T].
 *
 * A series of [nullable] type can have missing values, which are `null`.
 */
public class DataType<T> private constructor(
    /** The name of the type in the JSON, such as `int32` or `na_int32`. */
    public val name: String,
    /** Whether the series can have missing values. */
    public val isNullable: Boolean,
    internal val codec: Codec<T & Any>,
) {
    /** The type for the same values, and missing ones. */
    @Suppress("UNCHECKED_CAST")
    public val nullable: DataType<T?> by lazy {
        (if (isNullable) this else DataType<T>("na_$name", true, codec)) as DataType<T?>
    }

    override fun toString(): String = name

    public companion object {
        public val FLOAT64: DataType<Double> = of("float64", Float64Codec)
        public val FLOAT32: DataType<Float> = of("float32", Float32Codec)

        /** Numbers of 16 bits, held as `Float`. A series refuses a number that 16 bits cannot hold. */
        public val FLOAT16: DataType<Float> = of("float16", Float16Codec)
        public val INT64: DataType<Long> = of("int64", WholeNumberCodec(Long.MIN_VALUE, Long.MAX_VALUE) { it })
        public val UINT64: DataType<ULong> = of("uint64", UInt64Codec)
        public val INT32: DataType<Int> = of("int32", WholeNumberCodec(Int.MIN_VALUE, Int.MAX_VALUE) { it.toInt() })
        public val UINT32: DataType<UInt> =
            of("uint32", WholeNumberCodec(UInt.MIN_VALUE, UInt.MAX_VALUE) { it.toUInt() })
        public val INT16: DataType<Short> =
            of("int16", WholeNumberCodec(Short.MIN_VALUE, Short.MAX_VALUE) { it.toShort() })
        public val UINT16: DataType<UShort> =
            of("uint16", WholeNumberCodec(UShort.MIN_VALUE, UShort.MAX_VALUE) { it.toUShort() })
        public val INT8: DataType<Byte> = of("int8", WholeNumberCodec(Byte.MIN_VALUE, Byte.MAX_VALUE) { it.toByte() })
        public val UINT8: DataType<UByte> =
            of("uint8", WholeNumberCodec(UByte.MIN_VALUE, UByte.MAX_VALUE) { it.toUByte() })

        /** Numbers of up to 28 decimal places and about 28 digits. A series keeps the zeros at the end, as in `12.50`. */
        public val DECIMAL: DataType<BigDecimal> = of("decimal", DecimalCodec)

        /** Times in UTC, to the millisecond. */
        public val DATETIME64: DataType<Instant> = of("datetime64", InstantCodec)

        /** Dates and times that may not say their offset from UTC, to 100 nanoseconds. */
        public val DATETIME: DataType<DateTime> = of("datetime", DateTimeCodec)

        /** Dates and times with their offset from UTC, to 100 nanoseconds. */
        public val DATETIMEOFFSET: DataType<OffsetDateTime> = of("datetimeoffset", OffsetDateTimeCodec)
        public val DATE: DataType<LocalDate> = of("date", DateCodec)
        public val BOOL: DataType<Boolean> = of("bool", BooleanCodec)
        public val CHAR: DataType<Char> = of("char", CharCodec)
        public val STRING: DataType<String> = of("string", StringCodec)

        private val byName: Map<String, DataType<*>> =
            listOf(
                FLOAT64,
                FLOAT32,
                FLOAT16,
                INT64,
                UINT64,
                INT32,
                UINT32,
                INT16,
                UINT16,
                INT8,
                UINT8,
                DECIMAL,
                DATETIME64,
                DATETIME,
                DATETIMEOFFSET,
                DATE,
                BOOL,
                CHAR,
                STRING,
            ).flatMap { listOf(it, it.nullable) }.associateBy { it.name }

        private fun <T : Any> of(
            name: String,
            codec: Codec<T>,
        ): DataType<T> = DataType(name, false, codec)

        internal fun find(name: String): DataType<*>? = byName[name.lowercase()]
    }
}
