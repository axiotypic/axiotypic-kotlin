package com.axiotypic.studydesigner

/** The planner always measures change in the desired direction. A positive decrease means a lower outcome. */
data class StudyWords(
    val outcome: String = "scores",
    val unit: String = "points",
    val counted: String = "people",
    val decrease: Boolean = false,
) {
    internal val change get() = if (decrease) "decrease" else "gain"
    internal val opposite get() = if (decrease) "increase" else "loss"
    internal val otherResult get() = if (decrease) "an increase" else "a loss"
    internal val heading get() = change.replaceFirstChar { it.uppercase() }
    internal val custom get() = this != StudyWords()

    internal fun amount(label: String) = if (unit == "points") label else "$label ($unit)"

    internal fun describe(count: String) = "$heading in $outcome ($unit), counted in $count."

    internal fun problems(): Map<String, String> =
        buildMap {
            fun check(
                key: String,
                name: String,
                value: String,
            ) {
                val invalid = value.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }
                if (value.isBlank() || value.length > 60 || invalid) {
                    put(key, "Enter $name on one line using 1 to 60 characters.")
                }
            }
            check(Field.OUTCOME, "the outcome", outcome)
            check(Field.UNIT, "the measurement unit", unit)
            check(Field.COUNTED, "what you count", counted)
        }
}
