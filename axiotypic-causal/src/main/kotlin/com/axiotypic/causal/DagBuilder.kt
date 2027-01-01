package com.axiotypic.causal

/** A variable belongs to the builder that declared it. Two variables with the same ID can belong to different graphs. */
public class DagVariable internal constructor(
    internal val index: Int,
    public val id: String,
    /** True when the study cannot measure the variable. */
    public val isLatent: Boolean,
) {
    internal fun checkMembership(variables: List<DagVariable>) {
        require(variables.getOrNull(index) === this) { "The variable does not belong to this graph." }
    }
}

internal data class Arrow(
    val from: Int,
    val to: Int,
)

/**
 * Declares variables and arrows for a directed acyclic graph. A variable ID must be unique and cannot be blank.
 * The builder checks each declaration immediately and checks for cycles in [build].
 */
public class DagBuilder {
    private val variables = mutableListOf<DagVariable>()
    private val ids = mutableSetOf<String>()
    private val arrows = linkedSetOf<Arrow>()

    /** Declares a variable that the study can measure. */
    public fun observed(id: String): DagVariable = declare(id, false)

    /** Declares a variable that the study cannot measure. */
    public fun latent(id: String): DagVariable = declare(id, true)

    private fun declare(
        id: String,
        latent: Boolean,
    ): DagVariable {
        // .NET counts NEXT LINE as whitespace and excludes the four information separators.
        val blank = id.all { it == '\u0085' || (it.isWhitespace() && it !in '\u001c'..'\u001f') }
        require(!blank) { "A variable ID cannot be blank." }
        require(ids.add(id)) { "Two variables have the same ID." }
        return DagVariable(variables.size, id, latent).also { variables.add(it) }
    }

    /** Adds a direct effect between distinct variables declared here. Each arrow can occur only once. */
    public fun arrow(
        from: DagVariable,
        to: DagVariable,
    ): DagBuilder {
        from.checkMembership(variables)
        to.checkMembership(variables)
        require(from !== to) { "A variable cannot point to itself." }
        require(arrows.add(Arrow(from.index, to.index))) { "The graph repeats an arrow." }
        return this
    }

    /**
     * Takes a snapshot. Later declarations leave this graph unchanged.
     * @throws IllegalArgumentException if a directed path returns to its start.
     */
    public fun build(): Dag = Dag(variables, arrows)
}
