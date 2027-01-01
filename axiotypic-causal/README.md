# axiotypic-causal

A causal graph records assumptions about what affects what. An arrow from tutoring to a test score means that
tutoring may change the score directly. A path through practice represents a possible indirect effect.

## Build a graph

```kotlin
import com.axiotypic.causal.DagBuilder

val builder = DagBuilder()
val tutoring = builder.observed("tutoring")
val practice = builder.observed("practice")
val score = builder.observed("score")
val prior = builder.latent("prior knowledge")

builder.arrow(prior, tutoring).arrow(prior, score)
builder.arrow(tutoring, practice).arrow(practice, score)
val graph = builder.build()

graph.parents(score).map { it.id } // [prior knowledge, practice]
graph.descendants(tutoring).map { it.id } // [practice, score]
graph.canReach(score, tutoring) // false
```

An observed variable is one the study can measure. A latent variable is one it cannot measure. Both take part in
the graph. Each variable needs a unique, nonblank ID. IDs are case sensitive.

Use variables from the same builder. The builder rejects duplicate arrows and arrows from a variable to itself.
`build()` rejects a cycle, where following arrows leads back to the start. These errors throw
`IllegalArgumentException`. Adding variables or arrows later leaves the graph you built unchanged.

## Find variables and paths

- `graph["score"]` returns the variable with that ID. It throws `NoSuchElementException` if the ID is missing.
  Use `graph.variableOrNull("score")` to get null instead.
- `variables` follows declaration order. In `topologicalOrder` every cause precedes its effects.
- `parents` and `children` give direct causes and effects in arrow order. `ancestors` and `descendants` include
  indirect links too, nearest first. Each variable appears once.
- `canReach` follows arrows forward. `simplePaths` can go either way along an arrow. Both need distinct endpoints.

```kotlin
val paths = graph.simplePaths(tutoring, score, limit = 2)
for (path in paths) println(path.joinToString(" / ") { it.id })
// tutoring / prior knowledge / score
// tutoring / practice / score
```

The first path goes back to a common cause. It does not describe an effect of tutoring on the score.
The second follows the arrows from tutoring through practice to the score.

Each path includes both endpoints and visits no variable twice. The search tries parents before children and
produces paths as you ask for them. A graph can have many paths. Choose a limit that suits your use.
Zero gives no paths and a negative limit throws `IllegalArgumentException`.

## Read DAGitty text

```kotlin
import com.axiotypic.causal.Dagitty

val document = Dagitty.read(
    """
    dag {
      tutoring [exposure, pos="0,1"]
      score [outcome]
      "prior knowledge" [latent]
      "prior knowledge" -> {tutoring score}
      tutoring -> practice -> score
    }
    """.trimIndent(),
)
val treatment = document.treatments.single()
document.graph.children(treatment).single().id // practice
document.positions[treatment]?.y // 1.0
```

The reader accepts one `dag { ... }` block with `->`, `<-`, chains and nested groups. An arrow between groups connects
each variable on one side to every variable on the other. The first mention declares a variable. Later mentions
can add properties. Mark an exposure with `exposure` or `e`, an outcome with `outcome` or `o`, and an unmeasured
variable with `latent`. The reader records `adjusted` without deciding whether that choice is valid.

Use letters A to Z or a to z, digits, underscores and dots for a bare ID. It can start with a minus sign.
Put double quotes around names with spaces or other characters. Use `\"` for a quote within a name.
The reader rejects reserved names such as `graph` and `node`, even in quotes.

Write `pos` as a quoted pair of decimal numbers. The last position for a variable wins. Brackets after an arrow
chain apply to the arrow. The reader leaves out arrow positions and graph bounding boxes and records each omission
in `notes`.

The limits match .NET. A block can have 10,000 variables, 100,000 arrows after expanding groups and 64 levels of
nested groups. The whole input can have 1,000,000 UTF-16 code units.

Invalid or unsupported input throws `DagittyFormatException`. Its `line` and `column` start at one. A column counts
UTF-16 code units, with a tab counting as one. The message omits the input so an app can show it without repeating
a variable name. Use `problem` to distinguish syntax errors, unsupported arrows, arrows to the same variable,
repeated arrows and cycles without reading the message.
