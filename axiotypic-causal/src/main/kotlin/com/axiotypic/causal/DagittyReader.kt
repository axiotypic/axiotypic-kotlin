package com.axiotypic.causal

import java.util.Collections

internal class DagittyReader(
    private val text: String,
) {
    private val variables = linkedMapOf<String, Declaration>()
    private val arrows = linkedMapOf<Arrow, Location>()
    private val notes = mutableListOf<DagittyNote>()
    private var offset = 0
    private var line = 1
    private var lineStart = 0
    private val here get() = Location(line, offset - lineStart + 1)
    private val current get() = text.getOrNull(offset)

    fun read(): Dagitty {
        if (text.length > MAX_LENGTH) {
            while (offset < MAX_LENGTH) advance()
            here.fail("The text exceeds 1,000,000 UTF-16 code units.")
        }
        skipSpace(inside = false)
        expect("dag", inside = false)
        group(0)
        if (offset != text.length) here.fail("Unexpected text after the dag block.")
        return build()
    }

    // Only nested braces use the call stack. Chains of arrows can be as long as the whole graph.
    private fun group(depth: Int): Set<Int> {
        if (depth > 64) here.fail("Groups cannot nest more than 64 levels deep.")
        expect("{")
        val members = linkedSetOf<Int>()
        var left: Collection<Int>? = null
        var arrow = here
        var reverse = false
        var hasArrow = false
        while (current != '}') {
            val variable: Declaration?
            val endpoint: Collection<Int>
            if (current == '{') {
                variable = null
                endpoint = group(depth + 1)
            } else {
                val start = here
                val id = name()
                if (current == '=') {
                    if (left != null || id != "bb") start.fail("Only a bounding box assignment is supported.")
                    coordinates(4)
                    notes.add(start.note("The graph bounding box was omitted."))
                    continue
                }
                if (!validId(id)) start.fail("Invalid or reserved variable ID.")
                variable =
                    variables.getOrPut(id) {
                        if (variables.size == 10_000) start.fail("The graph exceeds 10,000 variables.")
                        Declaration(variables.size)
                    }
                endpoint = listOf(variable.index)
            }
            if (depth > 0) members.addAll(endpoint)
            if (left == null) {
                hasArrow = false
            } else if (left.isNotEmpty() && endpoint.isNotEmpty()) {
                connect(left, endpoint, reverse, arrow)
                hasArrow = true
            }

            // A bracket ends the chain. In X -> Y [pos="1,2"] the position belongs to the arrow.
            if (current == '[') {
                if (left == null && variable == null) here.fail("A group cannot have properties.")
                properties(if (left == null) variable else null, hasArrow)
                left = null
            } else {
                if (starts("<->") || starts("--") || starts("<-@") || current == '@') {
                    here.fail("Only directed arrows are supported.", DagittyProblem.UNSUPPORTED_ARROW)
                }
                arrow = here
                reverse = take("<-")
                left = if (reverse || take("->")) endpoint else null
            }
        }
        if (left != null) here.fail("Expected a variable or group after the arrow.")
        expect("}", inside = depth > 0)
        return members
    }

    private fun connect(
        left: Collection<Int>,
        right: Collection<Int>,
        reverse: Boolean,
        location: Location,
    ) {
        if (left.size.toLong() * right.size > 100_000 - arrows.size) location.fail("The graph exceeds 100,000 arrows.")
        for (a in left) {
            for (b in right) {
                if (a == b) location.fail("A variable cannot point to itself.", DagittyProblem.SELF_ARROW)
                val arrow = if (reverse) Arrow(b, a) else Arrow(a, b)
                val previous = arrows.put(arrow, location)
                // An inner group is processed before the arrow that leads to it.
                if (previous !=
                    null
                ) {
                    maxOf(previous, location).fail("The graph repeats an arrow.", DagittyProblem.REPEATED_ARROW)
                }
            }
        }
    }

    private fun build(): Dagitty {
        // A later statement can still mark a variable as latent.
        val declared = variables.map { (id, v) -> DagVariable(v.index, id, v.latent) }
        val graph =
            try {
                Dag(declared, arrows.keys)
            } catch (cycle: DirectedCycle) {
                val last = cycle.path.zipWithNext { from, to -> arrows.getValue(Arrow(from, to)) }.max()
                last.fail("The graph contains a directed cycle.", DagittyProblem.CYCLE)
            }
        val properties = variables.values.toList()

        fun role(marked: (Declaration) -> Boolean) =
            Collections.unmodifiableList(declared.filter { marked(properties[it.index]) })
        val positions = declared.mapNotNull { v -> properties[v.index].position?.let { v to it } }.toMap()
        return Dagitty(
            graph,
            role { it.exposure },
            role { it.outcome },
            role { it.adjusted },
            Collections.unmodifiableMap(positions),
            Collections.unmodifiableList(notes),
        )
    }

    private fun properties(
        variable: Declaration?,
        hasArrow: Boolean,
    ) {
        expect("[")
        while (!take("]")) {
            val start = here
            val key = name()
            if (key == "pos") {
                if (variable == null && !hasArrow) start.fail("An arrow position requires an arrow.")
                val values = coordinates(2)
                if (variable == null) {
                    notes.add(start.note("The arrow position was omitted."))
                } else {
                    variable.position = DagittyPosition(values[0], values[1])
                }
            } else {
                if (variable == null) start.fail("Only pos is supported on an arrow.")
                when (key) {
                    "e", "exposure" -> variable.exposure = true
                    "o", "outcome" -> variable.outcome = true
                    "adjusted" -> variable.adjusted = true
                    "latent" -> variable.latent = true
                    else -> start.fail("Unsupported variable property.")
                }
            }
            take(",")
        }
    }

    private fun coordinates(count: Int): List<Double> {
        expect("=")
        val start = here

        fun invalid(): Nothing = start.fail("Expected $count decimal coordinates separated by commas.")
        val parts = quoted().split(',', limit = count + 1)
        if (parts.size != count) invalid()
        return parts.map { part ->
            val number = part.trim(' ')
            if (number.removePrefix("-").any { it !in '0'..'9' && it != '.' }) invalid()
            number.toDoubleOrNull()?.takeIf { it.isFinite() } ?: invalid()
        }
    }

    private fun name(): String {
        if (current == '"') return quoted()
        val first = offset
        val start = here
        if (current == '-') offset++
        if (!isBare(current)) start.fail("Expected a name.")
        while (isBare(current)) offset++
        val name = text.substring(first, offset)
        skipSpace()
        return name
    }

    private fun quoted(): String {
        if (current != '"') here.fail("Expected a quoted value.")
        val first = ++offset
        while (offset < text.length && current != '"') {
            if (text[offset] < ' ' || current == '\u007f') here.fail("Invalid control character in a quoted value.")
            // Only a backslash immediately before a double quote changes the next character.
            offset += if (starts("\\\"")) 2 else 1
        }
        val value = text.substring(first, offset).replace("\\\"", "\"")
        expect("\"")
        return value
    }

    private fun starts(token: String) = text.startsWith(token, offset)

    private fun take(
        token: String,
        inside: Boolean = true,
    ): Boolean {
        if (!starts(token)) return false
        offset += token.length
        skipSpace(inside)
        return true
    }

    private fun expect(
        token: String,
        inside: Boolean = true,
    ) {
        if (!take(token, inside)) here.fail("Expected '$token'.")
    }

    private fun skipSpace(inside: Boolean = true) {
        while (current == ' ' || current == '\t' || current == '\r' || current == '\n' || (inside && current == ';')) {
            advance()
        }
    }

    private fun advance() {
        val ch = text[offset++]
        if (ch == '\r' || ch == '\n') {
            if (ch != '\n' || offset < 2 || text[offset - 2] != '\r') line++
            lineStart = offset
        }
    }

    private class Declaration(
        val index: Int,
    ) {
        var latent = false
        var exposure = false
        var outcome = false
        var adjusted = false
        var position: DagittyPosition? = null
    }

    private class Location(
        val line: Int,
        val column: Int,
    ) : Comparable<Location> {
        override fun compareTo(other: Location) = compareValuesBy(this, other, Location::line, Location::column)

        fun fail(
            reason: String,
            problem: DagittyProblem = DagittyProblem.SYNTAX,
        ): Nothing = throw DagittyFormatException(line, column, reason, problem)

        fun note(reason: String) = DagittyNote(line, column, reason)
    }
}

private const val MAX_LENGTH = 1_000_000

private fun isBare(ch: Char?) =
    ch != null && (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '_' || ch == '.')

// DAGitty reserves graph and node. Its JavaScript implementation also treats inherited object properties as vertices.
private val reserved =
    setOf(
        "graph",
        "node",
        "__proto__",
        "constructor",
        "hasOwnProperty",
        "isPrototypeOf",
        "propertyIsEnumerable",
        "toLocaleString",
        "toString",
        "valueOf",
        "__defineGetter__",
        "__defineSetter__",
        "__lookupGetter__",
        "__lookupSetter__",
    )

private fun validId(id: String): Boolean {
    if (id.isBlank() || id.endsWith('\\') || id in reserved) return false
    var i = 0
    while (i < id.length) {
        val ch = id[i++]
        if (ch < ' ' || ch == '\u007f' || ch == '\u0085' || ch == '\u2028' || ch == '\u2029') return false
        if (ch.isSurrogate() && (!ch.isHighSurrogate() || i == id.length || !id[i++].isLowSurrogate())) return false
    }
    return true
}
