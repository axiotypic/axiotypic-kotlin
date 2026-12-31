package com.axiotypic.androidtest

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import com.axiotypic.dataframes.DataFrame
import com.axiotypic.dataframes.DataType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Uses the libraries as an app does. R8 shrinks the release build, and a class that it wrongly removes fails here. */
class AppTest : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val problem = runCatching { useDataFrames() }.exceptionOrNull()
        val result = Bundle().apply { putString("result", problem?.stackTraceToString() ?: "passed") }
        finish(if (problem == null) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private fun useDataFrames() {
        val frame = DataFrame.fromJson(FRAME)
        check(frame.get("score", DataType.FLOAT64.nullable).values == listOf(1.5, null))
        check(frame.toJson() == FRAME)

        val report = Json.decodeFromString<Report>("""{"title":"Progress","frame":$FRAME}""")
        val answer = report.frame.get("answer", DataType.INT32)
        check(answer.values.map { answer.label(it) } == listOf("No", "Yes"))
        check(Json.encodeToString(report) == """{"title":"Progress","frame":$FRAME}""")
    }
}

@Serializable
private data class Report(
    val title: String,
    val frame: DataFrame,
)

private const val ANSWER =
    """{"name":"answer","lbl":{"d":"int32","l":2,"v":{"No":0,"Yes":1}},"vec":{"d":"int32","l":2,"v":[0,1]}}"""
private const val SCORE = """{"name":"score","vec":{"d":"na_float64","l":2,"v":[1.5,null]}}"""
private const val FRAME = """{"col":[$ANSWER,$SCORE]}"""
