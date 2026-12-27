package com.nuvio.app.features.livetv.ui

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GuideLongShowsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aBlockScrolledPastItsStartKeepsItsTitleOnScreen() {
        val scroll = ScrollState(0)
        compose.setContent {
            Box(Modifier.width(200.dp).height(120.dp).horizontalScroll(scroll)) {
                Box(Modifier.width(2000.dp).height(120.dp)) {
                    Column(Modifier.width(1500.dp)) {
                        Column(Modifier.stayInView(scroll, 0.dp)) { Text("Kept") }
                        Text("Left behind")
                    }
                }
            }
        }
        compose.onNodeWithText("Kept").assertIsDisplayed()
        compose.runOnIdle { runBlocking { scroll.scrollTo(600) } }
        compose.onNodeWithText("Kept").assertIsDisplayed()
        compose.onNodeWithText("Left behind").assertIsNotDisplayed()
    }

    @Test fun onlyADayLongShowNamesItsDays() {
        val day = 24L * 60 * 60 * 1000
        fun span(length: Long) = timeSpanText(0, length, clock = { "4:30" }, day = { if (it == 0L) "Mon" else "Tue" })
        assertEquals("4:30 – 4:30", span(day - 1))
        assertEquals("Mon 4:30 – Tue 4:30", span(day))
    }

    @Test fun aNarrowBlockGetsAShorterWayToWriteADayLongShowsTimes() {
        val day = 24L * 60 * 60 * 1000
        val choices = dayLongTimeChoices(0, day, clock = { "6:00" },
            day = { if (it == 0L) "Thu 24 Dec" else "Fri 25 Dec" }, weekday = { if (it == 0L) "Thu" else "Fri" })
        assertEquals(listOf("Thu 24 Dec 6:00 – Fri 25 Dec 6:00", "Thu 6:00 – Fri 6:00", "6:00"), choices)
        assertEquals(choices[0], longestThatFits(choices) { it.length <= 40 })
        assertEquals(choices[1], longestThatFits(choices) { it.length <= 25 })
        assertEquals(choices[2], longestThatFits(choices) { false })
    }
}
