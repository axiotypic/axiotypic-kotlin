package com.axiotypic.studydesigner.causal

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal object GraphJson {
    private const val FORMAT = "study-designer-causal-graph"
    private const val VERSION = 1
    private val json = Json { prettyPrint = true }
    private val studyFields =
        setOf(
            "format",
            "version",
            "variables",
            "arrows",
            "adjusted",
            "cause",
            "outcome",
            "people",
            "targetPercent",
            "lines",
        )
    private val variableFields = setOf("name", "isMeasured", "x", "y")
    private val arrowFields = setOf("from", "to", "effect")
    private val number = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")

    fun write(study: CausalInputs): String {
        val graph = study.graph
        val document =
            buildJsonObject {
                put("format", FORMAT)
                put("version", VERSION)
                putJsonArray("variables") {
                    for (v in graph.variables) {
                        addJsonObject {
                            put("name", v.name)
                            put("isMeasured", v.isMeasured)
                            put("x", v.x)
                            put("y", v.y)
                        }
                    }
                }
                putJsonArray("arrows") {
                    for (arrow in graph.arrows) {
                        addJsonObject {
                            put("from", graph[arrow.from].name)
                            put("to", graph[arrow.to].name)
                            put("effect", arrow.effect)
                        }
                    }
                }
                putJsonArray("adjusted") {
                    // The reader assigns fresh IDs in declaration order.
                    for (v in graph.variables) if (v.id in study.adjusted) add(v.name)
                }
                study.cause?.let { put("cause", graph[it].name) }
                study.outcome?.let { put("outcome", graph[it].name) }
                study.people?.let { put("people", it) }
                study.targetPercent?.let { put("targetPercent", it) }
                if (graph.lines > graph.fewestLines) put("lines", graph.lines)
            }
        return json.encodeToString(JsonObject.serializer(), document)
    }

    fun read(text: String): CausalInputs {
        val study =
            try {
                checkKeys(text)
                json.parseToJsonElement(text).record(studyFields)
            } catch (_: SerializationException) {
                // A parser exception can include the contents of the file.
                invalid()
            }
        if (study["format"].string() != FORMAT) invalid()
        val version = study["version"].numeric().toIntOrNull() ?: invalid()
        if (version != VERSION) reject(GraphProblem.UNSUPPORTED_VERSION)

        // References use the original spelling, including spaces. Trim names only after resolving them.
        val ids = mutableMapOf<String, Int>()

        fun id(value: JsonElement?) = ids[value.string()] ?: reject(GraphProblem.UNKNOWN_VARIABLE)
        val variables =
            study.array("variables").mapIndexed { index, entry ->
                val v = entry.record(variableFields)
                val name = v["name"].string()
                if (ids.put(name, index) != null) reject(GraphProblem.DUPLICATE_NAME)
                val measured = v["isMeasured"].literal().content.toBooleanStrictOrNull() ?: invalid()
                GraphVariable(index, name, measured, v["x"].double(), v["y"].double())
            }
        val arrows =
            study.array("arrows").map { entry ->
                val a = entry.record(arrowFields)
                GraphArrow(id(a["from"]), id(a["to"]), a["effect"].double())
            }
        val lines = study.optional("lines")?.let { it.numeric().toIntOrNull() ?: invalid() } ?: 0
        return CausalInputs(
            CausalGraph(variables, arrows, lines),
            study.optional("cause")?.let(::id),
            study.optional("outcome")?.let(::id),
            study.array("adjusted").map(::id),
            study.optional("people")?.double(),
            study.optional("targetPercent")?.double(),
        )
    }

    private fun JsonElement.record(fields: Set<String>) =
        (this as? JsonObject)?.takeIf { fields.containsAll(it.keys) } ?: invalid()

    private fun JsonObject.array(key: String) = this[key] as? JsonArray ?: invalid()

    private fun JsonObject.optional(key: String) = this[key]?.takeUnless { it === JsonNull }

    private fun JsonElement?.string() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()

    private fun JsonElement?.literal() = (this as? JsonPrimitive)?.takeUnless { it.isString } ?: invalid()

    private fun JsonElement?.numeric() = literal().content.takeIf(number::matches) ?: invalid()

    private fun JsonElement?.double() = numeric().toDoubleOrNull()?.takeIf { it.isFinite() } ?: invalid()

    private fun invalid(): Nothing = reject(GraphProblem.NOT_A_GRAPH)

    // JsonObject keeps only the last occurrence of a key. Check each object's decoded keys first,
    // including escaped spellings. Leave separators, field types and values to the JSON reader.
    private fun checkKeys(text: String) {
        val objects = ArrayDeque<MutableSet<String>>()
        var depth = 0
        var i = 0
        while (i < text.length) {
            when (text[i++]) {
                '{' -> {
                    objects.addLast(mutableSetOf())
                    depth++
                }

                '}' -> {
                    if (objects.removeLastOrNull() == null) invalid()
                    depth--
                }

                '[' -> {
                    depth++
                }

                ']' -> {
                    depth--
                }

                '"' -> {
                    val start = i - 1
                    while (i < text.length && text[i] != '"') {
                        if (text[i] < ' ') invalid()
                        if (text[i] == '\\') i++
                        i++
                    }
                    if (i >= text.length) invalid()
                    val end = ++i
                    while (i < text.length && text[i] in " \r\n\t") i++
                    if (text.getOrNull(i) == ':') {
                        val key = json.decodeFromString<String>(text.substring(start, end))
                        if (objects.lastOrNull()?.add(key) != true) invalid()
                    }
                }
            }
            // A version 1 file nests at most one object inside an array inside the study.
            if (depth !in 0..3) invalid()
        }
    }
}
