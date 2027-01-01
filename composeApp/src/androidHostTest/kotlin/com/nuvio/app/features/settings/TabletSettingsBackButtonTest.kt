package com.nuvio.app.features.settings

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.navigation.LocalNativeNavigationBarHidden
import com.nuvio.app.navigation.LocalUseNativeNavigation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w891dp-h411dp")
class TabletSettingsBackButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun inlineSettingsBackRemainsVisibleWithNativeNavigation() {
        val page = mutableStateOf(SettingsPage.ExtrasGuide)
        compose.setContent {
            CompositionLocalProvider(
                LocalUseNativeNavigation provides true,
                LocalNativeNavigationBarHidden provides false,
            ) {
                NuvioTheme {
                    TabletPageHeader(
                        title = page.value.name,
                        showBack = page.value.previousPage() != null,
                        onBack = { page.value = page.value.previousPage() ?: SettingsPage.Root },
                    )
                }
            }
        }
        compose.onNode(hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(SettingsPage.LiveTv, page.value) }
        compose.onNode(hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(SettingsPage.Root, page.value) }
        compose.onNode(hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun normalNativeRouteDoesNotDuplicateNativeBackButton() {
        compose.setContent {
            CompositionLocalProvider(
                LocalUseNativeNavigation provides true,
                LocalNativeNavigationBarHidden provides false,
            ) {
                NuvioTheme {
                    NuvioBackButton(onClick = {})
                }
            }
        }
        compose.onNode(hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun tabletBackStillWorksWithoutNativeNavigation() {
        var backCalls = 0
        compose.setContent {
            NuvioTheme {
                TabletPageHeader(title = "TV guide", showBack = true, onBack = { backCalls++ })
            }
        }
        compose.onNode(hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, backCalls) }
    }
}
