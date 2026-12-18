package tv.shree.nexus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.shree.nexus.model.NavDestination
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.ui.components.NexusPhoneBottomNav
import tv.shree.nexus.ui.components.ProvideNexusDesignTokens
import tv.shree.nexus.ui.components.ProvideNexusResponsiveScale
import tv.shree.nexus.ui.components.toPalette

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneNavRobolectricUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `phone bottom navigation displays tabs and updates selection on tap`() {
        var current by mutableStateOf(NavDestination.LIVE_TV)
        val palette = NexusThemePreset.EMERALD_GARDEN.toPalette()

        composeRule.setContent {
            ProvideNexusResponsiveScale(userScaleFactor = 1.0f) {
                ProvideNexusDesignTokens(isLeanbackMode = false) {
                    NexusPhoneBottomNav(
                        currentDestination = current,
                        palette = palette,
                        savedStreamsCount = 2,
                        onSelect = { current = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("phone_nav_live_tv").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_video").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_browser").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_settings").assertIsDisplayed()

        composeRule.onNodeWithTag("phone_nav_settings").performClick()
        composeRule.waitForIdle()
        assertEquals(NavDestination.SETTINGS, current)

        composeRule.onNodeWithTag("phone_nav_browser").performClick()
        composeRule.waitForIdle()
        assertEquals(NavDestination.BROWSER, current)
    }
}
