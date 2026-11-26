package dev.logros.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import dev.logros.ui.components.PadButton
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest {
    @Test fun modeAndAccentCallbacks() = runComposeUiTest {
        var mode: ThemeMode? = null
        var accent: AccentColor? = null
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(ThemeMode.LIGHT, AccentColor.MORADO),
                    onMode = { mode = it }, onAccent = { accent = it },
                    secrets = InMemorySecretStore(), lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(settingsModeTag(ThemeMode.LIGHT)).assertIsSelected()
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).performClick()
        onNodeWithTag(settingsAccentTag(AccentColor.ROSA)).performClick()
        assertEquals(ThemeMode.DARK, mode)
        assertEquals(AccentColor.ROSA, accent)
    }

    @Test fun sgdbKeySaveAndRemove() = runComposeUiTest {
        val secrets = InMemorySecretStore()
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsNotEnabled()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("abc123")
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
        waitUntil(timeoutMillis = 2_000) { runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) } == "abc123" }
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsEnabled()
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).performClick()
        waitUntil(timeoutMillis = 2_000) { runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) } == null }
        assertNull(runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) })
    }

    @Test fun focusPartAccountsFocusesAccounts() = runComposeUiTest {
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    lastSyncText = "Nunca", onSyncNow = {},
                    accounts = { Column { PadButton("Vincular", onClick = {}) } },
                    focusPart = SettingsPart.ACCOUNTS,
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) {
            onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
                ?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text } == listOf("Vincular")
        }
    }

    @Test fun initialFocusIsSelectedMode() = runComposeUiTest {
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(ThemeMode.DARK), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        waitUntil(timeoutMillis = 2_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).assertIsSelected()
        assertEquals(1, onAllNodes(isFocused()).fetchSemanticsNodes().size)
        onNodeWithTag(settingsModeTag(ThemeMode.DARK)).assertIsFocused()
    }

    @Test fun syncNowCallsBack() = runComposeUiTest {
        var synced = 0
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = InMemorySecretStore(),
                    lastSyncText = "Hace 5 min", onSyncNow = { synced++ }, accounts = {},
                )
            }
        }
        onNodeWithText("Hace 5 min").assertExists()
        onNodeWithTag(SETTINGS_SYNC_NOW_TAG).performClick()
        assertEquals(1, synced)
    }
}
