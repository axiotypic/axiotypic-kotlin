package com.axiotypic.dataframes

import java.util.Collections

/**
 * The values that a categorical series can take.
 *
 * @property values The categories, each once. If they are ordered, they go from the lowest to the highest.
 */
public class Categories<out T>(
    values: List<T>,
    public val isOrdered: Boolean = false,
) {
    public val values: List<T> = Collections.unmodifiableList(values.toList())
}

/**
 * One column of a data frame. The series keeps read-only copies of its values and labels.
 *
 * @property values The values. A missing value is `null`, and only a series of nullable type can hold one.
 * @property categories The values that the series can take, if it is categorical.
 * @property labels The label of each value that has one. No two values share a label. Use [label] to look one up.
 * @throws IllegalArgumentException if .NET could not read the series. The message never quotes a value.
 */
public class Series<T>(
    public val type: DataType<T>,
    values: List<T>,
    public val name: String? = null,
    categories: Categories<T>? = null,
    labels: Map<T, String> = emptyMap(),
) {
    public val values: List<T> = Collections.unmodifiableList(values.toList())

    /** An empty set allows only missing values. After validation the writer omits it, as .NET does. */
    public val categories: Categories<T>? = categories?.takeIf { it.values.isNotEmpty() }
    public val labels: Map<T, String> = Collections.unmodifiableMap(labels.toMap())
    private val labelsByKey: Map<Any, String>

    init {
        require(name == null || name.isWellFormed) { "The name has half of a surrogate pair." }
        checkValues("value", this.values)
        if (categories != null) checkCategories(categories)
        labelsByKey = indexLabels()
    }

    /**
     * Gets the label of a value, or `null` if it has none.
     *
     * Unlike [labels], this finds a value that is equal but not identical, such as 0.5 for 0.50.
     */
    public fun label(value: T): String? = labelsByKey[keyOf(value)]

    private fun checkCategories(categories: Categories<T>) {
        checkValues("category", categories.values)
        val allowed = categories.values.mapTo(HashSet(categories.values.size + 1), ::keyOf)
        require(allowed.size == categories.values.size) { "A category is repeated." }
        require(!categories.isOrdered || MISSING !in allowed) { "An ordered set of categories has a missing value." }
        allowed.add(MISSING)
        val other = values.indexOfFirst { keyOf(it) !in allowed }
        require(other == -1) { "Value $other is not one of the categories." }
    }

    private fun indexLabels(): Map<Any, String> {
        if (labels.isEmpty()) return emptyMap()
        checkValues("labeled value", labels.keys)
        val byKey = labels.mapKeys { keyOf(it.key) }
        require(byKey.size == labels.size) { "A value has two labels." }
        require(labels.values.toHashSet().size == labels.size) { "Two values have the same label." }
        require(labels.values.all { it.isWellFormed }) { "A label has half of a surrogate pair." }
        return byKey
    }

    private fun checkValues(
        what: String,
        items: Collection<T>,
    ) {
        require(items.size <= MAX_LENGTH) { "There can be at most $MAX_LENGTH values." }
        val reserved = type.codec.reserved.takeIf { type.isNullable }
        items.forEachIndexed { index, item ->
            val isValid = if (item == null) type.isNullable else item != reserved && type.codec.isValid(item)
            require(isValid) { "The $what at $index is not a valid $type." }
        }
    }

    /** Gets a key that is the same for equal values, and for all missing ones. */
    private fun keyOf(value: T): Any =
        if (value == null || type.codec.isMissing(value)) MISSING else type.codec.key(value)

    override fun toString(): String = "Series(name=$name, type=$type, size=${values.size})"

    public companion object {
        /** The most values, categories or labels that a series can hold. */
        public const val MAX_LENGTH: Int = 1_048_576

        private val MISSING = Any()
    }
}
