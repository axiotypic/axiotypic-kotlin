package com.axiotypic.causal

/** A graph and the roles and positions supplied with it. Each list follows the order of first appearance. */
public class Dagitty internal constructor(
    public val graph: Dag,
    /** Variables marked as exposures. */
    public val treatments: List<DagVariable>,
    public val outcomes: List<DagVariable>,
    /** Variables marked for adjustment. This does not establish that the adjustment is valid. */
    public val adjusted: List<DagVariable>,
    /** The last position given for each variable that has one. */
    public val positions: Map<DagVariable, DagittyPosition>,
    /** One note for each omitted bounding box or arrow position. */
    public val notes: List<DagittyNote>,
) {
    public companion object {
        /**
         * Reads one DAGitty dag block with directed arrows, chains, groups and variable properties.
         * Accepts up to 1,000,000 UTF-16 code units, 10,000 variables, 100,000 arrows and 64 levels of groups.
         * @throws DagittyFormatException for malformed or unsupported text, invalid graphs or an exceeded limit.
         */
        public fun read(text: String): Dagitty = DagittyReader(text).read()
    }
}

/** The two coordinates supplied by a variable's pos property. */
public data class DagittyPosition(
    val x: Double,
    val y: Double,
)

/** An instruction the reader recognized but left out. Lines and columns start at one. */
public class DagittyNote internal constructor(
    public val line: Int,
    public val column: Int,
    public val message: String,
)

/** The kind of error, so an app can explain an invalid arrow without parsing an error message. */
public enum class DagittyProblem {
    SYNTAX,
    UNSUPPORTED_ARROW,
    SELF_ARROW,
    REPEATED_ARROW,
    CYCLE,
}

/** The line and column start at one. Columns count UTF-16 code units. The message never quotes the input. */
public class DagittyFormatException internal constructor(
    public val line: Int,
    public val column: Int,
    reason: String,
    public val problem: DagittyProblem,
) : IllegalArgumentException("Line $line, column $column. $reason")
