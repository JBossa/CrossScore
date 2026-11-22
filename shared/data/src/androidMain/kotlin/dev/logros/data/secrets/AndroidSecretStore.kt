package dev.logros.data.secrets

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.AesGcmKeyManager
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.flow.first

private val Context.secretsDataStore by preferencesDataStore(name = "logros_secrets")

/**
 * Tink AEAD con la clave maestra en Android Keystore; los valores cifrados (base64) van en DataStore.
 * El nombre de la clave se usa como datos asociados para atar cada valor a su clave.
 */
class AndroidSecretStore(context: Context) : SecretStore {
    private val appContext = context.applicationContext

    private val aead: Aead by lazy {
        AeadConfig.register()
        val handle = AndroidKeysetManager.Builder()
            .withSharedPref(appContext, "logros_keyset", "logros_keyset")
            .withKeyTemplate(AesGcmKeyManager.aes256GcmTemplate())
            .withMasterKeyUri("android-keystore://logros_master_key")
            .build()
            .keysetHandle
        handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override suspend fun get(key: String): String? {
        val stored = appContext.secretsDataStore.data.first()[stringPreferencesKey(key)] ?: return null
        val cipher = Base64.decode(stored, Base64.NO_WRAP)
        return aead.decrypt(cipher, key.encodeToByteArray()).decodeToString()
    }

    override suspend fun put(key: String, value: String) {
        val cipher = aead.encrypt(value.encodeToByteArray(), key.encodeToByteArray())
        val encoded = Base64.encodeToString(cipher, Base64.NO_WRAP)
        appContext.secretsDataStore.edit { it[stringPreferencesKey(key)] = encoded }
    }

    override suspend fun remove(key: String) {
        appContext.secretsDataStore.edit { it.remove(stringPreferencesKey(key)) }
    }
}
