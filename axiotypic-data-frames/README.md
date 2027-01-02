# axiotypic-data-frames

Reads and writes data frames in the JSON format of
[`Axiotypic.DataFrames`](https://github.com/axiotypic/axiotypic-dotnet).

```kotlin
import com.axiotypic.dataframes.DataFrame
import com.axiotypic.dataframes.DataType
import java.time.Instant

val frame = DataFrame.fromJson(json)

val times: List<Instant> = frame.get("time", DataType.DATETIME64).values
val scores: List<Double?> = frame.get("mean_score", DataType.FLOAT64.nullable).values
```

A missing value is `null`. Only a column of nullable type can hold it.

To show the label of a value, use `series.label(value)`. It treats equal values as the same, such as 0.5 and 0.50, which
the keys of `series.labels` do not.

`DataFrame` can also be a property of a class that is `@Serializable`, such as the response of a service.

## Types

| Type in the JSON | Type in Kotlin |
| --- | --- |
| `float64`, `float32`, `float16` | `Double`, `Float`, `Float` |
| `int64`, `int32`, `int16`, `int8` | `Long`, `Int`, `Short`, `Byte` |
| `uint64`, `uint32`, `uint16`, `uint8` | `ULong`, `UInt`, `UShort`, `UByte` |
| `decimal` | `BigDecimal` |
| `datetime64` | `java.time.Instant` |
| `datetime` | `DateTime`, which is a `LocalDateTime` and an offset if it is known |
| `datetimeoffset` | `OffsetDateTime` |
| `date` | `LocalDate` |
| `bool`, `char`, `string` | `Boolean`, `Char`, `String` |

A type that starts with `na_`, such as `na_int32`, is nullable. In a nullable floating-point column, the reader treats
`"NaN"` as missing. In other floating-point columns it reads `"NaN"` as `Float.NaN` or `Double.NaN`.

Whole numbers and decimals must fit their type exactly. The reader rounds floating-point numbers to the nearest value
of the declared type. A tie goes to the value whose last binary digit is zero.

`datetime64` counts whole milliseconds since the start of 1970 in UTC. For `datetime` and `datetimeoffset`, the reader
keeps the first seven digits of a fractional second. A whole-hour offset can include minutes (`+01:00`) or omit
them (`+01`).

## Errors

`DataFrame.fromJson` throws `DataFrameFormatException` for text that is not a data frame. The message says where the
problem is, such as `Column 1, value 1: expected a valid int8.` It never contains the value, which could be about a
person. If you read a frame as part of another class, kotlinx.serialization can quote text that is not JSON in its own
errors.

A constructor throws `IllegalArgumentException` for a value that .NET could not read, such as a time between two
whole milliseconds in a `datetime64` column.

## Size in an app

R8 needs no extra rules. The library adds more to an app that does not already use kotlinx.serialization. This is what it
added to the download of a small app that R8 had shrunk:

| What the app already used | Added |
| --- | --- |
| Nothing from kotlinx.serialization | 78 KB |
| kotlinx.serialization, for JSON | 50 KB |
| kotlinx.serialization, with a serializer of the app's own | 24 KB |

## Differences from .NET

- If a property is repeated, this library reads the last one. .NET rejects the JSON.
- .NET reads a `datetimeoffset` that has no offset in the time zone of the computer. This library rejects it.
- .NET changes a `datetime` that has a numeric offset to the time zone of the computer. This library keeps it as it is.
