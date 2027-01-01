package com.axiotypic.studydesigner.causal

/** The seven-variable tutoring example shared with Study Designer for .NET. */
fun tutoringStudy(): CausalInputs {
    val grade = GraphVariable(0, "Prior grade", x = 0.5, y = 0.0)
    val version = GraphVariable(1, "Exam version", x = 1.0, y = 0.02)
    val distance = GraphVariable(2, "Distance", x = 0.0, y = 0.02)
    val tutoring = GraphVariable(3, "Tutoring", x = 0.16, y = 0.37)
    val practice = GraphVariable(4, "Practice", x = 0.5, y = 0.68)
    val score = GraphVariable(5, "Score", x = 0.84, y = 0.37)
    val reply = GraphVariable(6, "Survey reply", x = 0.5, y = 1.0)
    val graph =
        CausalGraph(
            listOf(grade, version, distance, tutoring, practice, score, reply),
            listOf(
                GraphArrow(grade.id, tutoring.id, 0.4),
                GraphArrow(distance.id, tutoring.id, -0.4),
                GraphArrow(tutoring.id, practice.id, 0.4),
                GraphArrow(grade.id, score.id, 0.4),
                GraphArrow(version.id, score.id, 0.45),
                GraphArrow(practice.id, score.id, 0.2),
                GraphArrow(tutoring.id, score.id, 0.12),
                GraphArrow(tutoring.id, reply.id, 0.3),
                GraphArrow(score.id, reply.id, 0.3),
            ),
        )
    return CausalInputs(graph, tutoring.id, score.id, listOf(grade.id, version.id))
}
