package com.nuvio.app.features.livetv.model

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSLocale
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.currentLocale
import platform.Foundation.localizedStringForCountryCode
import platform.Foundation.precomposedStringWithCompatibilityMapping

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
internal actual fun stationCompatibilityText(text: String): String =
    NSString.create(string = text).precomposedStringWithCompatibilityMapping

internal actual fun stationCountryName(code: String): String =
    NSLocale.currentLocale.localizedStringForCountryCode(code.uppercase()) ?: code.uppercase()
