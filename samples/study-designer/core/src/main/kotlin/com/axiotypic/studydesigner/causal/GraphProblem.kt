package com.axiotypic.studydesigner.causal

/** The same failures apply to a proposed edit and to a graph read from a file. */
enum class GraphProblem(
    val explanation: String,
) {
    NOT_A_GRAPH("The file is not a Study Designer graph."),
    UNSUPPORTED_VERSION("This version of the graph file is unsupported."),
    TOO_LARGE("A graph file can have up to 1,000,000 bytes."),
    TOO_MANY_VARIABLES("A graph can have up to 15 variables."),
    NO_VARIABLES("The DAGitty graph is empty."),
    DUPLICATE_NAME("Another variable has this name."),
    EMPTY_NAME("Enter a name."),
    LONG_NAME("Enter up to 40 characters."),
    CONTROL_CHARACTER("Enter a name on one line."),
    UNKNOWN_VARIABLE("The graph has no such variable."),
    UNKNOWN_ARROW("The graph has no such arrow."),
    EFFECT_OUT_OF_RANGE("Enter an effect from -2 to 2."),
    REPEATED_ARROW("The graph already has this arrow."),
    SELF_ARROW("An arrow needs two different variables."),
    LOOP("This arrow would make a loop."),
    CAUSE_IS_OUTCOME("Choose different variables for the cause and the outcome."),
    CANNOT_ADJUST("Only a measured variable outside the question can be an adjustment."),
    NONFINITE_PEOPLE("Enter a finite number of people or leave it blank."),
    NONFINITE_TARGET("Enter a finite target or leave it blank."),
    DAGITTY_SYNTAX("The file is not a valid DAGitty graph."),
    TWO_HEADED_ARROW("Only directed arrows are supported."),
}

/** A message safe to show without quoting a file or an entered value. Locations start at one. */
class GraphException(
    val problem: GraphProblem,
    val line: Int? = null,
    val column: Int? = null,
) : IllegalArgumentException(
        problem.explanation + if (line == null) "" else " Line $line, column $column.",
    )

internal fun reject(problem: GraphProblem): Nothing = throw GraphException(problem)
