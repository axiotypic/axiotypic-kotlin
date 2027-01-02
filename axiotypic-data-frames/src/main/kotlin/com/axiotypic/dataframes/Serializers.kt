package com.axiotypic.dataframes

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Reads and writes a data frame in JSON. No other format is supported. */
public object DataFrameSerializer : KSerializer<DataFrame> by JsonSerializer(
    "DataFrame",
    ::readDataFrame,
    ::writeDataFrame,
)

/** Reads and writes a series in JSON, outside a data frame. No other format is supported. */
public object SeriesSerializer : KSerializer<Series<*>> by JsonSerializer("Series", {
    readSeries(it, "Series")
}, ::writeSeries)

private class JsonSerializer<T>(
    name: String,
    private val read: (JsonElement) -> T,
    private val write: (T) -> JsonElement,
) : KSerializer<T> {
    override val descriptor = SerialDescriptor("com.axiotypic.dataframes.$name", JsonElement.serializer().descriptor)

    override fun deserialize(decoder: Decoder): T {
        require(decoder is JsonDecoder) { "Only JSON is supported." }
        return read(decoder.decodeJsonElement())
    }

    override fun serialize(
        encoder: Encoder,
        value: T,
    ) {
        require(encoder is JsonEncoder) { "Only JSON is supported." }
        encoder.encodeJsonElement(write(value))
    }
}

private fun fail(
    where: String,
    problem: String,
): Nothing = throw DataFrameFormatException("$where: $problem.")

/** Runs a constructor, and says where the JSON breaks one of its rules. */
private fun <T> construct(
    where: String,
    create: () -> T,
): T =
    try {
        create()
    } catch (e: IllegalArgumentException) {
        throw DataFrameFormatException("$where: ${e.message}")
    }

private fun readDataFrame(json: JsonElement): DataFrame {
    val where = "Data frame"
    val frame = json.asObject(where, "name", "col")
    val columns =
        frame["col"]?.asArray("$where, columns")?.mapIndexed { index, column -> readSeries(column, "Column $index") }
    return construct(where) { DataFrame(columns.orEmpty(), frame.name(where)) }
}

private fun writeDataFrame(frame: DataFrame): JsonElement =
    buildJsonObject {
        frame.name?.let { put("name", it) }
        put("col", JsonArray(frame.columns.map(::writeSeries)))
    }

private fun readSeries(
    json: JsonElement,
    where: String,
): Series<*> {
    val series = json.asObject(where, "name", "cat", "lbl", "vec")
    val vector = (series["vec"] ?: fail(where, "there is no \"vec\"")).asObject(where, "d", "l", "v")
    return readSeries(series, vector, vector.type(where), where)
}

private fun <T> readSeries(
    series: JsonObject,
    vector: JsonObject,
    type: DataType<T>,
    where: String,
): Series<T> {
    val values = vector.values(type, where)
    val categories = series["cat"]?.takeIf { it !is JsonNull }?.let { readCategories(it, type, "$where, categories") }
    val labels = series["lbl"]?.takeIf { it !is JsonNull }?.let { readLabels(it, type, "$where, labels") }
    return construct(where) { Series(type, values, series.name(where), categories, labels.orEmpty()) }
}

private fun <T> readCategories(
    json: JsonElement,
    type: DataType<T>,
    where: String,
): Categories<T> {
    val categories = json.asObject(where, "d", "l", "ord", "v")
    categories.checkType(type, where)
    val isOrdered =
        when (val order = categories["ord"]) {
            null -> false
            is JsonPrimitive -> BooleanCodec.read(order) ?: fail(where, "\"ord\" must be true or false")
            else -> fail(where, "\"ord\" must be true or false")
        }
    return Categories(categories.values(type, where), isOrdered)
}

private fun <T> readLabels(
    json: JsonElement,
    type: DataType<T>,
    where: String,
): Map<T, String> {
    val labels = json.asObject(where, "d", "l", "v")
    labels.checkType(type, where)
    val entries = labels["v"]?.asObject(where).orEmpty()
    if ("v" in labels && labels.keys.last() != "v") fail(where, "\"d\" and \"l\" must come before \"v\"")
    if (labels["l"] != JsonPrimitive(entries.size)) fail(where, "\"l\" must be the number of labels")
    val result = entries.entries.associate { (label, value) -> type.read(value) { where } to label }
    if (result.size != entries.size) fail(where, "a value has two labels")
    return result
}

private fun writeSeries(series: Series<*>): JsonElement = series.toJsonElement()

private fun <T> Series<T>.toJsonElement(): JsonElement =
    buildJsonObject {
        name?.let { put("name", it) }
        // .NET leaves out an empty set as well.
        categories?.let { put("cat", writeVector(type, it.values, it.isOrdered)) }
        if (labels.isNotEmpty()) {
            put(
                "lbl",
                buildJsonObject {
                    put("d", type.name)
                    put("l", labels.size)
                    put("v", JsonObject(labels.entries.associate { (value, label) -> label to type.write(value) }))
                },
            )
        }
        put("vec", writeVector(type, values))
    }

private fun <T> writeVector(
    type: DataType<T>,
    values: List<T>,
    isOrdered: Boolean = false,
): JsonElement =
    buildJsonObject {
        put("d", type.name)
        put("l", values.size)
        if (isOrdered) put("ord", true)
        put("v", JsonArray(values.map(type::write)))
    }

private fun <T> DataType<T>.write(value: T): JsonPrimitive =
    if (value == null || (isNullable && codec.isMissing(value))) JsonNull else codec.write(value)

private inline fun <T> DataType<T>.read(
    json: JsonElement,
    where: () -> String,
): T {
    if (json !is JsonPrimitive) fail(where(), "expected a valid $this")
    @Suppress("UNCHECKED_CAST")
    if (isNullable && codec.isMissing(json)) return null as T
    return codec.read(json) ?: fail(where(), "expected a valid $this")
}

private fun <T> JsonObject.values(
    type: DataType<T>,
    where: String,
): List<T> {
    val values = (this["v"] ?: fail(where, "there is no \"v\"")).asArray(where)
    // .NET reads the values as they arrive, so it needs their type first.
    if (keys.indexOf("v") < keys.indexOf("d")) fail(where, "\"d\" must come before \"v\"")
    val length = this["l"]
    if (length != null && length != JsonPrimitive(values.size)) fail(where, "\"l\" must be the number of values")
    return values.mapIndexed { index, value -> type.read(value) { "$where, value $index" } }
}

private fun JsonObject.type(where: String): DataType<*> {
    val name = (this["d"] as? JsonPrimitive)?.takeIf { it.isString } ?: fail(where, "\"d\" must name a type")
    return DataType.find(name.content) ?: fail(where, "the type is not supported")
}

private fun JsonObject.checkType(
    expected: DataType<*>,
    where: String,
) {
    if (type(where) !== expected) fail(where, "expected the type of the series, $expected")
}

private fun JsonObject.name(where: String): String? {
    val name = this["name"] ?: return null
    if (name is JsonNull) return null
    return (name as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail(where, "\"name\" must be text")
}

private fun JsonElement.asArray(where: String): JsonArray = this as? JsonArray ?: fail(where, "expected an array")

private fun JsonElement.asObject(
    where: String,
    vararg names: String,
): JsonObject {
    if (this !is JsonObject) fail(where, "expected an object")
    if (names.isNotEmpty() && !names.toSet().containsAll(keys)) {
        fail(where, "expected no properties but ${names.joinToString()}")
    }
    return this
}
