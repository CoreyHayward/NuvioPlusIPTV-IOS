package com.nuvio.mobilemedia

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

/** Whether [inAppLanguage] has replaced the default locale in this process. */
@Volatile private var replacedDefault = false

/**
 * This context in the language chosen inside the app. Android 13 and newer apply that choice to the whole
 * app. Older versions apply it to screens only, so services, and texts read through the application, ask here.
 * Never give the application this context: AndroidX takes the application's own language as the device's.
 * Also sets the default locale, which the shared (Compose) texts follow.
 */
fun Context.inAppLanguage(): Context {
    if (Build.VERSION.SDK_INT >= 33) return this
    // Where ThemeSettingsStorage keeps the choice; read directly because services can start before it is set up.
    val code = getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE).getString("selected_app_language", null)
    if (code.isNullOrEmpty() || code.equals("device", ignoreCase = true)) {
        // Back to the device's language: undo the default set for an earlier choice.
        if (replacedDefault) Locale.setDefault(resources.configuration.locales[0]).also { replacedDefault = false }
        return this
    }
    val locale = Locale.forLanguageTag(code)
    Locale.setDefault(locale)
    replacedDefault = true
    // Only the language is overridden, so the rest of the configuration keeps following the device.
    return createConfigurationContext(Configuration().apply { setLocale(locale) })
}
