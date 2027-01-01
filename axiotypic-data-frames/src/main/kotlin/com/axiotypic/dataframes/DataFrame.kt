package com.axiotypic.dataframes

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.Collections

/**
 * A table of equal-length columns. The table keeps a read-only copy of the column list.
 *
 * kotlinx.serialization reads and writes a data frame, so that it can be a property of a class that is `@Serializable`.
 *
 * @throws IllegalArgumentException if the columns have different lengths.
 */
@Serializable(with = DataFrameSerializer::class)
public class DataFrame(
    columns: List<Series<*>>,
    public val name: String? = null,
) {
    public val columns: List<Series<*>> = Collections.unmodifiableList(columns.toList())

    init {
        require(name == null || name.isWellFormed) { "The name has half of a surrogate pair." }
        require(this.columns.all { it.values.size == rowCount }) { "The columns have different lengths." }
    }

    public val rowCount: Int get() = columns.firstOrNull()?.values?.size ?: 0

    /**
     * Gets the first column with a name.
     *
     * @throws NoSuchElementException if there is no such column.
     */
    public operator fun get(name: String): Series<*> =
        columns.firstOrNull { it.name == name } ?: throw NoSuchElementException("There is no column with that name.")

    /**
     * Gets the first column with a name, as a series of the type that it should have.
     *
     * @throws NoSuchElementException if there is no such column.
     * @throws IllegalArgumentException if the column has another type.
     */
    @Suppress("UNCHECKED_CAST")
    public fun <T> get(
        name: String,
        type: DataType<T>,
    ): Series<T> {
        val column = get(name)
        require(column.type === type) { "The column has the type ${column.type}, not $type." }
        return column as Series<T>
    }

    /** Writes the data frame as JSON. */
    public fun toJson(): String = Json.encodeToString(DataFrameSerializer, this)

    override fun toString(): String = "DataFrame(name=$name, rowCount=$rowCount, columns=$columns)"

    public companion object {
        /**
         * Reads a data frame from JSON.
         *
         * @throws DataFrameFormatException if the text is not the JSON of a data frame. The message never quotes the
         *   text, which could be about a person.
         */
        public fun fromJson(json: String): DataFrame =
            try {
                Json.decodeFromString(DataFrameSerializer, json)
            } catch (e: DataFrameFormatException) {
                throw e
            } catch (_: SerializationException) {
                // That exception quotes the text.
                throw DataFrameFormatException("The text is not JSON.")
            }
    }
}

/** JSON that is not a series or a data frame. The message says where the problem is, and never quotes a value. */
public class DataFrameFormatException(
    message: String,
) : SerializationException(message)
