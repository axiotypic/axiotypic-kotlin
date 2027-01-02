package com.axiotypic.studydesigner

import com.axiotypic.statistics.NormalEffects
import com.axiotypic.statistics.PlannedTTest
import com.axiotypic.studydesigner.causal.CausalAnalyst
import com.axiotypic.studydesigner.causal.GraphEditor
import com.axiotypic.studydesigner.causal.GraphFile
import com.axiotypic.studydesigner.causal.GraphPage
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanReferenceTest {
    private val reference = Json.parseToJsonElement(File(System.getProperty("study.plans")).readText()).jsonObject
    private val cases = reference.getValue("cases").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.plan(): StudyPlan {
        val inputs = getValue("inputs").jsonObject
        val design =
            when (inputs.text("design")) {
                "oneGroup" -> StudyDesign.ONE_GROUP
                "paired" -> StudyDesign.PAIRED
                "twoGroups" -> StudyDesign.TWO_GROUPS
                else -> error("Unknown design")
            }
        val form =
            MeansInputs(
                design,
                TestFields(
                    inputs.text("gain"),
                    inputs.text("standardDeviation"),
                    inputs
                        .getValue("gainStandardDeviation")
                        .takeUnless { it == JsonNull }
                        ?.jsonPrimitive
                        ?.content,
                    inputs.text("size"),
                    inputs.text("level"),
                    inputs.text("targetPercent"),
                    inputs.text("claim") == "gainOrLoss",
                ),
            )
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
                compare("shareBelowZero", plan.sizes.assurance?.let { 1 - it.ceiling } ?: 0.0)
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

    @Test
    fun `the code shown for each plan compiles and prints its results`(
        @TempDir folder: File,
    ) {
        val plans = cases.map { it.plan() }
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
        val samples =
            listOf(
                precision.code to "Reading: 1.96\nSpelling: 3.92",
                graph.code() to report.markdown,
                regression.code to regression.report.markdown,
                frontDoor.code() to frontDoor.report().markdown,
            )
        val files =
            (plans.map { it.code } + samples.map { it.first }).mapIndexed { i, code ->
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
            plans.forEachIndexed { i, plan ->
                val input = plan.inputs
                val test =
                    PlannedTTest((input.model.kind as MeansStudy).test, input.spread, input.alternative, input.level)
                val expected =
                    listOfNotNull(
                        test.result(input.size, input.gain),
                        test.findSize(input.target, input.gain),
                        plan.assurance ?: plan.smallestGain,
                        input.gainSd?.let { test.findSize(input.target, NormalEffects(input.gain, it)) },
                    ).map { it.toString() }
                assertEquals(expected, run(i).lines(), cases[i].text("name"))
            }
        }
    }
}
