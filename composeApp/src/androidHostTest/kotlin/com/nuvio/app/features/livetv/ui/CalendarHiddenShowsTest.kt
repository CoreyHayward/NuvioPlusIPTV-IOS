package com.nuvio.app.features.livetv.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.livetv.calendar.CalendarHidden
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CalendarHiddenShowsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingAHiddenShowUnhidesOnlyThatOne() {
        val hidden = mutableStateOf(listOf(CalendarHidden("tt1", "First Show"), CalendarHidden("tt2", "Second Show")))
        val asked = mutableListOf<String>()
        compose.setContent {
            NuvioTheme {
                CalendarHiddenShows(hidden.value, isTablet = false) { id ->
                    asked += id
                    hidden.value = hidden.value.filter { it.id != id }
                }
            }
        }
        compose.onNodeWithText("Second Show").performClick()
        compose.onNodeWithText("Second Show").assertDoesNotExist()
        compose.onNodeWithText("First Show").assertExists()
        compose.runOnIdle { assertEquals(listOf("tt2"), asked) }
    }
}
