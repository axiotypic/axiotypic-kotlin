package com.axiotypic.studydesigner

import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphFile
import com.axiotypic.studydesigner.causal.GraphPage
import com.axiotypic.studydesigner.causal.RegressionDesign
import com.axiotypic.studydesigner.causal.toPlan
import com.axiotypic.studydesigner.causal.tutoringStudy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.net.URLClassLoader
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanReferenceTest {
    private val reference = Json.parseToJsonElement(File(System.getProperty("study.plans")).readText()).jsonObject
    private val cases = reference.getValue("cases").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.plan(
        words: StudyWords = StudyWords(),
        exponent: Int = 0,
    ): StudyPlan {
        val inputs = getValue("inputs").jsonObject
        val kind = StudyDesign.entries.single { it.id == inputs.text("design") }
        val sd = inputs.getValue("gainStandardDeviation")

        fun amount(name: String) =
            inputs
                .text(name)
                .toBigDecimal()
                .scaleByPowerOfTen(exponent)
                .toString()
        var draft = StudyDraft().choose(kind)
        draft = draft.edit(Field.OUTCOME, words.outcome)
        draft = draft.edit(Field.UNIT, words.unit)
        draft = draft.edit(Field.COUNTED, words.counted)
        draft = draft.edit(Field.DECREASE, words.decrease.toString())
        draft = draft.edit(Field.GAIN, amount("gain"))
        draft = draft.edit(Field.SPREAD, amount("standardDeviation"))
        draft = draft.edit(UNCERTAIN, (sd != JsonNull).toString())
        if (sd != JsonNull) draft = draft.edit(Field.GAIN_SD, amount("gainStandardDeviation"))
        for ((key, name) in listOf(Field.MINIMUM to "gainThatMatters", Field.WIDTH to "narrowWidth")) {
            if (name in inputs && inputs[name] != JsonNull) draft = draft.edit(key, amount(name))
        }
        draft = draft.edit(Field.SIZE, inputs.text("size"))
        draft = draft.edit(Field.LEVEL, inputs.text("level"))
        draft = draft.edit(Field.TARGET, inputs.text("targetPercent"))
        draft = draft.edit(TWO_SIDED, (inputs.text("claim") == "gainOrLoss").toString())
        val form = assertIs<MeansInputs>(draft.inputs)
        return StudyPlanner().plan(assertNotNull(form.inputs()))
    }

    @TestFactory
    fun plans() =
        cases.map { case ->
            dynamicTest(case.text("name")) {
                val plan = case.plan()
                val expected = case.getValue("expected").jsonObject
                val comparison = reference.getValue("comparison").jsonObject

                fun compare(
                    name: String,
                    value: Double?,
                ) {
                    val field = expected.getValue(name)
                    if (field == JsonNull) {
                        assertNull(value, name)
                        return
                    }
                    val number = field.jsonPrimitive.double
                    val rule = comparison.getValue(name).jsonObject
                    val tolerance =
                        rule["absolute"]?.jsonPrimitive?.double
                            ?: (rule.getValue("relative").jsonPrimitive.double * abs(number))
                    assertEquals(number, assertNotNull(value), tolerance, name)
                }

                fun size(
                    name: String,
                    actual: StudySize?,
                ) {
                    val field = expected.getValue(name)
                    if (field == JsonNull) {
                        assertNull(actual)
                        return
                    }
                    val target = field.jsonObject
                    assertEquals(target.text("size").toIntOrNull(), assertNotNull(actual).size)
                    assertEquals(
                        target.text("status").lowercase(),
                        actual.status.name
                            .replace("_", "")
                            .lowercase(),
                    )
                    for ((key, value) in listOf("probability" to actual.probability, "ceiling" to actual.ceiling)) {
                        val rule = comparison.getValue("sizeFor*.$key").jsonObject
                        assertEquals(target.text(key).toDouble(), value, rule.getValue("absolute").jsonPrimitive.double)
                    }
                }
                with(plan.result) {
                    compare("power", power)
                    compare("standardError", standardError)
                    compare("criticalEstimate", criticalEstimate)
                    compare("wrongSignRate", wrongSignRate)
                    compare("exaggeration", exaggeration)
                    assertEquals(expected.text("degreesOfFreedom").toDouble(), degreesOfFreedom)
                }
                compare("probabilityOfSuccess", plan.assurance)
                compare("smallestGain", plan.smallestGain)
                val share = if ("shareTooSmall" in expected) "shareTooSmall" else "shareBelowZero"
                compare(share, plan.shareTooSmall)
                if ("probabilityOfNarrowInterval" in expected) {
                    compare("probabilityOfNarrowInterval", plan.narrow)
                    size("sizeForNarrowInterval", plan.sizes.precision)
                }
                compare(
                    "powerWithLargerSpread",
                    plan.charts
                        .last()
                        .lines
                        .last()
                        .marker
                        ?.y,
                )
                size("sizeForPower", plan.sizes.power)
                size("sizeForSuccess", plan.sizes.assurance)
                assertTrue(
                    plan.charts.all { chart ->
                        chart.highest.isFinite() && chart.highest > 0 &&
                            chart.lines.all { line ->
                                line.points.all { it.x.isFinite() && it.y in 0.0..chart.highest }
                            }
                    },
                )
                val unit =
                    when (case.getValue("inputs").jsonObject.text("design")) {
                        "oneGroup" -> "People"
                        "paired" -> "Pairs"
                        else -> "People per group"
                    }
                assertEquals(unit, plan.table.headings.first())
                assertTrue(unit in plan.report.markdown && unit in plan.report.html)
            }
        }

    @TestFactory
    fun rescaledPlans() =
        cases.map { case ->
            dynamicTest(case.text("name")) {
                val original = case.plan()
                val scaled = case.plan(exponent = -10)
                assertEquals(original.result.power, scaled.result.power, 1e-12)
                assertEquals(original.sizes.power.size, scaled.sizes.power.size)
                assertEquals(original.sizes.assurance?.size, scaled.sizes.assurance?.size)
                if ("narrowWidth" in case.getValue("inputs").jsonObject) {
                    assertEquals(original.sizes.precision?.size, scaled.sizes.precision?.size)
                    original.narrow?.let { assertEquals(it, assertNotNull(scaled.narrow), 1e-12) }
                }
                assertEquals(original.smallestGain, scaled.smallestGain * 1e10, 1e-9)
                original.assurance?.let { assertEquals(it, assertNotNull(scaled.assurance), 1e-12) }
            }
        }

    @TestFactory
    fun decreases() =
        cases.map { case ->
            dynamicTest(case.text("name")) {
                val original = case.plan()
                val plan = case.plan(StudyWords("thickness", "nm", "plates", decrease = true))
                assertEquals(original.result, plan.result)
                assertEquals(original.assurance, plan.assurance)
                assertEquals(original.sizes, plan.sizes)
                assertEquals(original.smallestGain, plan.smallestGain)
                assertTrue("decrease" in plan.report.markdown)
                assertTrue("thickness" in plan.report.html)
                val charts = plan.charts.flatMap { chart -> listOf(chart.axis) + chart.lines.map { it.label } }
                val text =
                    (listOf(plan.report.markdown, plan.report.html, plan.code) + plan.page.help + charts)
                        .joinToString()
                        .lowercase()
                for (word in listOf("people", "scores", "points")) assertTrue(word !in text, word)
            }
        }

    @Test
    fun `the code shown for each plan compiles and prints its results`(
        @TempDir folder: File,
    ) {
        val planner = StudyPlanner()
        val small =
            TestFields(
                gain = "2e-10",
                spread = "5e-10",
                gainSd = null,
                size = "99",
                level = "0.05",
                twoSided = true,
            )
        val strict = TestFields(gain = "0.6", spread = "1", gainSd = null, size = "100", useSigma = true, sigma = "5")
        val plans =
            cases.map { it.plan() } +
                listOf(
                    planner.plan(assertNotNull(MeansInputs(fields = small).inputs())),
                    planner.plan(assertNotNull(MeansInputs(StudyDesign.ONE_GROUP, strict).inputs())),
                )
        val editor = GraphEditor(tutoringStudy())
        editor.rename(3, "A \"quote\" \\ \${gain} | <x> & µ")
        val graph = GraphPage(CausalAnalyst().analyze(editor.inputs))
        val report = graph.report()
        assertTrue("&lt;x&gt; &amp;" in report.html)
        assertTrue("\\|" in report.markdown)
        assertTrue("85.12%" in report.markdown && "132" in report.html)
        val form = assertNotNull(graph.analysis.toPlan(10.0))
        val regression = StudyPlanner().plan(assertNotNull(form.inputs()))
        val study = GraphFile.read("dag { T [e] Y [o] U [latent] U -> { T Y } T -> M -> Y }")
        val frontDoor = GraphPage(CausalAnalyst().analyze(study.inputs))
        assertTrue("Front-door analysis" in frontDoor.report().markdown)
        val precision = StudyPlanner().calculate(PrecisionInputs("100"))
        val named = cases.first().plan(StudyWords("film \"A\" | <x> \$unit", "nm", "plates", decrease = true))
        val lowered =
            form.copy(
                regression = form.regression.copy(lowersOutcome = true),
                fields = form.fields.copy(words = named.inputs.words, useSigma = true, sigma = "5"),
            )
        val lowerPlan = StudyPlanner().calculate(lowered)
        // .NET #2602: the planner gave 65 while the generated program gave 64.
        val boundary =
            PlanForm(
                StudyDesign.REGRESSION,
                "5",
                "10",
                "3",
                "64",
                "0.05",
                "80",
                true,
                RegressionDesign("T", "Y", emptyList(), 1.0, false),
                gainThatMatters = "2",
                narrowWidth = "5.60506",
            )
        val slope = planner.plan(assertNotNull(boundary.inputs()))
        assertEquals(0.7999988747338608, assertNotNull(slope.narrow), 1e-9)
        assertEquals(65, slope.sizes.precision?.size)
        assertTrue("Size for 80% narrow intervals (people) | 65" in slope.report.markdown)
        val samples =
            listOf(
                precision.code to "Reading: 1.96\nSpelling: 3.92",
                graph.code() to report.markdown,
                regression.code to regression.report.markdown,
                lowerPlan.code to lowerPlan.report.markdown,
                slope.code to slope.report.markdown,
                frontDoor.code() to frontDoor.report().markdown,
            )
        val files =
            (plans.map { it.code } + samples.map { it.first } + named.code).mapIndexed { i, code ->
                File(folder, "Plan$i.kt").apply { writeText(code) }
            }
        val classpath =
            listOf(
                PlannedTTest::class.java,
                StudyPlanner::class.java,
                Unit::class.java,
            ).joinToString(File.pathSeparator) {
                File(
                    it.protectionDomain.codeSource.location
                        .toURI(),
                ).path
            }
        val messages = ByteArrayOutputStream()
        val status =
            K2JVMCompiler().exec(
                PrintStream(messages),
                "-no-stdlib",
                "-no-reflect",
                "-classpath",
                classpath,
                "-d",
                folder.path,
                *files.map { it.path }.toTypedArray(),
            )
        assertEquals(ExitCode.OK, status, messages.toString())
        URLClassLoader(arrayOf(folder.toURI().toURL()), javaClass.classLoader).use { loader ->
            fun run(i: Int): String {
                val main = loader.loadClass("Plan${i}Kt").getMethod("main")
                val output = ByteArrayOutputStream()
                val original = System.out
                try {
                    System.setOut(PrintStream(output))
                    main.invoke(null)
                } finally {
                    System.setOut(original)
                }
                return output.toString().trim()
            }
            samples.forEachIndexed { index, sample -> assertEquals(sample.second.trim(), run(plans.size + index)) }
            val output = run(plans.size + samples.size).lines()
            assertEquals("Decrease in film \"A\" | <x> \$unit (nm), counted in plates per group.", output.first())
            assertEquals(run(0).lines(), output.drop(1))
            plans.forEachIndexed { i, plan ->
                val input = plan.inputs
                val test =
                    PlannedTTest((input.model.kind as MeansStudy).test, input.spread, input.alternative, input.level)
                val expected =
                    listOfNotNull(
                        test.result(input.size, input.gain),
                        test.findSize(input.target, input.gain),
                        plan.assurance ?: plan.smallestGain,
                        input.gainSd?.let {
                            test.findSize(
                                input.target,
                                NormalEffects(input.gain, it),
                                input.gainThatMatters,
                            )
                        },
                        plan.narrow,
                        plan.narrow?.let { test.findSizeForWidth(input.target, input.narrowWidth) },
                    ).map { it.toString() }
                assertEquals(expected, run(i).lines(), cases.getOrNull(i)?.text("name") ?: input.toString())
            }
        }
    }
}
