package dev.logros.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.input.key.Key
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.secrets.SecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.accounts.AccountsCard
import dev.logros.ui.link.AccountLinker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

    @Test fun blankSgdbKeyIsNotStoredAndRemoveStaysFocusable() = runComposeUiTest {
        val secrets = InMemorySecretStore()
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("   ")
        onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performClick()
        waitForIdle()
        assertNull(runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) })
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsNotEnabled()
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).requestFocus()
        onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).assertIsFocused()
    }

    @Test fun storedKeyDoesNotOverwriteTypedText() = runComposeUiTest {
        val secrets = object : SecretStore {
            private val inner = InMemorySecretStore()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            override suspend fun get(key: String): String? { gate.await(); return inner.get(key) }
            override suspend fun put(key: String, value: String) = inner.put(key, value)
            override suspend fun remove(key: String) = inner.remove(key)
        }
        runBlocking { secrets.put(SecretKeys.SGDB_API_KEY, "guardada") }
        setContent {
            LogrosTheme {
                SettingsScreen(
                    appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                    lastSyncText = "Nunca", onSyncNow = {}, accounts = {},
                )
            }
        }
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performTextInput("nueva")
        secrets.gate.complete(Unit)
        waitForIdle()
        onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).assert(hasText("nueva"))
    }

    /** Con el AccountsCard real y sin plataforma indicada, el foco va al botón de la primera fila (RetroAchievements). */
    @Test fun accountsFocusStartsOnFirstRowButton() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repo = SqlAchievementRepository(
            LogrosDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LogrosDatabase.Schema.create(it) }),
        )
        val secrets = InMemorySecretStore()
        val engine = SyncEngine({ emptyList() }, repo)
        val linker = AccountLinker(secrets, repo, runExclusive = { it() }, onLinked = {})
        var opened = ""
        try {
            setContent {
                LogrosTheme {
                    SettingsScreen(
                        appearance = Appearance(), onMode = {}, onAccent = {}, secrets = secrets,
                        lastSyncText = "Nunca", onSyncNow = {}, focusPart = SettingsPart.ACCOUNTS,
                        accounts = {
                            AccountsCard(
                                repo = repo, engine = engine, secrets = secrets, linker = linker, appScope = scope,
                                onLinkRa = { opened = "ra" }, onLinkSteam = { opened = "steam" },
                                onLinkPsn = { opened = "psn" }, onLinkXbox = { opened = "xbox" },
                            )
                        },
                    )
                }
            }
            waitUntil(timeoutMillis = 2_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
            onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals("ra", opened)
        } finally {
            scope.cancel()
        }
    }
}
