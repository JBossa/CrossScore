package dev.logros.ui.di

import dev.logros.connectors.psn.PSN_SESSION_EXPIRED_MESSAGE
import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.secrets.SecretKeys
import io.ktor.client.HttpClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ConnectorsFromSecretsTest {
    private suspend fun InMemorySecretStore.withRa() {
        put(SecretKeys.RA_USERNAME, "user")
        put(SecretKeys.RA_API_KEY, "key")
    }

    private suspend fun InMemorySecretStore.withSteam(id: String = "76561198000000000", key: String = "skey") {
        put(SecretKeys.STEAM_ID, id)
        put(SecretKeys.STEAM_API_KEY, key)
    }

    @Test
    fun connectorsFromSecretsBuildsBothWhenLinked() = runTest {
        HttpClient().use { http ->
            val onlyRa = InMemorySecretStore().also { it.withRa() }
            assertEquals(listOf(Platform.RETROACHIEVEMENTS), connectorsFromSecrets(onlyRa, http).map { it.platform })

            val both = InMemorySecretStore().also { it.withRa(); it.withSteam() }
            assertEquals(
                setOf(Platform.RETROACHIEVEMENTS, Platform.STEAM),
                connectorsFromSecrets(both, http).map { it.platform }.toSet(),
            )
            assertEquals(2, connectorsFromSecrets(both, http).size)

            val blankSteam = InMemorySecretStore().also { it.withRa(); it.withSteam(key = "") }
            assertEquals(listOf(Platform.RETROACHIEVEMENTS), connectorsFromSecrets(blankSteam, http).map { it.platform })
        }
    }

    @Test
    fun connectorsFromSecretsAddsXbox() = runTest {
        HttpClient().use { http ->
            val ok = InMemorySecretStore().also { it.withRa(); it.put(SecretKeys.XBOX_TOKENS, "{no json") }
            assertEquals(
                setOf(Platform.RETROACHIEVEMENTS, Platform.XBOX),
                connectorsFromSecrets(ok, http).map { it.platform }.toSet(),
            )
            val blank = InMemorySecretStore().also { it.withRa(); it.put(SecretKeys.XBOX_TOKENS, "  ") }
            assertEquals(listOf(Platform.RETROACHIEVEMENTS), connectorsFromSecrets(blank, http).map { it.platform })
        }
    }

    @Test
    fun connectorsFromSecretsAddsPsnWhenTokensReadable() = runTest {
        HttpClient().use { http ->
            val tokens = dev.logros.connectors.psn.PsnTokens("a", 1, "r", 2).toJson()
            val ok = InMemorySecretStore().also { it.withRa(); it.put(SecretKeys.PSN_TOKENS, tokens) }
            assertEquals(
                setOf(Platform.RETROACHIEVEMENTS, Platform.PSN),
                connectorsFromSecrets(ok, http).map { it.platform }.toSet(),
            )
            val bad = InMemorySecretStore().also { it.withRa(); it.put(SecretKeys.PSN_TOKENS, "{no json") }
            val connectors = connectorsFromSecrets(bad, http)
            assertEquals(setOf(Platform.RETROACHIEVEMENTS, Platform.PSN), connectors.map { it.platform }.toSet())
            val e = assertFailsWith<ConnectorError.Unauthorized> {
                connectors.first { it.platform == Platform.PSN }.fetchProfile()
            }
            assertEquals(PSN_SESSION_EXPIRED_MESSAGE, e.message)

            val blank = InMemorySecretStore().also { it.withRa(); it.put(SecretKeys.PSN_TOKENS, "  ") }
            assertEquals(listOf(Platform.RETROACHIEVEMENTS), connectorsFromSecrets(blank, http).map { it.platform })
        }
    }

    @Test
    fun artSourceOnlyWithKey() = runTest {
        HttpClient().use { http ->
            val none = InMemorySecretStore()
            assertNull(artSourceFromSecrets(none, http))
            val blank = InMemorySecretStore().also { it.put(SecretKeys.SGDB_API_KEY, "  ") }
            assertNull(artSourceFromSecrets(blank, http))
            val withKey = InMemorySecretStore().also { it.put(SecretKeys.SGDB_API_KEY, "k") }
            assertNotNull(artSourceFromSecrets(withKey, http))
        }
    }
}
