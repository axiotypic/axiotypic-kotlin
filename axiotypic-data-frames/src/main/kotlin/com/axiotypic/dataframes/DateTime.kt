package com.axiotypic.dataframes

import java.time.LocalDateTime
import java.time.ZoneOffset

/** A date and time, and its offset from UTC if that is known. */
public data class DateTime(
    public val local: LocalDateTime,
    public val offset: ZoneOffset? = null,
)
