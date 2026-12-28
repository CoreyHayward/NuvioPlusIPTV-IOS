package com.nuvio.app.features.livetv.model

import java.text.Normalizer
import java.util.Locale

internal actual fun stationCompatibilityText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC)

internal actual fun stationDecomposedText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)

internal actual fun stationCountryName(code: String): String =
    Locale.Builder().setRegion(code.uppercase()).build().getDisplayCountry(Locale.getDefault())
