package com.axiotypic.studydesigner

/** Layout and labels stay separate from edits so a renderer can keep focus and cursor position. */
data class FormSection(
    val title: String,
    val items: List<FormItem>,
)

sealed interface FormItem

data class FormNote(
    val text: String,
) : FormItem

data class FormRow(
    val fields: List<FormField>,
) : FormItem

enum class FieldType { NUMBER, WHOLE, SWITCH, CHOICE, LIST, TEXT, SCIENTIFIC }

data class FormField(
    val key: String,
    val label: String,
    val type: FieldType = FieldType.NUMBER,
    val choices: List<String> = emptyList(),
    val promptWhenEmpty: Boolean = false,
) : FormItem {
    init {
        require(type != FieldType.CHOICE || choices.isNotEmpty())
    }

    /** The page still asks for an initially empty value, even when a different field has an error. */
    fun inlineProblem(
        value: String,
        problems: Map<String, String>,
    ): String? = problems[key].takeUnless { promptWhenEmpty && value.isEmpty() }
}

/** The module names each cell. A screen reader can announce its row and column together. */
data class FormTable(
    val title: String,
    val columns: List<String>,
    val rows: List<Pair<String, List<FormField>>>,
) : FormItem {
    init {
        require(columns.isNotEmpty() && rows.all { it.second.size == columns.size })
    }
}

/** Keep text as entered, including an empty number and any value hidden by a switch. */
class StudyForm(
    val sections: List<FormSection>,
    val values: Map<String, String>,
    val hidden: Set<String> = emptySet(),
    private val change: (String, String) -> StudyInputs,
) {
    fun edit(
        key: String,
        value: String,
    ): StudyInputs {
        require(key in values) { "Unknown study field." }
        return change(key, value)
    }
}

internal const val UNCERTAIN = "uncertain"
internal const val TWO_SIDED = "twoSided"

internal fun TestFields.form(
    model: TestModel,
    description: String? = null,
    update: (TestFields) -> StudyInputs,
): StudyForm {
    val change = model.words.change
    val opposite = model.words.opposite
    val items =
        buildList {
            description?.let { add(FormNote(it)) }
            add(
                FormRow(
                    listOf(
                        FormField(
                            Field.GAIN,
                            words.amount("Expected $change"),
                            FieldType.SCIENTIFIC,
                            promptWhenEmpty = true,
                        ),
                        FormField(Field.SIZE, model.unit, FieldType.WHOLE),
                    ),
                ),
            )
            add(FormField(UNCERTAIN, "Allow for an uncertain $change", FieldType.SWITCH))
            add(
                FormRow(
                    listOf(
                        FormField(
                            Field.SPREAD,
                            words.amount(model.spreadLabel),
                            FieldType.SCIENTIFIC,
                            promptWhenEmpty = true,
                        ),
                        FormField(
                            Field.GAIN_SD,
                            words.amount("SD of ${change}s"),
                            FieldType.SCIENTIFIC,
                            promptWhenEmpty = true,
                        ),
                    ),
                ),
            )
            add(
                FormNote(
                    "SD means standard deviation. It measures how widely the measurements or changes vary. " +
                        "For an uncertain $change, also give the SD of plausible ${change}s.",
                ),
            )
            add(FormField(TWO_SIDED, "Test for a $change or $opposite (two-sided)", FieldType.SWITCH))
            add(FormField(Field.USE_SIGMA, "Enter significance in sigma", FieldType.SWITCH))
            val significance =
                if (useSigma) {
                    FormField(Field.SIGMA, "Sigma")
                } else {
                    FormField(Field.LEVEL, "Significance level", FieldType.SCIENTIFIC)
                }
            add(FormRow(listOf(significance, FormField(Field.TARGET, "Target (%)"))))
            add(FormField(Field.MINIMUM, "Smallest $change that matters (${words.unit})", FieldType.SCIENTIFIC))
            add(FormField(Field.WIDTH, "Maximum interval width (${words.unit})", FieldType.SCIENTIFIC))
            if (useSigma) {
                add(
                    FormNote(
                        "Sigma measures distance from zero on a standard normal curve. Two sides count both tails.",
                    ),
                )
            }
        }
    val names =
        buildList {
            add(FormField(Field.OUTCOME, "Outcome", FieldType.TEXT))
            add(FormField(Field.UNIT, "Measurement unit", FieldType.TEXT))
            add(FormField(Field.COUNTED, "What you count (plural)", FieldType.TEXT))
            if (description == null) {
                add(FormField(Field.DECREASE, "Plan for a decrease", FieldType.SWITCH))
            }
            if (model.words.decrease) {
                add(FormNote("Enter the decrease as a positive amount. Positive values mean a lower outcome."))
            }
        }
    return StudyForm(
        listOf(FormSection("", items), FormSection("Names and units", names)),
        mapOf(
            Field.GAIN to gain,
            Field.SIZE to size,
            UNCERTAIN to gainIsUncertain.toString(),
            Field.SPREAD to spread,
            Field.GAIN_SD to gainSd.orEmpty(),
            TWO_SIDED to twoSided.toString(),
            Field.LEVEL to level,
            Field.USE_SIGMA to useSigma.toString(),
            Field.SIGMA to sigma,
            Field.TARGET to target,
            Field.MINIMUM to gainThatMatters,
            Field.WIDTH to narrowWidth,
            Field.OUTCOME to words.outcome,
            Field.UNIT to words.unit,
            Field.COUNTED to words.counted,
            Field.DECREASE to words.decrease.toString(),
        ),
        buildSet {
            if (!gainIsUncertain) {
                add(Field.GAIN_SD)
                add(Field.MINIMUM)
            }
            if (!twoSided) add(Field.WIDTH)
        },
    ) { key, text ->
        val changed =
            when (key) {
                Field.GAIN -> copy(gain = text)
                Field.SIZE -> copy(size = text)
                UNCERTAIN -> copy(gainIsUncertain = text.toBooleanStrict())
                Field.SPREAD -> copy(spread = text)
                Field.GAIN_SD -> copy(gainSd = text)
                TWO_SIDED -> copy(twoSided = text.toBooleanStrict())
                Field.LEVEL -> copy(level = text)
                Field.USE_SIGMA -> copy(useSigma = text.toBooleanStrict())
                Field.SIGMA -> copy(sigma = text)
                Field.TARGET -> copy(target = text)
                Field.MINIMUM -> copy(gainThatMatters = text)
                Field.WIDTH -> copy(narrowWidth = text)
                Field.OUTCOME -> copy(words = words.copy(outcome = text))
                Field.UNIT -> copy(words = words.copy(unit = text))
                Field.COUNTED -> copy(words = words.copy(counted = text))
                Field.DECREASE -> copy(words = words.copy(decrease = text.toBooleanStrict()))
                else -> error("Unknown test field.")
            }
        update(changed)
    }
}
