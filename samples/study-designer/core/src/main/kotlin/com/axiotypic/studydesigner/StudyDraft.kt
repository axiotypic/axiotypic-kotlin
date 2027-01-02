package com.axiotypic.studydesigner

/** A kind opts into sharing inputs. A study with no shared fields leaves these values alone. */
data class SharedParts(
    val test: TestFields = TestFields(),
)

/** One immutable draft per edit. Keep each kind's own inputs, most recently used last. */
class StudyDraft private constructor(
    private val catalog: Map<StudyKind, StudyInputs?>,
    private val saved: Map<StudyKind, StudyInputs>,
    val inputs: StudyInputs,
    previous: SharedParts,
) {
    private constructor(defaults: Map<StudyKind, StudyInputs?>) : this(
        defaults,
        emptyMap(),
        requireNotNull(defaults.values.firstOrNull()) { "The first study must have initial inputs." },
        SharedParts(),
    )

    constructor(kinds: List<StudyKind> = StudyDesign.entries) : this(kinds.associateWith { it.create() }) {
        require(kinds.distinctBy { it.id }.size == kinds.size) { "Study IDs must be unique." }
    }

    val shared = inputs.share(previous)
    val kinds = catalog.keys.filter { it == inputs.kind || it in saved || catalog[it] != null }
    val history get() = saved.values + inputs

    fun open(next: StudyInputs): StudyDraft {
        require(next.kind in catalog) { "Unknown study." }
        if (inputs == next) return this
        val others = if (next.kind == inputs.kind) saved else (saved - next.kind) + (inputs.kind to inputs)
        return StudyDraft(catalog, others, next, shared)
    }

    fun choose(kind: StudyKind): StudyDraft {
        if (kind == inputs.kind) return this
        require(kind in kinds) { "Another page must supply this study first." }
        return open((saved[kind] ?: requireNotNull(catalog[kind])).take(shared))
    }

    fun edit(
        key: String,
        value: String,
    ) = open(inputs.form.edit(key, value))
}
