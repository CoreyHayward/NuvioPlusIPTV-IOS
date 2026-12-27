package com.nuvio.app.features.livetv

import android.app.Application
import android.content.Context
import com.nuvio.mobilemedia.inAppLanguage
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The language chosen inside the app reaches contexts that are not screens. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class AppLanguageContextTest {
    private val before = Locale.getDefault()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun choose(code: String?) = context.getSharedPreferences("nuvio_theme_settings", Context.MODE_PRIVATE)
        .edit().putString("selected_app_language", code).commit()

    @After fun restore() {
        choose(null)
        Locale.setDefault(before)
    }

    @Test fun `a chosen language is used by the context and the default locale`() {
        choose("ar")
        assertEquals("ar", context.inAppLanguage().resources.configuration.locales[0].language)
        assertEquals("ar", Locale.getDefault().language)
    }

    @Test fun `following the device leaves the context alone`() {
        choose("device")
        assertSame(context, context.inAppLanguage())
        choose(null)
        assertSame(context, context.inAppLanguage())
    }

    @Test fun `choosing the device again takes effect without a restart`() {
        val device = context.resources.configuration.locales[0]
        choose("ar")
        context.inAppLanguage()
        // The application's own language is left alone, which is what AndroidX reads as the device's.
        assertEquals(device, context.resources.configuration.locales[0])

        choose("device")
        assertSame(context, context.inAppLanguage())
        assertEquals(device.language, Locale.getDefault().language)
    }

    @Test @Config(sdk = [34]) fun `Android 13 applies the choice itself`() {
        choose("ar")
        assertSame(context, context.inAppLanguage())
    }
}
