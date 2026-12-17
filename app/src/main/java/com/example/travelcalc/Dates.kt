package com.example.travelcalc

import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal val travelDate: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
