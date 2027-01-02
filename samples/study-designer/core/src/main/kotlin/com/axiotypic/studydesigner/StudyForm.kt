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

enum class FieldType { NUMBER, WHOLE, SWITCH, CHOICE, LIST }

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
    val items =
        buildList {
            description?.let { add(FormNote(it)) }
            add(
                FormRow(
                    listOf(
                        FormField(Field.GAIN, "Expected gain", promptWhenEmpty = true),
                        FormField(Field.SIZE, model.unit, FieldType.WHOLE),
                    ),
                ),
            )
            add(FormField(UNCERTAIN, "Allow for an uncertain gain", FieldType.SWITCH))
            add(
                FormRow(
                    listOf(
                        FormField(Field.SPREAD, model.spreadLabel),
                        FormField(Field.GAIN_SD, "SD of gains"),
                    ),
                ),
            )
            add(
                FormNote(
                    "SD means standard deviation. It measures how widely the scores or changes vary. " +
                        "For an uncertain gain, also give the SD of plausible gains.",
                ),
            )
            add(FormField(TWO_SIDED, "Test for a gain or loss (two-sided)", FieldType.SWITCH))
            add(FormRow(listOf(FormField(Field.LEVEL, "Significance level"), FormField(Field.TARGET, "Target (%)"))))
        }
    return StudyForm(
        listOf(FormSection("", items)),
        mapOf(
            Field.GAIN to gain,
            Field.SIZE to size,
            UNCERTAIN to gainIsUncertain.toString(),
            Field.SPREAD to spread,
            Field.GAIN_SD to gainSd.orEmpty(),
            TWO_SIDED to twoSided.toString(),
            Field.LEVEL to level,
            Field.TARGET to target,
        ),
        if (gainIsUncertain) emptySet() else setOf(Field.GAIN_SD),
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
                Field.TARGET -> copy(target = text)
                else -> error("Unknown test field.")
            }
        update(changed)
    }
}
