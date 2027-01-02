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
the graph. Each variable needs a unique, case-sensitive ID. Like the .NET builder, `DagBuilder` rejects empty IDs
and IDs that contain only Unicode whitespace. It keeps any spaces in a nonblank ID.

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

## Check a total effect

The total effect of tutoring includes any change in the score that works through practice. Suppose the study
can now measure prior knowledge. It affects both who gets tutoring and how well students score. Holding it
fixed lets the study compare students with the same prior knowledge.

```kotlin
import com.axiotypic.causal.Dagitty

val study = Dagitty.read("dag { prior -> { tutoring score } tutoring -> practice -> score }").graph
val question = study.totalEffect(study["tutoring"], study["score"])
val problem = question.checkAdjustment().diagnostics.single()
problem.path.map { it.id } // [tutoring, prior, score]

val controls = listOf(study["prior"])
question.checkAdjustment(controls).isValid // true
question.checkAdjustment(controls + study["practice"]).isValid // false
question.minimalAdjustmentSets(limit = 5).sets.single().map { it.id } // [prior]
```

Holding practice fixed blocks part of the effect the study aims to estimate. Practice is a *mediator*, a
variable on a directed path from tutoring to the score. When a causal path exists, the check also rules out
effects of mediators and effects of the outcome. To find other paths that could bias the comparison, the
check removes the first arrow of each causal path and looks for a path that stays open.

A common result can introduce bias too. Suppose tutoring and the score both affect whether a student replies
to a survey. The two arrows meet at a *collider*, the reply. Comparing only students who reply opens a path
between tutoring and the score. Holding a later effect of the reply fixed can open that same path.

Each finding has a `code` and the relevant `variables`. Use `path` for the order of visits and `arrows` for
the direction of each arrow. For an open path, `trail` lists its colliders. Call `openingRoute` on the trail
to trace a collider to a variable held fixed. A finding with `isAdvisory` leaves the set valid if there are
no errors. For example, if no arrows lead from treatment to outcome, check the direction of the question.
A common cause can still connect the two.

- `hasAdjustmentSet()` checks whether any observed set works. Both endpoints must be observed for the
  question to be supported.
- `findAdjustmentSet()` returns one minimal set. An empty list means no adjustment is needed. A null result
  means no observed set works or the question is unsupported. Check `isSupported` to tell which.
- `minimalAdjustmentSets(limit)` lists sets that have no valid proper subset. They can differ in size.
- `optimalAdjustmentSet()` uses the direct causes of the outcome and mediators, excluding the treatment and
  forbidden variables. In a fully observed linear model this choice minimizes the large-sample variance of
  the least squares estimate. It can include more variables than a minimal set. It returns null if there is
  no causal path or the study cannot use that set.

## Conditional independence

`isDSeparated` asks whether all paths between two variables are blocked when the study holds other variables
fixed. It uses the original graph, including any causal paths. For example, in the study above, holding
tutoring fixed blocks the path from prior knowledge through tutoring to practice.

```kotlin
val priorKnowledge = study["prior"]
val practiceTime = study["practice"]
study.isDSeparated(priorKnowledge, practiceTime, listOf(study["tutoring"])) // true
study.openTrail(priorKnowledge, practiceTime)?.variables?.map { it.id } // [prior, tutoring, practice]
```

If the graph's assumptions hold, separation implies independence under those conditions. An open path allows
an association. The graph alone cannot tell you how strong it is or whether several effects cancel out.

`impliedIndependencies(limit)` lists observed pairs in declaration order. For each pair it gives one smallest
set of observed variables that separates them. Declaration order breaks ties. It skips pairs with no such set.

Both list searches take a nonnegative limit. Check `isComplete` before treating a list as exhaustive. A zero
limit checks whether any results exist. An unsupported adjustment question always gives an incomplete list.
By default the searches check for thread interruption. You can pass an `isCancelled` function instead.
Cancellation throws `CancellationException` and returns no partial list.

## Check the front-door rule

Suppose prior knowledge affects both tutoring and the score, but the study cannot measure it.
If tutoring changes the score only through practice, the graph can still identify the effect.

```kotlin
import com.axiotypic.causal.Dagitty

val graph = Dagitty.read("dag { prior [latent] prior -> { tutoring score } tutoring -> practice -> score }").graph
val question = graph.totalEffect(graph["tutoring"], graph["score"])
question.hasAdjustmentSet() // false
val check = question.checkFrontDoor(listOf(graph["practice"]))
check.hasFormula // true
question.findFrontDoorSet().variables.map { it.id } // [practice]
```

Every directed path from tutoring to the score must pass through the proposed set. No open path
starting with an arrow into tutoring may reach a member. Holding tutoring fixed must block the
paths from the set to the score that start with an arrow into the set and stay outside it.
The endpoints and the set must all be observed. For each failed path condition, `diagnostics`
gives one path and the directions of its arrows.

`findFrontDoorSet()` searches in linear time and may include more variables than necessary.
The formula describes how to average over the treatment and the intermediate variables.
Check its `supportRequirement` against the data. If the graph has no directed path between the
endpoints, the total effect is zero and the check returns no formula.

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
The reader rejects reserved names such as `graph` and `node`, even in quotes. Quoted IDs cannot contain line
breaks or ASCII control characters.

Write `pos` as a quoted pair of decimal numbers. The last position for a variable wins. Brackets after an arrow
chain apply to the arrow. The reader leaves out arrow positions and graph bounding boxes and records each omission
in `notes`.

The limits match .NET. A block can have 10,000 variables, 100,000 arrows after expanding groups and 64 levels of
nested groups. The whole input can have 1,000,000 UTF-16 code units.

Invalid or unsupported input throws `DagittyFormatException`. Its `line` and `column` start at one. A column counts
UTF-16 code units, with a tab counting as one. The message omits the input so an app can show it without repeating
a variable name. Use `problem` to distinguish syntax errors, unsupported arrows, arrows to the same variable,
repeated arrows and cycles without reading the message.
