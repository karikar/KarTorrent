package hu.kartorrent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Virtuális gépen futó UI-teszt (emulátor). Nem igényel qBittorrent-szervert:
 * az elérhetetlen címre kapcsolódási hibának kell megjelennie, az app pedig nem omolhat össze.
 * Futtatás: tools\proba.ps1 -Mit Virtualis
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val urlField = hasSetTextAction() and hasText(DEFAULT_URL)

    @Test
    fun launchShowsConnectionScreen() {
        rule.onNodeWithText("KarTorrent").assertIsDisplayed()
        rule.onNodeWithText("Csatlakozás").assertIsDisplayed()
    }

    @Test
    fun emptyAddressDisablesConnectButton() {
        rule.onNode(urlField).performTextReplacement("")
        rule.onNodeWithText("Csatlakozás").assertIsNotEnabled()
    }

    @Test
    fun unreachableServerShowsErrorAndStaysOnConnectionScreen() {
        rule.onNode(urlField).performTextReplacement("http://127.0.0.1:1")
        rule.onNodeWithText("Csatlakozás").performClick()

        // A hibaüzenet (pl. "Failed to connect ...") a snackbarban jelenik meg
        rule.waitUntil(timeoutMillis = 20_000) {
            rule.onAllNodes(hasText("connect", substring = true, ignoreCase = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("KarTorrent").assertIsDisplayed()
    }

    private companion object {
        const val DEFAULT_URL = "http://192.168.1.10:8080"
    }
}
