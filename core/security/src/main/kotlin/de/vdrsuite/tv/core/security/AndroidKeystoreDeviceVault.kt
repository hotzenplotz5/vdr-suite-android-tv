package de.vdrsuite.tv.core.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.deviceVaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vdr_suite_device_vault",
)

/**
 * Hardware-backed encrypted credential storage using Android Keystore + Google Tink (AES256-GCM)
 * persisted into a dedicated Preferences DataStore (excluded from Android backup via manifest).
 *
 * Never falls back to plaintext storage. Every write performs mandatory readback verification.
 */
@Singleton
class AndroidKeystoreDeviceVault @Inject constructor(
    @ApplicationContext private val context: Context,
) : DeviceVault {

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
    }

    @Volatile
    private var cachedAead: Aead? = null

    @Volatile
    private var cachedCredentialLoaded: Boolean = false

    @Volatile
    private var cachedCredential: DeviceCredential? = null

    private fun getOrInitAead(): Aead {
        cachedAead?.let { return it }
        synchronized(this) {
            cachedAead?.let { return it }
            AeadConfig.register()
            val keysetHandle = AndroidKeysetManager.Builder()
                .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_FILE)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
            val aead = keysetHandle.getPrimitive(Aead::class.java)
            cachedAead = aead
            return aead
        }
    }

    override suspend fun preflightReadback(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val aead = getOrInitAead()
                val probePlaintext = "preflight:${UUID.randomUUID()}"
                val ciphertext = aead.encrypt(probePlaintext.toByteArray(Charsets.UTF_8), PREFLIGHT_AAD)
                val encoded = Base64.encodeToString(ciphertext, Base64.NO_WRAP)

                context.deviceVaultDataStore.edit { prefs ->
                    prefs[KEY_PREFLIGHT_PROBE] = encoded
                }

                val persisted = context.deviceVaultDataStore.data.first()[KEY_PREFLIGHT_PROBE]
                    ?: error("Vault-Preflight fehlgeschlagen: Probe konnte nicht zurückgelesen werden.")
                val decrypted = String(
                    aead.decrypt(Base64.decode(persisted, Base64.NO_WRAP), PREFLIGHT_AAD),
                    Charsets.UTF_8,
                )

                context.deviceVaultDataStore.edit { prefs ->
                    prefs.remove(KEY_PREFLIGHT_PROBE)
                }

                check(decrypted == probePlaintext) {
                    "Vault-Preflight fehlgeschlagen: Readback stimmt nicht überein."
                }
            }
        }
    }

    override suspend fun storeWithReadback(credential: DeviceCredential): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    require(credential.isWellFormed()) {
                        "Ungültiges Device-Credential-Format; Speicherung verweigert."
                    }
                    val aead = getOrInitAead()
                    val payloadBytes = json.encodeToString(credential).toByteArray(Charsets.UTF_8)
                    val encrypted = aead.encrypt(payloadBytes, CREDENTIAL_AAD)
                    val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)

                    context.deviceVaultDataStore.edit { prefs ->
                        prefs[KEY_CREDENTIAL_CIPHERTEXT] = encoded
                    }

                    // Mandatory readback verification (mirrors Samsung KeyManager discipline)
                    val readBackRaw = context.deviceVaultDataStore.data.first()[KEY_CREDENTIAL_CIPHERTEXT]
                        ?: error("Device-Credential konnte nach dem Schreiben nicht zurückgelesen werden.")
                    val decryptedBytes = aead.decrypt(Base64.decode(readBackRaw, Base64.NO_WRAP), CREDENTIAL_AAD)
                    val readBack = json.decodeFromString<DeviceCredential>(
                        String(decryptedBytes, Charsets.UTF_8),
                    )
                    check(readBack == credential) {
                        "Device-Credential Readback-Prüfung fehlgeschlagen."
                    }
                    cachedCredential = readBack
                    cachedCredentialLoaded = true
                }
            }
        }

    override suspend fun read(): Result<DeviceCredential?> = withContext(Dispatchers.IO) {
        if (cachedCredentialLoaded) {
            return@withContext Result.success(cachedCredential)
        }
        mutex.withLock {
            if (cachedCredentialLoaded) {
                return@withLock Result.success(cachedCredential)
            }
            runCatching {
                val encoded = context.deviceVaultDataStore.data.first()[KEY_CREDENTIAL_CIPHERTEXT]
                    ?: run {
                        cachedCredential = null
                        cachedCredentialLoaded = true
                        return@runCatching null
                    }
                val aead = getOrInitAead()
                val decryptedBytes = aead.decrypt(Base64.decode(encoded, Base64.NO_WRAP), CREDENTIAL_AAD)
                val credential = json.decodeFromString<DeviceCredential>(
                    String(decryptedBytes, Charsets.UTF_8),
                )
                check(credential.isWellFormed()) {
                    "Gespeichertes Device-Credential ist beschädigt oder unvollständig."
                }
                cachedCredential = credential
                cachedCredentialLoaded = true
                credential
            }
        }
    }

    override suspend fun clear(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                context.deviceVaultDataStore.edit { prefs ->
                    prefs.remove(KEY_CREDENTIAL_CIPHERTEXT)
                    prefs.remove(KEY_PREFLIGHT_PROBE)
                }
                cachedCredential = null
                cachedCredentialLoaded = true
                Unit
            }
        }
    }

    private companion object {
        const val KEYSET_NAME = "vdr_suite_device_vault_keyset"
        const val KEYSET_PREF_FILE = "vdr_suite_device_vault_keyset_prefs"
        const val MASTER_KEY_URI = "android-keystore://vdr_suite_device_vault_master_key"
        val CREDENTIAL_AAD = "vdr-suite-device-credential-v1".toByteArray(Charsets.UTF_8)
        val PREFLIGHT_AAD = "vdr-suite-device-vault-preflight-v1".toByteArray(Charsets.UTF_8)
        val KEY_CREDENTIAL_CIPHERTEXT = stringPreferencesKey("device_credential_aead_v1")
        val KEY_PREFLIGHT_PROBE = stringPreferencesKey("device_vault_preflight_probe")
    }
}
