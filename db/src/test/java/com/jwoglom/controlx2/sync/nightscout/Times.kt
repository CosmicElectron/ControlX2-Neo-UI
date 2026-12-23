package com.jwoglom.controlx2.sync.nightscout

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The moment when a clock here shows this. */
internal fun LocalDateTime.here(): Instant = atZone(ZoneId.systemDefault()).toInstant()
