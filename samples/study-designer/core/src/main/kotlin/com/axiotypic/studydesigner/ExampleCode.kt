package com.axiotypic.studydesigner

/** A plain Kotlin string literal. In particular, a dollar in a name must never start a template. */
internal fun String.literal() =
    buildString {
        append('"')
        for (c in this@literal) {
            if (c == '"' || c == '\\' || c == '$') append('\\')
            append(c)
        }
        append('"')
    }
