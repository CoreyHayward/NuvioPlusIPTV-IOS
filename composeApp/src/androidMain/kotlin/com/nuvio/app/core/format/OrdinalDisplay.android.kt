package com.nuvio.app.core.format

import android.icu.text.RuleBasedNumberFormat
import java.util.Locale

actual fun formatOrdinal(n: Int): String = runCatching {
    // ICU knows "1er", "1.", "第1"…; English when it fails.
    RuleBasedNumberFormat(Locale.getDefault(), RuleBasedNumberFormat.ORDINAL).format(n.toLong())
}.getOrDefault(englishOrdinal(n))
